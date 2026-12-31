package io.github.hypercar.carui

import android.app.Notification
import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.hypercar.core.RustCoreBridge
import io.github.hypercar.session.HyperCarRepo
import io.github.hypercar.voice.SystemTtsEngine
import io.github.hypercar.voice.VoiceAudioOutput
import io.github.hypercar.voice.VoiceReplyPlayback
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Collects incoming WeChat/SMS/message notifications while CarUI is active,
 * drives the transient floating banner, and reads messages via CarPlay voice
 * audio (with fallback to system TTS over REMOTE_SUBMIX).
 */
internal object CarMessageCenter {
    private const val AUTO_DISMISS_MS = 6_000L
    private const val POST_SPEECH_DISMISS_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeMessage = MutableStateFlow<CarMessageItem?>(null)
    val activeMessage: StateFlow<CarMessageItem?> = _activeMessage.asStateFlow()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    @Volatile private var lastPkg: String? = null
    @Volatile private var lastSender: String? = null
    @Volatile private var lastBody: String? = null
    @Volatile private var lastAtMs: Long = 0L

    @Volatile private var speechJob: Job? = null
    @Volatile private var fallbackTts: TextToSpeech? = null

    private val autoDismissRunnable = Runnable {
        if (!_speaking.value) _activeMessage.value = null
    }

    fun onNotificationPosted(context: Context, sbn: StatusBarNotification) {
        if (!CarUiSettings.messageBannerEnabled || !CarUiCaster.isUiActive) return
        if (WechatCalls.notice.value != null) return

        val n = sbn.notification ?: return
        val pkg = sbn.packageName ?: return
        val channel = CarMessagePolicy.classifyChannel(pkg, n.category, context.packageName) ?: return

        val extras = n.extras
        val sender = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val body = (extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras?.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()

        val flags = n.flags
        val accepted = CarMessagePolicy.shouldAccept(
            channel = channel,
            isOngoing = sbn.isOngoing,
            isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            isForegroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            isCallCategory = n.category == Notification.CATEGORY_CALL,
            sender = sender,
            body = body,
        )
        if (!accepted) return

        val now = System.currentTimeMillis()
        if (CarMessagePolicy.isDuplicate(lastPkg, lastSender, lastBody, lastAtMs, pkg, sender, body, now)) {
            return
        }
        lastPkg = pkg
        lastSender = sender
        lastBody = body
        lastAtMs = now

        val item = CarMessageItem(
            id = "${sbn.key}@$now",
            packageName = pkg,
            channel = channel,
            sender = sender,
            body = body,
            postedAtMs = now,
        )
        _activeMessage.value = item
        scheduleDismiss(AUTO_DISMISS_MS)
        HyperCarRepo.log("CARUI-MSG: channel=${channel.name} pkg=$pkg privacy=${CarUiSettings.messagePrivacyMode} autoRead=${CarUiSettings.messageAutoRead}")

        if (CarUiSettings.messageAutoRead) {
            speakActive(context)
        }
    }

    fun speakActive(context: Context) {
        val item = _activeMessage.value ?: return
        val appCtx = context.applicationContext
        val display = CarMessagePolicy.formatForDisplay(item, CarUiSettings.messagePrivacyMode)
        stopSpeaking()
        main.removeCallbacks(autoDismissRunnable)
        _speaking.value = true

        speechJob = scope.launch {
            try {
                val owner = runCatching { RustCoreBridge.nativeVoiceKeyToken() }.getOrDefault(0L)
                var played = false
                if (owner > 0L) {
                    val engine = SystemTtsEngine(appCtx)
                    try {
                        val pcm = engine.synthesize(display.speechText)
                        if (pcm != null) {
                            played = VoiceAudioOutput.play(VoiceReplyPlayback(owner), pcm)
                        }
                    } finally {
                        engine.close()
                    }
                }
                if (!played) {
                    speakViaSystemFallback(appCtx, display.speechText)
                }
            } catch (_: CancellationException) {
                // Stopped by user or dismissed.
            } catch (t: Throwable) {
                HyperCarRepo.log("CARUI-MSG: 语音播报失败 ${t.message}")
            } finally {
                _speaking.value = false
                if (_activeMessage.value?.id == item.id) {
                    scheduleDismiss(POST_SPEECH_DISMISS_MS)
                }
            }
        }
    }

    private suspend fun speakViaSystemFallback(appCtx: Context, text: String) {
        val ready = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(appCtx) { status ->
            ready.complete(status == TextToSpeech.SUCCESS)
        }
        fallbackTts = tts
        try {
            if (withTimeoutOrNull(4_000L) { ready.await() } != true) return
            tts.language = Locale.SIMPLIFIED_CHINESE
            tts.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            val utteranceId = "hc-msg-${UUID.randomUUID()}"
            val done = CompletableDeferred<Unit>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) {
                    if (id == utteranceId) done.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (id == utteranceId) done.complete(Unit)
                }
                override fun onError(id: String?, errorCode: Int) {
                    if (id == utteranceId) done.complete(Unit)
                }
            })
            val params = Bundle()
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId) == TextToSpeech.SUCCESS) {
                withTimeoutOrNull(12_000L) { done.await() }
            }
        } finally {
            if (fallbackTts === tts) fallbackTts = null
            runCatching { tts.stop() }
            runCatching { tts.shutdown() }
        }
    }

    fun stopSpeaking() {
        speechJob?.cancel()
        speechJob = null
        fallbackTts?.let { tts ->
            fallbackTts = null
            runCatching { tts.stop() }
            runCatching { tts.shutdown() }
        }
        _speaking.value = false
    }

    fun dismiss() {
        main.removeCallbacks(autoDismissRunnable)
        stopSpeaking()
        _activeMessage.value = null
    }

    fun clear() {
        dismiss()
        lastPkg = null
        lastSender = null
        lastBody = null
        lastAtMs = 0L
    }

    private fun scheduleDismiss(delayMs: Long) {
        main.removeCallbacks(autoDismissRunnable)
        main.postDelayed(autoDismissRunnable, delayMs)
    }
}
