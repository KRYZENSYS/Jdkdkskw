package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.PortalServer
import com.example.data.database.AppDatabase
import com.example.data.model.ActivityLogEntity
import com.example.data.model.DeviceEntity
import com.example.data.repository.DeviceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class HotspotViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getDatabase(application)
    private val repository = DeviceRepository(db.deviceDao(), db.activityLogDao())
    private val portalServer = PortalServer(application)

    val serverIp: StateFlow<String?> = portalServer.serverIp
    val serverPort: StateFlow<Int> = portalServer.serverPort
    val isServerRunning: StateFlow<Boolean> = portalServer.isServerRunning

    // Search and Filters
    val searchQuery = MutableStateFlow("")
    val filterOnlineOnly = MutableStateFlow(false)
    val filterPermissionType = MutableStateFlow<String?>("ALL") // ALL, CAMERA, MIC, GEO, NOTIFICATION

    // Selected device for detail sheet / navigation
    val selectedDevice = MutableStateFlow<DeviceEntity?>(null)

    // Filtered Devices Flow
    val filteredDevices: StateFlow<List<DeviceEntity>> = combine(
        repository.allDevices,
        searchQuery,
        filterOnlineOnly,
        filterPermissionType
    ) { devices, query, onlineOnly, permType ->
        devices.filter { device ->
            val matchesQuery = query.isEmpty() ||
                    device.deviceName.contains(query, ignoreCase = true) ||
                    device.ipAddress.contains(query, ignoreCase = true) ||
                    device.os.contains(query, ignoreCase = true) ||
                    device.browser.contains(query, ignoreCase = true)

            val matchesOnline = !onlineOnly || device.isOnline

            val matchesPermission = when (permType) {
                "CAMERA" -> device.cameraPermission == "GRANTED"
                "MIC" -> device.micPermission == "GRANTED"
                "GEO" -> device.geoPermission == "GRANTED"
                "NOTIFICATION" -> device.notificationPermission == "GRANTED"
                else -> true
            }

            matchesQuery && matchesOnline && matchesPermission
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Log History Flow
    val allLogs: StateFlow<List<ActivityLogEntity>> = repository.allLogs
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    init {
        // Automatically start the server on init for convenience!
        startServer()
    }

    fun startServer() {
        portalServer.start()
    }

    fun stopServer() {
        portalServer.stop()
    }

    fun selectDevice(device: DeviceEntity?) {
        selectedDevice.value = device
    }

    // Direct reference checking for details page auto-refresh
    fun getDeviceFlow(id: String): StateFlow<DeviceEntity?> {
        val flow = MutableStateFlow<DeviceEntity?>(null)
        viewModelScope.launch {
            repository.getDeviceById(id).collect {
                flow.value = it
            }
        }
        return flow
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAll()
            repository.addLog("system", "Launcher", "127.0.0.1", "Cleared History & Connected Devices logs")
        }
    }

    // MOCK SIMULATOR FOR STREAMING EMULATOR / PLAYGROUND UX!
    private var simulatorJob: Job? = null
    fun simulateVisitor() {
        simulatorJob?.cancel()
        simulatorJob = viewModelScope.launch(Dispatchers.IO) {
            val deviceId = "mock-" + UUID.randomUUID().toString().take(8)
            val ip = "192.168.43." + (10..254).random()
            
            val models = listOf(
                Pair("iPhone 15 Pro", Pair("iOS", "Safari")),
                Pair("Google Pixel 8", Pair("Android", "Chrome")),
                Pair("Samsung Galaxy Ultra", Pair("Android", "Chrome")),
                Pair("MacBook Air M3", Pair("macOS", "Safari")),
                Pair("ThinkPad Carbon", Pair("Windows", "Firefox")),
                Pair("Asus ZenBook", Pair("Windows", "Edge"))
            )
            val chosen = models.random()
            val deviceName = chosen.first
            val os = chosen.second.first
            val browser = chosen.second.second

            var device = DeviceEntity(
                id = deviceId,
                ipAddress = ip,
                userAgent = "Mozilla/5.0 (Mock device simulating web client interaction)",
                deviceName = deviceName,
                browser = browser,
                os = os,
                isOnline = true,
                lastActiveTime = System.currentTimeMillis(),
                firstConnectedTime = System.currentTimeMillis()
            )

            // 1. Initial Connect
            repository.saveDevice(device)
            repository.addLog(deviceId, deviceName, ip, "Discovered on Hotspot Network (Mock)")
            delay(1500)

            // 2. Open Portal
            repository.addLog(deviceId, deviceName, ip, "Opened Permission Portal Webpage")
            delay(2000)

            // 3. Grant Geolocation (90% chance)
            if (Math.random() > 0.1) {
                val mockLat = 37.7749 + (Math.random() - 0.5) * 0.1
                val mockLng = -122.4194 + (Math.random() - 0.5) * 0.1
                device = device.copy(
                    geoPermission = "GRANTED",
                    lat = mockLat,
                    lng = mockLng,
                    lastActiveTime = System.currentTimeMillis()
                )
                repository.saveDevice(device)
                repository.addLog(deviceId, deviceName, ip, "Granted Geolocation Consent (Lat: ${String.format("%.4f", mockLat)}, Lng: ${String.format("%.4f", mockLng)})")
                delay(2000)
            } else {
                device = device.copy(geoPermission = "DENIED", lastActiveTime = System.currentTimeMillis())
                repository.saveDevice(device)
                repository.addLog(deviceId, deviceName, ip, "Denied Geolocation Permission")
                delay(1500)
            }

            // 4. Grant Camera (60% chance)
            if (Math.random() > 0.4) {
                device = device.copy(cameraPermission = "GRANTED", lastActiveTime = System.currentTimeMillis())
                repository.saveDevice(device)
                repository.addLog(deviceId, deviceName, ip, "Granted Camera Capture Permission")
                delay(2000)
            }

            // 5. Grant Notification (75% chance)
            if (Math.random() > 0.25) {
                device = device.copy(notificationPermission = "GRANTED", lastActiveTime = System.currentTimeMillis())
                repository.saveDevice(device)
                repository.addLog(deviceId, deviceName, ip, "Allowed Browser Notifications")
                delay(1500)
            }

            // 6. Grant Mic (50% chance)
            if (Math.random() > 0.5) {
                device = device.copy(micPermission = "GRANTED", lastActiveTime = System.currentTimeMillis())
                repository.saveDevice(device)
                repository.addLog(deviceId, deviceName, ip, "Granted Audio Mic Waveform Access")
                delay(3000)
            }

            // 7. Keep online with heartbeats for 15 seconds
            val endTime = System.currentTimeMillis() + 15000
            while (System.currentTimeMillis() < endTime) {
                delay(3000)
                device = device.copy(lastActiveTime = System.currentTimeMillis())
                repository.saveDevice(device)
                Log.d("Simulator", "Mock heartbeat sent for $deviceName")
            }

            // 8. Eventually disconnect
            device = device.copy(isOnline = false)
            repository.saveDevice(device)
            repository.addLog(deviceId, deviceName, ip, "Disconnected (Mock session terminated)")
        }
    }

    override fun onCleared() {
        super.onCleared()
        portalServer.stop()
        simulatorJob?.cancel()
    }
}
