package com.example.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.GameSessionEntity
import com.example.data.local.PlayerDraft
import com.example.data.local.TransactionEntity
import com.example.data.model.TransactionType
import com.example.data.repository.GameRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HistoryFilter(val label: String) {
    ALL("Semua"),
    TRANSFER("Transfer"),
    BANK("Bank"),
    TAX_PARKING("Pajak & Parkir"),
    JAIL("Penjara"),
    PASS_GO("Start")
}

data class SetupPlayerDraft(
    val name: String,
    val colorIndex: Int
)

/** Filter histori di layar pemain. */
fun filterTransactions(
    transactions: List<TransactionEntity>,
    filter: HistoryFilter,
    playerId: Long?
): List<TransactionEntity> = transactions.filter { tx ->
    val matchesType = when (filter) {
        HistoryFilter.ALL -> true
        HistoryFilter.TRANSFER -> tx.type == TransactionType.PLAYER_TRANSFER
        HistoryFilter.BANK -> tx.type == TransactionType.PAY_BANK || tx.type == TransactionType.RECEIVE_BANK
        HistoryFilter.TAX_PARKING -> tx.type == TransactionType.TAX_TO_POT || tx.type == TransactionType.CLAIM_FREE_PARKING
        HistoryFilter.JAIL -> tx.type == TransactionType.JAIL_FINE
        HistoryFilter.PASS_GO -> tx.type == TransactionType.PASS_GO
    }
    val matchesPlayer = playerId == null || tx.fromPlayerId == playerId || tx.toPlayerId == playerId
    matchesType && matchesPlayer
}

data class SetupUiState(
    val isLoading: Boolean = true,
    /** Permainan terakhir di HP ini (untuk "Lanjutkan sebagai bankir"). */
    val latestSession: GameSessionEntity? = null,
    val playerCount: Int = 4,
    val drafts: List<SetupPlayerDraft> = defaultSetupDrafts(),
    /** Urutan pemain (0-based) yang dimainkan bankir di HP ini. */
    val bankerSeat: Int = 0,
    val jailFineToFreeParking: Boolean = false,
    val error: String? = null,
    val isStarting: Boolean = false
)

private fun defaultSetupDrafts(): List<SetupPlayerDraft> =
    (0 until 6).map { SetupPlayerDraft(name = "Pemain ${it + 1}", colorIndex = it) }

private data class SetupControls(
    val playerCount: Int = 4,
    val drafts: List<SetupPlayerDraft> = defaultSetupDrafts(),
    val bankerSeat: Int = 0,
    val jailFineToFreeParking: Boolean = false,
    val error: String? = null,
    val isStarting: Boolean = false
)

/**
 * Layar setup bankir: jumlah & nama pemain, warna, aturan penjara, dan kursi bankir.
 * Permainan dimainkan di meja multi-HP; setiap pemain memakai HP sendiri.
 */
class MonopolyViewModel(
    private val repository: GameRepository
) : ViewModel() {

    private val controls = MutableStateFlow(SetupControls())

    val uiState: StateFlow<SetupUiState> = combine(repository.snapshot, controls) { snapshot, c ->
        SetupUiState(
            isLoading = false,
            latestSession = snapshot?.session,
            playerCount = c.playerCount,
            drafts = c.drafts,
            bankerSeat = c.bankerSeat,
            jailFineToFreeParking = c.jailFineToFreeParking,
            error = c.error,
            isStarting = c.isStarting
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SetupUiState())

    fun setPlayerCount(count: Int) {
        val clamped = count.coerceIn(2, 6)
        controls.update { it.copy(playerCount = clamped, bankerSeat = it.bankerSeat.coerceAtMost(clamped - 1), error = null) }
    }

    fun updatePlayerName(index: Int, name: String) = controls.update { state ->
        val updated = state.drafts.toMutableList()
        if (index in updated.indices) updated[index] = updated[index].copy(name = name)
        state.copy(drafts = updated, error = null)
    }

    fun updatePlayerColor(index: Int, colorIndex: Int) = controls.update { state ->
        val updated = state.drafts.toMutableList()
        if (index in updated.indices) updated[index] = updated[index].copy(colorIndex = colorIndex)
        state.copy(drafts = updated)
    }

    fun setBankerSeat(seat: Int) = controls.update { it.copy(bankerSeat = seat.coerceIn(0, it.playerCount - 1)) }

    fun setJailFineToFreeParking(enabled: Boolean) = controls.update { it.copy(jailFineToFreeParking = enabled) }

    /** Validasi lalu buat permainan baru; [onCreated] menerima id permainan & kursi bankir. */
    fun startNewGame(onCreated: (sessionId: Long, bankerSeat: Int) -> Unit) {
        val c = controls.value
        if (c.isStarting) return
        val activeDrafts = c.drafts.take(c.playerCount)
        if (activeDrafts.any { it.name.isBlank() }) {
            controls.update { it.copy(error = "Semua nama pemain wajib diisi.") }
            return
        }
        val trimmedNames = activeDrafts.map { it.name.trim().lowercase() }
        if (trimmedNames.distinct().size != trimmedNames.size) {
            controls.update { it.copy(error = "Nama pemain tidak boleh sama persis.") }
            return
        }
        controls.update { it.copy(isStarting = true, error = null) }
        viewModelScope.launch {
            repository.startNewGame(
                players = activeDrafts.map { PlayerDraft(name = it.name.trim(), colorIndex = it.colorIndex) },
                startingBalance = 1500,
                passGoBonus = 200,
                jailFineAmount = 50,
                jailFineToFreeParking = c.jailFineToFreeParking
            ).onSuccess { sessionId ->
                controls.update { it.copy(isStarting = false) }
                onCreated(sessionId, c.bankerSeat)
            }.onFailure { err ->
                controls.update { it.copy(isStarting = false, error = err.message ?: "Gagal memulai permainan") }
            }
        }
    }

    class Factory(private val repository: GameRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MonopolyViewModel(repository) as T
    }
}
