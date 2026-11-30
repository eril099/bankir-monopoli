<#
.SYNOPSIS
    Build APK rilis Bankir Monopoli yang ditandatangani dengan kunci rilis Anda.

.DESCRIPTION
    Kata sandi kunci diminta saat skrip berjalan (tidak tampil di layar), hanya dipakai di proses
    build ini, lalu dihapus. Tidak ada kata sandi yang disimpan ke file.

    File kunci (.jks) disimpan DI LUAR folder proyek dan JANGAN di-commit. Cadangkan file itu:
    tanpa kunci yang sama, pembaruan aplikasi tidak bisa dipasang di atas versi lama.

.EXAMPLE
    .\scripts\build-release.ps1
    .\scripts\build-release.ps1 -KeystorePath D:\kunci\bankir.jks
#>
param(
    [string]$KeystorePath = (Join-Path $env:USERPROFILE "keystores\bankir-monopoli-upload.jks")
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $PSScriptRoot

if (-not (Test-Path -LiteralPath $KeystorePath)) {
    Write-Host "File kunci tidak ditemukan: $KeystorePath" -ForegroundColor Red
    Write-Host "Buat dulu dengan keytool (lihat README, bagian Build rilis)."
    exit 1
}

$secure = Read-Host "Kata sandi kunci rilis" -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    # Hanya untuk proses ini & proses Gradle yang dijalankannya.
    $env:KEYSTORE_PATH = (Resolve-Path -LiteralPath $KeystorePath).Path
    $env:STORE_PASSWORD = $plain
    $env:KEY_PASSWORD = $plain   # keystore PKCS12 memakai satu kata sandi untuk store & kunci

    Push-Location $projectRoot
    try {
        # --no-daemon: kata sandi tidak tertinggal di proses Gradle yang terus hidup.
        & .\gradlew.bat assembleRelease --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "Build rilis gagal (kode $LASTEXITCODE)." }
    } finally {
        Pop-Location
    }
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    Remove-Item Env:STORE_PASSWORD, Env:KEY_PASSWORD, Env:KEYSTORE_PATH -ErrorAction SilentlyContinue
    $plain = $null
}

$apk = Join-Path $projectRoot "app\build\outputs\apk\release\app-release.apk"
Write-Host ""
Write-Host "Selesai: $apk" -ForegroundColor Green
