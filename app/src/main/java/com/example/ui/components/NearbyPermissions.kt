package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/**
 * Izin runtime yang WAJIB untuk Nearby Connections.
 *
 * Lokasi (minimal "perkiraan"/COARSE) wajib di SEMUA versi Android: pencarian meja lewat Bluetooth
 * tetap memerlukannya, termasuk di Android 13–16 (teruji di Xiaomi HyperOS / Android 16, yang gagal
 * dengan 8034 MISSING_PERMISSION_ACCESS_COARSE_LOCATION tanpa izin ini).
 */
fun nearbyPermissions(): List<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_ADVERTISE)
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.BLUETOOTH_SCAN)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.NEARBY_WIFI_DEVICES)
    }
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
}

/**
 * Izin opsional: lokasi presisi (diminta bersama COARSE agar Android menampilkan pilihan
 * "Tepat/Perkiraan" — keduanya cukup) dan notifikasi.
 */
private fun optionalPermissions(): List<String> = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}

private fun Context.isLocationServiceOn(): Boolean =
    getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) ?: true

private fun Context.isGranted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private const val RATIONALE =
    "Agar HP bankir dan HP pemain bisa saling terhubung tanpa internet, aplikasi memakai Bluetooth dan " +
        "Wi-Fi di sekitar. Izinkan \"Perangkat di sekitar\" dan \"Lokasi\" (Android memerlukan izin lokasi " +
        "untuk mencari perangkat Bluetooth; lokasi Anda tidak disimpan atau dikirim). Izin notifikasi membuat " +
        "Anda tetap tahu tagihan & permintaan saat layar mati."

/**
 * Mengembalikan fungsi `runWithPermissions { ... }`: menjalankan aksi bila izin Nearby sudah ada,
 * atau menjelaskan & meminta izin dulu. Bila ditolak, muncul dialog dengan tombol ke Setelan aplikasi.
 * Izin notifikasi ikut diminta, tetapi tidak wajib.
 */
@Composable
fun rememberNearbyPermissionGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val required = remember { nearbyPermissions() }
    val optional = remember { optionalPermissions() }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showRationale by rememberSaveable { mutableStateOf(false) }
    var showDenied by rememberSaveable { mutableStateOf(false) }
    var showLocationOff by rememberSaveable { mutableStateOf(false) }

    /** Izin lengkap; pastikan juga layanan Lokasi menyala (diperlukan untuk pemindaian Bluetooth). */
    fun runIfLocationOn(action: (() -> Unit)?) {
        if (context.isLocationServiceOn()) action?.invoke() else showLocationOff = true
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val action = pendingAction
        pendingAction = null
        val granted = required.all { results[it] == true || context.isGranted(it) }
        if (granted) runIfLocationOn(action) else showDenied = true
    }

    fun request() = launcher.launch((required + optional.filterNot(context::isGranted)).toTypedArray())

    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false; pendingAction = null },
            title = { Text("Izin untuk Meja Multi-HP") },
            text = { Text(RATIONALE) },
            confirmButton = { Button(onClick = { showRationale = false; request() }) { Text("Lanjut") } },
            dismissButton = { TextButton(onClick = { showRationale = false; pendingAction = null }) { Text("Batal") } }
        )
    }
    if (showLocationOff) {
        AlertDialog(
            onDismissRequest = { showLocationOff = false },
            title = { Text("Nyalakan Lokasi") },
            text = {
                Text(
                    "Android memerlukan layanan Lokasi menyala untuk mencari HP lain lewat Bluetooth. " +
                        "Nyalakan Lokasi, lalu ulangi."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showLocationOff = false
                    context.startActivity(
                        Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("Buka Setelan Lokasi") }
            },
            dismissButton = { TextButton(onClick = { showLocationOff = false }) { Text("Tutup") } }
        )
    }
    if (showDenied) {
        AlertDialog(
            onDismissRequest = { showDenied = false },
            title = { Text("Izin belum diberikan") },
            text = {
                Text(
                    "Tanpa izin \"Perangkat di sekitar\" dan \"Lokasi\", HP tidak bisa saling terhubung. " +
                        "Buka Setelan aplikasi → Izin, lalu izinkan keduanya."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showDenied = false
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("Buka Setelan") }
            },
            dismissButton = { TextButton(onClick = { showDenied = false }) { Text("Tutup") } }
        )
    }

    return remember(launcher) {
        { action ->
            if (required.all(context::isGranted)) {
                // Izin wajib sudah ada; tawarkan izin notifikasi sekali tanpa menunda aksi.
                val missingOptional = optional.filterNot(context::isGranted)
                runIfLocationOn(action)
                if (missingOptional.isNotEmpty() && !askedOptional) {
                    askedOptional = true
                    launcher.launch(missingOptional.toTypedArray())
                }
            } else {
                pendingAction = action
                showRationale = true
            }
        }
    }
}

/** Izin notifikasi hanya ditawarkan sekali per proses agar tidak mengganggu. */
private var askedOptional = false
