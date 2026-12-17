package com.kestrel.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface CapabilityProfileDao {
    @Query("SELECT * FROM capability_profiles WHERE providerId = :providerId AND model = :model LIMIT 1")
    suspend fun get(providerId: String, model: String): CapabilityProfileEntity?

    @Query("SELECT * FROM capability_profiles WHERE providerId = :providerId ORDER BY model")
    suspend fun byProvider(providerId: String): List<CapabilityProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: CapabilityProfileEntity)

    @Query("DELETE FROM capability_profiles WHERE providerId = :providerId AND model = :model")
    suspend fun delete(providerId: String, model: String)
}
