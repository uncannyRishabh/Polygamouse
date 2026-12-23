package com.uncanny.polygamouse

import android.app.Application
import com.uncanny.polygamouse.data.bluetooth.BluetoothHidController
import com.uncanny.polygamouse.data.storage.DevicePreferencesRepo
import com.uncanny.polygamouse.domain.haptic.TapticHapticEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PolygamouseApp : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var preferencesRepo: DevicePreferencesRepo
        private set

    lateinit var hapticEngine: TapticHapticEngine
        private set

    lateinit var hidController: BluetoothHidController
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesRepo = DevicePreferencesRepo(this)
        hapticEngine = TapticHapticEngine(this)
        hidController = BluetoothHidController(
            context = this,
            onHostConnected = { host ->
                appScope.launch {
                    preferencesRepo.upsertDevice(host, markActive = true)
                }
            }
        )
    }

    override fun onTerminate() {
        hidController.release()
        super.onTerminate()
    }
}
