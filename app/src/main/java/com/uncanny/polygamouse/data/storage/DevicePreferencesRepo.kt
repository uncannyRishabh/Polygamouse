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

    suspend fun syncBondedDevices(bonded: List<HostDevice>) {
        update { prefs ->
            val byAddr = prefs.savedDevices.associateBy { it.address }.toMutableMap()
            for (device in bonded) {
                val existing = byAddr[device.address]
                if (existing == null) {
                    byAddr[device.address] = device.copy(
                        mouseDpi = prefs.defaultMouseDpi,
                        mouseAcceleration = prefs.defaultMouseAcceleration,
                        trackpadSpeed = prefs.defaultTrackpadSpeed
                    )
                } else if (existing.name != device.name && device.name.isNotBlank()) {
                    byAddr[device.address] = existing.copy(name = device.name)
                }
            }
            prefs.copy(
                savedDevices = byAddr.values.sortedByDescending { it.lastConnectedEpochMs }
            )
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

    companion object {
        private val KEY_APP_PREFS = stringPreferencesKey("app_preferences_json")
    }
}
