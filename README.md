# Bankir Monopoli

Aplikasi Android pengganti uang kertas untuk permainan Monopoli. Setiap pemain memakai HP sendiri:
satu orang menjadi **bankir** dan membuka meja, pemain lain bergabung lewat **Bluetooth / Wi-Fi
tanpa internet** (Google Nearby Connections).

## Fitur

- **Meja multi-HP**: bankir membuka meja, pemain bergabung dan memilih namanya (dicocokkan dengan
  kode verifikasi 4 digit). Saldo dan histori tersinkron otomatis ke semua HP.
- **Bankir ikut bermain** dengan tampilan yang sama seperti pemain lain, tanpa akses ke rekening
  orang lain.
- **Bayar dari saldo sendiri**: ke pemain lain, ke Bank, pajak (masuk Pot Parkir Bebas), dan biaya
  penjara — langsung jalan.
- **Persetujuan bankir** untuk uang masuk pemain: Lewat Start, terima dari Bank, klaim Parkir Bebas.
- **Tagihan** antar pemain (mis. sewa): yang ditagih tinggal ketuk *Bayar* atau *Tolak*.
- **Pengumuman ke semua HP** untuk pembayaran ke Bank/pajak/penjara, uang masuk, dan bangkrut.
- **Bangkrut** dinyatakan pemain sendiri; **undo**, akhiri permainan, dan permainan baru oleh bankir.
- Tetap tersambung saat layar mati (foreground service), **sambung ulang otomatis**, dan notifikasi
  saat aplikasi di latar belakang.

## Persyaratan

- Android 7.0 (API 24) atau lebih baru, dengan **Google Play Services**.
- Izin *Perangkat di sekitar* dan *Lokasi* (dipakai Android untuk pencarian Bluetooth; lokasi tidak
  disimpan atau dikirim). Izin notifikasi opsional.
- Semua HP dalam satu meja harus memakai **versi aplikasi yang sama**.

## Cara main

1. **Bankir**: *Jadi Bankir — Buat Meja* → atur nama pemain & pilih kursi Anda → *Mulai & Buka Meja*.
2. **Pemain lain**: *Gabung sebagai Pemain* → pilih meja → cocokkan kode → pilih nama Anda.
3. Bermain: bayar dari saldo sendiri, minta Lewat Start / uang Bank (bankir menyetujui), atau tagih
   pemain lain.

## Build

Prasyarat: JDK 17+ dan Android SDK (platform 36). Buka proyek di Android Studio, atau dari terminal:

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```

APK debug ada di `app/build/outputs/apk/debug/app-debug.apk`.

### Build rilis

Build rilis membaca kunci tanda tangan dari variabel lingkungan `KEYSTORE_PATH`, `STORE_PASSWORD`, dan
`KEY_PASSWORD` (lihat `app/build.gradle.kts`). **Jangan pernah meng-commit file kunci (`*.jks`) atau
kata sandinya**, dan cadangkan file kuncinya — tanpa kunci yang sama, pembaruan tidak bisa dipasang di
atas versi lama.

1. Buat kunci sekali saja (simpan di luar folder proyek):

   ```powershell
   keytool -genkeypair -v -keystore $env:USERPROFILE\keystores\bankir-monopoli-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Build APK rilis (kata sandi diminta saat skrip berjalan):

   ```powershell
   .\scripts\build-release.ps1
   ```

   Hasilnya: `app/build/outputs/apk/release/app-release.apk`. Naikkan `versionCode` & `versionName`
   di `app/build.gradle.kts` untuk setiap rilis baru.

## Struktur kode

| Paket | Isi |
|---|---|
| `data` | Room (sesi, pemain, transaksi), `GameRepository`, `GameCommand` |
| `sync` | Protokol pesan, aturan izin (`CommandPolicy`), sesi host/klien, transport Nearby & lokal |
| `service` | Foreground service & notifikasi meja |
| `ui` | Layar Compose: beranda, setup bankir, layar pemain, panel persetujuan |

Unit test (`app/src/test`) mencakup logika transaksi, aturan izin, protokol, dan sesi multi-HP
dengan jaringan palsu.
