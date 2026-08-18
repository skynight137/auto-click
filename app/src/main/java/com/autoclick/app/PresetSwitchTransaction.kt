package com.autoclick.app

/**
 * Keeps a preset switch from committing the service state unless its marker state was synchronized.
 *
 * Overlay operations can fail independently from the accessibility service (for example, when a
 * window token becomes stale). The overlay is therefore prepared first, and every failed commit
 * attempts to restore the previously visible gesture set.
 */
internal enum class PresetSwitchResult {
    SWITCHED,
    MARKER_SYNC_FAILED,
    SERVICE_SWITCH_FAILED,
}

internal fun <T> switchPresetOverlayTransaction(
    currentGestures: List<T>,
    nextGestures: List<T>,
    syncOverlay: (List<T>) -> Boolean,
    switchService: () -> Boolean,
): PresetSwitchResult {
    if (!syncOverlay(nextGestures)) {
        syncOverlay(currentGestures)
        return PresetSwitchResult.MARKER_SYNC_FAILED
    }
    if (switchService()) return PresetSwitchResult.SWITCHED
    syncOverlay(currentGestures)
    return PresetSwitchResult.SERVICE_SWITCH_FAILED
}

internal fun ensureOverlayReady(syncOverlay: () -> Boolean, stopSession: () -> Unit): Boolean {
    if (syncOverlay()) return true
    stopSession()
    return false
}
