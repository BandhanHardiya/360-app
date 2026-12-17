package com.spherestudio.pano360.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.spherestudio.pano360.viewer.SphereViewerGlSurfaceView

@Composable
fun SphereViewerScreen(
    viewModel: PanoViewModel,
    modifier: Modifier = Modifier
) {
    val bitmap by viewModel.viewerBitmap.collectAsState()
    val orientation by viewModel.orientation.collectAsState()
    var gyroActive by remember { mutableStateOf(false) }
    var glViewRef by remember { mutableStateOf<SphereViewerGlSurfaceView?>(null) }

    LaunchedEffect(orientation, gyroActive) {
        glViewRef?.let { view ->
            view.gyroEnabled = gyroActive
            if (gyroActive) {
                view.updateGyroOrientation(orientation.yawDeg, orientation.pitchDeg)
            }
        }
    }

    LaunchedEffect(bitmap) {
        bitmap?.let { bmp -> glViewRef?.loadPanorama(bmp) }
    }

    Box(modifier = modifier.fillMaxSize().background(StudioBackground)) {
        if (bitmap == null) {
            Text(
                text = "Stitch a capture session first to inspect the 360° sphere.",
                color = StudioTextSecondary,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            )
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SphereViewerGlSurfaceView(ctx).also { glView ->
                        glViewRef = glView
                        bitmap?.let { glView.loadPanorama(it) }
                    }
                }
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(onClick = { gyroActive = !gyroActive }) {
                Text(if (gyroActive) "Gyro Look: On" else "Gyro Look: Off")
            }
            Button(onClick = { glViewRef?.resetCamera() }) {
                Text("Reset View")
            }
        }
    }
}
