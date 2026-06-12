package com.example

import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.DashboardScreen
import com.example.ui.DeviceDetailScreen
import com.example.ui.HotspotViewModel
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                val viewModel: HotspotViewModel = viewModel()
                val selectedDevice by viewModel.selectedDevice.collectAsStateWithLifecycle()

                if (selectedDevice != null) {
                    DeviceDetailScreen(
                        deviceId = selectedDevice!!.id,
                        viewModel = viewModel,
                        onBack = { viewModel.selectDevice(null) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    DashboardScreen(
                        viewModel = viewModel,
                        onDeviceClick = { device -> viewModel.selectDevice(device) },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
