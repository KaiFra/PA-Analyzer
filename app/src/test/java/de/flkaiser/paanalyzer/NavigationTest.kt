package de.flkaiser.paanalyzer

import de.flkaiser.paanalyzer.ui.Page
import de.flkaiser.paanalyzer.ui.backTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationTest {
    @Test
    fun toolsGoBackToHome() {
        for (page in listOf(Page.MEASURE, Page.RESULTS, Page.EQ, Page.LIVE)) {
            assertEquals(Page.HOME, backTarget(page, settingsOpenedFrom = Page.HOME, lastMeasurePage = Page.MEASURE))
        }
    }

    @Test
    fun homeLeavesTheApp() = assertNull(backTarget(Page.HOME, Page.HOME, Page.MEASURE))

    @Test
    fun toolSettingsGoBackToTheTool() =
        assertEquals(Page.RESULTS, backTarget(Page.SWEEP_SETTINGS, Page.HOME, lastMeasurePage = Page.RESULTS))

    @Test
    fun globalSettingsGoBackToWhereTheyWereOpened() {
        assertEquals(Page.HOME, backTarget(Page.SETTINGS, settingsOpenedFrom = Page.HOME, lastMeasurePage = Page.MEASURE))
        assertEquals(Page.SWEEP_SETTINGS, backTarget(Page.SETTINGS, settingsOpenedFrom = Page.SWEEP_SETTINGS, lastMeasurePage = Page.MEASURE))
    }
}
