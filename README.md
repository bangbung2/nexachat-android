# NexaChat Android

App Android super ringan (WebView + layanan notifikasi native, tanpa library tambahan).

## Langkah
1. Patch worker:  `python patch_worker.py worker.js`  lalu deploy ulang worker.
2. Upload folder ini ke repo GitHub (branch `main`).
3. (Opsional) Settings → Secrets and variables → Actions → Variables → `APP_URL` = URL worker.
   Kalau kosong, app akan menanyakan URL saat pertama dibuka.
4. Actions jalan otomatis → APK ada di tab Releases.

## Fitur
- Notifikasi pesan per chat (ketuk → langsung buka chat itu)
- Panggilan masuk: layar penuh di atas lock screen + nada dering & getar, tombol Terima / Tolak
- Panggilan tetap jalan saat app diminimalkan
- Upload file, download dokumen, kamera, mikrofon, lokasi
