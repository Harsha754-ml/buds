package com.harsha.buds.labs.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.DeviceCapabilitiesSnapshot
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentSpec
import com.harsha.buds.labs.core.LabCategory
import com.harsha.buds.labs.ui.components.icon
import com.harsha.buds.ui.theme.LocalBudsLabTokens

@Composable
fun LabsDirectoryScreen(
    capabilities: DeviceCapabilitiesSnapshot,
    favoriteExperimentIds: Set<String>,
    onOpenCategory: (LabCategory) -> Unit,
    onOpenExperiment: (ExperimentSpec) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalBudsLabTokens.current
    var query by remember { mutableStateOf("") }

    val matchingExperiments = remember(query) {
        if (query.isBlank()) emptyList() else ExperimentRegistry.search(query)
    }
    val favoriteExperiments = remember(favoriteExperimentIds) {
        ExperimentRegistry.ALL.filter { it.id in favoriteExperimentIds }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Minimal engineering header + capability summary
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Buds Labs", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Local-first audio, graphics, wireless, sensor & robotics instruments.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CapabilityStat("Sensors", "${capabilities.sensors.size}")
                    CapabilityStat("Cameras", "${capabilities.cameras.size}")
                    CapabilityStat("GPU", capabilities.glEsVersion)
                    CapabilityStat("RAM", "${capabilities.totalRamMb} MB")
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search experiments, DSP, shader, BLE, PLY…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (query.isNotBlank()) {
            if (matchingExperiments.isEmpty()) {
                item {
                    Text(
                        "No experiments matched \"$query\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(matchingExperiments, key = { it.id }) { exp ->
                    ExperimentRowCard(
                        spec = exp,
                        available = capabilities.hasAll(exp.requiredCapabilities),
                        isFavorite = exp.id in favoriteExperimentIds,
                        onClick = { onOpenExperiment(exp) }
                    )
                }
            }
        } else {
            if (favoriteExperiments.isNotEmpty()) {
                item {
                    Text("Pinned", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                items(favoriteExperiments, key = { "fav_${it.id}" }) { exp ->
                    ExperimentRowCard(
                        spec = exp,
                        available = capabilities.hasAll(exp.requiredCapabilities),
                        isFavorite = true,
                        onClick = { onOpenExperiment(exp) }
                    )
                }
            }

            item {
                Text("Laboratories", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            items(LabCategory.entries, key = { it.id }) { cat ->
                val exps = ExperimentRegistry.byCategory(cat)
                val avail = exps.count { capabilities.hasAll(it.requiredCapabilities) }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenCategory(cat) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                cat.icon(),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(9.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(cat.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                                Text(
                                    "$avail/${exps.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (avail == exps.size) tokens.statusSuccess else tokens.statusWarning
                                )
                            }
                            Text(
                                cat.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun CapabilityStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"
            )
        )
    }
}

@Composable
private fun ExperimentRowCard(
    spec: ExperimentSpec,
    available: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalBudsLabTokens.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(spec.title, style = MaterialTheme.typography.titleMedium)
                    if (isFavorite) {
                        Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    "${spec.category.shortTitle} · ${spec.classification.label}" + if (!available) " · Missing HW" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (available) MaterialTheme.colorScheme.onSurfaceVariant else tokens.statusWarning
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}
