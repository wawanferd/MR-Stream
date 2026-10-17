<#
.SYNOPSIS
  Memperbarui kode MR-Stream di mini PC lalu me-restart server.

.EXAMPLE
  Di Terminal (Admin):
    cd C:\MR-Stream
    powershell -ExecutionPolicy Bypass -File windows\update.ps1
#>
$ErrorActionPreference = 'Stop'
$TaskName = 'MR-Stream Server'
$repoDir = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$serverDir = Join-Path $repoDir 'server'

Write-Host 'Mengambil versi terbaru...'
& git -C $repoDir pull --ff-only
if ($LASTEXITCODE -ne 0) {
    Write-Host 'git pull gagal. Pastikan tidak ada file yang kamu ubah selain server\.env.' -ForegroundColor Red
    exit 1
}

Write-Host 'Memasang dependensi...'
Push-Location $serverDir
try {
    & npm ci --omit=dev
    if ($LASTEXITCODE -ne 0) { throw 'npm ci gagal' }
} finally {
    Pop-Location
}

if (Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue) {
    Write-Host 'Me-restart server...'
    Stop-ScheduledTask -TaskName $TaskName
    # Stop-ScheduledTask hanya menghentikan cmd.exe; pastikan node-nya juga berhenti.
    Get-CimInstance Win32_Process -Filter "Name = 'node.exe'" |
        Where-Object { $_.CommandLine -like '*--env-file=.env*src\index.js*' } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
    Start-Sleep -Seconds 2
    Start-ScheduledTask -TaskName $TaskName
}
Write-Host 'Selesai.' -ForegroundColor Green
