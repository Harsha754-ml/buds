package com.harsha.buds.labs.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.ScatterPlot
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.ui.graphics.vector.ImageVector
import com.harsha.buds.labs.core.LabCategory

fun LabCategory.icon(): ImageVector = when (this) {
    LabCategory.DSP -> Icons.Rounded.GraphicEq
    LabCategory.SHADER -> Icons.Rounded.AutoAwesome
    LabCategory.PROCEDURAL -> Icons.Rounded.Terrain
    LabCategory.WIRELESS -> Icons.Rounded.WifiTethering
    LabCategory.SPATIAL -> Icons.Rounded.Navigation
    LabCategory.GAUSSIAN -> Icons.Rounded.ScatterPlot
    LabCategory.ACOUSTICS -> Icons.Rounded.RecordVoiceOver
    LabCategory.SENSORS -> Icons.Rounded.Sensors
    LabCategory.VISION -> Icons.Rounded.CameraAlt
    LabCategory.AI -> Icons.Rounded.Memory
}
