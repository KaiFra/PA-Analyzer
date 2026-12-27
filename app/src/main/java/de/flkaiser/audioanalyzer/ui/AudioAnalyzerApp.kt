package de.flkaiser.audioanalyzer.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.flkaiser.audioanalyzer.wiki.WikiTopic

/** The pages of the frequency response tool, shown as its tabs. */
private val FREQUENCY_RESPONSE = listOf(Page.MEASURE to "Sweep", Page.RESULTS to "Results", Page.EQ to "EQ")

/** Where the back button leads from [page]; null on the welcome page (the system closes the app). */
internal fun backTarget(page: Page, settingsOpenedFrom: Page, lastMeasurePage: Page): Page? = when (page) {
    Page.HOME -> null
    Page.SWEEP_SETTINGS -> lastMeasurePage
    Page.RECORD, Page.COMPARE -> Page.DATABASE
    // Settings opened from a tool (its audio card) lead back to that tool.
    Page.SETTINGS -> settingsOpenedFrom.takeIf { it != Page.HOME && it != Page.SETTINGS && it != Page.WIKI } ?: Page.HOME
    else -> Page.HOME
}

/**
 * The tool whose settings stay open when [page] is shown. The global settings and the wiki are opened from
 * a tool's settings (audio card, "?"), so they lead back to them; any other page closes them.
 */
internal fun keptToolSettings(open: Page?, page: Page): Page? =
    open?.takeIf { page == it || page == Page.SETTINGS || page == Page.WIKI }

/** Title, tabs, settings action and wiki article ([help]) of the bar above a page. */
private class Chrome(
    val title: String,
    val tabs: List<ToolTab> = emptyList(),
    val settingsLabel: String? = null,
    val onSettings: (() -> Unit)? = null,
    val help: WikiTopic? = null,
)

/** The wiki article that explains what [page] shows. */
internal fun helpTopic(page: Page, liveMode: LiveMode): WikiTopic? = when (page) {
    Page.MEASURE, Page.SWEEP_SETTINGS -> WikiTopic.SWEEP
    Page.RESULTS -> WikiTopic.RESULTS
    Page.EQ -> WikiTopic.EQ_SUGGESTION
    Page.LIVE -> if (liveMode == LiveMode.BPM) WikiTopic.BPM else WikiTopic.LIVE_SPECTRUM
    Page.SPL -> WikiTopic.SOUND_LEVEL
    Page.ALIGN -> WikiTopic.TIME_ALIGNMENT
    Page.FEEDBACK -> WikiTopic.FEEDBACK
    Page.STEPPED -> WikiTopic.STEPPED
    Page.MULTITONE -> WikiTopic.MULTITONE
    Page.TRANSFER -> WikiTopic.TRANSFER_FUNCTION
    Page.ROOM -> WikiTopic.ROOM_MAP
    Page.DATABASE, Page.RECORD, Page.COMPARE -> WikiTopic.DATABASE
    Page.HOME, Page.SETTINGS, Page.WIKI -> null
}

@Composable
fun AudioAnalyzerApp(
    viewModel: MeasurementViewModel = viewModel(),
    roomViewModel: RoomViewModel = viewModel(),
    databaseViewModel: DatabaseViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val databaseState by databaseViewModel.state.collectAsStateWithLifecycle()
    val openInTool: (Long, de.flkaiser.audioanalyzer.dsp.MeasurementType) -> Unit = { id, type ->
        when (type) {
            de.flkaiser.audioanalyzer.dsp.MeasurementType.FREQUENCY_RESPONSE -> viewModel.loadSaved(id.toString())
            de.flkaiser.audioanalyzer.dsp.MeasurementType.ROOM_MAP -> {
                roomViewModel.openSurvey(id.toString())
                viewModel.selectPage(Page.ROOM)
            }
            else -> Unit
        }
    }
    SteppedSeriesGuard(state.page)
    AppScaffold(state, viewModel, database = DatabaseHost(databaseState, databaseViewModel, openInTool)) { landscape, settingsOpen ->
        val roomState by roomViewModel.state.collectAsStateWithLifecycle()
        RoomScreen(roomState, roomViewModel, state, landscape, settingsOpen, onChangeAudio = { viewModel.selectPage(Page.SETTINGS) }) { modifier ->
            ArCameraPreview(roomViewModel.tracker, modifier)
        }
    }
}

