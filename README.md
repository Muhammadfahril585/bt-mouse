# Mouse BT — HP Android jadi mouse PC, tanpa install apa pun di PC

Aplikasi Android yang membuat HP berperan sebagai **mouse Bluetooth HID**. PC
(Windows / macOS / Linux) melihat HP sebagai mouse biasa karena driver HID
sudah bawaan sistem. **Tidak ada aplikasi yang perlu dipasang di PC.**

---

## 1. Jawaban singkat soal metode

| Metode | Install di PC? | Bisa? | Catatan |
|---|---|---|---|
| **Bluetooth HID (dipakai di proyek ini)** | **Tidak** | ✅ | Android 9+ benar-benar bisa jadi perangkat HID. PC langsung mendeteksi sebagai mouse. Ini satu-satunya jalan "cukup install di HP". |
| Wi-Fi / hotspot, hanya app di HP | Tidak | ❌ | PC tidak punya layanan yang menerima perintah mouse dari jaringan. Tidak ada port/protokol bawaan untuk menyuntik gerakan kursor. Browser di PC juga tidak bisa menggerakkan kursor sistem. |
| Wi-Fi + agen kecil di PC | Ya (1 file) | ✅ | Perlu server kecil di PC (Python/Node) yang memanggil `SendInput` / `xdotool` / `CGEvent`. Bisa dibuat 1 file tanpa pip, tapi tetap "install sesuatu". |
| Wi-Fi + RDP / remote desktop | Tidak (built-in) | ⚠️ | Yang terjadi justru sebaliknya: layar PC yang tampil di HP, dan butuh Remote Desktop diaktifkan di PC. |

Jadi: **Bluetooth = tanpa PC install. Wi-Fi = mustahil tanpa bantuan di sisi PC.**
Proyek ini memakai Bluetooth.

---

## 2. Fitur

- Kursor bergerak mengikuti usapan jari (sensitivitas bisa diatur).
- **Roda gulir di gambar mouse bisa dipakai**: usap naik/turun untuk gulir cepat
  (dengan momentum), ketuk panah atas/bawah untuk satu langkah, tahan untuk berulang.
- Klik kiri, klik kanan, klik tengah (tombol besar di bawah + gestur).
- Klik ganda: ketuk dua kali cepat.
- Gulir vertikal dan horizontal lewat dua jari (cadangan).
- **Drag**: tekan-tahan 0,45 detik, tombol kiri terkunci; ketuk sekali untuk lepas.
- Gambar mouse di layar yang menyala saat tombol ditekan.
- Ingat PC terakhir dan mencoba menyambung otomatis.
- Nama Bluetooth HP bisa diganti sesaat jadi “Fahril Mouse” (bisa dikembalikan).
- Dijaga foreground service: pendaftaran mouse tidak batal saat kamu pindah ke
  pengaturan Bluetooth PC untuk memasangkan.
- Tombol belakang/maju tersedia di descriptor (bit 3 dan 4) bila nanti mau dipakai.

Gestur:

| Gerakan | Aksi |
|---|---|
| 1 jari geser | gerakkan kursor |
| 1 jari ketuk | klik kiri |
| ketuk 2× cepat | klik ganda |
| 1 jari tahan 0,45 s | drag (kunci tombol kiri) |
| **usap roda gulir naik/turun** | **gulir cepat, lanjut sendiri (momentum)** |
| **ketuk panah atas/bawah di roda** | **gulir 1 langkah** |
| **tahan panah di roda** | **gulir berulang** |
| 2 jari geser | gulir + horizontal (cadangan) |
| 2 jari ketuk | klik kanan |
| 3 jari ketuk | klik tengah |

---

## 3. Struktur

```
bt-mouse/
├── app/src/main/AndroidManifest.xml
├── app/src/main/res/values/strings.xml
├── app/src/main/java/com/fahril/btmouse/
│   ├── MainActivity.java     # UI, izin, tombol, pengiriman laporan
│   ├── MouseService.java     # foreground service penjaga pendaftaran HID
│   ├── Hid.java              # instance HidMouse bersama UI + service
│   ├── HidMouse.java         # BluetoothHidDevice + HID report descriptor
│   └── MousePadView.java     # area sentuh + gambar mouse + gestur
├── app/build.gradle.kts
├── build.gradle.kts
├── settings.gradle.kts
└── build.sh                  # build APK tanpa Android Studio
```

Report HID yang dikirim tiap saat (5 byte):

```
[ tombol ][ dx ][ dy ][ wheel ][ pan ]
```

---

