# Builds and runs the app for this PC and, through Tailscale, for the phone.
param([switch]$ResetPassword)   # prints a link to choose a new password for the owner
$ErrorActionPreference = 'Stop'
$port = if ($env:SERVER_PORT) { $env:SERVER_PORT } else { 8080 }

if (-not (Test-Path "$PSScriptRoot\backend\application-local.yml")) {
    Write-Host 'backend\application-local.yml is missing. See "One-time setup" in docs\guide.md.'; exit 1
}
if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) {
    Write-Host "Port $port is already in use. Is the app already running in another window?"; exit 1
}

Set-Location "$PSScriptRoot\frontend"
if (-not (Test-Path node_modules)) { npm.cmd ci; if ($LASTEXITCODE) { exit 1 } }
npm.cmd run build
if ($LASTEXITCODE) { Write-Host 'The frontend could not be built.'; exit 1 }

# The app refuses unknown host names, so tell it this PC's private Tailscale name.
$tailscale = "$env:ProgramFiles\Tailscale\tailscale.exe"
$name = ''
$public = $false
if (Test-Path $tailscale) {
    try { $name = ((& $tailscale status --json | Out-String | ConvertFrom-Json).Self.DNSName).TrimEnd('.') } catch { }
    try { $public = [bool](& $tailscale funnel status --json | Out-String | ConvertFrom-Json).AllowFunnel } catch { }
}
$env:KNOWLEDGE_ALLOWED_HOST = $name
$env:KNOWLEDGE_RESET_PASSWORD = "$ResetPassword".ToLower()

# Keep the PC (not the screen) awake while this window is open, so the phone can reach it.
$power = Add-Type -PassThru -Name Power -Namespace Knowledge -MemberDefinition `
    '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint flags);'
if (-not $power::SetThreadExecutionState([uint32]2147483649)) { Write-Host 'Warning: the PC may still go to sleep.' }

Write-Host ''
Write-Host "On this PC:  http://localhost:$port"
if ($name) {
    Write-Host "On iPhone:   https://$name"
    if ($public) { Write-Host '             open to the internet, so the phone does not need Tailscale' }
    else { Write-Host '             only for devices with Tailscale switched on' }
}
else { Write-Host 'On iPhone:   not available, because Tailscale is not connected' }
Write-Host 'Press Ctrl+C to stop.'
Write-Host ''

Set-Location "$PSScriptRoot\backend"
.\mvnw.cmd -q spring-boot:run '-Dspring-boot.run.profiles=local'
