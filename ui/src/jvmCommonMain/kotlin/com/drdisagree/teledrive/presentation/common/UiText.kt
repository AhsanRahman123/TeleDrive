package com.drdisagree.teledrive.presentation.common

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Resolved by the screen, so it follows the current locale and view models stay platform-free. */
sealed interface UiText {

    /**
     * [opensTransfers]: a batch-enqueue summary — the snackbar gets the
     * same View -> Transfers action the old resource messages had.
     * [dismissible]: a batch summary with reasons to read — longer
     * duration plus an explicit dismiss (X), not swipe-only.
     */
    data class Plain(
        val value: String,
        val opensTransfers: Boolean = false,
        val dismissible: Boolean = false
    ) : UiText

    class Resource(val resource: StringResource, vararg val args: Any) : UiText

    class PluralResource(
        val resource: PluralStringResource,
        val quantity: Int,
        vararg val args: Any
    ) : UiText
}

@Composable
fun UiText.resolve(): String = when (this) {
    is UiText.Plain -> value
    is UiText.Resource -> stringResource(resource, *args)
    is UiText.PluralResource -> pluralStringResource(resource, quantity, *args)
}

suspend fun UiText.load(): String = when (this) {
    is UiText.Plain -> value
    is UiText.Resource -> getString(resource, *args)
    is UiText.PluralResource -> getPluralString(resource, quantity, *args)
}
