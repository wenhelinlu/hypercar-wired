package io.github.hypercar.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hypercar.ui.components.CapsuleButton
import io.github.hypercar.ui.components.GlassPanel
import io.github.hypercar.ui.theme.AmberWarning
import io.github.hypercar.ui.theme.MintGreen
import io.github.hypercar.ui.theme.TextPrimary
import io.github.hypercar.ui.theme.TextSecondary
import io.github.hypercar.wired.WiredRootShell
import io.github.hypercar.wired.WiredUsbController

/**
 * Compact one-tap control & live status card for direct Wired USB CarPlay (`carplay-usb-bridge`).
 * Runs `m4-start.sh` / `m4-stop.sh` via Root so users never need ADB commands in the car.
 */
@Composable
internal fun WiredControlCard(modifier: Modifier = Modifier) {
    val wired by WiredUsbController.state.collectAsStateWithLifecycle()
    val rootReady by WiredRootShell.readyState.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf("ui") }
    var audioOption by rememberSaveable { mutableStateOf("phone") } // phone | tone | off

    val dotColor = when {
        wired.busy -> AmberWarning
        wired.running -> MintGreen
        else -> TextSecondary
    }
    val badgeText = when {
        wired.busy -> "处理中"
        wired.running -> "运行中"
        else -> "待机"
    }

    GlassPanel(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "有线 CarPlay",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (rootReady) "Root 就绪 · $badgeText" else badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = if (wired.running || rootReady) MintGreen else TextSecondary,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = wired.phase,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = wired.lastLog.ifBlank { " " },
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            ),
            color = TextSecondary,
            maxLines = 1,
            minLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WiredOptionChip(
                text = "真实界面",
                selected = mode == "ui",
                enabled = !wired.running && !wired.busy,
                modifier = Modifier.weight(1f),
            ) { mode = "ui" }
            WiredOptionChip(
                text = "CarWith",
                selected = mode == "carwith",
                enabled = !wired.running && !wired.busy,
                modifier = Modifier.weight(1f),
            ) { mode = "carwith" }
            WiredOptionChip(
                text = "测试卡",
                selected = mode == "test",
                enabled = !wired.running && !wired.busy,
                modifier = Modifier.weight(1f),
            ) { mode = "test" }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WiredOptionChip(
                text = "手机音频",
                selected = audioOption == "phone",
                enabled = !wired.running && !wired.busy,
                modifier = Modifier.weight(1f),
            ) { audioOption = "phone" }
            WiredOptionChip(
                text = "提示音",
                selected = audioOption == "tone",
                enabled = !wired.running && !wired.busy,
                modifier = Modifier.weight(1f),
            ) { audioOption = "tone" }
            WiredOptionChip(
                text = "静音",
                selected = audioOption == "off",
                enabled = !wired.running && !wired.busy,
                modifier = Modifier.weight(1f),
            ) { audioOption = "off" }
        }

        Spacer(modifier = Modifier.height(12.dp))
        if (wired.running) {
            CapsuleButton(
                text = if (wired.busy) "正在安全停止…" else "安全停止有线 CarPlay",
                onClick = { WiredUsbController.stopFromUi() },
                enabled = !wired.busy,
                filled = false,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            CapsuleButton(
                text = if (wired.busy) "正在启动…" else "一键启动有线 CarPlay",
                onClick = {
                    WiredUsbController.startFromUi(
                        profileId = "peugeot_rcc",
                        mode = mode,
                        audio = audioOption != "off",
                        tone = audioOption == "tone",
                    )
                },
                enabled = !wired.busy,
                filled = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun WiredOptionChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        selected -> MintGreen.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val fg = when {
        !enabled -> TextSecondary.copy(alpha = 0.55f)
        selected -> MintGreen
        else -> TextSecondary
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            maxLines = 1,
        )
    }
}
