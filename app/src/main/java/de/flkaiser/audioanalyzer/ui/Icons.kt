package de.flkaiser.audioanalyzer.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** A small frequency-response curve over an axis, for the Results destination. */
val ResultsIcon: ImageVector = ImageVector.Builder(
    name = "Results",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(3f, 4f)
        lineTo(3f, 20f)
        lineTo(21f, 20f)
    }
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(6f, 13f)
        curveTo(8f, 13f, 8.5f, 8f, 11f, 8f)
        curveTo(13.5f, 8f, 13.5f, 15f, 16f, 15f)
        curveTo(18f, 15f, 18.5f, 10f, 20f, 10f)
    }
}.build()

/** Three mixer faders, for the EQ destination. */
val EqIcon: ImageVector = ImageVector.Builder(
    name = "Eq",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    // Fader tracks.
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(6f, 3f); lineTo(6f, 21f)
        moveTo(12f, 3f); lineTo(12f, 21f)
        moveTo(18f, 3f); lineTo(18f, 21f)
    }
    // Fader knobs at different heights.
    path(fill = SolidColor(Color.Black)) {
        moveTo(3.5f, 13f); lineTo(8.5f, 13f); lineTo(8.5f, 17f); lineTo(3.5f, 17f); close()
        moveTo(9.5f, 5f); lineTo(14.5f, 5f); lineTo(14.5f, 9f); lineTo(9.5f, 9f); close()
        moveTo(15.5f, 10f); lineTo(20.5f, 10f); lineTo(20.5f, 14f); lineTo(15.5f, 14f); close()
    }
}.build()

/** Bars of different heights, like a real-time analyzer, for the Live destination. */
val LiveIcon: ImageVector = ImageVector.Builder(
    name = "Live",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.5f, strokeLineCap = StrokeCap.Round) {
        moveTo(4f, 20f); lineTo(4f, 14f)
        moveTo(8f, 20f); lineTo(8f, 7f)
        moveTo(12f, 20f); lineTo(12f, 11f)
        moveTo(16f, 20f); lineTo(16f, 4f)
        moveTo(20f, 20f); lineTo(20f, 13f)
    }
}.build()

/** Two bars (pause); not part of the core icon set. */
val PauseIcon: ImageVector = ImageVector.Builder(
    name = "Pause",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(6f, 5f); lineTo(10f, 5f); lineTo(10f, 19f); lineTo(6f, 19f); close()
        moveTo(14f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(14f, 19f); close()
    }
}.build()

/** A pulse line, for the BPM counter. */
val BpmIcon: ImageVector = ImageVector.Builder(
    name = "Bpm",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(2f, 12f); lineTo(7f, 12f); lineTo(9.5f, 5f); lineTo(14f, 19f); lineTo(16.5f, 12f); lineTo(22f, 12f)
    }
}.build()

/** A left arrow, for going back to the welcome page. */
val BackIcon: ImageVector = ImageVector.Builder(
    name = "Back",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2.2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(20f, 12f); lineTo(4f, 12f)
        moveTo(10f, 5f); lineTo(3.5f, 12f); lineTo(10f, 19f)
    }
}.build()

/** A floor plan with a location pin, for the room map tool. */
val RoomIcon: ImageVector = ImageVector.Builder(
    name = "Room",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    // Room outline with a door gap at the bottom right.
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(14f, 21f)
        lineTo(3f, 21f)
        lineTo(3f, 3f)
        lineTo(21f, 3f)
        lineTo(21f, 15f)
    }
    // Pin.
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 17f)
        curveTo(12f, 17f, 7.5f, 12.6f, 7.5f, 10f)
        arcTo(4.5f, 4.5f, 0f, false, true, 16.5f, 10f)
        curveTo(16.5f, 12.6f, 12f, 17f, 12f, 17f)
        close()
    }
    path(fill = SolidColor(Color.White)) {
        moveTo(12f, 8.3f)
        arcTo(1.7f, 1.7f, 0f, true, true, 12f, 11.7f)
        arcTo(1.7f, 1.7f, 0f, true, true, 12f, 8.3f)
        close()
    }
}.build()

/** A database: a stack of discs, for the measurement databases. */
val DatabaseIcon: ImageVector = ImageVector.Builder(
    name = "Database",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        // Top disc.
        moveTo(4f, 6f)
        arcTo(8f, 3f, 0f, true, true, 20f, 6f)
        arcTo(8f, 3f, 0f, true, true, 4f, 6f)
        close()
        // Sides.
        moveTo(4f, 6f)
        lineTo(4f, 18f)
        moveTo(20f, 6f)
        lineTo(20f, 18f)
        // Middle and bottom rims.
        moveTo(4f, 12f)
        arcTo(8f, 3f, 0f, false, false, 20f, 12f)
        moveTo(4f, 18f)
        arcTo(8f, 3f, 0f, false, false, 20f, 18f)
    }
}.build()

/** Two overlaid curves, for comparing measurements. */
val CompareIcon: ImageVector = ImageVector.Builder(
    name = "Compare",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(3f, 15f)
        curveTo(7f, 15f, 8f, 7f, 12f, 7f)
        curveTo(16f, 7f, 17f, 12f, 21f, 12f)
    }
    path(
        stroke = SolidColor(Color.Black),
        strokeAlpha = 0.55f,
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(3f, 19f)
        curveTo(7f, 19f, 9f, 13f, 13f, 14f)
        curveTo(17f, 15f, 18f, 17f, 21f, 17f)
    }
}.build()

/** A line spectrum: tall tones with small distortion products between them, for the multitone tool. */
val MultitoneIcon: ImageVector = ImageVector.Builder(
    name = "Multitone",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(4f, 20f); lineTo(4f, 5f)
        moveTo(10f, 20f); lineTo(10f, 7f)
        moveTo(15f, 20f); lineTo(15f, 4f)
        moveTo(20f, 20f); lineTo(20f, 8f)
    }
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.4f, strokeLineCap = StrokeCap.Round) {
        moveTo(7f, 20f); lineTo(7f, 17f)
        moveTo(12.5f, 20f); lineTo(12.5f, 16f)
        moveTo(17.5f, 20f); lineTo(17.5f, 17.5f)
    }
}.build()
