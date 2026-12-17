package com.spherestudio.pano360.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spherestudio.pano360.stitching.StitchState

@Composable
fun StitchExportScreen(
    viewModel: PanoViewModel,
    modifier: Modifier = Modifier
) {
    val stitchState by viewModel.stitchState.collectAsState()
    val frames by viewModel.capturedFrames.collectAsState()
    val xmpPreview by viewModel.xmpPreview.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioBackground)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Equirectangular Stitching & GPano Export",
            color = StudioTextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "${frames.size} session frames ready for 2:1 spherical projection and GPano XMP tagging.",
            color = StudioTextSecondary,
            fontSize = 14.sp
        )

        when (val state = stitchState) {
            StitchState.Idle -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { viewModel.startStitching(4096) },
                        enabled = frames.size >= 3
                    ) {
                        Text("Stitch 4096×2048")
                    }
                    OutlinedButton(
                        onClick = { viewModel.startStitching(2048) },
                        enabled = frames.size >= 3
                    ) {
                        Text("Fast 2048×1024")
                    }
                }
                if (frames.size < 3) {
                    Text(
                        text = "Capture at least 3 overlapping frames in the Capture screen before stitching.",
                        color = StudioAmber,
                        fontSize = 13.sp
                    )
                }
            }

            is StitchState.Running -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StudioSurface, RoundedCornerShape(12.dp))
                        .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = state.stage,
                        color = StudioTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = StudioAmber,
                        trackColor = StudioBorder
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${(state.progress * 100).toInt()}%",
                            color = StudioTextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                        OutlinedButton(onClick = { viewModel.cancelStitching() }) {
                            Text("Cancel")
                        }
                    }
                }
            }

            is StitchState.Success -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StudioSurface, RoundedCornerShape(12.dp))
                        .border(1.dp, StudioBorder, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Panorama Stitched (${state.widthPx}×${state.heightPx})",
                        color = StudioEmerald,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Saved with GPano equirectangular XMP metadata: ${state.outputFile.name}",
                        color = StudioTextSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = { viewModel.navigateTo(AppDestination.VIEWER) }) {
                        Text("Open in 360° Sphere Viewer")
                    }
                }

                if (xmpPreview.isNotBlank()) {
                    Text(
                        text = "Embedded GPano XMP Packet",
                        color = StudioTextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = xmpPreview,
                        color = StudioTextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(StudioSurface, RoundedCornerShape(10.dp))
                            .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    )
                }
            }

            is StitchState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StudioSurface, RoundedCornerShape(12.dp))
                        .border(1.dp, StudioError, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(text = "Stitching Failed", color = StudioError, fontWeight = FontWeight.SemiBold)
                    Text(text = state.message, color = StudioTextSecondary, fontSize = 13.sp)
                    Button(onClick = { viewModel.startStitching(2048) }) {
                        Text("Retry at 2048×1024")
                    }
                }
            }

            StitchState.Cancelled -> {
                Text(text = "Stitching was cancelled.", color = StudioTextSecondary)
                Button(onClick = { viewModel.startStitching(4096) }) {
                    Text("Restart Stitch")
                }
            }
        }
    }
}
