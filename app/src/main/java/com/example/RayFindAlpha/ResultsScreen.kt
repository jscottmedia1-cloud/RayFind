package com.example.RayFindAlpha

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ResultsScreen(navController: NavController, viewModel: MainViewModel) {
    val context = LocalContext.current
    val selectedCount = viewModel.selectedDataPoints.size
    val mixedCells = viewModel.selectionHasMixedCells
    val canCalculate = selectedCount in 3..MAX_SELECTED && !mixedCells

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { navController.popBackStack() },
                colors = ButtonDefaults.buttonColors(containerColor = ButtonBlue, contentColor = Color.White)
            ) {
                Text("Back to Map")
            }
            Spacer(modifier = Modifier.weight(1f))
            Button(
                enabled = canCalculate,
                onClick = {
                    viewModel.performTrilateration(context)
                    navController.popBackStack() // Go back to map to show result
                },
                colors = ButtonDefaults.buttonColors(containerColor = ButtonBlue, contentColor = Color.White)
            ) {
                Text("Calculate Tower Location")
            }
        }

        // Selection status line under the buttons.
        val status = when {
            mixedCells -> "Selected points are on different cells. Pick points from one cell."
            selectedCount < 3 -> "Selected $selectedCount/$MAX_SELECTED. Pick 3 or 4 points."
            else -> "Selected $selectedCount/$MAX_SELECTED. Ready to calculate."
        }
        Text(
            status,
            color = if (mixedCells) ButtonRed else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp)
        )

        LazyColumn(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
            item {
                Text("Recorded Data Points", style = MaterialTheme.typography.headlineMedium)
            }
            items(viewModel.dataPoints) { dataPoint ->
                var expanded by remember { mutableStateOf(false) }
                val isSelected = viewModel.selectedDataPoints.contains(dataPoint)

                Column(modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded } // Toggle details on tap
                    .padding(vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = isSelected,
                            // Ticking a 5th point unticks the oldest one.
                            onCheckedChange = { viewModel.toggleDataPointSelection(dataPoint) },
                            colors = CheckboxDefaults.colors(checkedColor = ButtonGreen)
                        )
                        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(dataPoint.timestamp))
                        val signal = if (ringRadiusMeters(dataPoint.signalStrength) != null)
                            "${dataPoint.signalStrength} dBm" else "no signal value"
                        Column {
                            Text(
                                dataPoint.cellId,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text("$time  ·  $signal", style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    AnimatedVisibility(visible = expanded) {
                        Column(modifier = Modifier.padding(start = 48.dp)) {
                            Text("Type: ${dataPoint.pointType.name.replace("_", " ")}")
                            Text(
                                "Full Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(dataPoint.timestamp))}"
                            )
                            Text("Location: Lat ${dataPoint.location.latitude}, Lng ${dataPoint.location.longitude}")
                            Text("Raw Cell Info: ${dataPoint.rawCellInfo}")
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }
}
