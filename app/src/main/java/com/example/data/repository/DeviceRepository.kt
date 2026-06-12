package com.example.data.repository

import com.example.data.database.ActivityLogDao
import com.example.data.database.DeviceDao
import com.example.data.model.ActivityLogEntity
import com.example.data.model.DeviceEntity
import kotlinx.coroutines.flow.Flow

class DeviceRepository(
    private val deviceDao: DeviceDao,
    private val activityLogDao: ActivityLogDao
) {
    val allDevices: Flow<List<DeviceEntity>> = deviceDao.getAllDevices()
    val allLogs: Flow<List<ActivityLogEntity>> = activityLogDao.getAllLogs()

    fun getDeviceById(id: String): Flow<DeviceEntity?> {
        return deviceDao.getDeviceById(id)
    }

    suspend fun getDeviceByIdSync(id: String): DeviceEntity? {
        return deviceDao.getDeviceByIdSync(id)
    }

    suspend fun getDeviceByIpSync(ipAddress: String): DeviceEntity? {
        return deviceDao.getDeviceByIpSync(ipAddress)
    }

    suspend fun saveDevice(device: DeviceEntity) {
        deviceDao.insertDevice(device)
    }

    suspend fun markAllOffline() {
        deviceDao.markAllDevicesOffline()
    }

    suspend fun addLog(deviceId: String, deviceName: String, ipAddress: String, action: String) {
        activityLogDao.insertLog(
            ActivityLogEntity(
                deviceId = deviceId,
                deviceName = deviceName,
                ipAddress = ipAddress,
                action = action
            )
        )
    }

    suspend fun clearAll() {
        deviceDao.clearAllDevices()
        activityLogDao.clearAllLogs()
    }
}
