package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.PlayerEntity
import com.example.sync.HostState

/** Bilah status meja multi-HP di HP bankir: siapa saja yang tersambung & pemain yang mereka pilih. */
@Composable
fun HostTableBanner(
    state: HostState,
    players: List<PlayerEntity>,
    onReleaseClaim: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isOpen && !state.isOpening) return
    var expanded by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("host_table_banner")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = state.isOpen) { expanded = !expanded }
            ) {
                if (state.isOpening) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.WifiTethering, contentDescription = null)
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.isOpening) "Membuka meja…" else state.tableName ?: "Meja terbuka",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (state.isOpen) {
                        Text(
                            text = "${state.remoteDevices.size} HP pemain lain tersambung",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                if (state.isOpen) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Sembunyikan daftar HP" else "Tampilkan daftar HP"
                    )
                }
            }

            AnimatedVisibility(visible = expanded && state.isOpen) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                    if (state.remoteDevices.isEmpty()) {
                        Text(
                            text = "Belum ada HP. Minta pemain membuka aplikasi lalu pilih \"Gabung ke Meja Bankir\".",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    state.remoteDevices.forEach { device ->
                        val player = players.firstOrNull { it.id == device.playerId }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.deviceName.ifBlank { "HP pemain" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = buildString {
                                        append(player?.let { "Sebagai ${it.name}" } ?: "Belum memilih pemain")
                                        if (device.authDigits.isNotBlank()) append(" · Kode ${device.authDigits}")
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (player != null) {
                                TextButton(onClick = { onReleaseClaim(player.id) }) { Text("Lepas") }
                            }
                        }
                    }
                }
            }
        }
    }
}
