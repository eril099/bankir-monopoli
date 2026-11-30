package com.example.ui.components

import androidx.compose.ui.graphics.Color

data class PlayerColorOption(
    val index: Int,
    val label: String,
    val primary: Color,
    val softContainer: Color,
    val onSoftContainer: Color
)

object PlayerColorPalette {
    val options = listOf(
        PlayerColorOption(
            index = 0,
            label = "Merah Rubi",
            primary = Color(0xFFDC2626),
            softContainer = Color(0xFFFEE2E2),
            onSoftContainer = Color(0xFF7F1D1D)
        ),
        PlayerColorOption(
            index = 1,
            label = "Biru Safir",
            primary = Color(0xFF2563EB),
            softContainer = Color(0xFFDBEAFE),
            onSoftContainer = Color(0xFF1E3A8A)
        ),
        PlayerColorOption(
            index = 2,
            label = "Hijau Zamrud",
            primary = Color(0xFF059669),
            softContainer = Color(0xFFD1FAE5),
            onSoftContainer = Color(0xFF064E3B)
        ),
        PlayerColorOption(
            index = 3,
            label = "Kuning Emas",
            primary = Color(0xFFD97706),
            softContainer = Color(0xFFFEF3C7),
            onSoftContainer = Color(0xFF78350F)
        ),
        PlayerColorOption(
            index = 4,
            label = "Ungu Violet",
            primary = Color(0xFF7C3AED),
            softContainer = Color(0xFFEDE9FE),
            onSoftContainer = Color(0xFF4C1D95)
        ),
        PlayerColorOption(
            index = 5,
            label = "Oranye Koral",
            primary = Color(0xFFEA580C),
            softContainer = Color(0xFFFFEDD5),
            onSoftContainer = Color(0xFF7C2D12)
        ),
        PlayerColorOption(
            index = 6,
            label = "Toska",
            primary = Color(0xFF0D9488),
            softContainer = Color(0xFFCCFBF1),
            onSoftContainer = Color(0xFF134E4A)
        ),
        PlayerColorOption(
            index = 7,
            label = "Merah Muda",
            primary = Color(0xFFDB2777),
            softContainer = Color(0xFFFCE7F3),
            onSoftContainer = Color(0xFF831843)
        )
    )

    fun byIndex(index: Int): PlayerColorOption {
        return options.getOrElse(index) { options[index.mod(options.size)] }
    }
}
