package com.example.sync

import android.content.Context
import android.os.Build
import com.example.data.local.MonopolyDatabase
import com.example.data.repository.MonopolyRepository
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Sesi multi-HP yang hidup selama proses aplikasi hidup — bukan selama layar terbuka.
 * Bersama [com.example.service.MultiDeviceService] (foreground service), meja tetap tersambung saat
 * layar HP mati atau aplikasi ditinggal ke latar belakang.
 */
object MultiDeviceRuntime {
    private var appContext: Context? = null

    /** Scope sepanjang umur proses; sesi dibatalkan hanya lewat close()/leave(). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    private val context: Context
        get() = checkNotNull(appContext) { "MultiDeviceRuntime.init() belum dipanggil" }

    private val loopback = LocalLoopback()

    /** Meja di HP bankir: HP pemain lain lewat Nearby + bankir sendiri lewat [loopback]. */
    val host: HostSession by lazy {
        HostSession(
            repository = MonopolyRepository(MonopolyDatabase.getInstance(context).monopolyDao()),
            transport = CompositeHostTransport(NearbyHostTransport(context), loopback),
            scope = scope
        )
    }

    /** Bankir sebagai pemain: tersambung ke meja di HP yang sama, tampilan & aturan seperti pemain lain. */
    val bankerClient: ClientSession by lazy {
        ClientSession(
            transport = LocalClientTransport(loopback) { host.state.value.tableName },
            deviceId = BANKER_DEVICE_ID,
            deviceName = "HP Bankir",
            scope = scope
        )
    }

    /**
     * Buka meja dengan bankir duduk di kursi [bankerSeat] (urutan pemain di permainan [sessionId]),
     * lalu sambungkan pemain-bankir setelah meja benar-benar terbuka.
     */
    fun openTable(tableName: String, sessionId: Long, bankerSeat: Int) {
        rememberBankerSeat(sessionId, bankerSeat)
        if (host.state.value.isOpen) {
            host.setBankerSeat(bankerSeat)
            return
        }
        host.open(tableName, bankerSeat)
        scope.launch {
            val opened = host.state.first { it.isOpen || (!it.isOpening && it.error != null) }
            if (opened.isOpen) {
                bankerClient.connect(DiscoveredEndpoint(LOCAL_HOST_ENDPOINT, tableName))
            }
        }
    }

    fun closeTable() {
        bankerClient.leave()
        host.close()
    }

    private const val KEY_BANKER_SESSION = "banker_session"
    private const val KEY_BANKER_SEAT = "banker_seat"

    private fun rememberBankerSeat(sessionId: Long, seat: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_BANKER_SESSION, sessionId)
            .putInt(KEY_BANKER_SEAT, seat)
            .apply()
    }

    /** Kursi bankir yang tersimpan untuk [sessionId] (untuk melanjutkan permainan), atau null. */
    fun savedBankerSeat(sessionId: Long): Int? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.getLong(KEY_BANKER_SESSION, -1L) == sessionId) prefs.getInt(KEY_BANKER_SEAT, 0) else null
    }

    val client: ClientSession by lazy {
        ClientSession(
            transport = NearbyClientTransport(context),
            deviceId = stableDeviceId(context),
            deviceName = deviceName(),
            scope = scope
        )
    }

    private const val PREFS = "multi_device"
    private const val KEY_DEVICE_ID = "device_id"

    private fun stableDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY_DEVICE_ID, null)?.let { return it }
        val id = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        return id
    }

    private fun deviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return if (model.startsWith(manufacturer, ignoreCase = true)) model else "$manufacturer $model".trim()
    }
}

/** Apakah layar aplikasi sedang terlihat; bila tidak, kejadian penting dikirim sebagai notifikasi sistem. */
object AppVisibility {
    private val _isForeground = MutableStateFlow(false)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    fun set(foreground: Boolean) {
        _isForeground.value = foreground
    }
}
