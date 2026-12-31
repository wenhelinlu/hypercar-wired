package io.github.hypercar.carui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Lightweight top floating message banner for WeChat/SMS notifications with
 * one-tap TTS readout and instant privacy masking toggle.
 */
@Composable
internal fun CarMessageBanner(modifier: Modifier = Modifier) {
    val message by CarMessageCenter.activeMessage.collectAsStateWithLifecycle()
    val speaking by CarMessageCenter.speaking.collectAsStateWithLifecycle()
    val privacyMode = CarUiSettings.messagePrivacyMode
    val context = LocalContext.current

    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { -it },
        exit = fadeOut() + slideOutVertically { -it },
    ) {
        val item = message ?: return@AnimatedVisibility
        val display = CarMessagePolicy.formatForDisplay(item, privacyMode)
        val badgeColor = when (item.channel) {
            CarMessageChannel.WECHAT -> Color(0xFF07C160)
            CarMessageChannel.SMS -> Color(0xFF0A84FF)
            CarMessageChannel.MESSAGE -> Color(0xFF5E5CE6)
        }
        val icon = when (item.channel) {
            CarMessageChannel.WECHAT -> Icons.Rounded.ChatBubble
            CarMessageChannel.SMS -> Icons.Rounded.Sms
            CarMessageChannel.MESSAGE -> Icons.Rounded.ChatBubble
        }

        Row(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 520.dp)
                .fillMaxWidth(0.72f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xF01C1C1E))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(20.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = item.channel.labelZh,
                    tint = badgeColor,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = display.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (display.masked) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color(0xFFFF9F0A).copy(alpha = 0.24f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "隐私",
                                color = Color(0xFFFFD080),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Text(
                    text = display.body,
                    color = Color.White.copy(alpha = if (display.masked) 0.65f else 0.88f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            BannerActionButton(
                icon = if (speaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                tint = if (speaking) Color(0xFFFF6961) else Color(0xFF64D2FF),
                bg = if (speaking) Color(0xFFFF6961).copy(alpha = 0.20f) else Color.White.copy(alpha = 0.12f),
                contentDescription = if (speaking) "停止播报" else "语音播报",
                onClick = {
                    if (speaking) CarMessageCenter.stopSpeaking()
                    else CarMessageCenter.speakActive(context)
                },
            )
            BannerActionButton(
                icon = if (privacyMode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                tint = if (privacyMode) Color(0xFFFFD080) else Color.White.copy(alpha = 0.80f),
                bg = if (privacyMode) Color(0xFFFF9F0A).copy(alpha = 0.20f) else Color.White.copy(alpha = 0.10f),
                contentDescription = if (privacyMode) "关闭隐私模式" else "开启隐私模式",
                onClick = { CarUiSettings.updateMessagePrivacyMode(!privacyMode) },
            )
            BannerActionButton(
                icon = Icons.Rounded.Close,
                tint = Color.White.copy(alpha = 0.72f),
                bg = Color.White.copy(alpha = 0.08f),
                contentDescription = "关闭通知",
                onClick = { CarMessageCenter.dismiss() },
            )
        }
    }
}

@Composable
private fun BannerActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    bg: Color,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}
