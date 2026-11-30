package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class TransactionType(val label: String) {
    GAME_START("Permainan Dimulai"),
    PLAYER_TRANSFER("Transfer Pemain"),
    PAY_BANK("Bayar ke Bank"),
    RECEIVE_BANK("Terima dari Bank"),
    PASS_GO("Lewat Start"),
    TAX_TO_POT("Pajak ke Parkir Bebas"),
    JAIL_FINE("Biaya Penjara"),
    CLAIM_FREE_PARKING("Klaim Parkir Bebas"),
    BANKRUPT("Bangkrut")
}
