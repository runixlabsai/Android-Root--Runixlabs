package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TabS9OptimizationEntity
import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import com.example.ui.components.PageHeader
import com.example.ui.components.SoftCard
import com.example.ui.theme.AccentIceBlue
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.CodeGreen
import com.example.ui.theme.DarkAccentText
import com.example.ui.theme.MintGreen
import com.example.ui.theme.SafetyAmber
import com.example.ui.theme.TerminalConsoleBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DeXOptimizerScreen(
    optimizations: List<TabS9OptimizationEntity>,
    deviceProfile: DeviceProfile?,
    tuningPlan: AdaptiveTuningPlan?,
    hasSnapshot: Boolean,
    onCaptureSnapshot: () -> Unit,
    onRollbackSnapshot: () -> Unit,
    onToggleOptimization: (TabS9OptimizationEntity) -> Unit,
    onCopyCommand: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedKey by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PageHeader(
                title = "Tune",
                subtitle = tuningPlan?.let {
                    "${optimizations.count { o -> o.isApplied }}/${optimizations.size} active • ${it.profileName}"
                } ?: "Device governor tweaks",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = onCaptureSnapshot,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("capture_snapshot_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save", color = AccentIceBlue, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = onRollbackSnapshot,
                            enabled = hasSnapshot,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("rollback_snapshot_button")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Undo",
                                color = if (hasSnapshot) SafetyAmber else TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            )
        }

        deviceProfile?.oemProfile?.backgroundNote?.let { note ->
            item {
                SoftCard(containerColor = CardSurfaceElevated) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = SafetyAmber, modifier = Modifier.size(18.dp))
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        items(optimizations, key = { it.key }) { opt ->
            val isExpanded = expandedKey == opt.key
            SoftCard(
                modifier = Modifier.clickable {
                    expandedKey = if (isExpanded) null else opt.key
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = opt.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = opt.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = opt.isApplied,
                        onCheckedChange = { onToggleOptimization(opt) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = DarkAccentText,
                            checkedTrackColor = MintGreen
                        ),
                        modifier = Modifier.testTag("toggle_opt_${opt.key}")
                    )
                }

                AnimatedVisibility(visible = isExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(TerminalConsoleBg)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = opt.adbCommand,
                                color = CodeGreen,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        OutlinedButton(
                            onClick = { onCopyCommand(opt.title, opt.adbCommand) },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("copy_opt_${opt.key}")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy Command", color = TextPrimary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}
