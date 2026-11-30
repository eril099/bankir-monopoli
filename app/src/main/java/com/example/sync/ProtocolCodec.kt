package com.example.sync

import kotlinx.serialization.json.Json

/** Encode/decode pesan protokol sebagai JSON UTF-8 (payload BYTES di Nearby Connections). */
object ProtocolCodec {

    private val json = Json {
        // Wajib: tanpa ini, field bernilai default (mis. timestamp = System.currentTimeMillis())
        // tidak ikut terkirim dan akan diisi ulang di sisi penerima dengan nilai yang salah.
        encodeDefaults = true
        // Toleran terhadap field baru dari versi aplikasi yang lebih baru.
        ignoreUnknownKeys = true
        classDiscriminator = "type"
    }

    fun encode(message: ClientMessage): ByteArray =
        json.encodeToString(ClientMessage.serializer(), message).encodeToByteArray()

    fun encode(message: HostMessage): ByteArray =
        json.encodeToString(HostMessage.serializer(), message).encodeToByteArray()

    fun decodeClientMessage(bytes: ByteArray): ClientMessage =
        json.decodeFromString(ClientMessage.serializer(), bytes.decodeToString())

    fun decodeHostMessage(bytes: ByteArray): HostMessage =
        json.decodeFromString(HostMessage.serializer(), bytes.decodeToString())
}
