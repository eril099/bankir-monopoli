package com.example.service

import com.example.sync.ClientPhase
import com.example.sync.ClientState
import com.example.sync.HostState
import com.example.ui.components.formatDollar

/** Fase klien yang berarti HP ini sedang memakai meja (service perlu tetap hidup). */
val ACTIVE_CLIENT_PHASES = setOf(
    ClientPhase.CONNECTING,
    ClientPhase.CHOOSING_PLAYER,
    ClientPhase.PLAYING,
    ClientPhase.RECONNECTING
)

fun isTableInUse(host: HostState, client: ClientState): Boolean =
    host.isOpen || host.isOpening || client.phase in ACTIVE_CLIENT_PHASES

/** Judul & isi notifikasi tetap selama meja dipakai. */
data class OngoingText(val title: String, val body: String)

fun ongoingNotificationText(host: HostState, client: ClientState): OngoingText {
    if (host.isOpen || host.isOpening) {
        val parts = buildList {
            add("${host.remoteDevices.size} HP pemain lain tersambung")
            if (host.pendingApprovals.isNotEmpty()) add("${host.pendingApprovals.size} permintaan menunggu")
            if (host.openBills.isNotEmpty()) add("${host.openBills.size} tagihan terbuka")
        }
        return OngoingText(
            title = if (host.isOpening) "Membuka meja…" else "${host.tableName ?: "Meja"} terbuka",
            body = parts.joinToString(" · ")
        )
    }
    val table = client.tableName ?: "meja bankir"
    val me = client.snapshot?.players?.firstOrNull { it.id == client.myPlayerId }
    return when (client.phase) {
        ClientPhase.RECONNECTING -> OngoingText("Menyambung ulang ke $table…", "Saldo terakhir tetap tersimpan")
        ClientPhase.PLAYING -> if (me != null) {
            OngoingText(
                "Tersambung ke $table",
                if (me.isBankrupt) "Sebagai ${me.name} · Bangkrut" else "Sebagai ${me.name} · Saldo ${formatDollar(me.balance)}"
            )
        } else {
            OngoingText("Tersambung ke $table", "Pilih pemain Anda")
        }
        else -> OngoingText("Tersambung ke $table", "Pilih pemain Anda")
    }
}
