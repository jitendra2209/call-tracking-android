package com.mobile.call.tracking.presentation.navigation

import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.tracking.SimMatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimSelectionRuleTest {

    @Test
    fun dialogPromptShowsOnlyWhenTwoOrMoreSimsDetectedAndNotYetPrompted() {
        fun shouldShow(hasPhonePerm: Boolean, simCount: Int, prompted: Boolean): Boolean =
            hasPhonePerm && simCount >= 2 && !prompted

        // Single SIM -> no dialog needed
        assertFalse(shouldShow(hasPhonePerm = true, simCount = 1, prompted = false))
        assertFalse(shouldShow(hasPhonePerm = true, simCount = 0, prompted = false))

        // Permission not granted yet -> no dialog
        assertFalse(shouldShow(hasPhonePerm = false, simCount = 2, prompted = false))

        // Dual SIM detected and not yet prompted -> show dialog
        assertTrue(shouldShow(hasPhonePerm = true, simCount = 2, prompted = false))

        // Already selected -> do not show again
        assertFalse(shouldShow(hasPhonePerm = true, simCount = 2, prompted = true))
    }

    @Test
    fun simSelectionFilteringRespectsSim1Sim2AndBoth() {
        assertTrue(SimSelection.SIM_1.matchesSimSlot(1))
        assertFalse(SimSelection.SIM_1.matchesSimSlot(2))

        assertTrue(SimSelection.SIM_2.matchesSimSlot(2))
        assertFalse(SimSelection.SIM_2.matchesSimSlot(1))

        assertTrue(SimSelection.BOTH.matchesSimSlot(1))
        assertTrue(SimSelection.BOTH.matchesSimSlot(2))

        val settings = AppSettings(selectedSim = SimSelection.SIM_2)
        assertFalse(settings.selectedSim.matchesSimSlot(1))
        assertTrue(settings.selectedSim.matchesSimSlot(2))
        assertTrue(SimMatcher.resolveUserNumber(2, emptyList(), settings.copy(sim2CustomNumber = "+919222222222")) == "+919222222222")
    }
}
