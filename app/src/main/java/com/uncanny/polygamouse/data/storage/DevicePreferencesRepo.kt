package com.uncanny.polygamouse.data.storage

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.uncanny.polygamouse.domain.model.AppPreferences
import com.uncanny.polygamouse.domain.model.DeviceCategory
import com.uncanny.polygamouse.domain.model.HapticIntensity
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.HostOs
import com.uncanny.polygamouse.domain.model.InputMode
import com.uncanny.polygamouse.domain.model.TrackpadGestureConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.polygamouseDataStore by preferencesDataStore(name = "polygamouse_prefs")

class DevicePreferencesRepo(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val preferencesFlow: Flow<AppPreferences> = context.polygamouseDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            val raw = prefs[KEY_APP_PREFS]
            if (raw.isNullOrBlank()) {
                AppPreferences()
            } else {
                runCatching { json.decodeFromString<AppPreferences>(raw) }
                    .getOrDefault(AppPreferences())
            }
        }

    suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        context.polygamouseDataStore.edit { prefs ->
            val current = prefs[KEY_APP_PREFS]
                ?.let { runCatching { json.decodeFromString<AppPreferences>(it) }.getOrNull() }
                ?: AppPreferences()
            val updated = transform(current)
            prefs[KEY_APP_PREFS] = json.encodeToString(updated)
        }
    }

    suspend fun upsertDevice(device: HostDevice, markActive: Boolean = false) {
        update { prefs ->
            val existing = prefs.savedDevices.find { it.address == device.address }
            val merged = if (existing != null) {
                existing.copy(
                    name = device.name.ifBlank { existing.name },
                    detectedOs = if (existing.detectedOs == HostOs.UNKNOWN) device.detectedOs else existing.detectedOs,
                    lastConnectedEpochMs = maxOf(existing.lastConnectedEpochMs, device.lastConnectedEpochMs)
                )
            } else {
                device.copy(
                    mouseDpi = prefs.defaultMouseDpi,
                    mouseAcceleration = prefs.defaultMouseAcceleration,
                    trackpadSpeed = prefs.defaultTrackpadSpeed
                )
            }
            val list = prefs.savedDevices
                .filterNot { it.address == device.address }
                .plus(merged)
                .sortedByDescending { it.lastConnectedEpochMs }
            prefs.copy(
                savedDevices = list,
                lastActiveAddress = if (markActive) merged.address else prefs.lastActiveAddress ?: merged.address
            )
        }
    }

    /**
     * Refreshes friendly Bluetooth names for already-saved hosts only (never auto-inserts
     * unrelated paired devices like earbuds or watches) and prunes legacy auto-imported
     * entries that have never connected (`lastConnectedEpochMs <= 0L`).
     */
    suspend fun syncBondedDevices(bonded: List<HostDevice>) {
        val bondedByAddr = bonded.associateBy { it.address }
        update { prefs ->
            val cleaned = prefs.savedDevices
                .filter { it.lastConnectedEpochMs > 0L }
                .map { existing ->
                    val fresh = bondedByAddr[existing.address]
                    if (fresh != null && fresh.name.isNotBlank() && fresh.name != existing.name) {
                        existing.copy(name = fresh.name)
                    } else {
                        existing
                    }
                }
                .sortedByDescending { it.lastConnectedEpochMs }
            prefs.copy(
                savedDevices = cleaned,
                lastActiveAddress = prefs.lastActiveAddress?.takeIf { addr ->
                    cleaned.any { it.address == addr }
                }
            )
        }
    }

    suspend fun setLastActiveAddress(address: String?) {
        update { prefs ->
            if (prefs.lastActiveAddress == address) prefs else prefs.copy(lastActiveAddress = address)
        }
    }

    suspend fun updateDeviceOs(address: String, osOverride: HostOs?) {
        update { prefs ->
            prefs.copy(
                savedDevices = prefs.savedDevices.map {
                    if (it.address == address) it.copy(osOverride = osOverride) else it
                }
            )
        }
    }

    suspend fun renameDevice(address: String, alias: String, category: DeviceCategory? = null) {
        update { prefs ->
            prefs.copy(
                savedDevices = prefs.savedDevices.map {
                    if (it.address == address) {
                        it.copy(
                            alias = alias.trim().ifBlank { null },
                            category = category ?: it.category
                        )
                    } else it
                }
            )
        }
    }

    suspend fun removeDevice(address: String) {
        update { prefs ->
            val updated = prefs.savedDevices.filterNot { it.address == address }
            prefs.copy(
                savedDevices = updated,
                lastActiveAddress = prefs.lastActiveAddress?.takeIf { it != address }
            )
        }
    }

    suspend fun setDeviceMouseDpi(address: String?, dpi: Int) {
        val clamped = dpi.coerceIn(400, 3200)
        update { prefs ->
            prefs.copy(
                defaultMouseDpi = clamped,
                savedDevices = if (address != null) {
                    prefs.savedDevices.map { if (it.address == address) it.copy(mouseDpi = clamped) else it }
                } else {
                    prefs.savedDevices
                }
            )
        }
    }

    suspend fun setDeviceMouseAcceleration(address: String?, enabled: Boolean) {
        update { prefs ->
            prefs.copy(
                defaultMouseAcceleration = enabled,
                savedDevices = if (address != null) {
                    prefs.savedDevices.map {
                        if (it.address == address) it.copy(mouseAcceleration = enabled) else it
                    }
                } else {
                    prefs.savedDevices
                }
            )
        }
    }

    suspend fun setDeviceTrackpadSpeed(address: String?, speed: Float) {
        val clamped = speed.coerceIn(0.4f, 2.5f)
        update { prefs ->
            prefs.copy(
                defaultTrackpadSpeed = clamped,
                savedDevices = if (address != null) {
                    prefs.savedDevices.map { if (it.address == address) it.copy(trackpadSpeed = clamped) else it }
                } else {
                    prefs.savedDevices
                }
            )
        }
    }

    suspend fun setDeviceNaturalScroll(address: String, naturalScroll: Boolean) {
        update { prefs ->
            prefs.copy(
                savedDevices = prefs.savedDevices.map {
                    if (it.address == address) it.copy(naturalScrollOverride = naturalScroll) else it
                }
            )
        }
    }

    suspend fun setLastInputMode(mode: InputMode) {
        update { it.copy(lastInputMode = mode) }
    }

    suspend fun setHapticIntensity(intensity: HapticIntensity) {
        update { it.copy(hapticIntensity = intensity) }
    }

    suspend fun setGestureConfig(config: TrackpadGestureConfig) {
        update { it.copy(gestureConfig = config) }
    }

    suspend fun setComboFullscreen(fullscreen: Boolean) {
        update { it.copy(comboFullscreenKeyboard = fullscreen) }
    }

    suspend fun setMouseTrackingMode(mode: com.uncanny.polygamouse.domain.model.MouseTrackingMode) {
        update { it.copy(mouseTrackingMode = mode) }
    }

    suspend fun setSurfaceProfile(profile: com.uncanny.polygamouse.domain.model.SurfaceProfile) {
        update { it.copy(surfaceProfile = profile) }
    }

    suspend fun setMouseSmoothing(smoothing: Float) {
        update { it.copy(mouseSmoothing = smoothing.coerceIn(0f, 1f)) }
    }

    suspend fun setThemeMode(mode: com.uncanny.polygamouse.domain.model.AppThemeMode) {
        update { it.copy(themeMode = mode) }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        update { it.copy(dynamicColor = enabled) }
    }

    suspend fun setShowImuTraceButton(enabled: Boolean) {
        update { it.copy(showImuTraceButton = enabled) }
    }

    companion object {
        private val KEY_APP_PREFS = stringPreferencesKey("app_preferences_json")
    }
}
