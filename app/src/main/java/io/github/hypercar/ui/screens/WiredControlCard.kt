package io.github.hypercar.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hypercar.ui.components.GlassPanel
import io.github.hypercar.ui.theme.AmberWarning
import io.github.hypercar.ui.theme.MintGreen
import io.github.hypercar.wired.WiredRootShell
import io.github.hypercar.wired.WiredUsbController

/**
 * Material 3 Expressive one-tap control & live status card for direct Wired USB CarPlay.
 * Runs `m4-start.sh` / `m4-stop.sh` via Root so users never need ADB commands in the car.
 */
@Composable
internal fun WiredControlCard(modifier: Modifier = Modifier) {
    val wired by WiredUsbController.state.collectAsStateWithLifecycle()
    val rootReady by WiredRootShell.readyState.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf("ui") }
    var audioOption by rememberSaveable { mutableStateOf("phone") } // phone | tone | off

    val active = wired.running || wired.busy
    val dotColor = when {
        wired.busy -> AmberWarning
        wired.running -> MintGreen
        else -> MaterialTheme.colorScheme.outline
    }
    val badgeText = when {
        wired.busy -> "处理中"
        wired.running -> "运行中"
        else -> "待机"
    }
    val badgeContainer = when {
        wired.busy -> MaterialTheme.colorScheme.tertiaryContainer
        wired.running -> MintGreen.copy(alpha = 0.16f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val badgeContent = when {
        wired.busy -> MaterialTheme.colorScheme.onTertiaryContainer
        wired.running -> MintGreen
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    GlassPanel(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(10.dp),
                shape = CircleShape,
                color = dotColor,
            ) {}
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "有线 CarPlay",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(100.dp),
                color = badgeContainer,
            ) {
                Text(
                    text = if (rootReady) "Root · $badgeText" else badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeContent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        if (active || (wired.phase.isNotBlank() && wired.phase != "待机")) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = wired.phase,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                minLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "显示模式",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WiredOptionChip("真实界面", mode == "ui", !active, Modifier.weight(1f)) { mode = "ui" }
            WiredOptionChip("CarWith", mode == "carwith", !active, Modifier.weight(1f)) { mode = "carwith" }
            WiredOptionChip("测试卡", mode == "test", !active, Modifier.weight(1f)) { mode = "test" }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "音频输出",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WiredOptionChip("手机音频", audioOption == "phone", !active, Modifier.weight(1f)) { audioOption = "phone" }
            WiredOptionChip("提示音", audioOption == "tone", !active, Modifier.weight(1f)) { audioOption = "tone" }
            WiredOptionChip("静音", audioOption == "off", !active, Modifier.weight(1f)) { audioOption = "off" }
        }

        Spacer(modifier = Modifier.height(18.dp))
        if (wired.running) {
            FilledTonalButton(
                onClick = { WiredUsbController.stopFromUi() },
                enabled = !wired.busy,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (wired.busy) "正在安全停止…" else "安全停止有线 CarPlay",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        } else {
            Button(
                onClick = {
                    WiredUsbController.startFromUi(
                        profileId = "peugeot_rcc",
                        mode = mode,
                        audio = audioOption != "off",
                        tone = audioOption == "tone",
                    )
                },
                enabled = !wired.busy,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (wired.busy) "正在启动…" else "一键启动有线 CarPlay",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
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
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = CircleShape,
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
            disabledSelectedContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        ),
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    )
}
