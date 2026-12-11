package com.example.ava.ui.screens.settings.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * A number setting with a slider (WP5): name, description and the current value as text, the slider below. The value
 * is saved when the finger leaves the slider ([onValueChange] once, not on every step), so a store and an entity are
 * not flooded while dragging. A [value] from outside (the entity) moves the slider.
 *
 * @param value the stored value; null = not set (the slider stands at [unset] and [valueText] gets null)
 * @param step the step of the value; the value text and the saved value snap to it
 * @param onReset when given and a [value] is set: a button with [resetLabel] that sets it back to "not set"
 */
@Composable
fun SliderSetting(
    name: String,
    description: String = "",
    value: Float?,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    enabled: Boolean = true,
    unset: Float = range.endInclusive,
    valueText: (Float?) -> String,
    onValueChange: (Float) -> Unit,
    onReset: (() -> Unit)? = null,
    resetLabel: String = "",
) {
    var position by remember(value) { mutableFloatStateOf(value ?: unset) }
    var moved by remember(value) { mutableFloatStateOf(Float.NaN) }
    Column(Modifier.fillMaxWidth().then(if (enabled) Modifier else Modifier.alpha(0.5f))) {
        SettingItem(
            name = name,
            description = description,
            value = valueText(if (moved.isNaN()) value else snap(moved, range, step)),
            action = {
                if (onReset != null && value != null) {
                    TextButton(onClick = onReset, enabled = enabled) { Text(resetLabel) }
                }
            },
        )
        Slider(
            value = position,
            onValueChange = {
                position = it
                moved = it
            },
            onValueChangeFinished = {
                if (!moved.isNaN()) {
                    moved = snap(moved, range, step)
                    position = moved
                    onValueChange(moved)
                }
            },
            // no tick marks (up to 95 steps would crowd the track); the value snaps to [step] on release
            valueRange = range,
            enabled = enabled,
            modifier = Modifier.padding(end = 8.dp),
        )
    }
}

/** [v] on the grid of [step] from the start of [range], inside [range]. */
fun snap(v: Float, range: ClosedFloatingPointRange<Float>, step: Float): Float {
    val n = ((v - range.start) / step).roundToInt()
    val snapped = range.start + n * step
    // 0.5 + 49 * 0.01 is 0.98999995: round to the decimals of the step
    val decimals = step.toString().substringAfter('.', "").trimEnd('0').length
    val factor = Math.pow(10.0, decimals.toDouble())
    return ((snapped * factor).roundToInt() / factor).toFloat().coerceIn(range.start, range.endInclusive)
}