/** The database pages' state and actions, and how a measurement opens in its tool. */
class DatabaseHost(
    val state: DatabaseUiState = DatabaseUiState(),
    val actions: DatabaseActions = NoDatabaseActions,
    val openInTool: (Long, de.flkaiser.audioanalyzer.dsp.MeasurementType) -> Unit = { _, _ -> },
)

/** Content of the room map tool: (landscape, its settings are open). */
typealias RoomContent = @Composable (landscape: Boolean, settingsOpen: Boolean) -> Unit

/**
 * The whole UI for a given state; separated from the ViewModel so it can be rendered in screenshot tests.
 * [initialWikiPath] opens the wiki at an article (see [WikiStack]) when the page is [Page.WIKI],
 * [initialSettingsOpen] the settings of the tool the page shows.
 */
@Composable
fun AppScaffold(
    state: UiState,
    viewModel: AppActions,
    initialWikiPath: String = "",
    initialSettingsOpen: Boolean = false,
    database: DatabaseHost = DatabaseHost(),
    room: RoomContent = { _, _ -> },
) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val snackbar = remember { SnackbarHostState() }
    val page = state.page

    // Long messages (the files an import left out) stay until they are closed.
    suspend fun show(message: String) = snackbar.showSnackbar(
        message,
        withDismissAction = message.length > LONG_MESSAGE,
        duration = if (message.length > LONG_MESSAGE) SnackbarDuration.Indefinite else SnackbarDuration.Short,
    )
    LaunchedEffect(state.message) {
        state.message?.let {
            show(it)
            viewModel.messageShown()
        }
    }
    // Messages of the tools and the database pages.
    val toolMessage by AppMessages.message.collectAsStateWithLifecycle()
    LaunchedEffect(toolMessage) {
        toolMessage?.let {
            AppMessages.shown(it)
            show(it)
        }
    }

    // Back: tools return to the welcome page, settings to where they were opened from.
    var lastMeasurePage by rememberSaveable { mutableStateOf(Page.MEASURE) }
    var shownPage by rememberSaveable { mutableStateOf(page) }
    var settingsOpenedFrom by rememberSaveable { mutableStateOf(Page.HOME) }
    // The tool whose settings are open. They show in place of the tool (over it for the room map); back closes them.
    var settingsOpenFor by rememberSaveable { mutableStateOf(page.takeIf { initialSettingsOpen }) }
    val toolSettingsOpen = settingsOpenFor == page
    val liveView = rememberSaveable(saver = LiveViewState.Saver) { LiveViewState() }
    LaunchedEffect(page) {
        if (page in FREQUENCY_RESPONSE.map { it.first }) lastMeasurePage = page
        // Coming back to the global settings from the wiki doesn't change where they were opened from.
        if (page == Page.SETTINGS && shownPage != Page.SETTINGS && shownPage != Page.WIKI) settingsOpenedFrom = shownPage
        settingsOpenFor = keptToolSettings(settingsOpenFor, page)
        if (page != Page.LIVE && page != Page.SETTINGS && page != Page.WIKI) liveView.reset()
        shownPage = page
    }

    // Viewing curves in landscape: give the chart the whole screen (system bars come back with a swipe).
    ImmersiveMode(enabled = landscape && (page == Page.RESULTS && state.current != null || page == Page.LIVE && !toolSettingsOpen))

    // The wiki keeps its own back stack (see WikiStack) and returns to the page it was opened from.
    var wikiPath by rememberSaveable { mutableStateOf(initialWikiPath) }
    var wikiReturn by rememberSaveable { mutableStateOf(Page.HOME) }
    val openWiki: (WikiTopic?) -> Unit = { topic ->
        val id = topic?.id ?: WikiStack.CONTENTS
        if (page == Page.WIKI) {
            wikiPath = WikiStack.push(wikiPath, id)
        } else {
            wikiReturn = page
            wikiPath = id
            viewModel.selectPage(Page.WIKI)
        }
    }
    val back = if (page == Page.WIKI) wikiReturn else backTarget(page, settingsOpenedFrom, lastMeasurePage)
    val onBack: () -> Unit = {
        when {
            toolSettingsOpen -> settingsOpenFor = null
            page == Page.WIKI && WikiStack.depth(wikiPath) > 1 -> wikiPath = WikiStack.pop(wikiPath)
            else -> back?.let(viewModel::selectPage)
        }
    }
    BackHandler(enabled = back != null || toolSettingsOpen, onBack = onBack)

    val help = helpTopic(page, state.live.mode)
    val openToolSettings = { settingsOpenFor = page }
    fun toolChrome(title: String) =
        if (toolSettingsOpen) Chrome("$title settings", help = help)
        else Chrome(title, settingsLabel = "$title settings", onSettings = openToolSettings, help = help)
    val chrome: Chrome? = when (page) {
        Page.HOME -> null
        Page.MEASURE, Page.RESULTS, Page.EQ -> Chrome(
            title = "Frequency response",
            tabs = FREQUENCY_RESPONSE.map { (p, label) -> ToolTab(label, page == p) { viewModel.selectPage(p) } },
            settingsLabel = "Frequency response settings",
            onSettings = { viewModel.selectPage(Page.SWEEP_SETTINGS) },
            help = help,
        )
        Page.LIVE -> toolChrome(if (state.live.mode == LiveMode.BPM) "BPM counter" else "Spectrum")
        Page.SETTINGS -> Chrome("Settings")
        Page.SWEEP_SETTINGS -> Chrome("Frequency response settings", help = help)
        Page.SPL, Page.ALIGN, Page.FEEDBACK, Page.STEPPED, Page.MULTITONE, Page.TRANSFER -> toolChrome(TOOL_PAGES.getValue(page))
        Page.ROOM -> toolChrome("Room map")
        Page.WIKI -> Chrome("Wiki")
        Page.DATABASE -> Chrome("Database", help = help)
        Page.RECORD -> Chrome("Measurement", help = help)
        Page.COMPARE -> Chrome("Compare", help = help)
    }

    CompositionLocalProvider(LocalWikiOpener provides openWiki) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = { chrome?.let { TopChrome(it, landscape, onBack) } },
        ) { padding ->
            // The page ends above the keyboard, so its last fields can be scrolled into view.
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                when (page) {
                    Page.HOME -> HomeScreen(state, viewModel)
                    Page.MEASURE -> MeasureScreen(state, viewModel)
                    Page.RESULTS -> ResultsScreen(state, viewModel, landscape)
                    Page.EQ -> EqScreen(state, viewModel, landscape)
                    Page.LIVE -> LiveScreen(state, viewModel, landscape, liveView, showSettings = toolSettingsOpen, onOpenSettings = openToolSettings)
                    Page.SETTINGS -> SettingsScreen(state, viewModel)
                    Page.SWEEP_SETTINGS -> SweepSettingsScreen(state, viewModel)
                    Page.SPL, Page.ALIGN, Page.FEEDBACK, Page.STEPPED, Page.MULTITONE, Page.TRANSFER -> ToolPage(page, state, viewModel, toolSettingsOpen)
                    Page.ROOM -> room(landscape, toolSettingsOpen)
                    Page.DATABASE -> DatabaseScreen(database.state, database.actions, viewModel)
                    Page.RECORD -> RecordScreen(database.state, database.actions, viewModel, database.openInTool)
                    Page.COMPARE -> CompareScreen(database.state, database.actions)
                    Page.WIKI -> WikiScreen(wikiPath.ifEmpty { WikiStack.CONTENTS }) { id -> wikiPath = WikiStack.push(wikiPath, id) }
                }
            }
        }
    }
}

