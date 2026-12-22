package de.flkaiser.audioanalyzer.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Short messages for the app's snackbar from places without their own (the tools' ViewModels,
 * the database page), e.g. "Saved “Top L” in General".
 */
object AppMessages {
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun show(text: String) {
        _message.value = text
    }

    fun shown(text: String) = _message.update { if (it == text) null else it }
}
