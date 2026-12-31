package io.github.hypercar.carui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarMessagePolicyTest {

    private val selfPkg = "io.github.hypercar"

    @Test
    fun classifyChannel_wechat() {
        assertEquals(
            CarMessageChannel.WECHAT,
            CarMessagePolicy.classifyChannel("com.tencent.mm", null, selfPkg),
        )
    }

    @Test
    fun classifyChannel_smsPackages() {
        for (pkg in CarMessagePolicy.SMS_PACKAGES) {
            assertEquals(
                CarMessageChannel.SMS,
                CarMessagePolicy.classifyChannel(pkg, null, selfPkg),
            )
        }
    }

    @Test
    fun classifyChannel_messageCategory() {
        assertEquals(
            CarMessageChannel.MESSAGE,
            CarMessagePolicy.classifyChannel("com.example.chat", "msg", selfPkg),
        )
    }

    @Test
    fun classifyChannel_unknownReturnsNull() {
        assertNull(CarMessagePolicy.classifyChannel("com.example.other", "event", selfPkg))
        assertNull(CarMessagePolicy.classifyChannel("com.example.other", null, selfPkg))
    }

    @Test
    fun classifyChannel_excludesSelfAndMaps() {
        assertNull(CarMessagePolicy.classifyChannel(selfPkg, "msg", selfPkg))
        assertNull(CarMessagePolicy.classifyChannel("com.autonavi.minimap", "msg", selfPkg))
        assertNull(CarMessagePolicy.classifyChannel("com.baidu.BaiduMap", "msg", selfPkg))
        assertNull(CarMessagePolicy.classifyChannel("com.google.android.apps.maps", "msg", selfPkg))
    }

    @Test
    fun shouldAccept_filtersNoiseAndSystemFlags() {
        assertFalse(CarMessagePolicy.shouldAccept(null, false, false, false, false, "张三", "你好"))
        assertFalse(CarMessagePolicy.shouldAccept(CarMessageChannel.SMS, true, false, false, false, "张三", "你好"))
        assertFalse(CarMessagePolicy.shouldAccept(CarMessageChannel.WECHAT, false, true, false, false, "群聊", "3条新消息"))
        assertFalse(CarMessagePolicy.shouldAccept(CarMessageChannel.MESSAGE, false, false, true, false, "系统", "服务运行中"))
        assertFalse(CarMessagePolicy.shouldAccept(CarMessageChannel.MESSAGE, false, false, false, true, "张三", "未接来电"))
        assertFalse(CarMessagePolicy.shouldAccept(CarMessageChannel.SMS, false, false, false, false, "张三", "   "))
        for (noise in listOf("微信正在运行", "正在连接", "正在收取", "已登录")) {
            assertFalse(
                "应拒绝微信噪音: $noise",
                CarMessagePolicy.shouldAccept(CarMessageChannel.WECHAT, false, false, false, false, "微信", "微信$noise"),
            )
        }
        assertTrue(CarMessagePolicy.shouldAccept(CarMessageChannel.SMS, false, false, false, false, "张三", "已登录"))
        assertTrue(CarMessagePolicy.shouldAccept(CarMessageChannel.WECHAT, false, false, false, false, "张三", "晚上一起吃饭吗"))
    }

    @Test
    fun isDuplicate_respectsWindowAndRollback() {
        assertTrue(CarMessagePolicy.isDuplicate("com.tencent.mm", "张三", "你好", 1_000L, "com.tencent.mm", "张三", "你好", 2_000L))
        assertFalse(CarMessagePolicy.isDuplicate("com.tencent.mm", "张三", "你好", 1_000L, "com.tencent.mm", "张三", "你好", 4_000L))
        assertFalse(CarMessagePolicy.isDuplicate("com.tencent.mm", "张三", "你好", 1_000L, "com.tencent.mm", "张三", "再见", 2_000L))
        assertFalse(CarMessagePolicy.isDuplicate("com.tencent.mm", "张三", "你好", 5_000L, "com.tencent.mm", "张三", "你好", 4_000L))
        assertFalse(CarMessagePolicy.isDuplicate(null, null, null, 0L, "com.tencent.mm", "张三", "你好", 1_000L))
    }

    private fun item(
        sender: String = "张三",
        body: String = "你好",
        channel: CarMessageChannel = CarMessageChannel.WECHAT,
    ) = CarMessageItem("1", "com.tencent.mm", channel, sender, body, 1_000L)

    @Test
    fun formatForDisplay_privacyAndNormalModes() {
        val masked = CarMessagePolicy.formatForDisplay(item(), privacyMode = true)
        assertEquals("收到一条新的微信消息", masked.title)
        assertEquals("隐私模式已开启，已隐藏内容", masked.body)
        assertEquals("收到一条新的微信消息，隐私模式已开启", masked.speechText)
        assertTrue(masked.masked)

        val normal = CarMessagePolicy.formatForDisplay(item(), privacyMode = false)
        assertEquals("张三", normal.title)
        assertEquals("你好", normal.body)
        assertEquals("收到来自张三的微信消息：你好", normal.speechText)
        assertFalse(normal.masked)

        val blankSender = CarMessagePolicy.formatForDisplay(item(sender = "   ", channel = CarMessageChannel.SMS), privacyMode = false)
        assertEquals("短信", blankSender.title)

        val long = CarMessagePolicy.formatForDisplay(item(body = "a".repeat(200)), privacyMode = false)
        assertEquals(80, long.body.length)
        assertEquals("收到来自张三的微信消息：" + "a".repeat(100), long.speechText)
    }
}
