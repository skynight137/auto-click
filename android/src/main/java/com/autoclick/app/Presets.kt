package com.autoclick.app

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/** A single sampled screen coordinate along a saved freehand gesture. See [PresetGesture.path]. */
data class PresetPathPoint(val x: Float, val y: Float)

/** A saved gesture, decoupled from the live ClickGesture model. */
data class PresetGesture(
    val id: String,
    val x: Float,
    val y: Float,
    /** User-editable label from the gesture's settings dialog. Blank = unnamed. */
    val name: String = "",
    /** Per-gesture hold duration override. -1 = use the preset's global holdDurationMs. */
    val holdDurationMs: Long = -1L,
    /** Per-gesture action delay override. -1 = use the preset's global actionDelayMs. */
    val actionDelayMs: Long = -1L,
    val repetitions: Int = 1,
    /**
     * "tap" (default), "freehand", "pinch", a nav action, or "open_app" — see [ClickGesture.type].
     */
    val type: String = "tap",
    /**
     * Recorded path for a "freehand"/"pinch" gesture (finger A for "pinch"). Empty for "tap"
     * gestures.
     */
    val path: List<PresetPathPoint> = emptyList(),
    /** Finger B's recorded path for a "pinch" gesture. Empty for every other type. */
    val path2: List<PresetPathPoint> = emptyList(),
    /**
     * Target app's package name for an "open_app" step — see [ClickGesture.packageName]. Empty for
     * every other type.
     */
    val packageName: String = "",
)

/** A full named snapshot of the configurable screen state in MainActivity. */
data class ClickPreset(
    val name: String,
    val gestures: List<PresetGesture>,
    val holdDurationMs: String,
    val actionDelayMs: String,
    val repeatCount: String,
    val executionMode: String,
    val loopCount: String,
    val stopAfterMs: String,
    val antiDetection: Boolean,
    val jitterInterval: String,
    val jitterDuration: String,
    val jitterRadius: String,
    val gesturesVisible: Boolean,
)

/**
 * Pure list-transform logic behind [PresetStore.rename]/[PresetStore.importMerge], extracted out so
 * it's directly unit-testable on the JVM without a SharedPreferences-backed `Context` — every
 * caller in PresetStore just loads the current list, applies one of these, and persists the result
 * inside the SAME `synchronized(lock)` critical section as before, so behavior is unchanged. See
 * android/src/test/java/com/autoclick/app/PresetStoreTest.kt.
 */

/**
 * Renames a preset within [presets]. Returns null (no changes) if [oldName] doesn't exist, or if
 * [newName] collides with a different existing preset — matching [PresetStore.rename]'s contract
 * exactly.
 */
internal fun renamePreset(
    presets: List<ClickPreset>,
    oldName: String,
    newName: String,
): List<ClickPreset>? {
    if (presets.none { it.name == oldName }) return null
    if (newName != oldName && presets.any { it.name == newName }) return null
    return presets.map { if (it.name == oldName) it.copy(name = newName) else it }
}

/**
 * Merges [imported] presets into [current]. Any imported preset whose name collides with an
 * existing one (in [current] or already merged from an earlier entry of [imported]) is renamed with
 * a numeric suffix (e.g. "Farm Run (2)") instead of silently overwriting. Returns the merged list
 * plus the final names the imported presets were saved under, in the same order as [imported] —
 * matching [PresetStore.importMerge]'s contract.
 */
internal fun mergePresets(
    current: List<ClickPreset>,
    imported: List<ClickPreset>,
): Pair<List<ClickPreset>, List<String>> {
    val merged = current.toMutableList()
    val existingNames = current.map { it.name }.toMutableList()
    val finalNames = mutableListOf<String>()
    imported.forEach { preset ->
        val name = uniquePresetName(existingNames, preset.name)
        existingNames += name
        merged += if (name == preset.name) preset else preset.copy(name = name)
        finalNames += name
    }
    return merged to finalNames
}

private fun uniquePresetName(existing: List<String>, candidate: String): String {
    if (candidate !in existing) return candidate
    var i = 2
    while ("$candidate ($i)" in existing) i++
    return "$candidate ($i)"
}

/**
 * Persists named auto-click configurations to SharedPreferences as a JSON array, so users can save
 * multiple setups (e.g. one per game or app) and switch between them instead of re-entering values
 * every time.
 */
