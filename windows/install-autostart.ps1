<#
.SYNOPSIS
  Menjalankan server MR-Stream otomatis setiap Windows menyala (tanpa perlu login),
  lalu membuka firewall untuk server dan Jellyfin, khusus dari jaringan Tailscale.

.EXAMPLE
  Klik kanan Start > Terminal (Admin), lalu:
    cd C:\MR-Stream
    powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1

  Menghapus lagi:
    powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1 -Uninstall
#>
param(
    [switch]$Uninstall
)

$ErrorActionPreference = 'Stop'
$TaskName = 'MR-Stream Server'
# Semua alamat Tailscale ada di rentang ini (100.64.0.0 - 100.127.255.255).
$TailscaleRange = '100.64.0.0/10'

function Stop-MrStreamServer {
    Stop-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
    # Stop-ScheduledTask hanya menghentikan cmd.exe; pastikan node-nya juga berhenti.
    Get-CimInstance Win32_Process -Filter "Name = 'node.exe'" |
        Where-Object { $_.CommandLine -like '*--env-file=.env*src\index.js*' } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force }
}

function Fail($message) {
    Write-Host ''
    Write-Host "GAGAL: $message" -ForegroundColor Red
    exit 1
}

$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
$isAdmin = (New-Object Security.Principal.WindowsPrincipal($identity)).IsInRole(
    [Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Fail 'Buka PowerShell/Terminal sebagai Administrator (klik kanan > Run as administrator).'
}

if ($Uninstall) {
    Stop-MrStreamServer
    Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false -ErrorAction SilentlyContinue
    Get-NetFirewallRule -DisplayName 'MR-Stream*' -ErrorAction SilentlyContinue | Remove-NetFirewallRule
    Write-Host 'Autostart dan aturan firewall MR-Stream sudah dihapus.' -ForegroundColor Green
    exit 0
}

$serverDir = (Resolve-Path (Join-Path $PSScriptRoot '..\server')).Path
$envFile = Join-Path $serverDir '.env'
if (-not (Test-Path $envFile)) {
    Fail "File $envFile belum ada. Salin server\.env.example menjadi server\.env lalu isi."
}

$envText = Get-Content $envFile -Raw
if ($envText -match 'ganti-dengan-kode-rahasia') {
    Fail 'ACCESS_CODE di server\.env masih contoh. Ganti dengan kode rahasia kamu sendiri.'
}
$port = 8080
if ($envText -match '(?m)^\s*PORT\s*=\s*(\d+)') { $port = [int]$Matches[1] }

$node = Get-Command node -ErrorAction SilentlyContinue
if (-not $node) {
    Fail 'Node.js belum terpasang. Jalankan: winget install OpenJS.NodeJS.LTS  (lalu buka Terminal baru).'
}
$nodePath = $node.Source
$nodeMajor = [int]((& $nodePath --version).TrimStart('v').Split('.')[0])
if ($nodeMajor -lt 20) {
    Fail "Node.js terlalu lama (v$nodeMajor). Butuh versi 20 atau lebih baru."
}

if (-not (Test-Path (Join-Path $serverDir 'node_modules'))) {
    Write-Host 'Memasang dependensi server (npm ci)...'
    Push-Location $serverDir
    try {
        & npm ci --omit=dev
        if ($LASTEXITCODE -ne 0) { Fail 'npm ci gagal. Cek koneksi internet lalu coba lagi.' }
    } finally {
        Pop-Location
    }
}

$logDir = Join-Path $serverDir 'logs'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$logFile = Join-Path $logDir 'server.log'

# Jalankan lewat cmd supaya output server tersimpan di logs\server.log.
$command = "/c `"`"$nodePath`" --env-file=.env src\index.js >> logs\server.log 2>&1`""
$action = New-ScheduledTaskAction -Execute 'cmd.exe' -Argument $command -WorkingDirectory $serverDir
$trigger = New-ScheduledTaskTrigger -AtStartup
$principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$settings = New-ScheduledTaskSettingsSet `
    -AllowStartIfOnBatteries `
    -DontStopIfGoingOnBatteries `
    -StartWhenAvailable `
    -MultipleInstances IgnoreNew `
    -RestartCount 999 `
    -RestartInterval (New-TimeSpan -Minutes 1) `
    -ExecutionTimeLimit (New-TimeSpan -Seconds 0)

Stop-MrStreamServer
Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Principal $principal `
    -Settings $settings -Description 'Server sinkronisasi nonton bareng MR-Stream' -Force | Out-Null
Write-Host "Autostart '$TaskName' terpasang (jalan otomatis saat Windows menyala)." -ForegroundColor Green

# HP hanya boleh masuk lewat Tailscale; jaringan lain (WiFi umum, dll.) tetap tertutup.
$rules = @(
    @{ Name = 'MR-Stream Server'; Port = $port },
    @{ Name = 'MR-Stream Jellyfin'; Port = 8096 }
)
foreach ($rule in $rules) {
    Get-NetFirewallRule -DisplayName $rule.Name -ErrorAction SilentlyContinue | Remove-NetFirewallRule
    New-NetFirewallRule -DisplayName $rule.Name -Direction Inbound -Protocol TCP -LocalPort $rule.Port `
        -RemoteAddress $TailscaleRange -Action Allow -Profile Any | Out-Null
}
Write-Host "Firewall dibuka untuk port $port dan 8096, hanya dari Tailscale." -ForegroundColor Green

Start-ScheduledTask -TaskName $TaskName
Write-Host 'Menyalakan server...'
Start-Sleep -Seconds 4
try {
    $health = Invoke-RestMethod -Uri "http://127.0.0.1:$port/api/health" -TimeoutSec 5
    $sources = ($health.sources -join ', ')
    if (-not $sources) { $sources = 'belum ada (cek JELLYFIN_URL / R2_BUCKET di .env)' }
    Write-Host ''
    Write-Host "BERHASIL. Server MR-Stream jalan di port $port. Sumber film: $sources" -ForegroundColor Green
    $tailscaleIp = $null
    $tailscale = Get-Command tailscale -ErrorAction SilentlyContinue
    if ($tailscale) { $tailscaleIp = (& $tailscale.Source ip -4 2>$null | Select-Object -First 1) }
    if ($tailscaleIp) {
        Write-Host "Alamat server untuk aplikasi di HP:  $($tailscaleIp.Trim()):$port" -ForegroundColor Cyan
    }
} catch {
    Write-Host ''
    Write-Host 'Server belum menjawab. 20 baris terakhir log:' -ForegroundColor Yellow
    if (Test-Path $logFile) { Get-Content $logFile -Tail 20 }
    Fail 'Perbaiki masalah di atas (biasanya isi server\.env), lalu jalankan skrip ini lagi.'
}
