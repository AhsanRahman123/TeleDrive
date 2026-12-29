package com.drdisagree.teledrive.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.drdisagree.teledrive.core.files.SortMemory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * vc277 (Note 82: sorting resumes at the last placed position everywhere
 * sorting exists): an enum sort state that restores its surface's last
 * choice from the persisted BrowsingState and writes every change back,
 * surviving leaving the screen and restarting the app. Direction is part
 * of these enums' names (e.g. NAME_DESC), so the stored direction slot
 * is unused here. A stale/unknown stored name falls back to [default].
 *
 * Usage mirrors remember { mutableStateOf(default) }:
 * `var sort by rememberRememberedSort("duplicates.groups", default, entries)`
 */
@Composable
fun <T : Enum<T>> rememberRememberedSort(
    surface: String,
    default: T,
    entries: List<T>
): MutableState<T> {
    val settingsRepository = koinInject<SettingsRepository>()
    val scope = rememberCoroutineScope()
    // vc277 guardian fix: seed from the warm BrowsingState cache during
    // composition so first paint already shows the remembered sort;
    // the async read below only reconciles a cold process.
    val seeded = settingsRepository.cachedBrowsingState
        ?.let { SortMemory.sort(it, surface)?.first }
        ?.let { name -> entries.firstOrNull { it.name == name } }
        ?: default
    val state = remember(surface) {
        object : MutableState<T> {
            private val inner = mutableStateOf(seeded)
            var touched = false
            override var value: T
                get() = inner.value
                set(newValue) {
                    touched = true
                    inner.value = newValue
                    scope.launch {
                        settingsRepository.update { prefs ->
                            prefs.copy(
                                browsingState = SortMemory.putSort(
                                    prefs.browsingState, surface, newValue.name, "ENUM"
                                )
                            )
                        }
                    }
                }
            override fun component1(): T = value
            override fun component2(): (T) -> Unit = { value = it }

            fun restore(restored: T) {
                if (!touched) inner.value = restored
            }
        }
    }
    LaunchedEffect(surface) {
        val raw = (settingsRepository.preferences.firstOrNull()?.browsingState ?: "")
        val storedName = SortMemory.sort(raw, surface)?.first
        entries.firstOrNull { it.name == storedName }?.let { state.restore(it) }
    }
    return state
}

/** vc277: the same memory for a string-valued sort (CacheManager). */
@Composable
fun rememberRememberedSortValue(
    surface: String,
    default: String,
    allowed: Set<String>
): MutableState<String> {
    val settingsRepository = koinInject<SettingsRepository>()
    val scope = rememberCoroutineScope()
    val seeded = settingsRepository.cachedBrowsingState
        ?.let { SortMemory.sort(it, surface)?.first }
        ?.takeIf { it in allowed }
        ?: default
    val state = remember(surface) {
        object : MutableState<String> {
            private val inner = mutableStateOf(seeded)
            var touched = false
            override var value: String
                get() = inner.value
                set(newValue) {
                    touched = true
                    inner.value = newValue
                    scope.launch {
                        settingsRepository.update { prefs ->
                            prefs.copy(
                                browsingState = SortMemory.putSort(
                                    prefs.browsingState, surface, newValue, "VALUE"
                                )
                            )
                        }
                    }
                }
            override fun component1(): String = value
            override fun component2(): (String) -> Unit = { value = it }

            fun restore(restored: String) {
                if (!touched && restored in allowed) inner.value = restored
            }
        }
    }
    LaunchedEffect(surface) {
        val raw = (settingsRepository.preferences.firstOrNull()?.browsingState ?: "")
        SortMemory.sort(raw, surface)?.first?.let { state.restore(it) }
    }
    return state
}
