package de.flkaiser.audioanalyzer

import de.flkaiser.audioanalyzer.ui.Page
import de.flkaiser.audioanalyzer.ui.LiveMode
import de.flkaiser.audioanalyzer.ui.WikiStack
import de.flkaiser.audioanalyzer.ui.backTarget
import de.flkaiser.audioanalyzer.ui.helpTopic
import de.flkaiser.audioanalyzer.ui.keepsSeries
import de.flkaiser.audioanalyzer.ui.keptToolSettings
import de.flkaiser.audioanalyzer.wiki.WikiTopic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        // Opened from a tool's audio card: back to that tool.
        for (tool in listOf(Page.SPL, Page.ALIGN, Page.FEEDBACK, Page.STEPPED, Page.MULTITONE, Page.TRANSFER, Page.ROOM, Page.LIVE)) {
            assertEquals(tool, backTarget(Page.SETTINGS, settingsOpenedFrom = tool, lastMeasurePage = Page.MEASURE))
        }
        assertEquals(Page.HOME, backTarget(Page.SETTINGS, settingsOpenedFrom = Page.WIKI, lastMeasurePage = Page.MEASURE))
    }

    @Test
    fun toolSettingsStayOpenBehindGlobalSettingsAndWiki() {
        for (page in Page.entries) {
            val kept = page == Page.LIVE || page == Page.SETTINGS || page == Page.WIKI
            assertEquals(page.name, if (kept) Page.LIVE else null, keptToolSettings(Page.LIVE, page))
            assertNull(page.name, keptToolSettings(null, page))
        }
    }

    @Test
    fun aSeriesRunsOnOnlyWhereItCanBeStopped() =
        assertEquals(listOf(Page.STEPPED, Page.SETTINGS, Page.WIKI).toSet(), Page.entries.filter(::keepsSeries).toSet())

    @Test
    fun wikiStackPushesAndPops() {
        var path = WikiStack.push("", "sweep")
        assertEquals("sweep", WikiStack.top(path))
        path = WikiStack.push(path, "deconvolution")
        assertEquals("sweep/deconvolution", path)
        assertEquals(path, WikiStack.push(path, "deconvolution"))
        assertEquals(2, WikiStack.depth(path))
        path = WikiStack.pop(path)
        assertEquals("sweep", path)
        assertEquals("", WikiStack.pop(path))
        assertEquals(0, WikiStack.depth(""))
    }

    @Test
    fun everyToolHasAnExplanation() {
        val withoutHelp = setOf(Page.HOME, Page.SETTINGS, Page.WIKI)
        for (page in Page.entries) {
            val topic = helpTopic(page, LiveMode.SPECTRUM)
            if (page in withoutHelp) assertNull(page.name, topic) else assertNotNull(page.name, topic)
        }
        assertEquals(WikiTopic.BPM, helpTopic(Page.LIVE, LiveMode.BPM))
        assertEquals(WikiTopic.LIVE_SPECTRUM, helpTopic(Page.LIVE, LiveMode.SPECTRUM))
    }
}
