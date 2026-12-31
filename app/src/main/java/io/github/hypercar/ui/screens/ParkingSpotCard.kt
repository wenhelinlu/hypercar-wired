package io.github.hypercar.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hypercar.ui.components.GlassPanel
import io.github.hypercar.ui.theme.TextPrimary
import io.github.hypercar.ui.theme.TextSecondary
import io.github.hypercar.wired.ParkingSpotPolicy
import io.github.hypercar.wired.ParkingSpotStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ParkingSpotCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val spot by ParkingSpotStore.spot.collectAsState()
    val current = spot ?: return

    val timeLabel = remember(current.recordedAtMs) {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(current.recordedAtMs))
    }
    val accuracy = ParkingSpotPolicy.formatAccuracyLabel(current.accuracyMeters)
    val locationLine = current.address.ifBlank {
        String.format(Locale.US, "%.5f, %.5f", current.latitude, current.longitude)
    }

    GlassPanel(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocalParking,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "上次停车位置",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                    )
                    Text(
                        text = listOfNotNull(timeLabel, accuracy.takeIf { it.isNotEmpty() }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                IconButton(onClick = { ParkingSpotStore.clear(context) }) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "清除车位记录",
                        tint = TextSecondary,
                    )
                }
            }
            Text(
                text = locationLine,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = { ParkingSpotStore.openWalkNavigation(context, current) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DirectionsWalk,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(text = "  步行寻车")
            }
        }
    }
}
