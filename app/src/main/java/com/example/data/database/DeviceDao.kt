package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.DeviceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY lastActiveTime DESC")
    fun getAllDevices(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices WHERE id = :id")
    fun getDeviceById(id: String): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices WHERE id = :id")
    suspend fun getDeviceByIdSync(id: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE ipAddress = :ipAddress LIMIT 1")
    suspend fun getDeviceByIpSync(ipAddress: String): DeviceEntity?

    @Query("SELECT * FROM devices WHERE isOnline = 1")
    suspend fun getActiveDevicesSync(): List<DeviceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevice(device: DeviceEntity)

    @Update
    suspend fun updateDevice(device: DeviceEntity)

    @Query("UPDATE devices SET isOnline = 0")
    suspend fun markAllDevicesOffline()

    @Query("DELETE FROM devices")
    suspend fun clearAllDevices()
}
