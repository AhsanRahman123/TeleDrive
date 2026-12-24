package com.drdisagree.teledrive.presentation.transfers

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.WidgetPlacement
import com.drdisagree.teledrive.domain.model.decodeEnabledWidgets
import com.drdisagree.teledrive.domain.model.decodeWidgetPlacements
import com.drdisagree.teledrive.domain.model.defaultWidgetPlacement
import com.drdisagree.teledrive.domain.model.encodeEnabledWidgets
import com.drdisagree.teledrive.domain.model.matchAllWidgetColours
import com.drdisagree.teledrive.domain.model.widgetColourFor
import com.drdisagree.teledrive.domain.model.widgetPlacementFor
import com.drdisagree.teledrive.domain.model.withWidgetColour
import com.drdisagree.teledrive.domain.model.withWidgetPlacement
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
 * Android store for the floating transfer widget: the master switch from Settings, the
 * shell style (bubble / bottom strip) and colour preset, the bubble's dragged
 * position and (vc208 F3) the strip's dragged delta — the same shape as the
 * Windows store, backed by the app's DataStore settings
 * store with its own keys (the pattern the app's other DataStore-backed stores use).
 * Every value is also exposed as a [StateFlow] so the overlay reacts the moment Settings
 * changes it — style and colour switch live, without a restart.
 *
 * Positions are stored as dp offsets of the bubble's top-left corner from the window's
 * top-left, so they survive resolution/DPI changes sanely; the layout layer clamps them
 * into the current window on every frame.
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

    private val _position = MutableStateFlow<BubbleOffset?>(null)
    val position: StateFlow<BubbleOffset?> = _position.asStateFlow()

    // vc208 F3: the bottom strip's dragged position, persisted the same way
    // as the bubble's — except the strip stores a DELTA from its default
    // centred spot (see TransferStripLayout), so zero = default behaviour.
    private val _stripPosition = MutableStateFlow<BubbleOffset?>(null)
    val stripPosition: StateFlow<BubbleOffset?> = _stripPosition.asStateFlow()

    // vc210: the OPENED panel's dragged position, persisted the same way as
    // the strip's — a DELTA from the panel's anchor spot (see
    // TransferPanelLayout), so zero = the pre-vc210 anchored behaviour.
    private val _panelDelta = MutableStateFlow<BubbleOffset?>(null)
    val panelDelta: StateFlow<BubbleOffset?> = _panelDelta.asStateFlow()

    // vc261 widget family (Clean Card / Capsule / Pranto Island):
    // enabled set, per-widget colours and per-widget placements,
    // stored in the same encoded strings the PC family uses.
    // Empty enabled = migrate the legacy single style; "NONE" =
    // explicitly all off. The legacy keys stay untouched so the
    // migration source is never destroyed.
    private val _familyEnabled = MutableStateFlow("")
    val familyEnabled: StateFlow<String> = _familyEnabled.asStateFlow()

    private val _familyColours = MutableStateFlow("")
    val familyColours: StateFlow<String> = _familyColours.asStateFlow()

    private val _familyPlacements = MutableStateFlow("")
    val familyPlacements: StateFlow<String> = _familyPlacements.asStateFlow()

    /**
     * False until the first DataStore emission lands. The family
     * renders nothing before that: a first frame from defaults
     * would flash the wrong widget at the wrong place, then jump
     * to the saved set (the PC cold-start lesson).
     */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _familyRevision = MutableStateFlow(0)
    val familyRevision: StateFlow<Int> = _familyRevision.asStateFlow()

    init {
        scope.launch {
            dataStore.data.collect { prefs ->
                _enabled.value = prefs[KEY_ENABLED] ?: DEFAULT_ENABLED
                _style.value = prefs[KEY_STYLE]?.let { name ->
                    runCatching { TransferWidgetStyle.valueOf(name) }.getOrNull()
                } ?: TransferWidgetStyle.BUBBLE
                _color.value = prefs[KEY_COLOR]?.let { name ->
                    runCatching { TransferWidgetColor.valueOf(name) }.getOrNull()
                } ?: TransferWidgetColor.APP_ACCENT
                val x = prefs[KEY_POSITION_X]
                val y = prefs[KEY_POSITION_Y]
                // A non-finite stored value is corruption, never a position.
                _position.value = if (x != null && y != null && x.isFinite() && y.isFinite()) {
                    BubbleOffset(x, y)
                } else {
                    null
                }
                val stripX = prefs[KEY_STRIP_POSITION_X]
                val stripY = prefs[KEY_STRIP_POSITION_Y]
                // Same corruption rule as the bubble position above.
                _stripPosition.value = if (
                    stripX != null && stripY != null && stripX.isFinite() && stripY.isFinite()
                ) {
                    BubbleOffset(stripX, stripY)
                } else {
                    null
                }
                val panelX = prefs[KEY_PANEL_DELTA_X]
                val panelY = prefs[KEY_PANEL_DELTA_Y]
                // Same corruption rule as the bubble/strip positions above.
                _panelDelta.value = if (
                    panelX != null && panelY != null && panelX.isFinite() && panelY.isFinite()
                ) {
                    BubbleOffset(panelX, panelY)
                } else {
                    null
                }
                _familyEnabled.value = prefs[KEY_FAMILY_ENABLED] ?: ""
                _familyColours.value = prefs[KEY_FAMILY_COLOURS] ?: ""
                _familyPlacements.value = prefs[KEY_FAMILY_PLACEMENTS] ?: ""
                _loaded.value = true
            }
        }
    }

    override fun isEnabled(): Boolean = _enabled.value

    override fun setEnabled(value: Boolean) {
        _enabled.value = value
        scope.launch { dataStore.edit { it[KEY_ENABLED] = value } }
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

    /** The remembered bubble position, or null when it was never dragged. */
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

    /** The remembered strip delta, or null when the bar was never dragged. */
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

    /** The remembered panel delta, or null when the panel was never dragged. */
    fun loadPanelDelta(): BubbleOffset? = _panelDelta.value

    fun savePanelDelta(xDp: Float, yDp: Float) {
        if (!xDp.isFinite() || !yDp.isFinite()) return
        _panelDelta.value = BubbleOffset(xDp, yDp)
        scope.launch {
            dataStore.edit {
                it[KEY_PANEL_DELTA_X] = xDp
                it[KEY_PANEL_DELTA_Y] = yDp
            }
        }
    }

    // ---- vc261 family API (settings + overlay share these) ----

    override fun supportsWidgetFamily(): Boolean = true

    override fun enabledWidgetKinds(): Set<TransferWidgetKind> = enabledKinds()

    override fun setWidgetKindEnabled(kind: TransferWidgetKind, enabled: Boolean) =
        setKindEnabled(kind, enabled)

    override fun widgetColour(kind: TransferWidgetKind): WidgetColourSpec =
        colourFor(kind)

    override fun setWidgetColour(kind: TransferWidgetKind, spec: WidgetColourSpec) =
        setColour(kind, spec)

    override fun setWidgetColourForAll(spec: WidgetColourSpec) =
        setColourForAll(spec)

    override fun widgetFamilyRevision(): StateFlow<Int> = familyRevision

    override fun widgetHidden(kind: TransferWidgetKind): Boolean =
        placementFor(kind).hidden

    override fun setWidgetHidden(kind: TransferWidgetKind, hidden: Boolean) {
        savePlacement(kind, placementFor(kind).copy(hidden = hidden))
        _familyRevision.value++
    }

    override fun resetWidgetPlacement(kind: TransferWidgetKind) {
        // Default place, shown — he sees where it went.
        savePlacement(kind, defaultWidgetPlacement(kind))
        _familyRevision.value++
    }

    /** Enabled kinds, legacy style migrated when never chosen. */
    fun enabledKinds(): Set<TransferWidgetKind> =
        decodeEnabledWidgets(_familyEnabled.value, legacyWidgetKind(_style.value))

    fun setKindEnabled(kind: TransferWidgetKind, enabled: Boolean) {
        // vc263: re-enabling unhides — turning a widget on must
        // show its face, never a name-only corner tab (the vc262
        // hidden-state trap).
        if (enabled && placementFor(kind).hidden) {
            savePlacement(kind, placementFor(kind).copy(hidden = false))
        }
        val next = if (enabled) enabledKinds() + kind else enabledKinds() - kind
        val encoded = encodeEnabledWidgets(next)
        _familyEnabled.value = encoded
        _familyRevision.value++
        scope.launch { dataStore.edit { it[KEY_FAMILY_ENABLED] = encoded } }
    }

    /** The colour [kind] actually uses (own, migrated legacy, default). */
    fun colourFor(kind: TransferWidgetKind): WidgetColourSpec = widgetColourFor(
        _familyColours.value, kind,
        legacySpec = legacyWidgetColourSpec(_color.value),
        legacyKind = legacyWidgetKind(_style.value)
    )

    fun setColour(kind: TransferWidgetKind, spec: WidgetColourSpec) {
        val encoded = withWidgetColour(_familyColours.value, kind, spec)
        _familyColours.value = encoded
        _familyRevision.value++
        scope.launch { dataStore.edit { it[KEY_FAMILY_COLOURS] = encoded } }
    }

    /** "Match all colours": one spec written for every kind. */
    fun setColourForAll(spec: WidgetColourSpec) {
        val encoded = matchAllWidgetColours(spec)
        _familyColours.value = encoded
        _familyRevision.value++
        scope.launch { dataStore.edit { it[KEY_FAMILY_COLOURS] = encoded } }
    }

    /** The placement [kind] actually rests at (own, migrated, default). */
    fun placementFor(kind: TransferWidgetKind): WidgetPlacement =
        widgetPlacementFor(
            _familyPlacements.value, kind,
            legacyAnchor = legacyWidgetAnchor(
                _style.value, _position.value, _stripPosition.value
            ),
            legacyKind = legacyWidgetKind(_style.value)
        )

    /**
     * Persist one widget's placement. The legacy kind's migrated
     * anchor is seeded first when another widget is placed, so
     * persisting one widget can never move the migrated one back
     * to its default.
     */
    fun savePlacement(kind: TransferWidgetKind, placement: WidgetPlacement) {
        var encoded = _familyPlacements.value
        val legacyKind = legacyWidgetKind(_style.value)
        if (kind != legacyKind && legacyKind !in decodeWidgetPlacements(encoded)) {
            encoded = withWidgetPlacement(encoded, legacyKind, placementFor(legacyKind))
        }
        encoded = withWidgetPlacement(encoded, kind, placement)
        _familyPlacements.value = encoded
        _familyRevision.value++
        scope.launch {
            dataStore.edit { it[KEY_FAMILY_PLACEMENTS] = encoded }
        }
    }

    companion object {
        internal val KEY_ENABLED = booleanPreferencesKey("transfer_bubble_enabled")
        internal val KEY_STYLE = stringPreferencesKey("transfer_bubble_style")
        internal val KEY_COLOR = stringPreferencesKey("transfer_bubble_color")
        internal val KEY_POSITION_X = floatPreferencesKey("transfer_bubble_position_x_dp")
        internal val KEY_POSITION_Y = floatPreferencesKey("transfer_bubble_position_y_dp")
        internal val KEY_STRIP_POSITION_X = floatPreferencesKey("transfer_strip_position_x_dp")
        internal val KEY_STRIP_POSITION_Y = floatPreferencesKey("transfer_strip_position_y_dp")
        internal val KEY_PANEL_DELTA_X = floatPreferencesKey("transfer_panel_delta_x_dp")
        internal val KEY_PANEL_DELTA_Y = floatPreferencesKey("transfer_panel_delta_y_dp")
        internal val KEY_FAMILY_ENABLED = stringPreferencesKey("transfer_widgets_enabled")
        internal val KEY_FAMILY_COLOURS = stringPreferencesKey("transfer_widget_colours")
        internal val KEY_FAMILY_PLACEMENTS = stringPreferencesKey("transfer_widget_placements")
        internal const val DEFAULT_ENABLED = true
    }
}
