package com.ucab.unitywifiipsplugin.data.model

import androidx.room.Embedded
import androidx.room.Relation
// Corrected imports to use entities from the same module
import com.ucab.unitywifiipsplugin.data.db.LocationEntity
import com.ucab.unitywifiipsplugin.data.db.WifiReadingEntity

data class WifiFingerprint(
    @Embedded val location: LocationEntity,
    @Relation(
        parentColumn = "id", // Primary key of LocationEntity
        entityColumn = "locationId" // Foreign key in WifiReadingEntity
    )
    val readings: List<WifiReadingEntity>
)
