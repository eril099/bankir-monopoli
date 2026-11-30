package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.sync.AppVisibility
import com.example.sync.MultiDeviceRuntime
import com.example.ui.screens.paymentAnnouncementText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service selama meja multi-HP dipakai (HP bankir membuka meja / HP pemain tersambung).
 *
 * - Menjaga proses tetap hidup sehingga koneksi Nearby tidak putus saat layar mati.
 * - Menampilkan notifikasi tetap berisi status meja, dengan tombol Tutup/Keluar.
 * - Saat aplikasi tidak terlihat, kejadian penting (permintaan persetujuan, tagihan, hasil transaksi,
 *   pembayaran ke Bank/pajak/penjara) dikirim sebagai notifikasi sistem.
 *
 * Berhenti sendiri ketika meja ditutup dan HP tidak tersambung sebagai pemain.
 */
class MultiDeviceService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false
    private var inForeground = false
    private var nextEventId = EVENT_NOTIFICATION_BASE_ID

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        MultiDeviceRuntime.init(this)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_TABLE) {
            MultiDeviceRuntime.closeTable()
            MultiDeviceRuntime.client.leave()
            stopEverything()
            return START_NOT_STICKY
        }
        val host = MultiDeviceRuntime.host.state.value
        val client = MultiDeviceRuntime.client.state.value
        if (!startInForeground(ongoingNotificationText(host, client))) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!observing) {
            observing = true
            observe()
        }
        return START_NOT_STICKY
    }

    private fun observe() {
        val runtime = MultiDeviceRuntime
        scope.launch {
            combine(runtime.host.state, runtime.client.state) { host, client -> host to client }
                .collect { (host, client) ->
                    if (!isTableInUse(host, client)) {
                        stopEverything()
                    } else {
                        notifyIfAllowed(ONGOING_NOTIFICATION_ID, ongoingNotification(ongoingNotificationText(host, client)))
                    }
                }
        }
        scope.launch {
            runtime.host.playerActivity.collect { postEventIfBackground("Permintaan persetujuan", it) }
        }
        scope.launch {
            runtime.client.feedback.collect { item ->
                postEventIfBackground(if (item.success) "Meja Monopoli" else "Transaksi gagal", item.message)
            }
        }
        scope.launch {
            runtime.client.announcements.collect { postEventIfBackground("Meja Monopoli", paymentAnnouncementText(it)) }
        }
        // Bankir juga pemain: hasil transaksinya & pengumuman pemain lain ikut diberitahukan.
        scope.launch {
            runtime.bankerClient.feedback.collect { item ->
                postEventIfBackground(if (item.success) "Meja Monopoli" else "Transaksi gagal", item.message)
            }
        }
        scope.launch {
            runtime.bankerClient.announcements.collect { postEventIfBackground("Meja Monopoli", paymentAnnouncementText(it)) }
        }
    }

    private fun startInForeground(text: OngoingText): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, ONGOING_NOTIFICATION_ID, ongoingNotification(text), type)
        inForeground = true
        true
    } catch (e: Exception) {
        // Mis. izin Bluetooth dicabut atau Android menolak service dari latar belakang:
        // meja tetap jalan selama aplikasi terbuka, hanya tanpa perlindungan saat layar mati.
        false
    }

    private fun stopEverything() {
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        stopSelf()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun ongoingNotification(text: OngoingText) =
        NotificationCompat.Builder(this, CHANNEL_TABLE)
            .setSmallIcon(R.drawable.ic_stat_table)
            .setContentTitle(text.title)
            .setContentText(text.body)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .addAction(
                0,
                if (MultiDeviceRuntime.host.state.value.isOpen) "Tutup meja" else "Keluar meja",
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, MultiDeviceService::class.java).setAction(ACTION_STOP_TABLE),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    private fun postEventIfBackground(title: String, message: String) {
        if (AppVisibility.isForeground.value) return // sudah tampil sebagai snackbar di layar
        val notification = NotificationCompat.Builder(this, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_table)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openAppIntent())
            .build()
        notifyIfAllowed(nextEventId++, notification)
        if (nextEventId > EVENT_NOTIFICATION_BASE_ID + MAX_EVENT_NOTIFICATIONS) nextEventId = EVENT_NOTIFICATION_BASE_ID
    }

    private fun notifyIfAllowed(id: Int, notification: android.app.Notification) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (allowed) NotificationManagerCompat.from(this).notify(id, notification)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_TABLE = "table_status"
        private const val CHANNEL_EVENTS = "table_events"
        private const val ONGOING_NOTIFICATION_ID = 1001
        private const val EVENT_NOTIFICATION_BASE_ID = 2000
        private const val MAX_EVENT_NOTIFICATIONS = 50
        private const val ACTION_STOP_TABLE = "com.example.action.STOP_TABLE"

        /** Mulai service; dipanggil dari aksi pengguna (aplikasi sedang terlihat). */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, MultiDeviceService::class.java))
            }
        }

        private fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_TABLE, "Status meja multi-HP", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Ditampilkan selama meja terbuka / HP tersambung ke meja bankir"
                }
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_EVENTS, "Aktivitas meja", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Permintaan persetujuan, tagihan, dan pembayaran saat aplikasi tidak dibuka"
                }
            )
        }
    }
}
