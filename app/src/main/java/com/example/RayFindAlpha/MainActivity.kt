package com.example.RayFindAlpha

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.activity.enableEdgeToEdge
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.RayFindAlpha.ui.theme.CellTowerLocatorTheme
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import kotlinx.coroutines.launch
import kotlin.math.pow

// Label stored with each upload so the server knows how the position was produced.
private const val CALC_METHOD = "rsrp_trilateration_v1"
private const val SENT_OK = "Sent to server"

// ---- Button and map colors (from the start-screen mockup) ----
val ButtonBlue = Color(0xFF475A8C)
val ButtonGreen = Color(0xFF2E9E46)
val ButtonRed = Color(0xFFE5502E)
val RingBlue = Color(0xFF4FC3F7)
val RingGreen = Color(0xFF43C04A)

// ---- Signal ring size ----
// Ring radius is a rough distance guess from signal strength (log-distance path loss):
// stronger signal = smaller ring. With these values: -50 dBm = 10 m, -80 dBm = 100 m,
// -110 dBm = 1 km, -125 dBm = about 3 km. Tune RING_REF_* and RING_PATH_LOSS_N after field tests.
private const val RING_REF_DBM = -80.0       // signal level that gives RING_REF_METERS
private const val RING_REF_METERS = 100.0
private const val RING_PATH_LOSS_N = 3.0     // 2 = open space, 3-4 = suburbs/city
private const val RING_MIN_METERS = 15.0
private const val RING_MAX_METERS = 5000.0

/** Ring radius in metres for a signal reading, or null when the phone gave no usable value. */
fun ringRadiusMeters(dbm: Int): Double? {
    if (dbm >= 0 || dbm < -160) return null   // Android reports Int.MAX_VALUE when unavailable
    val r = RING_REF_METERS * 10.0.pow((RING_REF_DBM - dbm) / (10.0 * RING_PATH_LOSS_N))
    return r.coerceIn(RING_MIN_METERS, RING_MAX_METERS)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    // Android's own location service (no Google Play Services needed).
    private lateinit var locationManager: LocationManager
    private var lastGpsFixMs = 0L

    private val locationListener = LocationListener { loc ->
        // Prefer GPS: ignore a coarser network fix if GPS reported in the last 30 seconds.
        if (loc.provider == LocationManager.GPS_PROVIDER) lastGpsFixMs = System.currentTimeMillis()
        else if (System.currentTimeMillis() - lastGpsFixMs < 30_000) return@LocationListener
        viewModel.updateCurrentLocation(LatLng(loc.latitude, loc.longitude))
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            startLocationUpdates()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        checkAndRequestPermissions()

        setContent {
            CellTowerLocatorTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = "main") {
                    composable("main") {
                        MainScreen(
                            navController = navController,
                            viewModel = viewModel,
                            currentLocation = viewModel.currentLocation,
                            autoSaveCountdown = viewModel.autoSaveCountdown,
                            onSaveLocation = { viewModel.saveDataPoint(this@MainActivity, DataPointType.LOCATION_SAMPLE) },
                            isAutoSaving = viewModel.autoSaveJob?.isActive == true,
                            onToggleAutoSave = { viewModel.toggleAutoSave(this@MainActivity) },
                            onClearData = { viewModel.clearData() }
                        )
                    }
                    composable("results") {
                        ResultsScreen(navController, viewModel)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startLocationUpdates()
        }
    }

    override fun onPause() {
        super.onPause()
        stopLocationUpdates()
    }

    @SuppressLint("MissingPermission") // checked at the top of the function
    private fun startLocationUpdates() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        // Listen to GPS and, when the phone has it, network location. Every 10 s, like before.
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { it in locationManager.allProviders }
        if (providers.isEmpty()) {
            Toast.makeText(this, "No location provider on this phone.", Toast.LENGTH_LONG).show()
            return
        }
        stopLocationUpdates() // avoid double registration on resume
        for (provider in providers) {
            if (viewModel.currentLocation == null) {
                locationManager.getLastKnownLocation(provider)?.let { locationListener.onLocationChanged(it) }
            }
            locationManager.requestLocationUpdates(provider, 10_000L, 0f, locationListener, Looper.getMainLooper())
        }
    }

    private fun stopLocationUpdates() {
        locationManager.removeUpdates(locationListener)
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.READ_PHONE_STATE)
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            startLocationUpdates()
        }
    }
}

