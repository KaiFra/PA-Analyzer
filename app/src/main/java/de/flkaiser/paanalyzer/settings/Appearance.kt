package de.flkaiser.paanalyzer.settings

/** Light or dark theme, or whatever the system uses. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    ;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/**
 * How the app looks. [dynamicColor] takes the colours of buttons and backgrounds from the
 * wallpaper (Android 12+); chart colours never change with it.
 */
data class Appearance(val theme: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)

/** Converts [Appearance] to and from string key/value pairs for persistence. */
object AppearanceCodec {
    private const val THEME = "appearance.theme"
    private const val DYNAMIC_COLOR = "appearance.dynamicColor"

    fun encode(appearance: Appearance): Map<String, String> = mapOf(
        THEME to appearance.theme.name,
        DYNAMIC_COLOR to appearance.dynamicColor.toString(),
    )

    /** Missing or unreadable values fall back to the defaults. */
    fun decode(values: Map<String, String>): Appearance = Appearance(
        theme = ThemeMode.entries.firstOrNull { it.name == values[THEME] } ?: ThemeMode.SYSTEM,
        dynamicColor = values[DYNAMIC_COLOR]?.toBooleanStrictOrNull() ?: true,
    )
}
