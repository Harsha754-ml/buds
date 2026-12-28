package com.harsha.buds.labs.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.harsha.buds.bluetooth.BluetoothEngineState
import com.harsha.buds.labs.core.CapabilityRegistry
import com.harsha.buds.labs.core.LabCategory
import com.harsha.buds.labs.ui.screens.AcousticsLabScreen
import com.harsha.buds.labs.ui.screens.AiLabScreen
import com.harsha.buds.labs.ui.screens.DspLabScreen
import com.harsha.buds.labs.ui.screens.GaussianSplattingLabScreen
import com.harsha.buds.labs.ui.screens.ProceduralLabScreen
import com.harsha.buds.labs.ui.screens.SensorLabScreen
import com.harsha.buds.labs.ui.screens.ShaderLabScreen
import com.harsha.buds.labs.ui.screens.SpatialLabScreen
import com.harsha.buds.labs.ui.screens.VisionLabScreen
import com.harsha.buds.labs.ui.screens.WirelessLabScreen

/**
 * Independent navigation host inside the Buds Labs tab.
 * Routes lazily to each Lab so zero hardware resources initialize while on the directory.
 */
@Composable
fun LabsHost(
    btState: BluetoothEngineState,
    redactByDefault: Boolean,
    favoriteExperimentIds: Set<String>,
    onToggleFavoriteExperiment: (String) -> Unit,
    onStartProbe: (Boolean) -> Unit,
    onCancelProbe: () -> Unit,
    onFetchUuids: () -> Unit,
    onClearLogs: () -> Unit,
    onExportJson: (Boolean) -> String,
    onExportText: (Boolean) -> String,
    onRequestBtPermissions: () -> Unit,
    initialCategory: LabCategory? = null
) {
    val context = LocalContext.current
    val capabilities = remember { CapabilityRegistry.probe(context) }

    var activeCategoryName by rememberSaveable(initialCategory) { mutableStateOf(initialCategory?.name) }
    var activeExperimentId by rememberSaveable { mutableStateOf<String?>(null) }

    val goBack: () -> Unit = {
        activeCategoryName = null
        activeExperimentId = null
    }

    val activeCategory = activeCategoryName?.let { name -> LabCategory.entries.firstOrNull { it.name == name } }

    when (activeCategory) {
        null -> LabsDirectoryScreen(
            capabilities = capabilities,
            favoriteExperimentIds = favoriteExperimentIds,
            onOpenCategory = { cat ->
                activeExperimentId = null
                activeCategoryName = cat.name
            },
            onOpenExperiment = { exp ->
                activeExperimentId = exp.id
                activeCategoryName = exp.category.name
            }
        )

        LabCategory.DSP -> DspLabScreen(activeExperimentId, favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.SHADER -> ShaderLabScreen(favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.PROCEDURAL -> ProceduralLabScreen(activeExperimentId, favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.WIRELESS -> WirelessLabScreen(
            initialExperimentId = activeExperimentId,
            btState = btState,
            redactByDefault = redactByDefault,
            onStartProbe = onStartProbe,
            onCancelProbe = onCancelProbe,
            onFetchUuids = onFetchUuids,
            onClearLogs = onClearLogs,
            onExportJson = onExportJson,
            onExportText = onExportText,
            onRequestBtPermissions = onRequestBtPermissions,
            favoriteIds = favoriteExperimentIds,
            onToggleFavorite = onToggleFavoriteExperiment,
            onBack = goBack
        )
        LabCategory.SPATIAL -> SpatialLabScreen(activeExperimentId, favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.GAUSSIAN -> GaussianSplattingLabScreen(activeExperimentId, favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.ACOUSTICS -> AcousticsLabScreen(activeExperimentId, favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.SENSORS -> SensorLabScreen(favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.VISION -> VisionLabScreen(favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
        LabCategory.AI -> AiLabScreen(favoriteExperimentIds, onToggleFavoriteExperiment, goBack)
    }
}