private fun lteCi(p: DataPoint): Long? =
    Regex("""LTE CI: (\d+)""").find(p.cellId)?.groupValues?.get(1)?.toLongOrNull()
        ?.takeIf { it in 0..268435455L }

private fun toSample(p: DataPoint, ci: Long) = sampleFromRaw(
    lat = p.location.latitude, lng = p.location.longitude, ci = ci, raw = p.rawCellInfo
)

/** Sends the calculated tower position and its cell info. The sample points are NOT sent. */
private suspend fun sendTower(estimate: LatLng, points: List<DataPoint>, hashKey: String): String {
    val samples = points.map { p ->
        val ci = lteCi(p) ?: return "Only LTE cells can be sent (this point is: ${p.cellId})"
        toSample(p, ci)
    }
    if (samples.map { it.ci }.distinct().size != 1) return "Selected points are from different cells"
    val error = TowerUploader.uploadTower(
        estimate = GeoPoint(estimate.latitude, estimate.longitude),
        cell = samples.first(),
        hashKey = hashKey,
        method = CALC_METHOD
    )
    return error ?: SENT_OK
}

/** Sends every saved waypoint, ticked or not. No HashKey, no timestamp. */
private suspend fun sendWaypoints(points: List<DataPoint>): String {
    val samples = points.mapNotNull { p -> lteCi(p)?.let { toSample(p, it) } }
    if (samples.isEmpty()) return "No LTE waypoints to send"
    val error = TowerUploader.uploadWaypoints(samples)
    val skipped = points.size - samples.size
    return error ?: ("Sent ${samples.size} waypoint(s)" + if (skipped > 0) " ($skipped non-LTE skipped)" else "")
}

/** A full-width button in one of the two button columns. */
@Composable
private fun RowScope.PanelButton(
    text: String,
    color: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.weight(1f).height(48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)
    ) { Text(text) }
}

