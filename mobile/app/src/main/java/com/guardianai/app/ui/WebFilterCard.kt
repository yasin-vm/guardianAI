package com.guardianai.app.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.guardianai.app.data.DnsFilterPolicy
import com.guardianai.app.sync.LocalDnsFilterVpnService
import com.guardianai.app.ui.theme.GuardianCard

@Composable
fun WebFilterCard() {
    val context = LocalContext.current
    val isRunning by LocalDnsFilterVpnService.isRunning.collectAsState()
    val blockedToday = remember(isRunning) { DnsFilterPolicy.getBlockedCountToday(context) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val startIntent = Intent(context, LocalDnsFilterVpnService::class.java)
                .setAction(LocalDnsFilterVpnService.ACTION_START)
            ContextCompat.startForegroundService(context, startIntent)
        }
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "Safe Web & YouTube Filter",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "Blocks adult & gambling sites on-device. Zero browsing history uploaded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = isRunning,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val prepareIntent = VpnService.prepare(context)
                            if (prepareIntent != null) {
                                vpnPermissionLauncher.launch(prepareIntent)
                            } else {
                                val startIntent = Intent(context, LocalDnsFilterVpnService::class.java)
                                    .setAction(LocalDnsFilterVpnService.ACTION_START)
                                ContextCompat.startForegroundService(context, startIntent)
                            }
                        } else {
                            val stopIntent = Intent(context, LocalDnsFilterVpnService::class.java)
                                .setAction(LocalDnsFilterVpnService.ACTION_STOP)
                            context.startService(stopIntent)
                        }
                    },
                )
            }
            Text(
                text = if (isRunning) {
                    "Active · Blocked today: $blockedToday"
                } else {
                    "Off · Blocked today: $blockedToday"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