## 4. Cara build

Syarat: Android 9 (API 28) ke atas, HP punya Bluetooth (dan PC punya
Bluetooth/dongle BT).

### A. Android Studio
Buka folder `bt-mouse/`, tunggu Gradle sync, lalu **Build → Build APK**.
APK ada di `app/build/outputs/apk/debug/`.

### B. Tanpa Android Studio (JDK 17 + Android SDK)
```bash
export ANDROID_HOME=$HOME/Android/Sdk
./build.sh
adb install -r MouseBT.apk
```

### C. Tanpa PC sama sekali (GitHub Actions)
`.github/workflows/build.yml` sudah disiapkan: push folder ini ke repo GitHub,
APK muncul sebagai artifact/release. Cocok kalau hanya punya HP.

---

## 5. Cara pakai

1. Nyalakan Bluetooth di HP **dan** PC.
2. Buka aplikasi, izinkan izin Bluetooth (dan izin notifikasi).
3. Di **PC**: Settings → Bluetooth & devices → **Add device** → pilih nama
   **Bluetooth HP-mu** (bukan “Fahril Mouse”). Aplikasi ini tidak membuat
   perangkat Bluetooth baru — yang tampil di PC selalu nama Bluetooth HP,
   misalnya “Redmi Note 12” atau nama yang kamu set di pengaturan HP.
4. Mau PC menampilkan “Fahril Mouse”? Centang
   **“Tampilkan di PC sebagai ‘Fahril Mouse’”** di aplikasi. Itu mengganti nama
   Bluetooth HP (bisa dikembalikan dengan menghapus centang). Kalau PC masih
   melihat nama lama, matikan-nyalakan Bluetooth HP sekali.
5. Setelah tersambung, status di HP jadi *Tersambung ke …* dan ada notifikasi
   “Mouse BT”. Gerakkan jari di area mouse untuk menggerakkan kursor.
6. Kalau gagal, tekan **Hubungkan ke PC** → pilih PC yang sudah dipasangkan,
   atau pilih *“Pasangkan dari PC”* untuk membuat HP bisa ditemukan 5 menit.

Pendaftaran mouse dijaga oleh **foreground service** (notifikasi “Mouse BT”),
jadi tidak batal saat kamu pindah ke pengaturan Bluetooth PC untuk memasangkan.
Menutup aplikasi dari daftar recent juga tidak mematikan mouse selama notifikasi
masih ada.

---

## 6. Kalau bermasalah

- **Nama “Fahril Mouse” tidak muncul di PC** → normal. Windows memakai nama
  Bluetooth HP. Centang opsi ganti nama di aplikasi kalau mau nama itu.
- **PC tidak menemukan HP** → pakai menu “Pasangkan dari PC”, HP hanya
  terlihat selama 5 menit. Pastikan notifikasi “Mouse BT” masih ada.
- **Tersambung tapi kursor diam** → hapus pairing di kedua sisi
  (PC: Remove device, HP: Forget), lalu pasangkan ulang. Cek juga notifikasi
  “Mouse BT” masih hidup; kalau service dimatikan, pendaftaran HID ikut hilang.
- **Muncul sebagai keyboard, bukan mouse** → hapus perangkat di kedua sisi,
  lalu pasangkan ulang.
- **Samsung / Xiaomi tertentu** → beberapa ROM membatasi peran HID Device;
  coba matikan Battery Saver dan izinkan “Autostart”.
- **Gulir terasa terbalik** → di `MousePadView.flushScroll()`, ubah
  `listener.onScroll(-dir, 0)` menjadi `onScroll(dir, 0)`.
- **Setelah PC restart** → sambung ulang lewat tombol **Hubungkan ke PC**;
  sebagian PC tidak auto-reconnect perangkat HID.

---

## 7. Langkah lanjutan yang disarankan

1. ~~Foreground service~~ → sudah ada (`MouseService.java`).
2. **Auto-reconnect** ke PC terakhir saat aplikasi dibuka (sudah ada versi
   dasarnya lewat `connectLastSilently()`).
3. **Mode keyboard** (pakai `SUBCLASS1_COMBO` + descriptor keyboard) sehingga
   satu HP bisa jadi mouse + keyboard.
4. **Mode Wi-Fi opsional**: satu file agen di PC (Python tanpa dependensi,
   memakai `ctypes` + `SendInput`), lalu tambahkan pengirim UDP di app.
   Ini perlu kalau PC tidak punya Bluetooth sama sekali.
5. Tombol “Matikan” untuk menghentikan service dari notifikasi.
