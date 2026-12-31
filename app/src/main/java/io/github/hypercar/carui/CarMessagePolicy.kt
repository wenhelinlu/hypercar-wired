package io.github.hypercar.carui

internal enum class CarMessageChannel(val labelZh: String) {
    WECHAT("微信"),
    SMS("短信"),
    MESSAGE("消息"),
}

internal data class CarMessageItem(
    val id: String,
    val packageName: String,
    val channel: CarMessageChannel,
    val sender: String,
    val body: String,
    val postedAtMs: Long,
)

internal data class CarMessageDisplay(
    val title: String,
    val body: String,
    val speechText: String,
    val masked: Boolean,
)

internal object CarMessagePolicy {

    val SMS_PACKAGES = setOf(
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.miui.mms",
        "com.samsung.android.messaging",
        "com.huawei.message",
        "com.oppo.mms",
        "com.vivo.mms",
    )

    private val EXCLUDED_PACKAGES = setOf(
        "com.autonavi.minimap",
        "com.baidu.BaiduMap",
        "com.google.android.apps.maps",
    )

    private val WECHAT_NOISE = listOf("微信正在运行", "正在连接", "正在收取", "已登录")

    fun classifyChannel(packageName: String, category: String?, selfPackage: String): CarMessageChannel? {
        if (packageName == selfPackage) return null
        if (packageName in EXCLUDED_PACKAGES) return null
        if (packageName == "com.tencent.mm") return CarMessageChannel.WECHAT
        if (packageName in SMS_PACKAGES) return CarMessageChannel.SMS
        if (category == "msg") return CarMessageChannel.MESSAGE
        return null
    }

    fun shouldAccept(
        channel: CarMessageChannel?,
        isOngoing: Boolean,
        isGroupSummary: Boolean,
        isForegroundService: Boolean,
        isCallCategory: Boolean,
        sender: String,
        body: String,
    ): Boolean {
        if (channel == null) return false
        if (isOngoing) return false
        if (isGroupSummary) return false
        if (isForegroundService) return false
        if (isCallCategory) return false
        if (body.isBlank()) return false
        if (channel == CarMessageChannel.WECHAT && WECHAT_NOISE.any { body.contains(it) }) return false
        return true
    }

    fun isDuplicate(
        prevPkg: String?,
        prevSender: String?,
        prevBody: String?,
        prevAtMs: Long,
        pkg: String,
        sender: String,
        body: String,
        nowMs: Long,
        windowMs: Long = 3_000L,
    ): Boolean {
        if (prevPkg != pkg) return false
        if (prevSender != sender) return false
        if (prevBody != body) return false
        if (nowMs < prevAtMs) return false
        return nowMs - prevAtMs < windowMs
    }

    fun formatForDisplay(item: CarMessageItem, privacyMode: Boolean): CarMessageDisplay {
        return if (privacyMode) {
            CarMessageDisplay(
                title = "收到一条新的${item.channel.labelZh}消息",
                body = "隐私模式已开启，已隐藏内容",
                speechText = "收到一条新的${item.channel.labelZh}消息，隐私模式已开启",
                masked = true,
            )
        } else {
            val title = item.sender.ifBlank { item.channel.labelZh }
            CarMessageDisplay(
                title = title,
                body = item.body.take(80),
                speechText = "收到来自${title}的${item.channel.labelZh}消息：${item.body.take(100)}",
                masked = false,
            )
        }
    }
}
