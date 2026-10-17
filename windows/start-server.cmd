@echo off
rem Menjalankan server MR-Stream di jendela ini, untuk mencoba sebelum memasang autostart.
rem Tutup jendela ini = server berhenti.
setlocal
cd /d "%~dp0..\server"

if not exist .env (
  echo File server\.env belum ada. Salin server\.env.example menjadi server\.env lalu isi.
  pause
  exit /b 1
)

if not exist node_modules (
  echo Memasang dependensi server...
  call npm ci --omit=dev
  if errorlevel 1 (
    echo npm ci gagal. Cek koneksi internet lalu coba lagi.
    pause
    exit /b 1
  )
)

echo Server berjalan. Biarkan jendela ini terbuka. Tekan Ctrl+C untuk berhenti.
node --env-file=.env src\index.js
pause
