package de.flkaiser.paanalyzer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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

/** Height of the bottom bar, without the system navigation inset. */
private val BarHeight = 44.dp

/** One entry inside a [NavGroup]: a page, or a mode of a page. */
data class NavSubItem(val label: String, val selected: Boolean, val onClick: () -> Unit)

/**
 * A group of related tools. Inactive it is a single icon; active it unfolds its [items]
 * in place, so the bar stays one slim row however many tools a group holds.
 */
data class NavGroup(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    val items: List<NavSubItem>,
    val onClick: () -> Unit,
)

/** Slim bottom navigation: grouped tools plus a settings gear, 44 dp high. */
@Composable
fun SlimNavBar(
    groups: List<NavGroup>,
    settingsSelected: Boolean,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val anyActive = groups.any { it.selected }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(BarHeight)
                    .padding(horizontal = 4.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (anyActive) Arrangement.spacedBy(2.dp) else Arrangement.SpaceAround,
            ) {
                for (group in groups) {
                    if (group.selected) {
                        ActiveGroup(group, Modifier.weight(1f))
                    } else {
                        IconSlot(group.icon, group.label, selected = false, onClick = group.onClick)
                    }
                }
                IconSlot(Icons.Filled.Settings, "Settings", selected = settingsSelected, onClick = onSettings)
            }
        }
    }
}

@Composable
private fun IconSlot(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(BarHeight)
            .clip(CircleShape)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 32.dp)
                .background(if (selected) colors.secondaryContainer else Color.Transparent, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ActiveGroup(group: NavGroup, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.secondaryContainer)
            .padding(start = 10.dp, end = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(group.icon, contentDescription = null, tint = colors.onSecondaryContainer, modifier = Modifier.size(16.dp))
        for (item in group.items) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (item.selected && group.items.size > 1) colors.surface else Color.Transparent)
                    .selectable(selected = item.selected, onClick = item.onClick, role = Role.Tab),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    item.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (item.selected) FontWeight.Bold else FontWeight.Medium,
                    color = colors.onSecondaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
