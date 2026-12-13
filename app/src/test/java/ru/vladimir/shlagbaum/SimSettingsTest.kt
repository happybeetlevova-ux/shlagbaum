package ru.vladimir.shlagbaum

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.vladimir.shlagbaum.Sim.SettingsMode

class SimSettingsTest {
    @Test
    fun hidesSelectionWhenThereIsAtMostOneSimAndSavedLineIsAvailable() {
        assertEquals(SettingsMode.HIDDEN, Sim.settingsMode(emptyList(), Sim.DEFAULT_SLOT))
        assertEquals(SettingsMode.HIDDEN, Sim.settingsMode(listOf(0), Sim.DEFAULT_SLOT))
        assertEquals(SettingsMode.HIDDEN, Sim.settingsMode(listOf(1), 1))
    }

    @Test
    fun showsSelectionWhenBothLinesAreActive() {
        assertEquals(SettingsMode.CHOOSE, Sim.settingsMode(listOf(0, 1), Sim.DEFAULT_SLOT))
        assertEquals(SettingsMode.CHOOSE, Sim.settingsMode(listOf(0, 1), 1))
        assertEquals(SettingsMode.CHOOSE, Sim.settingsMode(listOf(0, 2), 1))
    }

    @Test
    fun keepsRecoveryAvailableWhenSavedLineIsMissingOrPermissionIsRevoked() {
        assertEquals(SettingsMode.SAVED_UNAVAILABLE, Sim.settingsMode(listOf(0), 1))
        assertEquals(SettingsMode.SAVED_UNAVAILABLE, Sim.settingsMode(emptyList(), 1))
    }
}
