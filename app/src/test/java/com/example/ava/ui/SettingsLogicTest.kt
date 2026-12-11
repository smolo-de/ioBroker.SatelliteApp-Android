package com.example.ava.ui

import androidx.compose.ui.unit.dp
import com.example.ava.ui.screens.settings.components.snap
import com.example.ava.ui.tiles.rowHeight
import org.junit.Test
import kotlin.test.assertEquals

/** WP5: the slider steps of the settings screen and the row cap of the tile grid. */
class SettingsLogicTest {
    @Test
    fun sliders_snap_to_their_step_inside_the_range() {
        assertEquals(55f, snap(53.2f, 5f..100f, 5f))
        assertEquals(5f, snap(1f, 5f..100f, 5f))
        assertEquals(100f, snap(104f, 5f..100f, 5f))
        assertEquals(0.99f, snap(0.9899f, 0.5f..0.99f, 0.01f))
        assertEquals(0.73f, snap(0.7312f, 0.5f..0.99f, 0.01f))
        assertEquals(12f, snap(13.4f, 0f..30f, 3f))
        assertEquals(30f, snap(30f, 0f..30f, 3f))
    }

    @Test
    fun rows_are_at_most_three_quarters_of_the_cell_width() {
        // portrait phone: 196 dp wide cells, 210 dp available → capped
        assertEquals(147.dp, rowHeight(196.dp, 210.dp))
        // landscape tablet: wide cells, the available height stays
        assertEquals(192.dp, rowHeight(629.dp, 192.dp))
        // the reference panel (151 × 52.5 px)
        assertEquals(52.5.dp, rowHeight(151.dp, 52.5.dp))
    }
}
