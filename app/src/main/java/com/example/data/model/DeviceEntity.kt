package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val ipAddress: String,
    val userAgent: String,
    val deviceName: String,
    val browser: String,
    val os: String,
    val isOnline: Boolean,
    val lastActiveTime: Long,
    val firstConnectedTime: Long,
    val cameraPermission: String = "NOT_REQUESTED", // GRANTED, DENIED, NOT_REQUESTED
    val micPermission: String = "NOT_REQUESTED",    // GRANTED, DENIED, NOT_REQUESTED
    val geoPermission: String = "NOT_REQUESTED",    // GRANTED, DENIED, NOT_REQUESTED
    val notificationPermission: String = "NOT_REQUESTED", // GRANTED, DENIED, NOT_REQUESTED
    val lat: Double? = null,
    val lng: Double? = null
)