object PresetStore {
    private const val PREFS = "autoclick_presets"
    private const val KEY_PRESETS = "presets_json"
    internal const val MAX_IMPORT_BYTES = 1_000_000
    private const val MAX_PRESETS = 50
    private const val MAX_GESTURES = 100
    private const val MAX_PATH_POINTS = 1_000
    private const val MAX_NAME_LENGTH = 100
    private const val MAX_ID_LENGTH = 128
    private const val MAX_PACKAGE_NAME_LENGTH = 255
    private const val MAX_COORDINATE = 10_000f
    private const val MAX_ACTION_DELAY_MS = 60_000L
    private const val MAX_LOOP_COUNT = 1_000_000L
    private const val MAX_STOP_AFTER_MS = 7 * 24 * 60 * 60 * 1_000L
    private val VALID_EXECUTION_MODES = setOf("forever", "count", "timed")
    private val VALID_GESTURE_TYPES =
        setOf("tap", "freehand", "pinch", "back", "home", "notifications", "recents", "open_app")
    private val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

    /**
     * Guards every read-modify-write mutation below (save/delete/rename/ importMerge) so two
     * concurrent callers — e.g. the main screen's preset list and the floating panel's preset
     * popup, which run on different Activity/Service contexts but read/write the SAME
     * SharedPreferences key — can't interleave. Without this, two overlapping calls could both read
     * the same starting JSON, each apply their own change on top of it, and whichever writes last
     * would silently discard the other's change. Holding this lock across the full
     * load→mutate→persist sequence (not just around `persist` itself) is what makes each of these
     * public methods atomic as a whole, not just their final write.
     */
    private val lock = Any()

    fun loadAll(context: Context): List<ClickPreset> {
        val raw = prefs(context).getString(KEY_PRESETS, null) ?: return emptyList()
        return try {
            parseJsonString(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Saves a preset, overwriting any existing preset with the same name. */
    fun save(context: Context, preset: ClickPreset) =
        synchronized(lock) {
            val updated = loadAll(context).filterNot { it.name == preset.name } + preset
            persist(context, updated)
        }

    fun delete(context: Context, name: String) =
        synchronized(lock) {
            persist(context, loadAll(context).filterNot { it.name == name })
        }

    /**
     * Renames a preset in place. Returns false (no changes made) if [oldName] doesn't exist, or if
     * [newName] collides with a different existing preset.
     */
    fun rename(context: Context, oldName: String, newName: String): Boolean =
        synchronized(lock) {
            val updated =
                renamePreset(loadAll(context), oldName, newName) ?: return@synchronized false
            persist(context, updated)
            return@synchronized true
        }

    /**
     * Serializes presets to the same JSON array format used for on-device storage, for exporting to
     * a user-chosen file.
     */
    fun toJsonString(presets: List<ClickPreset>): String {
        validatePresets(presets)
        val arr = JSONArray()
        presets.forEach { arr.put(toJson(it)) }
        return arr.toString(2)
    }

    /**
     * Parses presets from an exported JSON string. Accepts either a JSON array of presets (the
     * normal export format) or a single preset object, so a single-preset export and an "export
     * all" file both import the same way. Throws if the content isn't valid preset JSON.
     */
    fun parseJsonString(raw: String): List<ClickPreset> {
        if (raw.toByteArray(StandardCharsets.UTF_8).size > MAX_IMPORT_BYTES) {
            throw IllegalArgumentException("Preset file is too large.")
        }
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val parsed =
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                if (arr.length() > MAX_PRESETS) {
                    throw IllegalArgumentException("Preset file contains too many presets.")
                }
                (0 until arr.length()).map { i -> fromJson(arr.getJSONObject(i)) }
            } else {
                listOf(fromJson(JSONObject(trimmed)))
            }
        validatePresets(parsed)
        return parsed
    }

    /** Reads a user-selected import without ever materializing more than the import ceiling. */
    fun readImportText(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_IMPORT_BYTES) {
                throw IllegalArgumentException("Preset file is too large.")
            }
            output.write(buffer, 0, read)
        }
        return output.toString(StandardCharsets.UTF_8.name())
    }

    /**
     * Merges [imported] presets into the ones already saved. Any imported preset whose name
     * collides with an existing one is renamed with a numeric suffix (e.g. "Farm Run (2)") instead
     * of silently overwriting the existing preset. Returns the final names the imported presets
     * were saved under, in the same order as [imported].
     */
    fun importMerge(context: Context, imported: List<ClickPreset>): List<String> =
        synchronized(lock) {
            val (merged, finalNames) = mergePresets(loadAll(context), imported)
            persist(context, merged)
            return@synchronized finalNames
        }

