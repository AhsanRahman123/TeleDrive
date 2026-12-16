package com.drdisagree.teledrive.data.local.preferences

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * vc235 item 21: the settings backup file format.
 *
 * One JSON file holding every value in the app's DataStore settings store
 * (settings, customisation and remembered state all live there, including
 * keys other features add later — the dump is generic, never a hand-kept
 * field list that silently falls behind) plus the platform's extra
 * key/value stores (Android SharedPreferences: subtitle appearance,
 * playback resume positions).
 *
 * The format is versioned ([FORMAT_VERSION]) and self-describing
 * ([FORMAT_ID]) so an import can refuse the wrong file with a plain reason
 * instead of half-applying it. Values carry their type explicitly: a
 * Boolean false, an Int 0 and a String "0" must restore as three different
 * things, exactly.
 *
 * Secrets never enter the file: the encrypted Telegram API credentials
 * ([EXCLUDED_KEYS]) are excluded on export and refused on import even if a
 * hand-edited file carries them. Login/session state is not a setting and
 * is never touched by import.
 */
object SettingsBackup {

    const val FORMAT_ID = "pranto-drive-settings-backup"
    const val FORMAT_VERSION = 1

    /** Keys that must never leave or enter the device through a backup file. */
    val EXCLUDED_KEYS: Set<String> = setOf(
        PreferenceKeys.API_ID_ENCRYPTED.name,
        PreferenceKeys.API_HASH_ENCRYPTED.name
    )

    /** A backup file larger than this is not a settings backup. */
    const val MAX_BACKUP_BYTES = 16 * 1024 * 1024

    /**
     * vc241: account/device identity, never a restorable setting. The
     * storage channel belongs to the signed-in account: applying another
     * account's channel (or deleting the current one because an old file
     * lacks it) points the whole app at a drive it may not even be able
     * to open. It travels in the file only as a marker so import can warn
     * "this backup was made for a different drive"; the current channel
     * and onboarding state always stay exactly as they are.
     */
    val IDENTITY_KEYS: Set<String> = setOf(
        PreferenceKeys.STORAGE_CHAT_ID.name,
        PreferenceKeys.ONBOARDING_COMPLETE.name
    )

    /** Keys import must never write or remove: secrets plus identity. */
    val PRESERVED_KEYS: Set<String> = EXCLUDED_KEYS + IDENTITY_KEYS

    // vc241 wedge caps: a 16 MB file can still hold ~500k tiny entries.
    // Real backups hold hundreds of settings plus per-file resume
    // positions; beyond these bounds the file is refused whole (nothing
    // applied) instead of grinding memory/UI on a hostile or damaged file.
    const val MAX_ENTRIES = 100_000
    const val MAX_KEY_LENGTH = 512
    const val MAX_STRING_LENGTH = 1_000_000
    const val MAX_STRING_SET_ITEMS = 10_000

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    /** One typed preference value, exactly as stored. */
    sealed interface Value {
        data class Bool(val value: Boolean) : Value
        data class IntValue(val value: Int) : Value
        data class LongValue(val value: Long) : Value
        data class FloatValue(val value: Float) : Value
        data class DoubleValue(val value: Double) : Value
        data class StringValue(val value: String) : Value
        data class StringSetValue(val value: Set<String>) : Value
    }

    /** The decoded contents of one backup file. */
    data class Contents(
        val exportedAtEpochMs: Long,
        val appVersion: String,
        /** The main DataStore settings store, by key name. */
        val preferences: Map<String, Value>,
        /** Extra platform stores by store name, then key name. */
        val extraStores: Map<String, Map<String, Value>>,
        /** Entries present in the file but not restorable (excluded or unknown type). */
        val skippedCount: Int,
        /** vc241: storage channel the backup was made for, if it says.
         * A marker for the wrong-drive warning only — never applied. */
        val storageChatId: Long? = null
    ) {
        val totalCount: Int
            get() = preferences.size + extraStores.values.sumOf { it.size }
    }

    /** Why a file cannot be imported, in terms the UI can say plainly. */
    sealed interface DecodeError {
        /** Not JSON, or JSON that is not a Pranto Drive settings backup. */
        data object NotABackup : DecodeError

