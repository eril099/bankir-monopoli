package com.example.sync

import com.example.data.model.GameCommand
import com.example.data.model.GameSnapshot
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Protokol antara HP bankir (host) dan HP pemain (klien).
 *
 * Alurnya:
 * 1. Klien → [ClientMessage.Hello]; host → [HostMessage.Welcome] + [HostMessage.SnapshotUpdate]
 *    (+ [HostMessage.ClaimResult] bila HP ini sebelumnya sudah mengklaim pemain).
 * 2. Klien → [ClientMessage.ClaimPlayer] ("saya Budi"); host → [HostMessage.ClaimResult].
 * 3. Klien → [ClientMessage.SendCommand]; host memeriksa [CommandPolicy], lalu membalas
 *    [HostMessage.CommandResponse]. Perintah yang perlu persetujuan dibalas PENDING_APPROVAL, lalu
 *    jawaban akhir menyusul (requestId sama) setelah bankir menyetujui/menolak.
 * 4. Tagihan: klien → [ClientMessage.SendBill]; pemain yang ditagih → [ClientMessage.RespondBill].
 *    Hasilnya diberitahukan lewat [HostMessage.Notice].
 *
 * Setiap state berubah, host mengirim [HostMessage.SnapshotUpdate] ke semua klien, termasuk antrean
 * persetujuan & tagihan terbuka — sehingga HP yang tersambung ulang otomatis sinkron lagi.
 */
const val PROTOCOL_VERSION = 2

/** Permintaan uang masuk dari HP pemain yang menunggu persetujuan bankir. */
@Serializable
data class ApprovalRequest(
    /** Sama dengan requestId dari [ClientMessage.SendCommand]. */
    val id: String,
    val playerId: Long,
    val command: GameCommand
)

/** Tagihan dari satu pemain ke pemain lain (mis. sewa), dibayar lewat transfer saat disetujui. */
@Serializable
data class Bill(
    val id: String,
    /** Penagih (penerima uang). */
    val fromPlayerId: Long,
    /** Yang ditagih (pembayar). */
    val toPlayerId: Long,
    val amount: Int,
    val note: String = ""
)

@Serializable
sealed interface ClientMessage {

    /**
     * @param deviceId id acak yang tetap untuk HP ini (disimpan di perangkat), agar saat tersambung
     * ulang host mengenali HP yang sama dan mengembalikan pemain yang sudah diklaim.
     */
    @Serializable
    @SerialName("hello")
    data class Hello(
        val protocolVersion: Int,
        val deviceId: String,
        val deviceName: String
    ) : ClientMessage

    @Serializable
    @SerialName("claim_player")
    data class ClaimPlayer(val playerId: Long) : ClientMessage

    /** @param requestId id unik buatan klien untuk mencocokkan [HostMessage.CommandResponse]. */
    @Serializable
    @SerialName("command")
    data class SendCommand(
        val requestId: String,
        val command: GameCommand
    ) : ClientMessage

    /** Batalkan permintaan yang masih menunggu persetujuan bankir. */
    @Serializable
    @SerialName("cancel_request")
    data class CancelRequest(val requestId: String) : ClientMessage

    /** Tagih pemain lain. @param billId id unik buatan klien. */
    @Serializable
    @SerialName("send_bill")
    data class SendBill(
        val billId: String,
        val toPlayerId: Long,
        val amount: Int,
        val note: String = ""
    ) : ClientMessage

    /** Jawaban pemain yang ditagih: bayar (true) atau tolak (false). */
    @Serializable
    @SerialName("respond_bill")
    data class RespondBill(val billId: String, val pay: Boolean) : ClientMessage

    /** Penagih membatalkan tagihannya. */
    @Serializable
    @SerialName("cancel_bill")
    data class CancelBill(val billId: String) : ClientMessage
}

@Serializable
sealed interface HostMessage {

    /** @param accepted false bila versi protokol tidak cocok (aplikasi perlu diperbarui). */
    @Serializable
    @SerialName("welcome")
    data class Welcome(
        val protocolVersion: Int,
        val accepted: Boolean,
        val reason: String? = null
    ) : HostMessage

    @Serializable
    @SerialName("claim_result")
    data class ClaimResult(
        val playerId: Long,
        val accepted: Boolean,
        val reason: String? = null
    ) : HostMessage

    /**
     * @param revision naik setiap kali host mengirim state baru; klien mengabaikan revisi yang lebih
     * lama (pesan besar bisa tiba tidak berurutan).
     * @param snapshot null bila bankir belum memulai permainan.
     */
    @Serializable
    @SerialName("snapshot")
    data class SnapshotUpdate(
        val revision: Long,
        val snapshot: GameSnapshot?,
        /** Pemain yang sudah diklaim HP lain, agar tidak dipilih dua kali. */
        val claimedPlayerIds: List<Long> = emptyList(),
        val pendingApprovals: List<ApprovalRequest> = emptyList(),
        val openBills: List<Bill> = emptyList()
    ) : HostMessage

    /** Pemberitahuan singkat untuk HP ini (tagihan dibayar/ditolak, dsb.). */
    @Serializable
    @SerialName("notice")
    data class Notice(val message: String, val success: Boolean = true) : HostMessage

    /** Bankir melepas pemain yang diklaim HP ini (mis. salah pilih); klien harus memilih ulang. */
    @Serializable
    @SerialName("claim_revoked")
    data class ClaimRevoked(val reason: String) : HostMessage

    @Serializable
    @SerialName("command_response")
    data class CommandResponse(
        val requestId: String,
        val status: CommandStatus,
        val message: String,
        val undoableTransactionId: Long? = null
    ) : HostMessage
}

@Serializable
enum class CommandStatus {
    /** Sudah dijalankan host. */
    EXECUTED,

    /** Menunggu persetujuan bankir. */
    PENDING_APPROVAL,

    /** Ditolak (tidak diizinkan, ditolak bankir, atau gagal validasi seperti saldo kurang). */
    REJECTED
}
