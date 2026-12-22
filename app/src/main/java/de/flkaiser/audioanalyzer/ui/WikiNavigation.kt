package de.flkaiser.audioanalyzer.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import de.flkaiser.audioanalyzer.wiki.WikiTopic

/**
 * Opens a wiki article (null: the contents). Provided by [AppScaffold], so any screen can link to
 * the explanation of what it shows without passing callbacks around.
 */
val LocalWikiOpener = staticCompositionLocalOf<(WikiTopic?) -> Unit> { {} }

/**
 * A small "?" button that opens the wiki article explaining [topic]. [beforeOpen] runs first,
 * e.g. to close the dialog the button sits in.
 */
@Composable
fun InfoButton(topic: WikiTopic, modifier: Modifier = Modifier, beforeOpen: () -> Unit = {}) {
    val open = LocalWikiOpener.current
    IconButton(onClick = { beforeOpen(); open(topic) }, modifier = modifier.size(32.dp)) {
        Icon(HelpIcon, contentDescription = "Explanation", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

/** A label followed by an [InfoButton], e.g. for a setting in a dialog. */
@Composable
fun LabelWithInfo(label: String, topic: WikiTopic, style: TextStyle = MaterialTheme.typography.labelLarge, beforeOpen: () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style)
        InfoButton(topic, beforeOpen = beforeOpen)
    }
}

/**
 * The wiki's back stack as one saveable string: article ids separated by "/", where
 * [CONTENTS] stands for the table of contents. Empty when the wiki is closed.
 */
object WikiStack {
    const val CONTENTS = "contents"

    fun top(path: String): String? = path.substringAfterLast('/').ifEmpty { null }

    /** Opens [id] on top, unless it is already shown. */
    fun push(path: String, id: String): String = when {
        path.isEmpty() -> id
        top(path) == id -> path
        else -> "$path/$id"
    }

    /** One step back; empty when the wiki should close. */
    fun pop(path: String): String = if ('/' in path) path.substringBeforeLast('/') else ""

    fun depth(path: String): Int = if (path.isEmpty()) 0 else path.count { it == '/' } + 1
}

/** A question mark in a circle: "explain this". */
val HelpIcon: ImageVector = ImageVector.Builder(
    name = "Help",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
        moveTo(12f, 2.5f)
        arcTo(9.5f, 9.5f, 0f, true, true, 11.99f, 2.5f)
        close()
    }
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(9.2f, 9.3f)
        curveTo(9.2f, 7.6f, 10.5f, 6.6f, 12f, 6.6f)
        curveTo(13.6f, 6.6f, 14.8f, 7.7f, 14.8f, 9.1f)
        curveTo(14.8f, 11.2f, 12f, 11.3f, 12f, 13.6f)
    }
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 15.9f)
        arcTo(1.3f, 1.3f, 0f, true, true, 11.99f, 15.9f)
        close()
    }
}.build()

/** An open book, for the wiki. */
val WikiIcon: ImageVector = ImageVector.Builder(
    name = "Wiki",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathFillType = PathFillType.NonZero) {
        // Left page.
        moveTo(12f, 6.5f)
        curveTo(10f, 5f, 6.5f, 4.5f, 3f, 5f)
        lineTo(3f, 18.5f)
        curveTo(6.5f, 18f, 10f, 18.5f, 12f, 20f)
        // Right page.
        curveTo(14f, 18.5f, 17.5f, 18f, 21f, 18.5f)
        lineTo(21f, 5f)
        curveTo(17.5f, 4.5f, 14f, 5f, 12f, 6.5f)
        // Spine.
        lineTo(12f, 20f)
    }
}.build()
