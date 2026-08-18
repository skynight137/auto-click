package com.autoclick.app

import android.content.Context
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
 * app/src/test/java/dev/skynight/autoclick/PresetStoreTest.kt.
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
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i -> fromJson(arr.getJSONObject(i)) }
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
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            (0 until arr.length()).map { i -> fromJson(arr.getJSONObject(i)) }
        } else {
            listOf(fromJson(JSONObject(trimmed)))
        }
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
                                }
                            )
                        }
                        put("path", path)
                        val path2 = JSONArray()
                        pt.path2.forEach { pp ->
                            path2.put(
                                JSONObject().apply {
                                    put("x", pp.x)
                                    put("y", pp.y)
                                }
                            )
                        }
                        put("path2", path2)
                    }
                )
            }
            put("gestures", pts)
        }

    private fun fromJson(o: JSONObject): ClickPreset {
        val ptsArr = o.getJSONArray("gestures")
        val gestures =
            (0 until ptsArr.length()).map { i ->
                val po = ptsArr.getJSONObject(i)
                val pathArr = po.optJSONArray("path")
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
                val path2Arr = po.optJSONArray("path2")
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
                PresetGesture(
                    id = po.getString("id"),
                    x = po.getDouble("x").toFloat(),
                    y = po.getDouble("y").toFloat(),
                    name = po.optString("name", ""),
                    holdDurationMs = po.optLong("holdDurationMs", -1L),
                    actionDelayMs = po.optLong("actionDelayMs", -1L),
                    repetitions = po.optInt("repetitions", 1),
                    type = po.optString("type", "tap"),
                    path = path,
                    path2 = path2,
                    packageName = po.optString("packageName", ""),
                )
            }
        return ClickPreset(
            name = o.getString("name"),
            gestures = gestures,
            holdDurationMs = o.optString("holdDurationMs", "50"),
            actionDelayMs = o.optString("actionDelayMs", "100"),
            repeatCount = o.optString("repeatCount", "1"),
            executionMode = o.optString("executionMode", "forever"),
            loopCount = o.optString("loopCount", "0"),
            stopAfterMs = o.optString("stopAfterMs", "10000"),
            antiDetection = o.optBoolean("antiDetection", false),
            jitterInterval = o.optString("jitterInterval", "50"),
            jitterDuration = o.optString("jitterDuration", "10"),
            jitterRadius = o.optString("jitterRadius", "5"),
            gesturesVisible = o.optBoolean("gesturesVisible", true),
        )
    }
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
    val reps = repeatCount.toIntOrNull()?.coerceAtLeast(1) ?: 1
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