/** Characters that can be read while a short snackbar is shown. */
private const val LONG_MESSAGE = 120

/** Top bar; in landscape the tabs sit in the same row, so charts keep their height. */
@Composable
private fun TopChrome(chrome: Chrome, landscape: Boolean, onBack: () -> Unit) {
    val inlineTabs = landscape && chrome.tabs.isNotEmpty()
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(BackIcon, contentDescription = "Back") }
            Text(
                chrome.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (inlineTabs) Modifier.padding(start = 4.dp).widthIn(max = 200.dp) else Modifier.weight(1f).padding(start = 4.dp),
            )
            if (inlineTabs) ToolTabs(chrome.tabs, Modifier.weight(1f))
            chrome.help?.let { topic ->
                val openWiki = LocalWikiOpener.current
                IconButton(onClick = { openWiki(topic) }) {
                    Icon(HelpIcon, contentDescription = "Explanation", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            chrome.onSettings?.let { open ->
                IconButton(onClick = open) {
                    Icon(Icons.Filled.Settings, contentDescription = chrome.settingsLabel, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (!inlineTabs && chrome.tabs.isNotEmpty()) ToolTabs(chrome.tabs, Modifier.padding(bottom = 4.dp))
    }
}

@Composable
private fun ImmersiveMode(enabled: Boolean) {
    val view = LocalView.current
    val window = view.context.findActivity()?.window ?: return
    DisposableEffect(enabled, window) {
        val controller = WindowCompat.getInsetsController(window, view)
        if (enabled) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