        /** A backup from a newer app version than this one understands. */
        data class UnsupportedVersion(val foundVersion: Int) : DecodeError

        /** A backup whose contents are damaged. [detail] names the broken part. */
        data class Malformed(val detail: String) : DecodeError
    }

    sealed interface DecodeResult {
        data class Ok(val contents: Contents) : DecodeResult
        data class Failed(val error: DecodeError) : DecodeResult
    }

    /**
     * Serialises [preferences] and [extraStores] to the backup JSON text.
     * [EXCLUDED_KEYS] are dropped here as well as at the repository, so no
     * caller can leak them by forgetting to filter.
     */
    fun encode(
        preferences: Map<String, Value>,
        extraStores: Map<String, Map<String, Value>>,
        exportedAtEpochMs: Long,
        appVersion: String
    ): String {
        val root = buildJsonObject {
            put("format", FORMAT_ID)
            put("formatVersion", FORMAT_VERSION)
            put("exportedAtEpochMs", exportedAtEpochMs)
            put("appVersion", appVersion)
            putJsonObject("preferences") {
                preferences.entries.sortedBy { it.key }.forEach { (key, value) ->
                    if (key !in EXCLUDED_KEYS && key != PreferenceKeys.ONBOARDING_COMPLETE.name) {
                        put(key, encodeValue(value))
                    }
                }
            }
            putJsonObject("extraStores") {
                extraStores.entries.sortedBy { it.key }.forEach { (store, entries) ->
                    putJsonObject(store) {
                        entries.entries.sortedBy { it.key }.forEach { (key, value) ->
                            put(key, encodeValue(value))
                        }
                    }
                }
            }
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /**
     * Parses and validates a backup file. Nothing is applied by this call;
     * a [DecodeResult.Failed] means the file was left completely alone.
     * Unknown keys are kept (a newer feature's settings restore even if
     * this build does not read them yet); unknown value types and excluded
     * keys are counted in [Contents.skippedCount], never silently applied.
     */
    fun decode(text: String): DecodeResult {
        // vc241: decode must never throw, whatever the file holds. The
        // old code used .jsonPrimitive on untrusted nodes — a file like
        // {"format":{...}} crashed the import tap instead of refusing.
        if (text.isBlank()) {
            return DecodeResult.Failed(DecodeError.Malformed("the file is empty"))
        }
        if (text.length > MAX_BACKUP_BYTES) {
            return DecodeResult.Failed(DecodeError.Malformed("file is too large to be a settings backup"))
        }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }
            .getOrNull()
            ?: return DecodeResult.Failed(DecodeError.NotABackup)
        if ((root["format"] as? JsonPrimitive)?.contentOrNull != FORMAT_ID) {
            return DecodeResult.Failed(DecodeError.NotABackup)
        }
        val version = (root["formatVersion"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
            ?: return DecodeResult.Failed(DecodeError.Malformed("missing format version"))
        if (version > FORMAT_VERSION) {
            return DecodeResult.Failed(DecodeError.UnsupportedVersion(version))
        }
        if (version < 1) {
            return DecodeResult.Failed(DecodeError.Malformed("invalid format version $version"))
        }
        var skipped = 0
        var entries = 0
        var storageChatId: Long? = null
        val preferencesObject = root["preferences"] as? JsonObject
            ?: return DecodeResult.Failed(DecodeError.Malformed("missing preferences"))
        val preferences = LinkedHashMap<String, Value>()
        for ((key, element) in preferencesObject) {
            if (++entries > MAX_ENTRIES || key.length > MAX_KEY_LENGTH) {
                return DecodeResult.Failed(
                    DecodeError.Malformed("the file holds far more entries than a settings backup")
                )
            }
            if (key in EXCLUDED_KEYS) {
                skipped++
                continue
            }
            val value = decodeValue(element)
            if (value == null) {
                skipped++
                continue
            }
            when (key) {
                PreferenceKeys.STORAGE_CHAT_ID.name ->
                    storageChatId = (value as? Value.LongValue)?.value
                PreferenceKeys.ONBOARDING_COMPLETE.name -> skipped++
                else -> preferences[key] = value
            }
        }
        val extraStores = LinkedHashMap<String, Map<String, Value>>()
        val extraNode = root["extraStores"]
        if (extraNode != null && extraNode !is JsonObject) {
            return DecodeResult.Failed(DecodeError.Malformed("damaged extra stores"))
        }
        if (extraNode is JsonObject) {
            for ((store, storeElement) in extraNode) {
                val entriesObject = storeElement as? JsonObject
                if (entriesObject == null || store.length > MAX_KEY_LENGTH) {
                    // Counted, not silently dropped (vc241 honesty).
                    skipped++
                    continue
                }
                val storeEntries = LinkedHashMap<String, Value>()
                for ((key, element) in entriesObject) {
                    if (++entries > MAX_ENTRIES || key.length > MAX_KEY_LENGTH) {
                        return DecodeResult.Failed(
                            DecodeError.Malformed(
                                "the file holds far more entries than a settings backup"
                            )
                        )
                    }
                    val value = decodeValue(element)
                    if (value == null) skipped++ else storeEntries[key] = value
                }
                extraStores[store] = storeEntries
            }
        }
        return DecodeResult.Ok(
            Contents(
                exportedAtEpochMs = (root["exportedAtEpochMs"] as? JsonPrimitive)
                    ?.longOrNull ?: 0L,
                appVersion = (root["appVersion"] as? JsonPrimitive)
                    ?.contentOrNull.orEmpty(),
                preferences = preferences,
                extraStores = extraStores,
                skippedCount = skipped,
                storageChatId = storageChatId
            )
        )
    }

    private fun encodeValue(value: Value): JsonObject = buildJsonObject {
        when (value) {
            is Value.Bool -> {
                put("type", "boolean")
                put("value", value.value)
            }
            is Value.IntValue -> {
                put("type", "int")
                put("value", value.value)
            }
            is Value.LongValue -> {
                put("type", "long")
                put("value", value.value)
            }
            is Value.FloatValue -> {
                put("type", "float")
                // Stored as text: JSON numbers cannot promise Float vs Double
                // identity, and a restored Float must be the same Float.
                put("value", value.value.toString())
            }
            is Value.DoubleValue -> {
                put("type", "double")
                put("value", value.value.toString())
            }
            is Value.StringValue -> {
                put("type", "string")
                put("value", value.value)
            }
            is Value.StringSetValue -> {
                put("type", "stringSet")
                putJsonArray("value") { value.value.sorted().forEach { add(JsonPrimitive(it)) } }
            }
        }
    }

    private fun decodeValue(element: kotlinx.serialization.json.JsonElement): Value? {
        val obj = element as? JsonObject ?: return null
        val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: return null
        val raw = obj["value"] ?: return null
        return when (type) {
            "boolean" -> (raw as? JsonPrimitive)?.contentOrNull
                ?.toBooleanStrictOrNull()?.let { Value.Bool(it) }
            "int" -> (raw as? JsonPrimitive)?.contentOrNull
                ?.toIntOrNull()?.let { Value.IntValue(it) }
            "long" -> (raw as? JsonPrimitive)?.contentOrNull
                ?.toLongOrNull()?.let { Value.LongValue(it) }
            "float" -> (raw as? JsonPrimitive)?.contentOrNull
                ?.toFloatOrNull()?.takeIf { it.isFinite() }?.let { Value.FloatValue(it) }
            "double" -> (raw as? JsonPrimitive)?.contentOrNull
                ?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { Value.DoubleValue(it) }
            "string" -> (raw as? JsonPrimitive)?.takeIf { it.isString }
                ?.content?.takeIf { it.length <= MAX_STRING_LENGTH }
                ?.let { Value.StringValue(it) }
            "stringSet" -> (raw as? JsonArray)
                ?.takeIf { it.size <= MAX_STRING_SET_ITEMS }?.let { array ->
                    val items = array.map { item ->
                        (item as? JsonPrimitive)?.takeIf { it.isString }?.content
                            ?.takeIf { it.length <= MAX_STRING_LENGTH } ?: return null
                    }
                    Value.StringSetValue(items.toSet())
                }
            else -> null
        }
    }
}
