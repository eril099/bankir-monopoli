package com.example.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Kompresi GZIP untuk payload jaringan. Snapshot berisi riwayat transaksi yang sangat berulang,
 * jadi ukurannya mengecil drastis — penting karena payload BYTES Nearby dibatasi ±32 KB.
 */
object PayloadCompression {

    fun compress(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    fun decompress(bytes: ByteArray): ByteArray =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
}
