package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val deviceId: String,
    val deviceName: String,
    val ipAddress: String,
    val action: String, // e.g., "Discovered", "Granted Camera", "Granted Geolocation", "Disconnected"
    val timestamp: Long = System.currentTimeMillis()
)
