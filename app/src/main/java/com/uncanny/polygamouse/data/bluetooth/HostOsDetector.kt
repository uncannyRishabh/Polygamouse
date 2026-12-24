package com.uncanny.polygamouse.data.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import com.uncanny.polygamouse.domain.model.DeviceCategory
import com.uncanny.polygamouse.domain.model.HostDevice
import com.uncanny.polygamouse.domain.model.HostOs

/**
 * Heuristic host OS & device category detector based on Bluetooth device metadata
 * (friendly name, device class, and known macOS/Windows/Linux/iPadOS/Android signatures).
 *
 * Manual per-device overrides always take precedence via [HostDevice.osOverride].
 */
object HostOsDetector {

    fun detectOs(
        deviceName: String?,
        majorDeviceClass: Int? = null,
        deviceClass: Int? = null
    ): HostOs {
        val name = deviceName.orEmpty().lowercase()

        // Explicit Apple indicators
        if (name.contains("iphone") || name.contains("ipod")) return HostOs.IOS
        if (name.contains("ipad")) return HostOs.IPADOS
        if (name.contains("macbook") ||
            name.contains("imac") ||
            name.contains("mac mini") ||
            name.contains("mac studio") ||
            name.contains("mac pro") ||
            name.contains("macos") ||
            name.contains("mac ")
        ) {
            return HostOs.MACOS
        }

        // Explicit Windows indicators
        if (name.contains("windows") ||
            name.contains("surface") ||
            name.contains("thinkpad") ||
            name.contains("dell") ||
            name.contains("xps") ||
            name.contains("spectre") ||
            name.contains("zenbook") ||
            name.contains("rog") ||
            name.contains("legion") ||
            name.contains("desktop-") ||
            name.contains("laptop-") ||
            name.contains("win11") ||
            name.contains("win10") ||
            name.contains("pc")
        ) {
            return HostOs.WINDOWS
        }

        // Explicit Linux indicators
        if (name.contains("ubuntu") ||
            name.contains("fedora") ||
            name.contains("arch") ||
            name.contains("debian") ||
            name.contains("linux") ||
            name.contains("pop!_os") ||
            name.contains("steam deck") ||
            name.contains("nixos") ||
            name.contains("manjaro") ||
            name.contains("raspberry")
        ) {
            return HostOs.LINUX
        }

        // Android / TV indicators
        if (name.contains("pixel") ||
            name.contains("galaxy") ||
            name.contains("samsung") ||
            name.contains("android") ||
            name.contains("oneplus") ||
            name.contains("xiaomi") ||
            name.contains("redmi") ||
            name.contains("poco") ||
            name.contains("oppo") ||
            name.contains("vivo") ||
            name.contains("realme") ||
            name.contains("nothing") ||
            name.contains("motorola") ||
            name.contains("moto ") ||
            name.contains("shield") ||
            name.contains("chromebook")
        ) {
            return HostOs.ANDROID
        }

        // Fallback using Bluetooth Class of Device
        if (deviceClass == BluetoothClass.Device.COMPUTER_HANDHELD_PC_PDA) {
            return HostOs.ANDROID
        }
        if (majorDeviceClass == BluetoothClass.Device.Major.PHONE) {
            return HostOs.ANDROID
        }
        return HostOs.UNKNOWN
    }

    fun detectCategory(
        deviceName: String?,
        majorDeviceClass: Int? = null,
        deviceClass: Int? = null
    ): DeviceCategory {
        val name = deviceName.orEmpty().lowercase()
        return when {
            name.contains("ipad") || name.contains("tab") || name.contains("tablet") -> DeviceCategory.TABLET
            name.contains("iphone") || name.contains("ipod") || name.contains("pixel") ||
                name.contains("galaxy") || name.contains("samsung") || name.contains("oneplus") ||
                name.contains("xiaomi") || name.contains("redmi") || name.contains("poco") ||
                name.contains("oppo") || name.contains("vivo") || name.contains("realme") ||
                name.contains("nothing") || name.contains("motorola") || name.contains("moto ") ||
                name.contains("android") || name.contains("phone") -> DeviceCategory.PHONE
            name.contains("macbook") || name.contains("laptop") || name.contains("thinkpad") ||
                name.contains("zenbook") || name.contains("xps") || name.contains("surface") -> DeviceCategory.LAPTOP
            name.contains("tv") || name.contains("shield") || name.contains("bravia") -> DeviceCategory.TV
            name.contains("imac") || name.contains("mac studio") || name.contains("mac mini") ||
                name.contains("mac pro") || name.contains("desktop") || name.contains("pc") -> DeviceCategory.DESKTOP
            deviceClass == BluetoothClass.Device.COMPUTER_LAPTOP -> DeviceCategory.LAPTOP
            deviceClass == BluetoothClass.Device.COMPUTER_DESKTOP -> DeviceCategory.DESKTOP
            majorDeviceClass == BluetoothClass.Device.Major.PHONE -> DeviceCategory.PHONE
            majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO -> DeviceCategory.TV
            else -> DeviceCategory.LAPTOP
        }
    }

    @SuppressLint("MissingPermission")
    fun toHostDevice(device: BluetoothDevice): HostDevice {
        val name = try {
            device.name.orEmpty()
        } catch (_: SecurityException) {
            ""
        }
        val btClass = try {
            device.bluetoothClass
        } catch (_: SecurityException) {
            null
        }
        val major = btClass?.majorDeviceClass
        val exact = btClass?.deviceClass
        return HostDevice(
            address = device.address,
            name = name.ifBlank { device.address },
            category = detectCategory(name, major, exact),
            detectedOs = detectOs(name, major, exact)
        )
    }
}
