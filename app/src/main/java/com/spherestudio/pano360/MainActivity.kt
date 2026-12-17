package com.spherestudio.pano360

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.spherestudio.pano360.ui.AppDestination
import com.spherestudio.pano360.ui.CaptureScreen
import com.spherestudio.pano360.ui.PanoViewModel
import com.spherestudio.pano360.ui.SphereForgeTheme
import com.spherestudio.pano360.ui.SphereViewerScreen
import com.spherestudio.pano360.ui.StitchExportScreen
import com.spherestudio.pano360.ui.StudioSurface

class MainActivity : ComponentActivity() {

    private val viewModel: PanoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        display?.let { viewModel.updateDisplayRotation(it.rotation) }

        setContent {
            SphereForgeTheme {
                val destination by viewModel.destination.collectAsState()

                Scaffold(
                    bottomBar = {
                        NavigationBar(containerColor = StudioSurface) {
                            NavigationBarItem(
                                selected = destination == AppDestination.CAPTURE,
                                onClick = { viewModel.navigateTo(AppDestination.CAPTURE) },
                                icon = { Icon(Icons.Default.CameraAlt, contentDescription = "Capture") },
                                label = { Text("Capture") }
                            )
                            NavigationBarItem(
                                selected = destination == AppDestination.STITCH,
                                onClick = { viewModel.navigateTo(AppDestination.STITCH) },
                                icon = { Icon(Icons.Default.Layers, contentDescription = "Stitch") },
                                label = { Text("Stitch") }
                            )
                            NavigationBarItem(
                                selected = destination == AppDestination.VIEWER,
                                onClick = { viewModel.navigateTo(AppDestination.VIEWER) },
                                icon = { Icon(Icons.Default.Public, contentDescription = "360 Viewer") },
                                label = { Text("360° View") }
                            )
                        }
                    }
                ) { innerPadding ->
                    when (destination) {
                        AppDestination.CAPTURE -> CaptureScreen(
                            viewModel = viewModel,
                            modifier = Modifier.padding(innerPadding)
                        )
                        AppDestination.STITCH -> StitchExportScreen(
                            viewModel = viewModel,
                            modifier = Modifier.padding(innerPadding)
                        )
                        AppDestination.VIEWER -> SphereViewerScreen(
                            viewModel = viewModel,
                            modifier = Modifier.padding(innerPadding)
                        )
                    }
                }
            }
        }
    }
}
