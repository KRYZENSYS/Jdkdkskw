package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ActivityLogEntity
import com.example.data.model.DeviceEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: HotspotViewModel,
    onDeviceClick: (DeviceEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val serverIp by viewModel.serverIp.collectAsStateWithLifecycle()
    val serverPort by viewModel.serverPort.collectAsStateWithLifecycle()
    val isServerRunning by viewModel.isServerRunning.collectAsStateWithLifecycle()

    val devices by viewModel.filteredDevices.collectAsStateWithLifecycle()
    val logs by viewModel.allLogs.collectAsStateWithLifecycle()

    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val filterOnlineOnly by viewModel.filterOnlineOnly.collectAsStateWithLifecycle()
    val filterPermissionType by viewModel.filterPermissionType.collectAsStateWithLifecycle()

    // Dashboard Statistics math
    val totalConnectedCount = devices.size
    val activeCount = devices.count { it.isOnline }
    val geoGrantedCount = devices.count { it.geoPermission == "GRANTED" }
    val cameraGrantedCount = devices.count { it.cameraPermission == "GRANTED" }
    val micGrantedCount = devices.count { it.micPermission == "GRANTED" }
    val notificationGrantedCount = devices.count { it.notificationPermission == "GRANTED" }

    val anyGrantCount = devices.count { 
        it.cameraPermission == "GRANTED" || 
        it.micPermission == "GRANTED" || 
        it.geoPermission == "GRANTED" || 
        it.notificationPermission == "GRANTED" 
    }

    Scaffold(
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Smart Hotspot Manager",
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 24.sp
                        )
                        Text(
                            text = "Secure Captive Portal Web Console",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.clearHistory() },
                        modifier = Modifier.testTag("clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Clear All Records",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.simulateVisitor() },
                icon = { Icon(Icons.Default.Add, "Simulate Portal Visitor") },
                text = { Text("Simulate Client") },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .testTag("simulate_visitor_fab")
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            
            // Server Status Card
            item {
                ServerStatusCard(
                    isServerRunning = isServerRunning,
                    ipAddress = serverIp ?: "127.0.0.1",
                    port = serverPort,
                    onToggle = { 
                        if (isServerRunning) viewModel.stopServer() else viewModel.startServer() 
                    }
                )
            }

            // Stats row cards
            item {
                StatsGrid(
                    total = totalConnectedCount,
                    active = activeCount,
                    consents = anyGrantCount,
                    geoStats = "$geoGrantedCount / $totalConnectedCount"
                )
            }

            // Search and Filters Bar
            item {
                FiltersPanel(
                    searchQuery = searchQuery,
                    onQueryChange = { viewModel.searchQuery.value = it },
                    onlineOnly = filterOnlineOnly,
                    onOnlineToggle = { viewModel.filterOnlineOnly.value = it },
                    selectedPerm = filterPermissionType ?: "ALL",
                    onPermSelected = { viewModel.filterPermissionType.value = it }
                )
            }

            // Devices Section Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Connected Clients (${devices.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    
                    if (devices.isNotEmpty()) {
                        Text(
                            text = "Tap cards for metadata details",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Devices list
            if (devices.isEmpty()) {
                item {
                    EmptyStateCard(
                        queryActive = searchQuery.isNotEmpty() || filterOnlineOnly || filterPermissionType != "ALL",
                        onSimulate = { viewModel.simulateVisitor() }
                    )
                }
            } else {
                items(devices, key = { it.id }) { device ->
                    DeviceCard(
                        device = device,
                        onClick = { onDeviceClick(device) }
                    )
                }
            }

            // Real-time Event activity logs
            item {
                Text(
                    text = "Live Activity Console",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            item {
                ActivityLogsTerminal(logs = logs)
            }

            // Bottom spacer to clear FAB overlaps
            item {
                Spacer(modifier = Modifier.height(84.dp))
            }
        }
    }
}

@Composable
fun ServerStatusCard(
    isServerRunning: Boolean,
    ipAddress: String,
    port: Int,
    onToggle: () -> Unit
) {
    val pulseAlpha by animateFloatAsState(
        targetValue = if (isServerRunning) 1f else 0.3f,
        animationSpec = tween(durationMillis = 800)
    )

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isServerRunning) 
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) 
            else 
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        border = if (isServerRunning)
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
        else
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server_status_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Pulsating indicators
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .drawBehind {
                                drawCircle(
                                    color = if (isServerRunning) Color(0xFF10B981) else Color.Gray,
                                    alpha = pulseAlpha,
                                    radius = size.minDimension / 2
                                )
                                if (isServerRunning) {
                                    drawCircle(
                                        color = Color(0xFF10B981),
                                        style = Stroke(width = 1.5.dp.toPx()),
                                        radius = (size.minDimension / 2) + 6.dp.toPx() * (1f - pulseAlpha)
                                    )
                                }
                            }
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = if (isServerRunning) "PORTAL ACTIVE" else "PORTAL OFFLINE",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isServerRunning) Color(0xFF10B981) else Color.Gray,
                        letterSpacing = 1.sp
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isServerRunning) "http://$ipAddress:$port" else "Server stopped",
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isServerRunning) 
                        "Point client browsers to address above upon Wi-Fi hotspot connection" 
                    else 
                        "Start captive web console engine for requests",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Switch(
                checked = isServerRunning,
                onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.primary,
                    checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.testTag("server_toggle_switch")
            )
        }
    }
}

