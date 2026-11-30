# Bankir Monopoli — Rencana Implementasi

Aplikasi Android pendamping permainan papan Monopoli berbasis perangkat tunggal (*shared offline banker*) dalam Bahasa Indonesia, yang menghitung saldo pemain secara otomatis, mengelola pot Parkir Bebas dari akumulasi pajak, serta mencatat seluruh riwayat transaksi secara permanen di perangkat.

## Tinjauan Pengguna & Keputusan Kritis

> [!IMPORTANT]
> Seluruh preferensi utama Anda dari sesi tanya jawab telah dikunci dalam rencana ini. Silakan periksa detail aturan default di bawah ini sebelum menyetujui.

- **Mode Penggunaan (Terkonfirmasi)**: Satu perangkat bersama sebagai Bankir (100% offline dengan penyimpanan lokal Room agar progres permainan tetap aman walau aplikasi ditutup).
- **Mata Uang & Aturan Klasik (Terkonfirmasi)**: Dolar klasik (`$`), saldo awal setiap pemain `$1.500`, dan bonus Lewat Start `+$200`.
- **Cakupan Transaksi (Terkonfirmasi)**:
  - Transfer antar pemain (bayar sewa/tukar tambah).
  - Transaksi dengan Bank (beli properti/rumah, terima hasil Kartu Kesempatan/Dana Umum).
  - Tombol cepat **Lewat Start (`+$200`)**.
  - **Pajak** (otomatis masuk ke pot **Parkir Bebas**, misalnya Pajak Pendapatan `$200`, Pajak Mewah `$100`, atau nominal kustom).
  - **Biaya Penjara (`$50`)** dengan opsi saat membuat permainan apakah denda penjara masuk ke **Bank** (aturan standar) atau masuk ke pot **Parkir Bebas** (aturan rumah populer).
  - **Klaim Parkir Bebas**: Mengambil seluruh dana pajak yang terkumpul di pot ke saldo pemain terpilih dan mereset pot ke `$0`.
- **Bahasa & Gaya Visual (Terkonfirmasi)**: Bahasa Indonesia penuh dengan tema **board game modern cerah** (*Mint Felt & Board Cream*).
- **Pengaman Tambahan (Rekomendasi Default)**: Menyediakan tombol **Batalkan Terakhir (Undo)** untuk membatalkan transaksi terakhir jika terjadi salah ketuk atau salah input nominal, serta penanda status **Bangkrut** agar pemain yang kalah tetap tercatat rapi di histori.

---

## 1. Gambaran Umum & Konsep Inti

- **Fungsi Utama**: Menggantikan uang kertas Monopoli dengan dasbor bankir digital yang cepat, bebas salah hitung, dan transparan bagi semua pemain di meja.
- **Target Pengguna**: Sekelompok teman atau keluarga (2–6 pemain) yang bermain Monopoli fisik di satu meja menggunakan satu ponsel/tablet sebagai bank pusat.
- **Nilai Utama**:
  - Mempercepat tempo permainan dengan tombol aksi cepat satu ketukan (`Lewat Start +$200`, `Pajak`, `Denda Penjara $50`, `Klaim Parkir Bebas`).
  - Menghilangkan perdebatan jumlah kas atau isi pot Parkir Bebas berkat kalkulasi otomatis dan riwayat transaksi (*audit log*) yang jelas dan berurutan.

---

## 2. Pengalaman Pengguna & Desain Visual

### Alur Pengguna Utama

1. **Layar Awal / Persiapan Permainan (*Setup*)**:
   - Jika sudah ada permainan aktif tersimpan, pengguna langsung melihat opsi **Lanjutkan Permainan** atau **Mulai Permainan Baru**.
   - Untuk permainan baru, bankir menambahkan **2 hingga 6 pemain**, mengisi nama, serta memilih warna & ikon bidak (*Topi, Mobil, Anjing, Kapal, Sepatu, Kucing*).
   - Menampilkan ringkasan aturan klasik (`Modal Awal $1.500`, `Lewat Start +$200`) serta sakelar aturan rumah (*Denda Penjara masuk Parkir Bebas*).
2. **Dasbor Bankir (*Layar Utama Permainan*)**:
   - **Bagian Atas — Kartu Pot Parkir Bebas & Aksi Global**: Menampilkan total uang pajak terkumpul di pot **Parkir Bebas** secara mencolok beserta tombol **Klaim Pot** dan indikator **Bank** (dana tak terbatas).
   - **Grid Kartu Pemain**: Menampilkan kartu setiap pemain lengkap dengan avatar bidak berwarna khas, nama, saldo besar yang mudah dibaca lintas meja, serta tombol cepat **+Start ($200)** dan menu transaksi.
   - **Panel Aksi Cepat (Bottom Sheet Transaksi)**: Mengetuk tombol **Transaksi Baru** atau langsung mengetuk kartu pemain membuka lembar transaksi dengan tab mode yang jelas:
     - *Transfer Pemain* (Dari Pemain A -> Ke Pemain B, nominal cepat `$50`, `$100`, `$200`, `$500` + keypad/input).
     - *Bayar / Terima Bank* (Pemain <-> Bank).
     - *Pajak -> Parkir Bebas* (preset `$100 Pajak Mewah`, `$200 Pajak Pendapatan`, atau nominal bebas).
     - *Penjara (`$50`)* & *Klaim Parkir Bebas*.
