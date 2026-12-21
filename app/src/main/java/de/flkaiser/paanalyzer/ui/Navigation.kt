package de.flkaiser.paanalyzer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** What a tool on the welcome page is for; tiles are grouped by it. */
enum class ToolGroup(val title: String, val subtitle: String) {
    TUNE("Tune the PA", "sweeps, then EQ"),
    LIVE("Live", "while the music plays"),
}

/**
 * One tool on the welcome page. To add a tool: give it a [Page] (plus a settings page or dialog),
 * add a tile here, a branch in [AppScaffold] and its title and settings in [toolChrome].
 */
data class ToolTile(val label: String, val icon: ImageVector, val group: ToolGroup, val open: (AppActions) -> Unit)

val TOOLS = listOf(
    ToolTile("Frequency response", Icons.Filled.PlayArrow, ToolGroup.TUNE) { it.selectPage(Page.MEASURE) },
    ToolTile("Sub/top alignment", Icons.Filled.Build, ToolGroup.TUNE) { it.selectPage(Page.ALIGN) },
    ToolTile("Stepped measurement", Icons.Filled.KeyboardArrowUp, ToolGroup.TUNE) { it.selectPage(Page.STEPPED) },
    ToolTile("Multitone distortion", MultitoneIcon, ToolGroup.TUNE) { it.selectPage(Page.MULTITONE) },
    ToolTile("Feedback finder", Icons.Filled.Warning, ToolGroup.TUNE) { it.selectPage(Page.FEEDBACK) },
    ToolTile("Room map", RoomIcon, ToolGroup.TUNE) { it.selectPage(Page.ROOM) },
    ToolTile("Spectrum", LiveIcon, ToolGroup.LIVE) {
        it.selectLiveMode(LiveMode.SPECTRUM)
        it.selectPage(Page.LIVE)
    },
    ToolTile("BPM counter", BpmIcon, ToolGroup.LIVE) {
        it.selectLiveMode(LiveMode.BPM)
        it.selectPage(Page.LIVE)
    },
    ToolTile("Sound level meter", Icons.Filled.Notifications, ToolGroup.LIVE) { it.selectPage(Page.SPL) },
    ToolTile("Transfer function", Icons.Filled.Refresh, ToolGroup.LIVE) { it.selectPage(Page.TRANSFER) },
)

/** One tab inside a tool (e.g. Sweep | Results | EQ). */
data class ToolTab(val label: String, val selected: Boolean, val onClick: () -> Unit)

/** The welcome page: every tool as a tile, grouped by what it is for. Replaces the bottom bar. */
@Composable
fun HomeScreen(state: UiState, viewModel: AppActions) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Audio Analyzer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            val openWiki = LocalWikiOpener.current
            IconButton(onClick = { openWiki(null) }) {
                Icon(WikiIcon, contentDescription = "Wiki: how the measurements work", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { viewModel.selectPage(Page.SETTINGS) }) {
                Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.current?.let { current ->
                ContinueCard(current.name) { viewModel.selectPage(Page.RESULTS) }
            }
            DatabaseCard(state.database) { viewModel.selectPage(Page.DATABASE) }
            for (group in ToolGroup.entries) {
                val tiles = TOOLS.filter { it.group == group }
                if (tiles.isEmpty()) continue
                ToolGroupSection(group, tiles, viewModel)
            }
        }
    }
}

@Composable
private fun ContinueCard(name: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Continue: Frequency response", style = MaterialTheme.typography.labelMedium, color = colors.onPrimary.copy(alpha = 0.85f))
            Text(name, style = MaterialTheme.typography.titleSmall, color = colors.onPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(ResultsIcon, contentDescription = null, tint = colors.onPrimary)
    }
}

@Composable
private fun ToolGroupSection(group: ToolGroup, tiles: List<ToolTile>, viewModel: AppActions) {
    val accent = if (group == ToolGroup.TUNE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    val onAccent = if (group == ToolGroup.TUNE) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onTertiary
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(group.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(group.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (row in tiles.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (tile in row) ToolTileCard(tile, accent, onAccent, Modifier.weight(1f)) { tile.open(viewModel) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ToolTileCard(tile: ToolTile, accent: Color, onAccent: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier.heightIn(min = 56.dp),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(tile.icon, contentDescription = null, tint = onAccent, modifier = Modifier.size(20.dp))
            }
            Text(tile.label, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        }
    }
}

/** Tabs of a tool whose parts belong together, as one slim pill row. */
@Composable
fun ToolTabs(tabs: List<ToolTab>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surfaceContainerHighest)
            .padding(3.dp)
            .selectableGroup(),
    ) {
        for (tab in tabs) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (tab.selected) colors.surface else Color.Transparent)
                    .selectable(selected = tab.selected, onClick = tab.onClick, role = Role.Tab),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    tab.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (tab.selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (tab.selected) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