    /**
     * Callers MUST already hold [lock] — this only writes, it doesn't synchronize itself, since
     * every caller above needs its own preceding `loadAll` to be part of the SAME atomic critical
     * section.
     *
     * Writes with `commit()` (synchronous, on the calling thread) rather than `apply()`
     * (asynchronous, fire-and-forget). `apply()` queues the write and returns immediately — a
     * `loadAll()` call issued right after a `save()` on another thread could still read the
     * pre-write value if the queued `apply()` hadn't flushed yet, even with [lock] serializing the
     * calls (the lock only orders the calls to this object, it can't order them against
     * SharedPreferences' own internal write queue). `commit()` blocks until the write actually
     * lands, so the moment a mutator returns, every subsequent `loadAll()` (from any thread) is
     * guaranteed to observe it.
     */
    private fun persist(context: Context, presets: List<ClickPreset>) {
        validatePresets(presets)
        val arr = JSONArray()
        presets.forEach { arr.put(toJson(it)) }
        prefs(context).edit().putString(KEY_PRESETS, arr.toString()).commit()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun toJson(p: ClickPreset): JSONObject =
        JSONObject().apply {
            put("name", p.name)
            put("holdDurationMs", p.holdDurationMs)
            put("actionDelayMs", p.actionDelayMs)
            put("repeatCount", p.repeatCount)
            put("executionMode", p.executionMode)
            put("loopCount", p.loopCount)
            put("stopAfterMs", p.stopAfterMs)
            put("antiDetection", p.antiDetection)
            put("jitterInterval", p.jitterInterval)
            put("jitterDuration", p.jitterDuration)
            put("jitterRadius", p.jitterRadius)
            put("gesturesVisible", p.gesturesVisible)
            val pts = JSONArray()
            p.gestures.forEach { pt ->
                pts.put(
                    JSONObject().apply {
                        put("id", pt.id)
                        put("x", pt.x)
                        put("y", pt.y)
                        put("name", pt.name)
                        put("holdDurationMs", pt.holdDurationMs)
                        put("actionDelayMs", pt.actionDelayMs)
                        put("repetitions", pt.repetitions)
                        put("type", pt.type)
                        put("packageName", pt.packageName)
                        val path = JSONArray()
                        pt.path.forEach { pp ->
                            path.put(
                                JSONObject().apply {
                                    put("x", pp.x)
                                    put("y", pp.y)
                                },
                            )
                        }
                        put("path", path)
                        val path2 = JSONArray()
                        pt.path2.forEach { pp ->
                            path2.put(
                                JSONObject().apply {
                                    put("x", pp.x)
                                    put("y", pp.y)
                                },
                            )
                        }
                        put("path2", path2)
                    },
                )
            }
            put("gestures", pts)
        }

    private fun fromJson(o: JSONObject): ClickPreset {
        val ptsArr = o.getJSONArray("gestures")
        if (ptsArr.length() > MAX_GESTURES) {
            throw IllegalArgumentException("A preset contains too many gestures.")
        }
        val gestures =
            (0 until ptsArr.length()).map { i ->
                val po = ptsArr.getJSONObject(i)
                val pathArr = optionalJSONArray(po, "path")
                if (pathArr != null && pathArr.length() > MAX_PATH_POINTS) {
                    throw IllegalArgumentException("A gesture path contains too many points.")
                }
                val path =
                    if (pathArr != null) {
                        (0 until pathArr.length()).map { j ->
                            val pp = pathArr.getJSONObject(j)
                            PresetPathPoint(
                                pp.getDouble("x").toFloat(),
                                pp.getDouble("y").toFloat(),
                            )
                        }
                    } else emptyList()
                val path2Arr = optionalJSONArray(po, "path2")
                if (path2Arr != null && path2Arr.length() > MAX_PATH_POINTS) {
                    throw IllegalArgumentException("A gesture path contains too many points.")
                }
                val path2 =
                    if (path2Arr != null) {
                        (0 until path2Arr.length()).map { j ->
                            val pp = path2Arr.getJSONObject(j)
                            PresetPathPoint(
                                pp.getDouble("x").toFloat(),
                                pp.getDouble("y").toFloat(),
                            )
                        }
                    } else emptyList()
                val repetitions = optionalLong(po, "repetitions", 1L)
                if (repetitions !in 1L..MAX_LOOP_COUNT) {
                    throw IllegalArgumentException("Gesture repetitions are invalid.")
                }
                PresetGesture(
                    id = po.getString("id"),
                    x = po.getDouble("x").toFloat(),
                    y = po.getDouble("y").toFloat(),
                    name = optionalString(po, "name", ""),
                    holdDurationMs = optionalLong(po, "holdDurationMs", -1L),
                    actionDelayMs = optionalLong(po, "actionDelayMs", -1L),
                    repetitions = repetitions.toInt(),
                    type = optionalString(po, "type", "tap"),
                    path = path,
                    path2 = path2,
                    packageName = optionalString(po, "packageName", ""),
                )
            }
        return ClickPreset(
            name = o.getString("name"),
            gestures = gestures,
            holdDurationMs = optionalString(o, "holdDurationMs", "50"),
            actionDelayMs = optionalString(o, "actionDelayMs", "100"),
            repeatCount = optionalString(o, "repeatCount", "1"),
            executionMode = optionalString(o, "executionMode", "forever"),
            loopCount = optionalString(o, "loopCount", "0"),
            stopAfterMs = optionalString(o, "stopAfterMs", "10000"),
            antiDetection = optionalBoolean(o, "antiDetection", false),
            jitterInterval = optionalString(o, "jitterInterval", "50"),
            jitterDuration = optionalString(o, "jitterDuration", "10"),
            jitterRadius = optionalString(o, "jitterRadius", "5"),
            gesturesVisible = optionalBoolean(o, "gesturesVisible", true),
        )
    }

    private fun optionalString(o: JSONObject, key: String, default: String): String {
        if (!o.has(key)) return default
        return o.getString(key)
    }

    private fun optionalBoolean(o: JSONObject, key: String, default: Boolean): Boolean {
        if (!o.has(key)) return default
        return o.get(key) as? Boolean ?: throw IllegalArgumentException("$key must be a boolean.")
    }

    private fun optionalJSONArray(o: JSONObject, key: String): JSONArray? {
        if (!o.has(key)) return null
        return try {
            o.getJSONArray(key)
        } catch (e: org.json.JSONException) {
            throw IllegalArgumentException("$key must be an array.", e)
        }
    }

    private fun optionalLong(o: JSONObject, key: String, default: Long): Long {
        if (!o.has(key)) return default
        val value = o.get(key)
        return when (value) {
            is Number -> {
                val numeric = value.toDouble()
                if (!numeric.isFinite() || numeric != numeric.toLong().toDouble()) {
                    throw IllegalArgumentException("$key must be a whole number.")
                }
                numeric.toLong()
            }
            is String ->
                value.toLongOrNull()
                    ?: throw IllegalArgumentException("$key must be a whole number.")
            else -> throw IllegalArgumentException("$key must be a whole number.")
        }
    }

    private fun validatePresets(presets: List<ClickPreset>) {
        if (presets.size > MAX_PRESETS) {
            throw IllegalArgumentException("Preset file contains too many presets.")
        }
        presets.forEach(::validatePreset)
    }

    internal fun validate(preset: ClickPreset) {
        validatePreset(preset)
    }

    private fun validatePreset(preset: ClickPreset) {
        requireText(preset.name, "Preset name", MAX_NAME_LENGTH, required = true)
        if (preset.gestures.size > MAX_GESTURES) {
            throw IllegalArgumentException("A preset contains too many gestures.")
        }
        requireExecutionMode(preset.executionMode)
        requireLong(
            preset.holdDurationMs,
            "hold duration",
            0L,
            AutoClickService.MAX_HOLD_DURATION_MS,
        )
        requireLong(preset.actionDelayMs, "action delay", 0L, MAX_ACTION_DELAY_MS)
        requireLong(preset.repeatCount, "repeat count", 1L, MAX_LOOP_COUNT)
        requireLong(preset.loopCount, "loop count", 0L, MAX_LOOP_COUNT)
        requireLong(preset.stopAfterMs, "stop time", 0L, MAX_STOP_AFTER_MS)
        requireLong(preset.jitterInterval, "jitter interval", 0L, MAX_ACTION_DELAY_MS)
        requireLong(
            preset.jitterDuration,
            "jitter duration",
            0L,
            AutoClickService.MAX_HOLD_DURATION_MS,
        )
        val radius = preset.jitterRadius.toFloatOrNull()
        if (radius == null || !radius.isFinite() || radius < 0f || radius > MAX_COORDINATE) {
            throw IllegalArgumentException("Jitter radius is invalid.")
        }

        val ids = HashSet<String>()
        preset.gestures.forEach { gesture ->
            requireText(gesture.id, "Gesture id", MAX_ID_LENGTH, required = true)
            if (!ids.add(gesture.id)) {
                throw IllegalArgumentException("Gesture ids must be unique.")
            }
            requireText(gesture.name, "Gesture name", MAX_NAME_LENGTH)
            requireCoordinate(gesture.x, "Gesture x")
            requireCoordinate(gesture.y, "Gesture y")
            if (gesture.type !in VALID_GESTURE_TYPES) {
                throw IllegalArgumentException("Gesture type is not supported.")
            }
            requireOverride(
                gesture.holdDurationMs,
                "Gesture hold duration",
                AutoClickService.MAX_HOLD_DURATION_MS,
            )
            requireOverride(gesture.actionDelayMs, "Gesture action delay", MAX_ACTION_DELAY_MS)
            if (gesture.repetitions.toLong() !in 1L..MAX_LOOP_COUNT) {
                throw IllegalArgumentException("Gesture repetitions are invalid.")
            }
            gesture.path.forEach { point -> validatePathPoint(point) }
            gesture.path2.forEach { point -> validatePathPoint(point) }
            when (gesture.type) {
                "freehand" -> {
                    requirePath(gesture.path, "Freehand path")
                    if (
                        gesture.path.first().x != gesture.x || gesture.path.first().y != gesture.y
                    ) {
                        throw IllegalArgumentException("Freehand anchor does not match its path.")
                    }
                    if (gesture.path2.isNotEmpty()) {
                        throw IllegalArgumentException(
                            "Freehand gestures cannot contain a second path.",
                        )
                    }
                }
                "pinch" -> {
                    requirePath(gesture.path, "Pinch path")
                    requirePath(gesture.path2, "Pinch second path")
                    if (
                        gesture.path.first().x != gesture.x || gesture.path.first().y != gesture.y
                    ) {
                        throw IllegalArgumentException("Pinch anchor does not match its path.")
                    }
                }
                "open_app" -> {
                    requireText(
                        gesture.packageName,
                        "Target package",
                        MAX_PACKAGE_NAME_LENGTH,
                        true,
                    )
                    if (!PACKAGE_NAME.matches(gesture.packageName)) {
                        throw IllegalArgumentException("Target package is invalid.")
                    }
                    requireNoPaths(gesture)
                }
                else -> {
                    if (gesture.packageName.isNotEmpty()) {
                        throw IllegalArgumentException("Only open-app gestures can have a package.")
                    }
                    requireNoPaths(gesture)
                }
            }
        }
    }

    private fun requireExecutionMode(value: String) {
        if (value !in VALID_EXECUTION_MODES) {
            throw IllegalArgumentException("Execution mode is invalid.")
        }
    }

    private fun requireText(
        value: String,
        label: String,
        maxLength: Int,
        required: Boolean = false,
    ) {
        if ((required && value.isBlank()) || value.length > maxLength) {
            throw IllegalArgumentException("$label is invalid.")
        }
    }

    private fun requireLong(value: String, label: String, min: Long, max: Long) {
        val parsed = value.toLongOrNull()
        if (parsed == null || parsed !in min..max) {
            throw IllegalArgumentException("$label is invalid.")
        }
    }

    private fun requireOverride(value: Long, label: String, max: Long) {
        if (value != -1L && value !in 0L..max) {
            throw IllegalArgumentException("$label is invalid.")
        }
    }

    private fun requireCoordinate(value: Float, label: String) {
        if (!value.isFinite() || value !in 0f..MAX_COORDINATE) {
            throw IllegalArgumentException("$label is invalid.")
        }
    }

    private fun validatePathPoint(point: PresetPathPoint) {
        requireCoordinate(point.x, "Path x")
        requireCoordinate(point.y, "Path y")
    }

    private fun requirePath(path: List<PresetPathPoint>, label: String) {
        if (path.size < 2 || path.size > MAX_PATH_POINTS) {
            throw IllegalArgumentException("$label is invalid.")
        }
    }

    private fun requireNoPaths(gesture: PresetGesture) {
        if (gesture.path.isNotEmpty() || gesture.path2.isNotEmpty()) {
            throw IllegalArgumentException("This gesture type cannot contain a path.")
        }
    }
}

/**
 * Converts the currently-running session ([AutoClickService.getActiveConfig]'s snapshot plus its
 * live [liveGestures]) into a [ClickPreset] named [name] — the inverse of [toClickConfig], used by
 * the floating panel's "save as preset" button. Lives here (not in the overlay popup file) so it's
 * a pure function unit-testable on the JVM like the other preset transforms, and so its
 * number-to-String round-trip can never drift from what [fromJson]/[validatePreset] expect.
 *
 * Deliberately throws on an invalid [name] (blank/over-long) BEFORE any state is touched: callers
 * surface IllegalArgumentException as a "pick a different name" hint. `onStop` is dropped — it's a
 * live session callback, not preset data (mirrors how [toClickConfig] defaults it).
 * [gesturesVisible] is passed in (from GestureOverlayManager.isVisible() at the call site) rather
 * than read inside, keeping this function free of overlay state — like every other preset transform
 * here, it takes its inputs and returns a value.
 */
fun presetSnapshot(
    name: String,
    config: ClickConfig,
    liveGestures: List<ClickGesture>,
    gesturesVisible: Boolean,
): ClickPreset {
    val trimmed = name.trim()
    require(trimmed.isNotEmpty() && trimmed.length <= 100) { "Preset name is invalid." }
    return ClickPreset(
        name = trimmed,
        gestures =
            liveGestures.map {
                PresetGesture(
                    id = it.id,
                    x = it.x,
                    y = it.y,
                    name = it.name,
                    holdDurationMs = it.holdDurationMs,
                    actionDelayMs = it.actionDelayMs,
                    repetitions = it.repetitions,
                    type = it.type,
                    path = it.path.map { pp -> PresetPathPoint(pp.x, pp.y) },
                    path2 = it.path2.map { pp -> PresetPathPoint(pp.x, pp.y) },
                    packageName = it.packageName,
                )
            },
        holdDurationMs = config.holdDurationMs.toString(),
        actionDelayMs = config.actionDelayMs.toString(),
        repeatCount = config.defaultRepetitions.toString(),
        executionMode = config.executionMode,
        loopCount = config.loopCount.toString(),
        stopAfterMs = config.stopAfterMs.toString(),
        antiDetection = config.antiDetection,
        jitterInterval = config.jitterIntervalMs.toString(),
        jitterDuration = config.jitterDurationMs.toString(),
        jitterRadius = config.jitterRadiusPx.toString(),
        gesturesVisible = gesturesVisible,
    )
}

/**
 * Converts a preset into a ready-to-run [ClickConfig], using the exact same string->number
 * parsing/defaults as the main screen's Start button (see MainActivity's Start Service handler).
 * Kept in one place so the floating panel's "switch saved setup" flow and the main screen's Start
 * button can never silently diverge on defaults.
 *
 * [onStop] defaults to a no-op because the floating panel never restarts the session to switch
 * presets — it hands the resulting config to [AutoClickService.switchConfig], which hot-swaps the
 * running session's gestures/timing in place and always keeps the ORIGINAL session's onStop
 * callback (the one that tears down the floating panel) untouched.
 */
fun ClickPreset.toClickConfig(onStop: () -> Unit = {}): ClickConfig {
    PresetStore.validate(this)
    val reps = repeatCount.toInt()
    return ClickConfig(
        gestures =
            gestures.map {
                ClickGesture(
                    id = it.id,
                    x = it.x,
                    y = it.y,
                    name = it.name,
                    holdDurationMs = it.holdDurationMs,
                    actionDelayMs = it.actionDelayMs,
                    // Each gesture keeps its own saved repeat count (set via the
                    // gesture settings dialog) instead of being forced to the
                    // preset's global "repeat per gesture" value.
                    repetitions = it.repetitions,
                    type = it.type,
                    path = it.path.map { pp -> PathPoint(pp.x, pp.y) },
                    path2 = it.path2.map { pp -> PathPoint(pp.x, pp.y) },
                    packageName = it.packageName,
                )
            },
        actionDelayMs = actionDelayMs.toLongOrNull() ?: 100L,
        holdDurationMs = holdDurationMs.toLongOrNull() ?: 50L,
        executionMode = executionMode,
        loopCount = loopCount.toIntOrNull() ?: 0,
        loopDelayMs = 0L,
        stopAfterMs = stopAfterMs.toLongOrNull() ?: 0L,
        antiDetection = antiDetection,
        jitterIntervalMs = jitterInterval.toLongOrNull() ?: 0L,
        jitterDurationMs = jitterDuration.toLongOrNull() ?: 0L,
        jitterRadiusPx = jitterRadius.toFloatOrNull() ?: 0f,
        defaultRepetitions = reps,
        onStop = onStop,
    )
}
