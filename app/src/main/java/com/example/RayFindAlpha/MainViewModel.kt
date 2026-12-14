package com.example.RayFindAlpha

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.*
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val MAX_SELECTED = 4

class MainViewModel : ViewModel() {
    val dataPoints = mutableStateListOf<DataPoint>()
    var showPreviousLocations by mutableStateOf(false)
    var autoSaveJob by mutableStateOf<Job?>(null)
    var autoSaveCountdown by mutableStateOf(0)
        private set

    var currentLocation by mutableStateOf<LatLng?>(null)
        private set

    // New state for selected data points
    val selectedDataPoints = mutableStateListOf<DataPoint>()

    // New state for the calculated tower location
    var calculatedTowerLocation by mutableStateOf<LatLng?>(null)
        private set

    // Second possible position when the waypoints are close to a straight line (null otherwise).
    var calculatedMirrorLocation by mutableStateOf<LatLng?>(null)
        private set

    fun updateCurrentLocation(newLocation: LatLng?) {
        currentLocation = newLocation
    }

    fun saveDataPoint(context: Context, type: DataPointType) {
        val locationToSave = currentLocation
        if (locationToSave == null) {
            Toast.makeText(context, "Location not available.", Toast.LENGTH_SHORT).show()
            return
        }

        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(context, "READ_PHONE_STATE permission not granted.", Toast.LENGTH_SHORT).show()
            return
        }

        val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        // Use the cell the phone is actually registered to; neighbour cells are also in the list.
        val allCells = telephonyManager.allCellInfo
        val cellInfo = allCells?.firstOrNull { it.isRegistered } ?: allCells?.firstOrNull()

        if (cellInfo == null) {
            Toast.makeText(context, "Cell info not available.", Toast.LENGTH_SHORT).show()
            return
        }

        val specificCellId = getSpecificCellId(cellInfo)
        val signalStrength = cellInfo.cellSignalStrength.dbm

        // Android masks the TAC (and CI) in CellInfo.toString(), e.g. "mTac=1***6". Keep the real
        // TAC at the end of the raw text so it can be sent to the server for BeaconDB lookups.
        val tac = (cellInfo as? CellInfoLte)?.cellIdentity?.tac
        val tacNote = if (tac != null && tac != Int.MAX_VALUE) " tacReal=$tac" else ""

        val newDataPoint = DataPoint(
            location = locationToSave,
            timestamp = System.currentTimeMillis(),
            pointType = type,
            cellId = specificCellId,
            signalStrength = signalStrength,
            rawCellInfo = cellInfo.toString() + tacNote
        )

        dataPoints.add(newDataPoint)
        val toastMessage = when (type) {
            DataPointType.LOCATION_SAMPLE -> "Location sample saved."
            DataPointType.CONFIRMED_TOWER -> "Confirmed tower location saved."
        }
        Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
    }

    fun toggleAutoSave(context: Context) {
        if (autoSaveJob?.isActive == true) {
            autoSaveJob?.cancel()
            autoSaveCountdown = 0 // Reset countdown when stopping
            Toast.makeText(context, "Auto-saving stopped.", Toast.LENGTH_SHORT).show()
        } else {
            if (currentLocation == null) {
                Toast.makeText(context, "Cannot start auto-save, location not available.", Toast.LENGTH_SHORT).show()
                return
            }
            // Save immediately on start
            saveDataPoint(context, DataPointType.LOCATION_SAMPLE)
            Toast.makeText(context, "Auto-saving started.", Toast.LENGTH_SHORT).show()

            autoSaveJob = viewModelScope.launch {
                var countdown = 29 // Start countdown from 29 after initial save
                while (true) {
                    autoSaveCountdown = countdown
                    delay(1000) // Update every second
                    countdown--
                    if (countdown <= 0) {
                        saveDataPoint(context, DataPointType.LOCATION_SAMPLE)
                        countdown = 30 // Reset countdown after saving
                    }
                }
            }
        }
    }

    /**
     * Toggles a waypoint's selection. At most 4 can be selected; picking a 5th drops the
     * oldest selection. Any change clears the calculated tower, since it no longer matches.
     */
    fun toggleDataPointSelection(dataPoint: DataPoint) {
        if (selectedDataPoints.contains(dataPoint)) {
            selectedDataPoints.remove(dataPoint)
        } else {
            if (selectedDataPoints.size >= MAX_SELECTED) selectedDataPoints.removeAt(0)
            selectedDataPoints.add(dataPoint)
        }
        calculatedTowerLocation = null
        calculatedMirrorLocation = null
    }

    /** True when the selected waypoints come from more than one cell. */
    val selectionHasMixedCells: Boolean
        get() = selectedDataPoints.map { it.cellId }.distinct().size > 1

    /**
     * Estimates the transmitter position from the selected waypoints' signal rings
     * (see Trilateration.kt). The result is rough: signal strength only gives a loose distance.
     */
    fun performTrilateration(context: Context) {
        calculatedTowerLocation = null
        calculatedMirrorLocation = null

        if (selectedDataPoints.size < 3) {
            Toast.makeText(context, "You must select 3 or 4 locations to calculate.", Toast.LENGTH_LONG).show()
            return
        }
        if (selectionHasMixedCells) {
            Toast.makeText(context, "Selected waypoints are on different cells. Pick waypoints from one cell.", Toast.LENGTH_LONG).show()
            return
        }

        val readings = selectedDataPoints.mapNotNull { p ->
            ringRadiusMeters(p.signalStrength)?.let { r ->
                Trilateration.Reading(p.location.latitude, p.location.longitude, r)
            }
        }
        if (readings.size < 3) {
            Toast.makeText(context, "Some selected waypoints have no signal reading. Pick 3 with a signal value.", Toast.LENGTH_LONG).show()
            return
        }

        when (val result = Trilateration.solve(readings)) {
            is Trilateration.Result.Failed ->
                Toast.makeText(context, result.reason, Toast.LENGTH_LONG).show()
            is Trilateration.Result.Ok -> {
                calculatedTowerLocation = LatLng(result.lat, result.lng)
                calculatedMirrorLocation = result.mirror?.let { LatLng(it.first, it.second) }
                val msg = if (calculatedMirrorLocation != null)
                    "Rough estimate. Waypoints are in a line, so the purple pin on the other side fits too. Add a waypoint off the line to decide."
                else
                    "Rough estimate from signal strength; can be off by a few hundred metres."
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun getSpecificCellId(cellInfo: CellInfo): String {
        return when (cellInfo) {
            is CellInfoLte -> "LTE CI: ${cellInfo.cellIdentity.ci}"
            is CellInfoGsm -> "GSM CID: ${cellInfo.cellIdentity.cid}"
            is CellInfoWcdma -> "CDMA CID: ${cellInfo.cellIdentity.cid}"
            is CellInfoCdma -> "CDMA BID: ${cellInfo.cellIdentity.basestationId}"
            is CellInfoNr -> {
                val nrIdentity = cellInfo.cellIdentity as CellIdentityNr
                "NR NCI: ${nrIdentity.nci}"
            }
            else -> "Unknown ID"
        }
    }

    fun clearData() {
        dataPoints.clear()
        selectedDataPoints.clear() // Clear selected points too
        calculatedTowerLocation = null // Clear calculated location
        calculatedMirrorLocation = null
    }
}