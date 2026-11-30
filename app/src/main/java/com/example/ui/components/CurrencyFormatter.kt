package com.example.ui.components

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val dollarSymbols = DecimalFormatSymbols(Locale("id", "ID")).apply {
    groupingSeparator = '.'
}

fun formatDollar(amount: Int): String {
    val formatter = DecimalFormat("#,##0", dollarSymbols)
    val absFormatted = formatter.format(abs(amount))
    return if (amount < 0) "-$$absFormatted" else "$$absFormatted"
}

fun formatTimeShort(timestamp: Long): String {
    val sdf = SimpleDateFormat("HH:mm", Locale("id", "ID"))
    return sdf.format(Date(timestamp))
}