@Composable
fun StatsGrid(
    total: Int,
    active: Int,
    consents: Int,
    geoStats: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatItemCard(
            title = "Connected",
            value = total.toString(),
            icon = Icons.Default.Person,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        StatItemCard(
            title = "Online",
            value = active.toString(),
            icon = Icons.Default.Done,
            color = Color(0xFF10B981),
            modifier = Modifier.weight(1f)
        )
        StatItemCard(
            title = "Consents",
            value = consents.toString(),
            icon = Icons.Default.Check,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun StatItemCard(
    title: String,
    value: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = title,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = color.copy(alpha = 0.8f),
                    modifier = Modifier.size(14.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FiltersPanel(
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    onlineOnly: Boolean,
    onOnlineToggle: (Boolean) -> Unit,
    selectedPerm: String,
    onPermSelected: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onQueryChange,
                placeholder = { Text("Search by device name, IP...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear Search", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f),
                    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("device_search_input")
            )

            // FlowRow of filter filters
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                // Online toggle chip
                FilterChip(
                    selected = onlineOnly,
                    onClick = { onOnlineToggle(!onlineOnly) },
                    label = { Text("Active Online", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF10B981).copy(alpha = 0.15f),
                        selectedLabelColor = Color(0xFF10B981),
                        selectedLeadingIconColor = Color(0xFF10B981)
                    ),
                    leadingIcon = {
                        if (onlineOnly) {
                            Icon(Icons.Default.Check, null, modifier = Modifier.size(12.dp))
                        }
                    }
                )

                val permissions = listOf(
                    "ALL" to "All Permits",
                    "CAMERA" to "Camera",
                    "MIC" to "Microphone",
                    "GEO" to "Geolocation",
                    "NOTIFICATION" to "Notifications"
                )

                permissions.forEach { (key, label) ->
                    val isSelected = selectedPerm == key
                    ElevatedFilterChip(
                        selected = isSelected,
                        onClick = { onPermSelected(key) },
                        label = { Text(label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.elevatedFilterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun DeviceCard(
    device: DeviceEntity,
    onClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (device.isOnline) 
                Color(0xFF10B981).copy(alpha = 0.3f) 
            else 
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("device_card_${device.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    // Custom OS OS Avatar
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                when (device.os.lowercase()) {
                                    "android" -> Color(0xFF3DDC84).copy(alpha = 0.15f)
                                    "ios", "macos" -> Color.White.copy(alpha = 0.1f)
                                    "windows" -> Color(0xFF0078D4).copy(alpha = 0.15f)
                                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                }
                            )
                    ) {
                        Text(
                            text = when (device.os.lowercase()) {
                                "android" -> "🤖"
                                "ios" -> "🍎"
                                "macos" -> "💻"
                                "linux" -> "🐧"
                                "windows" -> "🪟"
                                else -> "🌐"
                            },
                            fontSize = 18.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = device.deviceName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = device.ipAddress,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "•",
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = device.browser,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Online badge
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (device.isOnline) Color(0xFF10B981).copy(alpha = 0.15f) else Color.Gray.copy(alpha = 0.15f)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (device.isOnline) "ONLINE" else "OFFLINE",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (device.isOnline) Color(0xFF10B981) else Color.Gray
                    )
                }
            }

            // Permissions Badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PermissionBadge(name = "Geo", status = device.geoPermission, emoji = "📍")
                PermissionBadge(name = "Cam", status = device.cameraPermission, emoji = "📷")
                PermissionBadge(name = "Mic", status = device.micPermission, emoji = "🎤")
                PermissionBadge(name = "Notif", status = device.notificationPermission, emoji = "🔔")
            }
        }
    }
}

@Composable
fun PermissionBadge(
    name: String,
    status: String,
    emoji: String
) {
    val containerColor = when (status) {
        "GRANTED" -> Color(0xFF10B981).copy(alpha = 0.15f)
        "DENIED" -> Color(0xFFEF4444).copy(alpha = 0.15f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }
    val contentColor = when (status) {
        "GRANTED" -> Color(0xFF10B981)
        "DENIED" -> Color(0xFFEF4444)
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    }
    val borderStroke = when (status) {
        "GRANTED" -> BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.3f))
        "DENIED" -> BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.3f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
    }

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(containerColor)
            .drawBehind {
                drawRect(
                    color = contentColor.copy(alpha = 0.15f)
                )
            }
            .padding(horizontal = 6.dp, vertical = 3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = emoji,
                fontSize = 10.sp
            )
            Text(
                text = "$name: ${
                    when (status) {
                        "GRANTED" -> "YES"
                        "DENIED" -> "NO"
                        else -> "-"
                    }
                }",
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = contentColor
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    queryActive: Boolean,
    onSimulate: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.1f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (queryActive) Icons.Default.Search else Icons.Default.Wifi,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = if (queryActive) "No Filter Results" else "No Connected Devices",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (queryActive) 
                    "Try loosening search query or matching filters" 
                else 
                    "Connect client browsers to the hotspot IP or start simulated client.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (!queryActive) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onSimulate,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Trigger Simulation Visitor", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun ActivityLogsTerminal(
    logs: List<ActivityLogEntity>
) {
    val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF0F172A) // Terminal black/indigo
        ),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .testTag("terminal_card")
    ) {
        if (logs.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = "[ SMART HOTSPOT TERMINAL READY ]",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.3f)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(logs) { log ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "[${formatter.format(Date(log.timestamp))}] ",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF64748B),
                            modifier = Modifier.wrapContentWidth()
                        )
                        Text(
                            text = "${log.deviceName} ",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                log.deviceId == "system" -> Color(0xFF38BDF8)
                                log.action.contains("Granted", true) || log.action.contains("Allowed", true) -> Color(0xFF34D399)
                                log.action.contains("Denied", true) -> Color(0xFFF87171)
                                else -> Color(0xFFFBBF24)
                            }
                        )
                        Text(
                            text = log.action,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
        }
    }
}