3. **Tab / Layar Histori Transaksi**:
   - Daftar kronologis seluruh transaksi terbaru di atas, lengkap dengan ikon jenis transaksi, pelaku (Dari -> Ke), waktu, perubahan saldo, serta tombol **Undo Transaksi Terakhir** di bagian atas.
   - Filter cepat berdasarkan pemain atau jenis transaksi (*Semua, Transfer, Bank, Pajak & Parkir, Penjara, Start*).
4. **Ringkasan & Selesai Permainan**:
   - Pemain yang saldonya tidak cukup dapat ditandai **Bangkrut** (atau dilunasi sebelum bangkrut). Saat tersisa 1 pemenang atau bankir mengakhiri sesi, tampil kartu peringkat akhir dan statistik permainan.

### Identitas Visual & Tema

- **Arah Estetika**: *Modern Tabletop Board Game* — hangat, taktil, kontras tinggi, cerah, dan bebas tampilan abu-abu kaku.
- **Palet Warna (*Material 3 Light ColorScheme*)**:
  - *Latar Meja Permainan (`background`)*: Krem Hangat Papan (`#F7F4EB`)
  - *Permukaan Kartu (`surface` / `surfaceVariant`)*: Putih Gading (`#FFFFFF`) & Hijau Felt Lembut (`#EAF4EE`)
  - *Warna Utama (`primary`)*: Hijau Zamrud Monopoli (`#1B7A4A`)
  - *Aksen Emas (`secondary` / `tertiary`)*: Emas Papan Klasik (`#D99B26`) untuk sorotan Parkir Bebas & Lewat Start, serta Biru Kerajaan (`#2563EB`) untuk aksi Bank
  - *Semantik Transaksi*: Hijau Masuk (`#15803D`), Merah Keluar/Pajak/Penjara (`#DC2626`), Teks Gelap Kontras Tinggi (`#17221D`)
- **Tipografi & Hirarki**:
  - Menggunakan Google Fonts yang dibundel lokal di resource aplikasi: **Fredoka** / **Outfit** untuk judul & nama bidak yang ramah papan permainan, **Plus Jakarta Sans** untuk teks antarmuka Bahasa Indonesia yang bersih, dan **JetBrains Mono** untuk nominal uang (`$1,500`) agar sejajar presisi dan terbaca cepat.
- **Umpan Balik Interaktif & Gerak**:
  - Animasi angka saldo bergulir halus (`animateIntAsState`) setiap kali transaksi terjadi.
  - Efek riak (*ripple*) pada setiap kartu pemain dan tombol chip nominal cepat.
  - Snackbar konfirmasi dengan tombol cepat **Batalkan (Undo)** sesaat setelah transaksi tercatat.

---

## 3. Keputusan Produk & Pertimbangan Teknis

- **Keputusan 1: Penyimpanan Lokal Permanen dengan Room Database**
  - *Pendekatan Dipilih*: Menggunakan **Room** (SQLite lokal) melalui lapisan Repository dengan reaktif `Flow` dan `StateFlow` di `ViewModel`.
  - *Alasan*: Permainan Monopoli sering berlangsung berjam-jam atau dijeda. Jika hanya disimpan di memori, aplikasi yang tertutup oleh sistem Android akan menghilangkan seluruh saldo dan histori. Room bekerja 100% offline tanpa memerlukan akun/internet.
  - *Alternatif yang Ditolak*: Penyimpanan di memori saja (berisiko hilang) atau Cloud Firestore (membutuhkan login dan koneksi internet yang tidak sesuai dengan mode satu perangkat offline).

- **Keputusan 2: Transaksi Atomik & Mekanisme Undo Satu Langkah (Berulang)**
  - *Pendekatan Dipilih*: Setiap transaksi memperbarui saldo pemain/pot Parkir Bebas dan menyisipkan catatan ke tabel histori dalam satu transaksi database atomik (`@Transaction`). Setiap catatan menyimpan nilai perubahan eksak sehingga fitur **Undo** dapat membalikkan mutasi saldo dengan akurat dan menghapus atau menandai transaksi tersebut sebagai dibatalkan.
  - *Alasan*: Kesalahan menekan jumlah `$200` menjadi `$2000` sangat sering terjadi saat bermain bersama. Undo yang atomik menjaga saldo dan pot Parkir Bebas tetap sinkron 100%.

- **Keputusan 3: Kontrol Aksesibilitas & Tata Letak Adaptif**
  - *Pendekatan Dipilih*: Menggunakan `NavigationBar` di ponsel (*Compact*) dan `NavigationRail` / tata letak 2-kolom (*Dasbor + Histori berdampingan*) di layar lebar/tablet (*Medium/Expanded*), dengan target sentuh minimal `48.dp` serta dukungan `enableEdgeToEdge()` dan inset sistem yang aman.

---

## 4. Arsitektur Teknis & Strategi Data

### Diagram Arsitektur & Komponen

