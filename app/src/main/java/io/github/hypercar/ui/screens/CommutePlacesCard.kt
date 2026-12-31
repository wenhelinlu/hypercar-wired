package io.github.hypercar.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hypercar.carui.CarUiSettings
import io.github.hypercar.carui.SavedCommutePlace
import io.github.hypercar.ui.components.GlassPanel
import io.github.hypercar.ui.theme.StrokeGlass
import io.github.hypercar.ui.theme.TextPrimary
import io.github.hypercar.ui.theme.TextSecondary
import io.github.hypercar.wired.ParkingSpotStore
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun CommutePlacesCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val home = CarUiSettings.homePlace
    val work = CarUiSettings.workPlace

    var editingHome by remember { mutableStateOf<Boolean?>(null) }
    var draftName by remember { mutableStateOf("") }
    var locatingHome by remember { mutableStateOf<Boolean?>(null) }

    fun saveCurrentLocation(isHome: Boolean) {
        if (locatingHome != null) return
        locatingHome = isHome
        scope.launch {
            try {
                val spot = ParkingSpotStore.captureCurrentLocation(context)
                if (spot == null) {
                    Toast.makeText(context, "未获取到有效定位，请确认位置权限或 Root 服务", Toast.LENGTH_SHORT).show()
                } else {
                    val label = spot.address.ifBlank {
                        String.format(Locale.US, "%.5f, %.5f", spot.latitude, spot.longitude)
                    }
                    val place = SavedCommutePlace(
                        name = label,
                        latitude = spot.latitude,
                        longitude = spot.longitude,
                    )
                    if (isHome) CarUiSettings.updateHomePlace(place) else CarUiSettings.updateWorkPlace(place)
                    Toast.makeText(
                        context,
                        "已将当前位置设为${if (isHome) "家" else "公司"}：$label",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } finally {
                locatingHome = null
            }
        }
    }

    GlassPanel(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "车机通勤地址（家 / 公司）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
            Text(
                text = "保存坐标或具体地名后，车机点击「回家/去公司」直接算路，不再弹出输入法。",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            CommutePlaceRow(
                label = "家",
                icon = Icons.Rounded.Home,
                place = home,
                locating = locatingHome == true,
                onUseCurrent = { saveCurrentLocation(isHome = true) },
                onEdit = {
                    draftName = home.name
                    editingHome = true
                },
            )
            HorizontalDivider(color = StrokeGlass.copy(alpha = 0.5f))
            CommutePlaceRow(
                label = "公司",
                icon = Icons.Rounded.Business,
                place = work,
                locating = locatingHome == false,
                onUseCurrent = { saveCurrentLocation(isHome = false) },
                onEdit = {
                    draftName = work.name
                    editingHome = false
                },
            )
        }
    }

    editingHome?.let { isHome ->
        AlertDialog(
            onDismissRequest = { editingHome = null },
            title = { Text("设置${if (isHome) "家" else "公司"}的地址") },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text("请输入具体小区 / 大厦 / 地点名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val cleaned = draftName.trim()
                    val place = if (cleaned.isEmpty()) SavedCommutePlace() else SavedCommutePlace(name = cleaned)
                    if (isHome) CarUiSettings.updateHomePlace(place) else CarUiSettings.updateWorkPlace(place)
                    editingHome = null
                }) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingHome = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun CommutePlaceRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    place: SavedCommutePlace,
    locating: Boolean,
    onUseCurrent: () -> Unit,
    onEdit: () -> Unit,
) {
    val summary = when {
        locating -> "正在获取当前位置..."
        place.name.isNotBlank() && place.hasCoordinates -> "${place.name}（已存坐标）"
        place.name.isNotBlank() -> place.name
        place.hasCoordinates -> String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude)
        else -> "未配置（可点右侧定位或编辑）"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = TextPrimary)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onUseCurrent, enabled = !locating) {
            Icon(Icons.Rounded.MyLocation, contentDescription = "设为当前位置", tint = MaterialTheme.colorScheme.primary)
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Rounded.Edit, contentDescription = "编辑地址", tint = TextSecondary)
        }
    }
}
