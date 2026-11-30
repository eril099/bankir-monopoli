package com.example.ui.state

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.data.model.GameCommand
import com.example.service.MultiDeviceService
import com.example.sync.ClientSession
import com.example.sync.ClientState
import com.example.sync.CommandFeedback
import com.example.sync.DiscoveredEndpoint
import com.example.sync.HostState
import com.example.sync.MultiDeviceRuntime
import com.example.sync.PaymentAnnouncement
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

/** Aksi yang sama untuk semua pemain (termasuk bankir) — diteruskan ke [ClientSession]. */
abstract class PlayerViewModel(application: Application, protected val session: ClientSession) :
    AndroidViewModel(application) {
    val playerState: StateFlow<ClientState> = session.state
    val feedback: SharedFlow<CommandFeedback> = session.feedback
    val announcements: SharedFlow<PaymentAnnouncement> = session.announcements

    fun sendCommand(command: GameCommand) = session.sendCommand(command)
    fun cancelApproval(requestId: String) = session.cancelApproval(requestId)
    fun sendBill(toPlayerId: Long, amount: Int, note: String) = session.sendBill(toPlayerId, amount, note)
    fun respondBill(billId: String, pay: Boolean) = session.respondBill(billId, pay)
    fun cancelBill(billId: String) = session.cancelBill(billId)
}

/**
 * HP bankir: membuka meja dan bermain sebagai salah satu pemain (tampilan sama seperti pemain lain).
 * Tambahannya hanya: menyetujui permintaan uang masuk, mengelola HP yang tersambung, undo, dan
 * mengakhiri / memulai permainan. Sesinya ada di [MultiDeviceRuntime] agar tetap hidup saat layar mati.
 */
class BankerViewModel(application: Application) :
    PlayerViewModel(application, MultiDeviceRuntime.bankerClient) {

    private val host = MultiDeviceRuntime.host
    val hostState: StateFlow<HostState> = host.state
    val approvalRequests: SharedFlow<String> = host.playerActivity

    /** Buka meja untuk permainan [sessionId] dengan bankir di kursi [bankerSeat] (atau ganti kursi bila sudah terbuka). */
    fun openTable(sessionId: Long, bankerSeat: Int) {
        val name = host.state.value.tableName ?: "Meja Bankir ${Random.nextInt(1000, 10000)}"
        MultiDeviceRuntime.openTable(name, sessionId, bankerSeat)
        MultiDeviceService.start(getApplication())
    }

    fun closeTable() = MultiDeviceRuntime.closeTable()
    fun releaseClaim(playerId: Long) = host.releaseClaim(playerId)
    fun approve(requestId: String) = host.approve(requestId)
    fun reject(requestId: String) = host.reject(requestId)

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            BankerViewModel(context.applicationContext as Application) as T
    }
}

/** HP pemain: mencari meja, menyambung, memilih pemain, melihat rekening & bertransaksi. */
class ClientViewModel(application: Application) : PlayerViewModel(application, MultiDeviceRuntime.client) {

    val discovered: StateFlow<List<DiscoveredEndpoint>> = session.discovered

    fun startDiscovery() = session.startDiscovery()

    fun connect(endpoint: DiscoveredEndpoint) {
        session.connect(endpoint)
        MultiDeviceService.start(getApplication())
    }

    fun claimPlayer(playerId: Long) = session.claimPlayer(playerId)
    fun choosePlayerAgain() = session.choosePlayerAgain()
    fun leave() = session.leave()

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ClientViewModel(context.applicationContext as Application) as T
    }
}
