package io.github.hypercar.wired

import android.content.Context
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import io.github.hypercar.shizuku.ExecResult
import io.github.hypercar.spike.ISpikeShell
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Zero-Shizuku Root shell bridge pushed from [WiredAudioHelper] (running as `uid=0`
 * via `app_process64`) into the HyperCar app process through [WiredShellProvider].
 *
 * Exposes:
 *  - [spikeShell]: privileged [ISpikeShell] (`SpikeShellService`) for creating
 *    `SUPPORTS_TOUCH | OWN_FOCUS | TRUSTED` virtual displays and injecting touch events.
 *  - [exec]: raw Binder RPC executing `sh -c <command>` as root/shell for `am start --display`,
 *    `am stack list`, `am task resize`, `dumpsys window`, etc.
 */
object WiredRootShell {
    private const val TAG = "HyperCarWiredShell"
    const val AUTHORITY = "io.github.hypercar.wired.shell"
    const val METHOD_ATTACH = "attach"
    const val EXTRA_SPIKE_SHELL = "spikeShell"
    const val EXTRA_EXEC = "exec"

    private const val DESCRIPTOR = "io.github.hypercar.wired.IRootExec"
    private const val TX_EXEC = IBinder.FIRST_CALL_TRANSACTION + 1

    @Volatile
    var spikeShell: ISpikeShell? = null
        private set

    @Volatile
    private var execBinder: IBinder? = null

    private var deathBinder: IBinder? = null
    private val deathRecipient = IBinder.DeathRecipient {
        Log.w(TAG, "root shell helper died; clearing root shell fallback")
        clear()
    }

    private val _readyState = MutableStateFlow(false)
    val readyState: StateFlow<Boolean> = _readyState.asStateFlow()

    private val startingHelper = AtomicBoolean(false)
    @Volatile private var lastStartAttemptMs = 0L

    val isReady: Boolean
        get() = execBinder?.isBinderAlive == true

    val isSpikeConnected: Boolean
        get() = spikeShell?.asBinder()?.isBinderAlive == true

    @Synchronized
    fun attach(shell: ISpikeShell?, exec: IBinder?) {
        clearDeathLocked()
        spikeShell = shell?.takeIf { it.asBinder().isBinderAlive }
        execBinder = exec?.takeIf { it.isBinderAlive }
        val target = execBinder ?: spikeShell?.asBinder()
        if (target != null) {
            runCatching {
                target.linkToDeath(deathRecipient, 0)
                deathBinder = target
            }
        }
        _readyState.value = isReady
        Log.i(TAG, "root shell attached: exec=${isReady} spike=${isSpikeConnected}")
    }

    @Synchronized
    fun clear() {
        clearDeathLocked()
        spikeShell = null
        execBinder = null
        _readyState.value = false
    }

    /**
     * Best-effort auto-launch of [WiredAudioHelper] via `su` when the user opens HyperCar
     * directly (without `m4-start.sh`). If KernelSU has not granted root to this app, this
     * returns silently and leaves normal Shizuku mode untouched.
     */
    fun ensureStarted(context: Context) {
        if (isReady && isSpikeConnected) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastStartAttemptMs < 10_000L) return
        if (!startingHelper.compareAndSet(false, true)) return
        lastStartAttemptMs = now
        val appCtx = context.applicationContext
        Thread({
            try {
                if (isReady && isSpikeConnected) return@Thread
                val apkPath = appCtx.applicationInfo.sourceDir?.takeIf { it.isNotBlank() } ?: return@Thread
                val sockPath = "${appCtx.cacheDir.absolutePath}/carplay_audio.sock"
                val pidFile = "/data/local/tmp/wired_audio_helper.pid"
                val cmd = "if [ ! -f '$pidFile' ] || ! kill -0 \$(cat '$pidFile' 2>/dev/null) 2>/dev/null; then " +
                    "CLASSPATH='$apkPath' setsid app_process64 / io.github.hypercar.wired.WiredAudioHelper '$sockPath' " +
                    ">/data/local/tmp/wired_audio_helper.log 2>&1 </dev/null & echo \$! > '$pidFile'; fi"
                val proc = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
                val finished = proc.waitFor(4L, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    Log.w(TAG, "ensureStarted su timed out")
                } else {
                    val code = runCatching { proc.exitValue() }.getOrDefault(-1)
                    Log.i(TAG, "ensureStarted su exit=$code")
                }
            } catch (t: Throwable) {
                Log.d(TAG, "ensureStarted skipped: ${t.javaClass.simpleName}: ${t.message}")
            } finally {
                startingHelper.set(false)
            }
        }, "wired-root-autostart").apply {
            isDaemon = true
            start()
        }
    }

    private fun clearDeathLocked() {
        deathBinder?.let { runCatching { it.unlinkToDeath(deathRecipient, 0) } }
        deathBinder = null
    }

    fun exec(command: String, timeoutMs: Long, canStart: (() -> Boolean)? = null): ExecResult {
        val binder = execBinder?.takeIf { it.isBinderAlive }
            ?: return ExecResult(-1, "", "Root shell 未连接")
        if (canStart?.invoke() == false) return ExecResult(-1, "", "启动请求已失效")
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeString(command)
            data.writeLong(timeoutMs.coerceIn(500L, 60_000L))
            val ok = binder.transact(TX_EXEC, data, reply, 0)
            if (!ok) return ExecResult(-1, "", "Root exec transact failed")
            reply.readException()
            val code = reply.readInt()
            val out = reply.readString().orEmpty()
            val err = reply.readString().orEmpty()
            ExecResult(code, out, err)
        } catch (t: Throwable) {
            ExecResult(-1, "", "Root exec failed: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    /** Server-side Binder stub hosted inside [WiredAudioHelper] (`uid=0`). */
    class RootExecStub(private val expectedCallerUid: Int) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != TX_EXEC) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(DESCRIPTOR)
            val caller = getCallingUid()
            if (caller != expectedCallerUid) {
                throw SecurityException("RootExecStub caller UID mismatch: got=$caller expected=$expectedCallerUid")
            }
            val command = data.readString().orEmpty()
            val timeoutMs = data.readLong().coerceIn(500L, 60_000L)
            val result = runCommand(command, timeoutMs)
            reply?.writeNoException()
            reply?.writeInt(result.code)
            reply?.writeString(result.out)
            reply?.writeString(result.err)
            return true
        }

        private fun runCommand(command: String, timeoutMs: Long): ExecResult {
            return try {
                val proc = ProcessBuilder("sh", "-c", command).start()
                val errRef = AtomicReference<ByteArray?>(null)
                val outRef = AtomicReference<ByteArray?>(null)
                val errThread = Thread {
                    runCatching { proc.errorStream.use { errRef.set(it.readBytes()) } }
                }.apply { isDaemon = true; start() }
                val outThread = Thread {
                    runCatching { proc.inputStream.use { outRef.set(it.readBytes()) } }
                }.apply { isDaemon = true; start() }
                val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                }
                runCatching { outThread.join(1_000L) }
                runCatching { errThread.join(1_000L) }
                val code = if (finished) runCatching { proc.exitValue() }.getOrDefault(-1) else -1
                val out = outRef.get()?.decodeToString()?.trim().orEmpty()
                val err = errRef.get()?.decodeToString()?.trim().orEmpty()
                ExecResult(code, out, err)
            } catch (t: Throwable) {
                ExecResult(-1, "", "exec error: ${t.message ?: t.javaClass.simpleName}")
            }
        }
    }
}
