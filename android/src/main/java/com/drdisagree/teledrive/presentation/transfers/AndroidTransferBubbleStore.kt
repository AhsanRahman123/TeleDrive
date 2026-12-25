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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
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
 *
 * Write discipline (vc264 fix round): every edit runs through
 * one serialized writer queue, in call order, one at a time —
 * concurrent `scope.launch { edit }` calls could land out of
 * order and resurrect an older value. The migration is folded
 * and persisted before [loaded] flips and before the writer
 * queue drains, so no user edit can land ahead of it and be
 * overwritten by it. Setters update the flows optimistically
 * and record the expected value per field; a DataStore
 * emission that does not yet carry a pending field's expected
 * value is stale for that field and must not clobber the
 * newer optimistic state.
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
     * False until the first DataStore emission has landed and
     * the vc264 family migration inside it has been folded and
     * persisted. The overlay renders nothing before that: a
     * first frame from defaults would flash the wrong widget
     * at the wrong place.
     */
    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Bumps when migration or an outside change rewrites values. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private enum class Field {
        ENABLED, STYLE, COLOR, HIDDEN, POSITION, STRIP_POSITION
    }

    /** One queued write: the fields it carries and the edit. */
    private class Write(
        val expected: Map<Field, Any?>,
        val edit: suspend () -> Unit
    )

    private val writeQueue = Channel<Write>(Channel.UNLIMITED)

    /**
     * Completed once the migration has been folded and
     * persisted; the writer queue drains only after this, so
     * a user edit made before the first emission can never be
     * overwritten by the migration write.
     */
    private val migrationGate = CompletableDeferred<Unit>()

    /**
     * Expected value per field for writes not yet seen back in
     * an emission. Guarded by [pendingLock]; setters run on
     * the caller's thread, the collector on [scope].
     */
    private val pendingLock = Any()
    private val pending = mutableMapOf<Field, Any?>()

    init {
        // Serialized writer: one edit at a time, call order.
        scope.launch {
            migrationGate.await()
            for (write in writeQueue) {
                runCatching { write.edit() }.onFailure {
                    // The write never landed: stop guarding its
                    // fields so later emissions apply again.
                    synchronized(pendingLock) {
                        for ((field, value) in write.expected) {
                            if (pending[field] == value) {
                                pending.remove(field)
                            }
                        }
                    }
                }
            }
        }
        scope.launch {
            var migrationChecked = false
            dataStore.data.collect { prefs ->
                if (!migrationChecked) {
                    migrationChecked = true
                    foldMigration(prefs)
                } else {
                    applyEmission(prefs)
                }
            }
        }
    }

    /**
     * First emission: fold the family migration into the
     * flows (without clobbering any optimistic edit made
     * before the emission), persist it, and only then flip
     * [loaded] and open the writer queue.
     */
    private suspend fun foldMigration(prefs: Preferences) {
        try {
            val migration = migrateFamilyWidgetState(
                familyEnabled = prefs[KEY_FAMILY_ENABLED] ?: "",
                familyColours = prefs[KEY_FAMILY_COLOURS] ?: "",
                familyPlacements = prefs[KEY_FAMILY_PLACEMENTS] ?: "",
                legacyStyle = styleOf(prefs),
                legacyColor = colorOf(prefs),
                legacyEnabled = prefs[KEY_ENABLED] ?: DEFAULT_ENABLED,
                legacyHidden = prefs[KEY_HIDDEN] ?: false,
                legacyBubblePosition = offsetOrNull(
                    prefs[KEY_POSITION_X], prefs[KEY_POSITION_Y]
                ),
                legacyStripDelta = offsetOrNull(
                    prefs[KEY_STRIP_POSITION_X], prefs[KEY_STRIP_POSITION_Y]
                )
            )
            applyValues(
                migration.enabled, migration.style, migration.color,
                migration.hidden, migration.bubblePosition,
                migration.stripDelta
            )
            if (migration.clearFamilyState) {
                _revision.value++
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
        } catch (e: Exception) {
            // A failed migration write must not wedge the
            // widget hidden forever: the folded flows still
            // apply, and the family keys are retried next
            // launch (migration is idempotent over them).
            if (e is kotlinx.coroutines.CancellationException) throw e
        } finally {
            _loaded.value = true
            migrationGate.complete(Unit)
        }
    }

    private fun styleOf(prefs: Preferences): TransferWidgetStyle =
        prefs[KEY_STYLE]?.let { name ->
            runCatching { TransferWidgetStyle.valueOf(name) }.getOrNull()
        } ?: TransferWidgetStyle.BUBBLE

    private fun colorOf(prefs: Preferences): TransferWidgetColor =
        prefs[KEY_COLOR]?.let { name ->
            runCatching { TransferWidgetColor.valueOf(name) }.getOrNull()
        } ?: TransferWidgetColor.APP_ACCENT

    private fun applyEmission(prefs: Preferences) {
        applyValues(
            prefs[KEY_ENABLED] ?: DEFAULT_ENABLED,
            styleOf(prefs),
            colorOf(prefs),
            prefs[KEY_HIDDEN] ?: false,
            offsetOrNull(prefs[KEY_POSITION_X], prefs[KEY_POSITION_Y]),
            offsetOrNull(
                prefs[KEY_STRIP_POSITION_X], prefs[KEY_STRIP_POSITION_Y]
            )
        )
    }

    /**
     * Applies emission/migration values field by field. A
     * field with a pending optimistic write keeps its newer
     * value until an emission carries exactly that value
     * (the write landed), which clears the guard.
     */
    private fun applyValues(
        enabled: Boolean,
        style: TransferWidgetStyle,
        color: TransferWidgetColor,
        hidden: Boolean,
        bubble: BubbleOffset?,
        strip: BubbleOffset?
    ) {
        synchronized(pendingLock) {
            if (accept(Field.ENABLED, enabled)) _enabled.value = enabled
            if (accept(Field.STYLE, style)) _style.value = style
            if (accept(Field.COLOR, color)) _color.value = color
            if (accept(Field.HIDDEN, hidden)) _hidden.value = hidden
            if (accept(Field.POSITION, bubble)) _position.value = bubble
            if (accept(Field.STRIP_POSITION, strip)) {
                _stripPosition.value = strip
            }
        }
    }

    /** Caller holds [pendingLock]. */
    private fun accept(field: Field, value: Any?): Boolean {
        if (!pending.containsKey(field)) return true
        if (pending[field] == value) {
            pending.remove(field)
            return true
        }
        return false
    }

    /**
     * Records the optimistic expectation and queues the edit
     * behind every earlier write (and the migration).
     */
    private fun enqueue(
        expected: Map<Field, Any?>,
        edit: suspend () -> Unit
    ) {
        synchronized(pendingLock) { pending.putAll(expected) }
        writeQueue.trySend(Write(expected, edit))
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
            enqueue(
                mapOf(Field.ENABLED to value, Field.HIDDEN to false)
            ) {
                dataStore.edit {
                    it[KEY_ENABLED] = value
                    it[KEY_HIDDEN] = false
                }
            }
        } else {
            enqueue(mapOf(Field.ENABLED to value)) {
                dataStore.edit { it[KEY_ENABLED] = value }
            }
        }
    }

    override fun widgetStyle(): TransferWidgetStyle = _style.value

    override fun setWidgetStyle(style: TransferWidgetStyle) {
        _style.value = style
        enqueue(mapOf(Field.STYLE to style)) {
            dataStore.edit { it[KEY_STYLE] = style.name }
        }
    }

    override fun widgetColor(): TransferWidgetColor = _color.value

    override fun setWidgetColor(color: TransferWidgetColor) {
        _color.value = color
        enqueue(mapOf(Field.COLOR to color)) {
            dataStore.edit { it[KEY_COLOR] = color.name }
        }
    }

    override fun widgetRevision(): StateFlow<Int> = revision

    /** Hidden to the Show pill; persists across restart. */
    fun setHidden(value: Boolean) {
        _hidden.value = value
        enqueue(mapOf(Field.HIDDEN to value)) {
            dataStore.edit { it[KEY_HIDDEN] = value }
        }
    }

    /** The remembered bubble position, or null when never dragged. */
    fun loadPosition(): BubbleOffset? = _position.value

    fun savePosition(xDp: Float, yDp: Float) {
        if (!xDp.isFinite() || !yDp.isFinite()) return
        val offset = BubbleOffset(xDp, yDp)
        _position.value = offset
        enqueue(mapOf(Field.POSITION to offset)) {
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
        val offset = BubbleOffset(xDp, yDp)
        _stripPosition.value = offset
        enqueue(mapOf(Field.STRIP_POSITION to offset)) {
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
