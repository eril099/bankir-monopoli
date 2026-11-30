package com.example.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Abstraksi koneksi antar-HP. Implementasi nyata: [NearbyHostTransport] / [NearbyClientTransport].
 * Unit test memakai transport palsu di memori, jadi logika sesi bisa dites tanpa HP.
 *
 * Byte yang dikirim/diterima di sini adalah pesan protokol utuh (lihat [ProtocolCodec]).
 */
sealed interface TransportEvent {
    /**
     * Koneksi berhasil. [authDigits] adalah kode verifikasi pendek yang sama di kedua HP; ditampilkan
     * agar pemain bisa memastikan tersambung ke meja yang benar.
     */
    data class Connected(
        val endpointId: String,
        val endpointName: String,
        val authDigits: String
    ) : TransportEvent

    data class Disconnected(val endpointId: String) : TransportEvent

    /** Koneksi ke [endpointId] gagal dibuat. */
    data class ConnectionFailed(val endpointId: String, val reason: String) : TransportEvent

    class Received(val endpointId: String, val bytes: ByteArray) : TransportEvent
}

interface HostTransport {
    /** Aliran event; dikonsumsi oleh satu kolektor saja. */
    val events: Flow<TransportEvent>

    /** Mulai mengiklankan meja dengan nama [name]. Melempar exception bila gagal. */
    suspend fun startAdvertising(name: String)

    fun send(endpointId: String, bytes: ByteArray)

    /** Berhenti mengiklankan & putuskan semua HP. */
    fun stop()
}

data class DiscoveredEndpoint(val endpointId: String, val name: String)

interface ClientTransport {
    val events: Flow<TransportEvent>

    /** Meja yang sedang terlihat saat pencarian. */
    val discovered: StateFlow<List<DiscoveredEndpoint>>

    /** Melempar exception bila gagal. */
    suspend fun startDiscovery()

    fun stopDiscovery()

    /** Minta koneksi; hasilnya datang sebagai [TransportEvent.Connected] / [TransportEvent.ConnectionFailed]. */
    suspend fun connect(endpointId: String, localName: String)

    fun send(endpointId: String, bytes: ByteArray)

    /** Hentikan pencarian & putuskan koneksi. */
    fun stop()
}
