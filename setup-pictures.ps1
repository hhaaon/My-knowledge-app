# Downloads what the app needs to draw pictures on this PC: about 5.3 GB, once. Safe to run again; it continues where it stopped.
$ErrorActionPreference = 'Stop'
$folder = Join-Path $HOME '.knowledge-app\pictures'
$hf = 'https://huggingface.co'
# Fixed versions with their checksums, so exactly the files that were tested are used.
$files = @(
    @{ Name = 'engine.zip'; Size = 33MB; Hash = 'd485f1439d70c6f2d7a768e2e69206281e591fc448da7da2cca22a8b23ac1550'
       Url = 'https://github.com/leejet/stable-diffusion.cpp/releases/download/master-1282-96eeca1/sd-master-96eeca1-bin-win-vulkan-x64.zip' }
    @{ Name = 'models\vae.safetensors'; Size = 337MB; Hash = '868fe7b343cc8f3a19dbcfcafbc3d5f888802be3f89bd81b65b3621a066ce8f3'
       Url = "$hf/Comfy-Org/flux2-klein-4B/resolve/5b3abca5c0dc1ecd4eaf3340868d09063fc1c965/split_files/vae/flux2-vae.safetensors" }
    @{ Name = 'models\flux.gguf'; Size = 2461MB; Hash = 'd1023499ef3f2f82ff7c50e6778495195c1b6cc34835741778868428111f9ff4'
       Url = "$hf/leejet/FLUX.2-klein-4B-GGUF/resolve/3b1f5a9dc3abb32238b053aeb3d823c30afdacbd/flux-2-klein-4b-Q4_0.gguf" }
    @{ Name = 'models\encoder.gguf'; Size = 2498MB; Hash = '7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5'
       Url = "$hf/Qwen/Qwen3-4B-GGUF/resolve/bc640142c66e1fdd12af0bd68f40445458f3869b/Qwen3-4B-Q4_K_M.gguf" }
)
New-Item -ItemType Directory -Force "$folder\models" | Out-Null

foreach ($file in $files) {
    $target = Join-Path $folder $file.Name
    # The app looks only for the final name, so it never uses a file that is not complete.
    $partial = "$target.partial"
    if (Test-Path $target) { Write-Host "Already there: $($file.Name)"; continue }
    Write-Host "Downloading $($file.Name), about $([math]::Round($file.Size / 1MB)) MB"
    $done = (Test-Path $partial) -and (Get-FileHash $partial -Algorithm SHA256).Hash -eq $file.Hash
    for ($try = 1; -not $done -and $try -le 20; $try++) {
        & curl.exe -fL --retry 5 -C - -o $partial $file.Url
        if ($LASTEXITCODE -eq 0) { break }
        Write-Host 'The connection was interrupted. Continuing...'; Start-Sleep -Seconds 3
    }
    if (-not (Test-Path $partial)) { Write-Host 'Nothing could be downloaded. Check the internet connection, then run this again.'; exit 1 }
    if ((Get-FileHash $partial -Algorithm SHA256).Hash -ne $file.Hash) {
        # A complete but wrong file cannot be continued.
        if ($LASTEXITCODE -eq 0) { Remove-Item $partial }
        Write-Host "$($file.Name) is not complete or not the expected file. Run this again."; exit 1
    }
    Move-Item $partial $target
}
if (-not (Test-Path "$folder\engine\sd-cli.exe")) { Expand-Archive "$folder\engine.zip" "$folder\engine" -Force }
if (-not (Test-Path "$folder\engine\sd-cli.exe")) { Write-Host 'The drawing program is missing from the download.'; exit 1 }
Write-Host ''
Write-Host 'Pictures are ready. The app starts drawing by itself while it runs; no restart is needed.'
