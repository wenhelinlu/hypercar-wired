package io.github.hypercar.ui.components

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.hypercar.ui.theme.LocalAppPalette
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

@Composable
internal fun <T> AdaptiveChoiceGroup(
    options: List<Pair<T, String>>,
    selected: T?,
    onSelect: (T) -> Unit,
    enabled: (T) -> Boolean = { true },
    labelStyle: TextStyle = MaterialTheme.typography.labelLarge,
) {
    // Size the row for the tallest label, including its padding and selection icon.
    val palette = LocalAppPalette.current
    SingleChoiceSegmentedButtonRow(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
    ) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = selected == value,
                onClick = { onSelect(value) },
                enabled = enabled(value),
                modifier = Modifier.fillMaxHeight(),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    inactiveContainerColor = Color.Transparent,
                    inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                label = { Text(label, style = labelStyle, textAlign = TextAlign.Center) },
            )
        }
    }
}
