package com.drdisagree.teledrive.presentation.transfers

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.drdisagree.teledrive.presentation.platform.TransferBubblePreference
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Android store for the floating transfer widget: the master
 * switch from Settings, the shell style (bubble / bottom
 * strip) and colour preset, the bubble's dragged position,
 * the strip's dragged delta and the hidden-to-Show state —
 * backed by the app's DataStore settings store with its own
 * keys. Every value is also exposed as a [StateFlow] so the
 * overlay reacts the moment Settings changes it — style and
 * colour switch live, without a restart, even while hidden.
 *
 * Positions are stored as dp offsets of the bubble's top-left
 * corner from the window's top-left, so they survive
 * resolution/DPI changes sanely; the layout layer clamps them
 * into the current safe area on every frame. The strip stores
 * a delta from its default centred spot (see
 * TransferStripLayout), so zero = default behaviour.
 *
 * vc264: the vc261-vc263 widget family (Clean Card / Capsule /
 * Pranto Island) is removed — it could not be dragged by
 * finger. On the first read, any saved family state migrates
 * onto this pair (see [migrateFamilyWidgetState]) and the
 * family keys are cleared in the same edit, so the family
 * state can never re-override the pair. The family key
 * definitions stay so a downgrade reads its own keys safely.
 */
class AndroidTransferBubbleStore(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : TransferBubblePreference {

    private val _enabled = MutableStateFlow(DEFAULT_ENABLED)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _style = MutableStateFlow(TransferWidgetStyle.BUBBLE)
    val style: StateFlow<TransferWidgetStyle> = _style.asStateFlow()

    private val _color = MutableStateFlow(TransferWidgetColor.APP_ACCENT)
    val color: StateFlow<TransferWidgetColor> = _color.asStateFlow()

    private val _hidden = MutableStateFlow(false)
    val hidden: StateFlow<Boolean> = _hidden.asStateFlow()

    private val _position = MutableStateFlow<BubbleOffset?>(null)
    val position: StateFlow<BubbleOffset?> = _position.asStateFlow()

    private val _stripPosition = MutableStateFlow<BubbleOffset?>(null)
    val stripPosition: StateFlow<BubbleOffset?> = _stripPosition.asStateFlow()

    /**
     * False until the first DataStore emission (and the vc264
     * family migration inside it) has landed. The overlay
     * renders nothing before that: a first frame from defaults
     * would flash the wrong widget at the wrong place.
     */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Bumps when migration or an outside change rewrites values. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private var migrationChecked = false

    init {
        scope.launch {
            dataStore.data.collect { prefs ->
                val legacyEnabled = prefs[KEY_ENABLED] ?: DEFAULT_ENABLED
                val legacyStyle = prefs[KEY_STYLE]?.let { name ->
                    runCatching { TransferWidgetStyle.valueOf(name) }.getOrNull()
                } ?: TransferWidgetStyle.BUBBLE
                val legacyColor = prefs[KEY_COLOR]?.let { name ->
                    runCatching { TransferWidgetColor.valueOf(name) }.getOrNull()
                } ?: TransferWidgetColor.APP_ACCENT
                val legacyHidden = prefs[KEY_HIDDEN] ?: false
                val legacyBubble = offsetOrNull(
                    prefs[KEY_POSITION_X], prefs[KEY_POSITION_Y]
                )
                val legacyStrip = offsetOrNull(
                    prefs[KEY_STRIP_POSITION_X], prefs[KEY_STRIP_POSITION_Y]
                )
                if (!migrationChecked) {
                    migrationChecked = true
                    val migration = migrateFamilyWidgetState(
                        familyEnabled = prefs[KEY_FAMILY_ENABLED] ?: "",
                        familyColours = prefs[KEY_FAMILY_COLOURS] ?: "",
                        familyPlacements = prefs[KEY_FAMILY_PLACEMENTS] ?: "",
                        legacyStyle = legacyStyle,
                        legacyColor = legacyColor,
                        legacyEnabled = legacyEnabled,
                        legacyHidden = legacyHidden,
                        legacyBubblePosition = legacyBubble,
                        legacyStripDelta = legacyStrip
                    )
                    applyValues(
                        migration.enabled, migration.style, migration.color,
                        migration.hidden, migration.bubblePosition,
                        migration.stripDelta
                    )
                    if (migration.clearFamilyState) {
                        _revision.value++
                        scope.launch {
                            dataStore.edit { edit ->
                                edit[KEY_ENABLED] = migration.enabled
                                edit[KEY_STYLE] = migration.style.name
                                edit[KEY_COLOR] = migration.color.name
                                edit[KEY_HIDDEN] = migration.hidden
                                migration.bubblePosition?.let { pos ->
                                    edit[KEY_POSITION_X] = pos.x
                                    edit[KEY_POSITION_Y] = pos.y
                                }
                                migration.stripDelta?.let { delta ->
                                    edit[KEY_STRIP_POSITION_X] = delta.x
                                    edit[KEY_STRIP_POSITION_Y] = delta.y
                                }
                                edit.remove(KEY_FAMILY_ENABLED)
                                edit.remove(KEY_FAMILY_COLOURS)
                                edit.remove(KEY_FAMILY_PLACEMENTS)
                            }
                        }
                    }
                } else {
                    applyValues(
                        legacyEnabled, legacyStyle, legacyColor,
                        legacyHidden, legacyBubble, legacyStrip
                    )
                }
                _loaded.value = true
            }
        }
    }

    private fun applyValues(
        enabled: Boolean,
        style: TransferWidgetStyle,
        color: TransferWidgetColor,
        hidden: Boolean,
        bubble: BubbleOffset?,
        strip: BubbleOffset?
    ) {
        _enabled.value = enabled
        _style.value = style
        _color.value = color
        _hidden.value = hidden
        _position.value = bubble
        _stripPosition.value = strip
    }

    /** A non-finite stored value is corruption, never a position. */
    private fun offsetOrNull(x: Float?, y: Float?): BubbleOffset? =
        if (x != null && y != null && x.isFinite() && y.isFinite()) {
            BubbleOffset(x, y)
        } else {
            null
        }

    override fun isEnabled(): Boolean = _enabled.value

    override fun setEnabled(value: Boolean) {
        _enabled.value = value
        // Turning the widget on in Settings shows its face,
        // never a lone Show pill (the vc262 hidden-state trap).
        if (value && _hidden.value) {
            _hidden.value = false
            scope.launch {
                dataStore.edit {
                    it[KEY_ENABLED] = value
                    it[KEY_HIDDEN] = false
                }
            }
        } else {
            scope.launch { dataStore.edit { it[KEY_ENABLED] = value } }
        }
    }

    override fun widgetStyle(): TransferWidgetStyle = _style.value

    override fun setWidgetStyle(style: TransferWidgetStyle) {
        _style.value = style
        scope.launch { dataStore.edit { it[KEY_STYLE] = style.name } }
    }

    override fun widgetColor(): TransferWidgetColor = _color.value

    override fun setWidgetColor(color: TransferWidgetColor) {
        _color.value = color
        scope.launch { dataStore.edit { it[KEY_COLOR] = color.name } }
    }

    override fun widgetRevision(): StateFlow<Int> = revision

    /** Hidden to the Show pill; persists across restart. */
    fun setHidden(value: Boolean) {
        _hidden.value = value
        scope.launch { dataStore.edit { it[KEY_HIDDEN] = value } }
    }

    /** The remembered bubble position, or null when never dragged. */
    fun loadPosition(): BubbleOffset? = _position.value

    fun savePosition(xDp: Float, yDp: Float) {
        if (!xDp.isFinite() || !yDp.isFinite()) return
        _position.value = BubbleOffset(xDp, yDp)
        scope.launch {
            dataStore.edit {
                it[KEY_POSITION_X] = xDp
                it[KEY_POSITION_Y] = yDp
            }
        }
    }

    /** The remembered strip delta, or null when never dragged. */
    fun loadStripPosition(): BubbleOffset? = _stripPosition.value

    fun saveStripPosition(xDp: Float, yDp: Float) {
        if (!xDp.isFinite() || !yDp.isFinite()) return
        _stripPosition.value = BubbleOffset(xDp, yDp)
        scope.launch {
            dataStore.edit {
                it[KEY_STRIP_POSITION_X] = xDp
                it[KEY_STRIP_POSITION_Y] = yDp
            }
        }
    }

    companion object {
        internal val KEY_ENABLED = booleanPreferencesKey("transfer_bubble_enabled")
        internal val KEY_STYLE = stringPreferencesKey("transfer_bubble_style")
        internal val KEY_COLOR = stringPreferencesKey("transfer_bubble_color")
        internal val KEY_HIDDEN = booleanPreferencesKey("transfer_widget_hidden")
        internal val KEY_POSITION_X = floatPreferencesKey("transfer_bubble_position_x_dp")
        internal val KEY_POSITION_Y = floatPreferencesKey("transfer_bubble_position_y_dp")
        internal val KEY_STRIP_POSITION_X = floatPreferencesKey("transfer_strip_position_x_dp")
        internal val KEY_STRIP_POSITION_Y = floatPreferencesKey("transfer_strip_position_y_dp")
        // vc261-vc263 family keys: read once for the vc264
        // migration, then cleared. Definitions stay so a
        // downgrade to a family build reads its own keys.
        internal val KEY_FAMILY_ENABLED = stringPreferencesKey("transfer_widgets_enabled")
        internal val KEY_FAMILY_COLOURS = stringPreferencesKey("transfer_widget_colours")
        internal val KEY_FAMILY_PLACEMENTS = stringPreferencesKey("transfer_widget_placements")
        internal const val DEFAULT_ENABLED = true
    }
}