```
┌─────────────────────────────────────────────────────────────────────────┐
│                        Lapisan UI (Jetpack Compose)                     │
│  ┌─────────────────┐  ┌──────────────────────┐  ┌────────────────────┐  │
│  │  SetupScreen    │  │  BankerDashboard     │  │  HistoryScreen     │  │
│  │  (Tambah Pemain │  │  (Pot Parkir Bebas,  │  │  (Log Transaksi,   │  │
│  │   & Aturan)     │  │   Grid Saldo, +Start)│  │   Filter & Undo)   │  │
│  └────────┬────────┘  └──────────┬───────────┘  └─────────┬──────────┘  │
│           │                      │                        │             │
│           │         ┌────────────▼────────────┐           │             │
│           │         │  TransactionSheetModal  │           │             │
│           │         │  (Transfer, Bank, Pajak,│           │             │
│           │         │   Penjara, Klaim Pot)   │           │             │
│           │         └────────────┬────────────┘           │             │
└───────────┼──────────────────────┼────────────────────────┼─────────────┘
            │                      │                        │
            ▼                      ▼                        ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                   Lapisan State (MonopolyViewModel)                     │
│   StateFlow<GameUiState>: Sesi Aktif, Daftar Pemain, Pot Parkir,        │
│   Riwayat Terfilter, Status Dialog/Snackbar, Validasi Saldo & Undo      │
└──────────────────────────────────┬──────────────────────────────────────┘
                                   │
                                   ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                Lapisan Data (MonopolyRepository + Room)                 │
│  ┌──────────────────────┐   ┌────────────────────────────────────────┐  │
│  │ @Transaction Engine  │   │             Room Database              │  │
│  │ - Mutasi Saldo       │──▶│  - GameSessionEntity (Pot, Aturan)     │  │
│  │ - Update Pot Parkir  │   │  - PlayerEntity (Nama, Bidak, Saldo)   │  │
│  │ - Catat & Undo Log   │   │  - TransactionEntity (Dari, Ke, Tipe)  │  │
│  └──────────────────────┘   └────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────────────┘
```

### Model Data & State

1. **GameSessionEntity**: Menyimpan sesi permainan aktif (`id`, `freeParkingPot`, `startingBalance = 1500`, `passGoBonus = 200`, `jailFineToFreeParking: Boolean`, `isFinished`, `createdAt`).
2. **PlayerEntity**: Menyimpan daftar pemain dalam sesi (`id`, `sessionId`, `name`, `tokenType`, `colorIndex`, `balance`, `isBankrupt`, `sortOrder`).
3. **TransactionEntity**: Menyimpan log transaksi otomatis (`id`, `sessionId`, `type` [PLAYER_TRANSFER, PAY_BANK, RECEIVE_BANK, PASS_GO, TAX_TO_POT, JAIL_FINE, CLAIM_FREE_PARKING], `fromEntityName`, `fromPlayerId?`, `toEntityName`, `toPlayerId?`, `amount`, `potDelta`, `note`, `timestamp`).

### Pemetaan Interaksi & Mutasi State

- **Memulai Permainan Baru**: Memvalidasi minimal 2 pemain dengan nama tidak kosong -> membuat `GameSessionEntity` (`freeParkingPot = 0`) dan seluruh `PlayerEntity` dengan saldo awal `$1.500`, serta mencatat entri histori awal permainan.
- **Ketuk `+Start ($200)` pada Kartu Pemain**: Menjalankan transaksi `PASS_GO` secara langsung -> saldo pemain bertambah `+$200`, mencatat histori `Bank -> [Pemain] (+$200 Lewat Start)`, memicu Snackbar Undo.
- **Transfer Antar Pemain**: Memvalidasi pengirim != penerima, nominal > 0, dan saldo pengirim mencukupi (atau memberi peringatan bila saldo tidak cukup / menawarkan opsi bangkrut) -> mengurangi saldo pengirim, menambah saldo penerima, mencatat histori `[Pengirim] -> [Penerima]`.
- **Pajak -> Parkir Bebas**: Mengurangi saldo pemain sebesar nominal pajak (`$100`, `$200`, atau kustom), menambah `freeParkingPot` pada `GameSessionEntity`, mencatat histori `[Pemain] -> Parkir Bebas`.
- **Biaya Penjara (`$50`)**: Mengurangi saldo pemain `$50`; jika aturan rumah aktif maka menambah `freeParkingPot +$50` (`[Pemain] -> Parkir Bebas (Penjara)`), jika tidak maka masuk ke `Bank` (`[Pemain] -> Bank (Penjara)`).
- **Klaim Parkir Bebas**: Memastikan `freeParkingPot > 0`, memindahkan seluruh nilai `freeParkingPot` ke saldo pemain terpilih, mereset `freeParkingPot = 0`, dan mencatat histori `Parkir Bebas -> [Pemain]`.
- **Batalkan (Undo)**: Mengambil `TransactionEntity` terbaru dalam sesi aktif, membalikkan perubahan saldo pada `fromPlayerId`, `toPlayerId`, dan `freeParkingPot` secara atomik, lalu menghapus entri transaksi tersebut dari log.