@Composable
fun MainScreen(
    navController: NavController,
    viewModel: MainViewModel,
    currentLocation: LatLng?,
    autoSaveCountdown: Int,
    onSaveLocation: () -> Unit,
    isAutoSaving: Boolean,
    onToggleAutoSave: () -> Unit,
    onClearData: () -> Unit
) {
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(currentLocation ?: LatLng(1.35, 103.87), 15f)
    }

    // Center on the user once, on the first location fix. After that the map stays where the
    // user puts it (so tapping waypoints isn't interrupted); the my-location button re-centers.
    var hasCentered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(currentLocation) {
        if (!hasCentered && currentLocation != null) {
            cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(currentLocation, 15f))
            hasCentered = true
        }
    }

    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val hashKey = remember { HashKey.get(context) }
    var isSendingWp by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var sendStatus by remember { mutableStateOf<String?>(null) }
    var lastSentKey by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    // "Send to Server" is only enabled when a calculated position exists, 3 or 4 points are
    // selected, and this exact result hasn't already been sent.
    val calculated = viewModel.calculatedTowerLocation
    val selectionKey = "${calculated?.latitude},${calculated?.longitude}|" +
        viewModel.selectedDataPoints.joinToString(",") { it.timestamp.toString() }
    val canSend = calculated != null &&
        viewModel.selectedDataPoints.size in 3..MAX_SELECTED &&
        !isSending &&
        selectionKey != lastSentKey

    // Clear an old status message when the selection or calculated position changes.
    LaunchedEffect(selectionKey) {
        if (!isSending) sendStatus = null
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all data?") },
            text = { Text("This deletes all ${viewModel.dataPoints.size} saved waypoints and the calculated tower from this phone. Anything already sent to the server is not affected.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    sendStatus = null
                    onClearData()
                }) { Text("Clear", color = ButtonRed) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GoogleMap(
                modifier = Modifier.weight(1f),
                cameraPositionState = cameraPositionState,
                properties = MapProperties(isMyLocationEnabled = true)
            ) {
                viewModel.dataPoints.forEach { dataPoint ->
                    key(dataPoint) {
                        val isSelected = viewModel.selectedDataPoints.contains(dataPoint)

                        // Signal ring: blue when not selected, green when selected.
                        ringRadiusMeters(dataPoint.signalStrength)?.let { radius ->
                            Circle(
                                center = dataPoint.location,
                                radius = radius,
                                strokeColor = if (isSelected) RingGreen else RingBlue,
                                strokeWidth = 4f,
                                fillColor = Color.Transparent
                            )
                        }

                        val hue = when {
                            isSelected -> BitmapDescriptorFactory.HUE_GREEN
                            dataPoint.pointType == DataPointType.CONFIRMED_TOWER -> BitmapDescriptorFactory.HUE_YELLOW
                            else -> BitmapDescriptorFactory.HUE_RED
                        }
                        val markerState = rememberMarkerState(position = dataPoint.location)
                        Marker(
                            state = markerState,
                            icon = BitmapDescriptorFactory.defaultMarker(hue),
                            onClick = {
                                // Tap toggles selection (red <-> green). No tower is calculated here.
                                viewModel.toggleDataPointSelection(dataPoint)
                                val nowSelected = viewModel.selectedDataPoints.contains(dataPoint)
                                sendStatus = "${dataPoint.cellId} · ${dataPoint.signalStrength} dBm · " +
                                    (if (nowSelected) "selected" else "deselected") +
                                    " (${viewModel.selectedDataPoints.size}/$MAX_SELECTED)"
                                true // consume the tap: no info window, no camera jump
                            }
                        )
                    }
                }

                // Calculated tower location: orange pin.
                calculated?.let { calculatedLoc ->
                    Marker(
                        state = rememberMarkerState(key = calculatedLoc.toString(), position = calculatedLoc),
                        title = "Calculated Tower Location",
                        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE)
                    )
                }

                // Other possible position when the waypoints are in a line: purple pin.
                viewModel.calculatedMirrorLocation?.let { mirrorLoc ->
                    Marker(
                        state = rememberMarkerState(key = mirrorLoc.toString(), position = mirrorLoc),
                        title = "Other possible position",
                        snippet = "Waypoints are in a line; add one off the line to decide",
                        icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_VIOLET)
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                val rowMod = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                val gap = Arrangement.spacedBy(12.dp)

                Row(modifier = rowMod, horizontalArrangement = gap) {
                    PanelButton(
                        text = if (isSendingWp) "Sending..." else "Send Waypoints",
                        color = ButtonBlue,
                        enabled = !isSendingWp && viewModel.dataPoints.isNotEmpty()
                    ) {
                        val pts = viewModel.dataPoints.toList()
                        isSendingWp = true
                        sendStatus = "Sending waypoints..."
                        scope.launch {
                            sendStatus = sendWaypoints(pts)
                            isSendingWp = false
                        }
                    }
                    PanelButton(text = "Save Location", color = ButtonBlue, onClick = onSaveLocation)
                }
                Row(modifier = rowMod, horizontalArrangement = gap) {
                    PanelButton(
                        text = if (isSending) "Sending..." else "Send to Server",
                        color = ButtonBlue,
                        enabled = canSend
                    ) {
                        val estimate = viewModel.calculatedTowerLocation
                        if (estimate != null) {
                            val points = viewModel.selectedDataPoints.toList()
                            isSending = true
                            sendStatus = "Sending..."
                            scope.launch {
                                val result = sendTower(estimate, points, hashKey)
                                sendStatus = result
                                if (result == SENT_OK) lastSentKey = selectionKey
                                isSending = false
                            }
                        }
                    }
                    PanelButton(
                        text = if (isAutoSaving) "Stop Auto Save" else "Start Auto Save",
                        color = ButtonBlue,
                        onClick = onToggleAutoSave
                    )
                }
                Row(modifier = rowMod, horizontalArrangement = gap) {
                    PanelButton(
                        text = "Clear Data",
                        color = ButtonRed,
                        enabled = viewModel.dataPoints.isNotEmpty()
                    ) { showClearConfirm = true }
                    PanelButton(text = "Show Results", color = ButtonGreen) {
                        navController.navigate("results")
                    }
                }

                if (isAutoSaving) {
                    Text(
                        "Next save in: $autoSaveCountdown seconds",
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                    )
                }
                sendStatus?.let {
                    Text(it, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
                }
                Text(
                    "HashKey: $hashKey (tap to copy)",
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 8.dp)
                        .clickable {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("HashKey", hashKey))
                            Toast.makeText(context, "HashKey copied", Toast.LENGTH_SHORT).show()
                        }
                )
            }
        }
    }
}
