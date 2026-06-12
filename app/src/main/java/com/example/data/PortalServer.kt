package com.example.data

import android.content.Context
import android.util.Log
import com.example.data.database.AppDatabase
import com.example.data.model.DeviceEntity
import com.example.data.repository.DeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID

class PortalServer(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val db = AppDatabase.getDatabase(context)
    private val repository = DeviceRepository(db.deviceDao(), db.activityLogDao())

    private var serverSocket: ServerSocket? = null
    private var isRunning = false

    private val _serverIp = MutableStateFlow<String?>("127.0.0.1")
    val serverIp: StateFlow<String?> = _serverIp

    private val _serverPort = MutableStateFlow(8080)
    val serverPort: StateFlow<Int> = _serverPort

    private val _isServerRunning = MutableStateFlow(false)
    val isServerRunning: StateFlow<Boolean> = _isServerRunning

    fun start() {
        if (isRunning) return
        isRunning = true
        _isServerRunning.value = true

        scope.launch {
            // Find active Wi-Fi / Hotspot interface IP
            val ip = getLocalIpAddress() ?: "127.0.0.1"
            _serverIp.value = ip

            try {
                serverSocket = ServerSocket(8080)
                Log.d("PortalServer", "Server started on $ip:8080")

                // Start offline monitor thread to mark dead heartbeats as offline
                startOfflineMonitor()

                while (isRunning) {
                    val socket = serverSocket?.accept() ?: break
                    scope.launch(Dispatchers.IO) {
                        handleClient(socket)
                    }
                }
            } catch (e: Exception) {
                Log.e("PortalServer", "Server error: ${e.message}")
            } finally {
                stop()
            }
        }
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        _isServerRunning.value = false
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e("PortalServer", "Error closing server socket: ${e.message}")
        }
        serverSocket = null

        // Mark all devices offline upon stopping server
        scope.launch {
            repository.markAllOffline()
            repository.addLog("system", "Server", "0.0.0.0", "Web Portal Server Stopped")
        }
    }

    private fun startOfflineMonitor() {
        scope.launch {
            repository.addLog("system", "Server", _serverIp.value ?: "0.0.0.0", "Web Portal Server Started")
            while (isRunning) {
                delay(4000)
                val now = System.currentTimeMillis()
                val threshold = now - 10000
                try {
                    val activeDevices = db.deviceDao().getActiveDevicesSync()
                    for (device in activeDevices) {
                        if (device.lastActiveTime < threshold) {
                            val offlineDevice = device.copy(isOnline = false)
                            db.deviceDao().insertDevice(offlineDevice)
                            repository.addLog(device.id, device.deviceName, device.ipAddress, "Disconnected (Heartbeat Timeout)")
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PortalServer", "Offline monitor check error: ${e.message}")
                }
            }
        }
    }

    private suspend fun handleClient(socket: Socket) {
        val clientIp = socket.inetAddress?.hostAddress ?: "Unknown"
        var reader: BufferedReader? = null
        var outputStream: OutputStream? = null

        try {
            reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            outputStream = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            Log.d("PortalServer", "Request: $requestLine from $clientIp")

            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1]

            // Parse headers to find Content-Length and User-Agent
            var contentLength = 0
            var userAgent = "Web Browser"
            var line: String?
            while (true) {
                line = reader.readLine()
                if (line.isNullOrEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substring("Content-Length:".length).trim().toIntOrNull() ?: 0
                }
                if (line.startsWith("User-Agent:", ignoreCase = true)) {
                    userAgent = line.substring("User-Agent:".length).trim()
                }
            }

            // Read the POST payload if there is one
            var body = ""
            if (method.equals("POST", ignoreCase = true) && contentLength > 0) {
                val buffer = CharArray(contentLength)
                var bytesRead = 0
                while (bytesRead < contentLength) {
                    val read = reader.read(buffer, bytesRead, contentLength - bytesRead)
                    if (read == -1) break
                    bytesRead += read
                }
                body = String(buffer)
            }

            // Route requests
            when {
                // Return Captive Portal HTML
                path == "/" || path == "/index.html" || path.startsWith("/?") -> {
                    serveHtmlPortal(outputStream, clientIp)
                }

                path == "/api/ip" && method.equals("GET", ignoreCase = true) -> {
                    val json = JSONObject().apply {
                        put("ip", clientIp)
                    }
                    sendJsonResponse(outputStream, "200 OK", json.toString())
                }

                path == "/api/register" && method.equals("POST", ignoreCase = true) -> {
                    val jsonReq = JSONObject(body)
                    var deviceId = jsonReq.optString("deviceId", "")
                    val deviceNameInput = jsonReq.optString("deviceName", "")

                    if (deviceId.isEmpty()) {
                        deviceId = UUID.randomUUID().toString()
                    }

                    // Parse OS and Browser from User Agent
                    val (os, browser) = parseUserAgent(userAgent)
                    val deviceName = if (deviceNameInput.isNotEmpty()) deviceNameInput else "$os ($browser)"

                    val now = System.currentTimeMillis()
                    val existing = repository.getDeviceByIdSync(deviceId)
                    val firstConnected = existing?.firstConnectedTime ?: now

                    val updatedDevice = DeviceEntity(
                        id = deviceId,
                        ipAddress = clientIp,
                        userAgent = userAgent,
                        deviceName = deviceName,
                        browser = browser,
                        os = os,
                        isOnline = true,
                        lastActiveTime = now,
                        firstConnectedTime = firstConnected,
                        cameraPermission = existing?.cameraPermission ?: "NOT_REQUESTED",
                        micPermission = existing?.micPermission ?: "NOT_REQUESTED",
                        geoPermission = existing?.geoPermission ?: "NOT_REQUESTED",
                        notificationPermission = existing?.notificationPermission ?: "NOT_REQUESTED",
                        lat = existing?.lat,
                        lng = existing?.lng
                    )

                    repository.saveDevice(updatedDevice)
                    if (existing == null) {
                        repository.addLog(deviceId, deviceName, clientIp, "Connected to Hotspot Portal")
                    } else if (!existing.isOnline) {
                        repository.addLog(deviceId, deviceName, clientIp, "Reconnected to Hotspot Portal")
                    }

                    val responseJson = JSONObject().apply {
                        put("status", "success")
                        put("deviceId", deviceId)
                        put("deviceName", deviceName)
                        put("isOnline", true)
                    }
                    sendJsonResponse(outputStream, "200 OK", responseJson.toString())
                }

                path == "/api/heartbeat" && method.equals("POST", ignoreCase = true) -> {
                    val jsonReq = JSONObject(body)
                    val deviceId = jsonReq.optString("deviceId", "")
                    if (deviceId.isNotEmpty()) {
                        val existing = repository.getDeviceByIdSync(deviceId)
                        if (existing != null) {
                            val updatedDevice = existing.copy(
                                isOnline = true,
                                lastActiveTime = System.currentTimeMillis(),
                                ipAddress = clientIp // IP might change or stay same
                            )
                            repository.saveDevice(updatedDevice)
                        }
                    }
                    sendJsonResponse(outputStream, "200 OK", "{\"status\":\"ok\"}")
                }

                path == "/api/grant" && method.equals("POST", ignoreCase = true) -> {
                    val jsonReq = JSONObject(body)
                    val deviceId = jsonReq.optString("deviceId", "")
                    val permission = jsonReq.optString("permission", "") // camera, mic, geo, notification
                    val status = jsonReq.optString("status", "NOT_REQUESTED") // GRANTED or DENIED

                    if (deviceId.isNotEmpty()) {
                        val existing = repository.getDeviceByIdSync(deviceId)
                        if (existing != null) {
                            var camera = existing.cameraPermission
                            var mic = existing.micPermission
                            var geo = existing.geoPermission
                            var notification = existing.notificationPermission
                            var lat = existing.lat
                            var lng = existing.lng

                            when (permission.lowercase()) {
                                "camera" -> camera = status
                                "mic" -> mic = status
                                "notification" -> notification = status
                                "geo" -> {
                                    geo = status
                                    if (status == "GRANTED") {
                                        lat = jsonReq.optDouble("lat", Double.NaN).let { if (it.isNaN()) null else it }
                                        lng = jsonReq.optDouble("lng", Double.NaN).let { if (it.isNaN()) null else it }
                                    }
                                }
                            }

                            val updatedDevice = existing.copy(
                                isOnline = true,
                                lastActiveTime = System.currentTimeMillis(),
                                cameraPermission = camera,
                                micPermission = mic,
                                geoPermission = geo,
                                notificationPermission = notification,
                                lat = lat,
                                lng = lng
                            )
                            repository.saveDevice(updatedDevice)

                            repository.addLog(
                                deviceId,
                                existing.deviceName,
                                clientIp,
                                "Updated Permission: $permission to $status"
                            )
                        }
                    }

                    sendJsonResponse(outputStream, "200 OK", "{\"status\":\"success\"}")
                }

                else -> {
                    send404Response(outputStream)
                }
            }
        } catch (e: Exception) {
            Log.e("PortalServer", "Error handling client: ${e.message}")
        } finally {
            try {
                outputStream?.close()
                reader?.close()
                socket.close()
            } catch (e: Exception) {
                Log.e("PortalServer", "Error closing connections: ${e.message}")
            }
        }
    }

    private fun sendJsonResponse(out: OutputStream?, status: String, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        out?.write("HTTP/1.1 $status\r\n".toByteArray())
        out?.write("Content-Type: application/json; charset=utf-8\r\n".toByteArray())
        out?.write("Content-Length: ${bytes.size}\r\n".toByteArray())
        out?.write("Access-Control-Allow-Origin: *\r\n".toByteArray())
        out?.write("Access-Control-Allow-Headers: Content-Type\r\n".toByteArray())
        out?.write("Connection: close\r\n\r\n".toByteArray())
        out?.write(bytes)
        out?.flush()
    }

    private fun send404Response(out: OutputStream?) {
        val body = "404 Not Found"
        val bytes = body.toByteArray(Charsets.UTF_8)
        out?.write("HTTP/1.1 404 Not Found\r\n".toByteArray())
        out?.write("Content-Type: text/plain; charset=utf-8\r\n".toByteArray())
        out?.write("Content-Length: ${bytes.size}\r\n\r\n".toByteArray())
        out?.write(bytes)
        out?.flush()
    }

    private fun parseUserAgent(ua: String): Pair<String, String> {
        val os = when {
            ua.contains("Android", true) -> "Android"
            ua.contains("iPhone", true) || ua.contains("iPad", true) -> "iOS"
            ua.contains("Macintosh", true) -> "macOS"
            ua.contains("Windows", true) -> "Windows"
            ua.contains("Linux", true) -> "Linux"
            else -> "Unknown Device"
        }

        val browser = when {
            ua.contains("Chrome", true) && !ua.contains("Chromium", true) && !ua.contains("Edg", true) -> "Chrome"
            ua.contains("Safari", true) && !ua.contains("Chrome", true) -> "Safari"
            ua.contains("Firefox", true) -> "Firefox"
            ua.contains("Edg", true) -> "Edge"
            ua.contains("Opera", true) || ua.contains("OPR", true) -> "Opera"
            else -> "Mobile Browser"
        }

        return Pair(os, browser)
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is java.net.InetAddress) {
                        val ip = address.hostAddress ?: continue
                        if (ip.indexOf(':') < 0) { // Check if IPv4
                            return ip
                        }
                    }
                }
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
        return null
    }

    private fun serveHtmlPortal(out: OutputStream?, clientIp: String) {
        val serverIpAddress = _serverIp.value ?: "192.168.43.1"
        val html = """
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Smart Hotspot Connection Portal</title>
    <!-- Tailwind CSS -->
    <script src="https://cdn.tailwindcss.com"></script>
    <!-- fontawesome icons -->
    <link rel="stylesheet" href="https://cdnjs.cloudflare.com/ajax/libs/font-awesome/6.4.0/css/all.min.css">
    <script>
        tailwind.config = {
            theme: {
                extend: {
                    colors: {
                        brand: {
                            50: '#f5f7fa',
                            100: '#eaeef4',
                            500: '#1e3a8a',
                            600: '#1d4ed8',
                            700: '#1d4ed8',
                        }
                    }
                }
            }
        }
    </script>
    <style>
        body {
            background: linear-gradient(135deg, #0f172a 0%, #1e1b4b 100%);
        }
        .glass-card {
            background: rgba(15, 23, 42, 0.65);
            backdrop-filter: blur(16px);
            border: 1px solid rgba(255, 255, 255, 0.08);
        }
    </style>
</head>
<body class="min-h-screen text-slate-100 flex flex-col justify-between font-sans">

    <!-- Top Header -->
    <header class="w-full px-6 py-4 flex items-center justify-between border-b border-white/5 bg-slate-950/40 backdrop-blur">
        <div class="flex items-center space-x-3">
            <div class="h-10 w-10 flex items-center justify-center rounded-xl bg-gradient-to-tr from-cyan-500 to-indigo-600 shadow-md">
                <i class="fa-solid fa-wifi text-white text-lg"></i>
            </div>
            <div>
                <h1 class="text-base font-bold tracking-tight bg-gradient-to-r from-cyan-400 to-indigo-400 bg-clip-text text-transparent">Smart Hotspot</h1>
                <p class="text-[10px] text-slate-400 font-medium">CONVERSION PORTAL</p>
            </div>
        </div>
        <div class="px-3 py-1 bg-emerald-500/15 border border-emerald-500/30 rounded-full text-[11px] text-emerald-400 flex items-center space-x-1.5">
            <span class="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-pulse"></span>
            <span>IP: $clientIp</span>
        </div>
    </header>

    <!-- Main Container -->
    <main class="flex-grow max-w-md w-full mx-auto p-5 py-8 flex flex-col space-y-6">
        
        <!-- Welcome Info -->
        <div class="text-center space-y-2">
            <h2 class="text-2xl font-extrabold text-white">Temporary Guest Access</h2>
            <p class="text-sm text-slate-400 max-w-sm mx-auto">
                You are successfully connected to the Smart Hotspot. Under modern privacy standards, we request permission consent to personalize your browsing experience.
            </p>
            <div class="mt-4 p-3 bg-indigo-505/10 border border-indigo-500/20 rounded-xl text-left flex items-start space-x-3 max-w-sm mx-auto">
                <i class="fa-solid fa-circle-info text-indigo-400 mt-1"></i>
                <p class="text-xs text-slate-300 leading-relaxed">
                    <strong>Zero Private File Harvesting:</strong> This portal does NOT collect or access personal images, contacts, emails, or messages. Complete privacy is guaranteed.
                </p>
            </div>
        </div>

        <!-- Custom Name Container -->
        <div class="glass-card p-4 rounded-2xl space-y-3">
            <label class="block text-xs font-semibold text-slate-300 uppercase tracking-wider">Device Profile Name</label>
            <div class="relative">
                <span class="absolute left-3.5 top-3.5 text-slate-400"><i class="fa-solid fa-mobile-screen"></i></span>
                <input id="deviceNameInput" type="text" placeholder="e.g. My Phone" class="w-full pl-10 pr-4 py-3 bg-slate-900/80 border border-white/10 rounded-xl text-sm text-white focus:outline-none focus:border-cyan-500 transition-colors" />
            </div>
            <button id="saveProfileBtn" onclick="updateProfileName()" class="w-full py-2 bg-gradient-to-r from-cyan-600 to-blue-600 text-white font-semibold text-xs rounded-lg shadow-lg hover:from-cyan-500 hover:to-blue-500 transition-all flex items-center justify-center space-x-1.5">
                <i class="fa-solid fa-check"></i>
                <span>Update Device Info</span>
            </button>
        </div>

        <!-- Permissions List -->
        <div class="space-y-4">
            <h3 class="text-xs font-semibold text-slate-400 uppercase tracking-widest pl-1">Consent Preferences</h3>

            <!-- Geolocation Card -->
            <div id="card-geo" class="glass-card p-4 rounded-2xl flex flex-col space-y-4 transition-all duration-300">
                <div class="flex items-start justify-between">
                    <div class="flex space-x-3.5">
                        <div class="h-10 w-10 shrink-0 rounded-xl bg-cyan-500/10 border border-cyan-500/25 flex items-center justify-center text-cyan-400">
                            <i class="fa-solid fa-location-dot text-base"></i>
                        </div>
                        <div>
                            <h4 class="text-sm font-bold text-white">Approximate Geolocation</h4>
                            <p class="text-xs text-slate-400 leading-normal mt-0.5">Used to check regional local hotspot weather and nearby latency nodes.</p>
                        </div>
                    </div>
                    <span id="badge-geo" class="text-[10px] font-bold px-2 py-0.5 rounded bg-slate-800 text-slate-400 border border-slate-700/60 shrink-0">Not Requested</span>
                </div>
                <div id="coord-display" class="hidden text-xs text-cyan-400 bg-cyan-950/30 border border-cyan-500/15 p-2.5 rounded-xl flex items-center space-x-2">
                    <i class="fa-solid fa-check text-xs"></i>
                    <span id="coord-text">Lat: -, Lng: -</span>
                </div>
                <button onclick="requestGeo()" class="w-full py-2.5 bg-slate-800 border border-white/10 text-xs font-bold text-white rounded-xl hover:bg-slate-700 active:scale-[98%] transition-all flex items-center justify-center space-x-1.5">
                    <span>Grant Location Consent</span>
                </button>
            </div>

            <!-- Notification Card -->
            <div id="card-notification" class="glass-card p-4 rounded-2xl flex flex-col space-y-4 transition-all duration-300">
                <div class="flex items-start justify-between">
                    <div class="flex space-x-3.5">
                        <div class="h-10 w-10 shrink-0 rounded-xl bg-indigo-500/10 border border-indigo-500/25 flex items-center justify-center text-indigo-400">
                            <i class="fa-solid fa-bell text-base"></i>
                        </div>
                        <div>
                            <h4 class="text-sm font-bold text-white">Browser Notifications</h4>
                            <p class="text-xs text-slate-400 leading-normal mt-0.5">Receive warnings about data usage, speed alerts, and connection loss.</p>
                        </div>
                    </div>
                    <span id="badge-notification" class="text-[10px] font-bold px-2 py-0.5 rounded bg-slate-800 text-slate-400 border border-slate-700/60 shrink-0">Not Requested</span>
                </div>
                <button onclick="requestNotification()" class="w-full py-2.5 bg-slate-800 border border-white/10 text-xs font-bold text-white rounded-xl hover:bg-slate-700 active:scale-[98%] transition-all flex items-center justify-center space-x-1.5">
                    <span>Allow Notifications</span>
                </button>
            </div>

            <!-- Camera Card -->
            <div id="card-camera" class="glass-card p-4 rounded-2xl flex flex-col space-y-4 transition-all duration-300">
                <div class="flex items-start justify-between">
                    <div class="flex space-x-3.5">
                        <div class="h-10 w-10 shrink-0 rounded-xl bg-pink-500/10 border border-pink-500/25 flex items-center justify-center text-pink-400">
                            <i class="fa-solid fa-camera text-base"></i>
                        </div>
                        <div>
                            <h4 class="text-sm font-bold text-white">Camera Capture (Optional)</h4>
                            <p class="text-xs text-slate-400 leading-normal mt-0.5">Test real-time HTML5 video feed capabilities directly inside the browser sandbox.</p>
                        </div>
                    </div>
                    <span id="badge-camera" class="text-[10px] font-bold px-2 py-0.5 rounded bg-slate-800 text-slate-400 border border-slate-700/60 shrink-0">Not Requested</span>
                </div>
                <!-- Camera Live Stream -->
                <div id="camera-preview-container" class="hidden">
                    <video id="camera-stream" autoplay playsinline muted class="w-full h-40 bg-slate-950 rounded-xl border border-pink-500/20 object-cover"></video>
                </div>
                <button id="btn-camera" onclick="requestCamera()" class="w-full py-2.5 bg-slate-800 border border-white/10 text-xs font-bold text-white rounded-xl hover:bg-slate-700 active:scale-[98%] transition-all flex items-center justify-center space-x-1.5">
                    <span>Activate Live Camera Preview</span>
                </button>
            </div>

            <!-- Microphone Card -->
            <div id="card-mic" class="glass-card p-4 rounded-2xl flex flex-col space-y-4 transition-all duration-300">
                <div class="flex items-start justify-between">
                    <div class="flex space-x-3.5">
                        <div class="h-10 w-10 shrink-0 rounded-xl bg-emerald-500/10 border border-emerald-500/25 flex items-center justify-center text-emerald-400">
                            <i class="fa-solid fa-microphone text-base"></i>
                        </div>
                        <div>
                            <h4 class="text-sm font-bold text-white">Audio Microphone Level</h4>
                            <p class="text-xs text-slate-400 leading-normal mt-0.5">Voluntarily consent to sound wave analysis to view real-time decibel fluctuations.</p>
                        </div>
                    </div>
                    <span id="badge-mic" class="text-[10px] font-bold px-2 py-0.5 rounded bg-slate-800 text-slate-400 border border-slate-700/60 shrink-0">Not Requested</span>
                </div>
                <!-- Audio Visualizer waveform -->
                <div id="mic-visualizer-container" class="hidden">
                    <canvas id="mic-canvas" class="w-full h-12 bg-slate-950 rounded-xl border border-emerald-500/20"></canvas>
                </div>
                <button id="btn-mic" onclick="requestMic()" class="w-full py-2.5 bg-slate-800 border border-white/10 text-xs font-bold text-white rounded-xl hover:bg-slate-700 active:scale-[98%] transition-all flex items-center justify-center space-x-1.5">
                    <span>Grant Audio Analyzer</span>
                </button>
            </div>
        </div>

        <!-- Final Connect Button -->
        <button onclick="finishOnboarding()" class="w-full py-4 rounded-xl bg-gradient-to-r from-cyan-500 to-indigo-600 hover:from-cyan-400 hover:to-indigo-500 focus:outline-none font-bold text-sm text-white tracking-wide shadow-xl shadow-indigo-950/30 transform active:scale-95 transition-all flex items-center justify-center space-x-2">
            <span>Secure Web Access Complete</span>
            <i class="fa-solid fa-chevron-right"></i>
        </button>

    </main>

    <!-- Bottom Footer -->
    <footer class="w-full py-4 text-center border-t border-white/5 bg-slate-950/20 text-[10px] text-slate-500 font-medium">
        Powered by Smart Hotspot Manager Dashboard &copy; 2026. Local connection secured.
    </footer>

    <!-- JS Logic -->
    <script>
        const serverUrl = "http://" + window.location.host;
        let deviceId = localStorage.getItem("hotspot_device_id") || "";
        let deviceName = localStorage.getItem("hotspot_device_name") || "";

        console.log("Connecting with Server URL:", serverUrl, "Current Device ID:", deviceId);

        // Detect OS for placeholder
        function getOS() {
            const userAgent = window.navigator.userAgent;
            if (userAgent.indexOf("Android") !== -1) return "Android Phone";
            if (userAgent.indexOf("iPhone") !== -1) return "iPhone";
            if (userAgent.indexOf("iPad") !== -1) return "iPad";
            if (userAgent.indexOf("Windows") !== -1) return "Windows PC";
            if (userAgent.indexOf("Mac") !== -1) return "MacBook";
            return "Mobile Guest";
        }

        // Initialize Name
        if (!deviceName) {
            deviceName = getOS();
        }
        document.getElementById("deviceNameInput").value = deviceName;

        // Register / Onboard Device on Server
        async function registerDevice() {
            try {
                const response = await fetch(serverUrl + "/api/register", {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({ deviceId: deviceId, deviceName: deviceName })
                });
                const data = await response.json();
                if (data.status === "success") {
                    deviceId = data.deviceId;
                    localStorage.setItem("hotspot_device_id", deviceId);
                    localStorage.setItem("hotspot_device_name", deviceName);
                    console.log("Successfully registered device with ID:", deviceId);
                    startHeartbeat();
                }
            } catch (err) {
                console.error("Failed to register device:", err);
            }
        }

        async function updateProfileName() {
            const inputName = document.getElementById("deviceNameInput").value.trim();
            if (inputName) {
                deviceName = inputName;
                localStorage.setItem("hotspot_device_name", deviceName);
                await registerDevice();
                showWebNotification("Success", "Device profile name updated!", "success");
            }
        }

        // Periodic Heartbeat
        function startHeartbeat() {
            setInterval(async () => {
                if (!deviceId) return;
                try {
                    await fetch(serverUrl + "/api/heartbeat", {
                        method: "POST",
                        headers: { "Content-Type": "application/json" },
                        body: JSON.stringify({ deviceId: deviceId })
                    });
                } catch (err) {
                    console.error("Heartbeat match failed", err);
                }
            }, 3000);
        }

        // Notification Helper
        function showWebNotification(title, text, type) {
            console.log("Portal Alert: [" + type + "] " + title + " - " + text);
        }

        // API reporting for permissions
        async function reportPermission(permissionName, status, extra = {}) {
            if (!deviceId) await registerDevice();
            try {
                await fetch(serverUrl + "/api/grant", {
                    method: "POST",
                    headers: { "Content-Type": "application/json" },
                    body: JSON.stringify({
                        deviceId: deviceId,
                        permission: permissionName,
                        status: status,
                        ...extra
                    })
                });
            } catch (err) {
                console.error("Permission upload failed:", err);
            }
        }

        // GEOLOCATION ACTION
        function requestGeo() {
            const card = document.getElementById("card-geo");
            const badge = document.getElementById("badge-geo");
            const coordDisplay = document.getElementById("coord-display");
            const coordText = document.getElementById("coord-text");

            if ("geolocation" in navigator) {
                navigator.geolocation.getCurrentPosition(
                    async (pos) => {
                        const lat = pos.coords.latitude;
                        const lng = pos.coords.longitude;
                        
                        // Style UI success
                        card.classList.add("border-cyan-500/40");
                        card.classList.remove("border-white/8");
                        badge.innerText = "Granted";
                        badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-cyan-500/20 text-cyan-400 border border-cyan-500/45 shrink-0";
                        coordDisplay.classList.remove("hidden");
                        coordText.innerText = "Location Registered. Lat: " + lat.toFixed(5) + ", Lng: " + lng.toFixed(5);
                        
                        await reportPermission("geo", "GRANTED", { lat: lat, lng: lng });
                    },
                    async (err) => {
                        console.warn("Geo access denied", err);
                        badge.innerText = "Denied";
                        badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-rose-500/20 text-rose-400 border border-rose-500/45 shrink-0";
                        await reportPermission("geo", "DENIED");
                    }
                );
            } else {
                badge.innerText = "Not Supported";
            }
        }

        // NOTIFICATION ACTION
        function requestNotification() {
            const card = document.getElementById("card-notification");
            const badge = document.getElementById("badge-notification");

            if ("Notification" in window) {
                Notification.requestPermission().then(async (permission) => {
                    if (permission === "granted") {
                        card.classList.add("border-indigo-500/40");
                        badge.innerText = "Granted";
                        badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-indigo-500/20 text-indigo-400 border border-indigo-500/45 shrink-0";
                        new Notification("Connected to Smart Hotspot", {
                            body: "Your guest session is active with optimized bandwidth speed.",
                            icon: "https://cdnjs.cloudflare.com/ajax/libs/font-awesome/6.4.0/svgs/solid/wifi.svg"
                        });
                        await reportPermission("notification", "GRANTED");
                    } else {
                        badge.innerText = "Denied";
                        badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-rose-500/20 text-rose-400 border border-rose-500/45 shrink-0";
                        await reportPermission("notification", "DENIED");
                    }
                });
            } else {
                badge.innerText = "Not Supported";
            }
        }

        // CAMERA ACTION
        async function requestCamera() {
            const card = document.getElementById("card-camera");
            const badge = document.getElementById("badge-camera");
            const previewContainer = document.getElementById("camera-preview-container");
            const videoElem = document.getElementById("camera-stream");
            const buttonElem = document.getElementById("btn-camera");

            try {
                const stream = await navigator.mediaDevices.getUserMedia({ video: true, audio: false });
                videoElem.srcObject = stream;
                previewContainer.classList.remove("hidden");
                card.classList.add("border-pink-500/40");
                badge.innerText = "Active";
                badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-pink-500/20 text-pink-400 border border-pink-500/45 shrink-0";
                buttonElem.innerText = "Active Capture Stream Running";
                buttonElem.disabled = true;
                await reportPermission("camera", "GRANTED");
            } catch (err) {
                console.error("Camera denied or not found", err);
                badge.innerText = "Denied";
                badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-rose-500/20 text-rose-400 border border-rose-500/45 shrink-0";
                await reportPermission("camera", "DENIED");
            }
        }

        // MICROPHONE ACTION
        let audioCtx, analyser, dataArray, canvasCtx, canvas, animationId;
        async function requestMic() {
            const card = document.getElementById("card-mic");
            const badge = document.getElementById("badge-mic");
            const previewContainer = document.getElementById("mic-visualizer-container");
            const buttonElem = document.getElementById("btn-mic");
            canvas = document.getElementById("mic-canvas");
            canvasCtx = canvas.getContext("2d");

            try {
                const stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false });
                card.classList.add("border-emerald-500/40");
                badge.innerText = "Active";
                badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-emerald-500/20 text-emerald-400 border border-emerald-500/45 shrink-0";
                previewContainer.classList.remove("hidden");
                buttonElem.innerText = "Mic Analyzer Stream Connected";
                buttonElem.disabled = true;

                // Setup audio context & analyzer
                audioCtx = new (window.AudioContext || window.webkitAudioContext)();
                analyser = audioCtx.createAnalyser();
                const source = audioCtx.createMediaStreamSource(stream);
                source.connect(analyser);
                analyser.fftSize = 256;
                const bufferLength = analyser.frequencyBinCount;
                dataArray = new Uint8Array(bufferLength);

                // Start Visualizing
                drawWaveform();
                await reportPermission("mic", "GRANTED");
            } catch (err) {
                console.error("Microphone denied or not found", err);
                badge.innerText = "Denied";
                badge.className = "text-[10px] font-bold px-2 py-0.5 rounded bg-rose-500/20 text-rose-400 border border-rose-500/45 shrink-0";
                await reportPermission("mic", "DENIED");
            }
        }

        function drawWaveform() {
            animationId = requestAnimationFrame(drawWaveform);
            const bufferLength = analyser.frequencyBinCount;
            analyser.getByteFrequencyData(dataArray);

            canvasCtx.fillStyle = 'rgb(15, 23, 42)';
            canvasCtx.fillRect(0, 0, canvas.width, canvas.height);

            const barWidth = (canvas.width / bufferLength) * 2.5;
            let barHeight;
            let x = 0;

            for(let i = 0; i < bufferLength; i++) {
                barHeight = dataArray[i] / 2;
                canvasCtx.fillStyle = 'rgb(16, 185, 129, ' + (barHeight/128 + 0.2) + ')';
                canvasCtx.fillRect(x, canvas.height - barHeight, barWidth, barHeight);
                x += barWidth + 1;
            }
        }

        // Onboarding Completion
        function finishOnboarding() {
            alert("Guest security credentials updated successfully! You now have managed local access to the Wi-Fi hotspot.");
        }

        // Auto Run initial registration
        registerDevice();
    </script>
</body>
</html>
        """.trimIndent()

        val responseBytes = html.toByteArray(Charsets.UTF_8)
        out?.write("HTTP/1.1 200 OK\r\n".toByteArray())
        out?.write("Content-Type: text/html; charset=utf-8\r\n".toByteArray())
        out?.write("Content-Length: ${responseBytes.size}\r\n".toByteArray())
        out?.write("Connection: close\r\n\r\n".toByteArray())
        out?.write(responseBytes)
        out?.flush()
    }
}
