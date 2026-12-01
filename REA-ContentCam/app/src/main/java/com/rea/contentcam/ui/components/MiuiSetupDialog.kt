package com.rea.contentcam.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rea.contentcam.miui.MiuiCompatibilityHelper

@Composable
fun MiuiSetupDialog(
    isBatteryIgnored: Boolean,
    onDismiss: () -> Unit,
    onRefreshStatus: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Xiaomi Mi 11i / MIUI Setup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "MIUI aggressively kills background camera services and dual-encoder threads unless exempted:"
                )
                Text(
                    if (isBatteryIgnored) {
                        "1. Battery Saver: Exempted (No restrictions)"
                    } else {
                        "1. Battery Saver: Restricted — tap below to set 'No restrictions'"
                    }
                )
                Button(
                    onClick = {
                        MiuiCompatibilityHelper.requestIgnoreBatteryOptimizations(context)
                        onRefreshStatus()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Disable Battery Optimization")
                }

                Spacer(Modifier.height(4.dp))
                Text("2. Enable MIUI Autostart so foreground recording never drops when screen locks:")
                OutlinedButton(
                    onClick = { MiuiCompatibilityHelper.openMiuiAutostartSettings(context) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open MIUI Autostart / App Info")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}
