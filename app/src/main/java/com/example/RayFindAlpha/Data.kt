package com.example.RayFindAlpha

import com.google.android.gms.maps.model.LatLng

// Enum to define the user's intent for saving a data point
enum class DataPointType {
    LOCATION_SAMPLE, // A reading taken at a random location
    CONFIRMED_TOWER  // A reading taken at the physical location of a cell tower
}

data class DataPoint(
    val location: LatLng,
    val timestamp: Long,
    val pointType: DataPointType,
    val cellId: String,
    val signalStrength: Int, // in dBm
    val rawCellInfo: String // The full toString() of the CellInfo object
)
