# Installs or updates Stashr on Windows. In PowerShell:
#   irm https://raw.githubusercontent.com/chunkymusk/stashr/main/install.ps1 | iex
# Removes the old version, keeps your library, playlists, settings and downloaded files.
& {
  $ErrorActionPreference = 'Stop'
  $ProgressPreference = 'SilentlyContinue' # the progress bar makes downloads many times slower
  [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

  Write-Host 'Looking for the newest Stashr...'
  $release = Invoke-RestMethod 'https://api.github.com/repos/chunkymusk/stashr/releases/latest' -UseBasicParsing
  $version = $release.tag_name -replace '^v', ''
  $asset = $release.assets | Where-Object { $_.name -eq "Stashr-Setup-$version.exe" } | Select-Object -First 1
  if (-not $asset) { throw 'The newest release has no Windows installer yet. Try again in a few minutes.' }

  $dir = Join-Path ([IO.Path]::GetTempPath()) ('stashr-' + [guid]::NewGuid().ToString('N'))
  New-Item -ItemType Directory $dir | Out-Null
  try {
    $setup = Join-Path $dir $asset.name
    Write-Host ("Downloading Stashr {0} ({1:N0} MB)..." -f $version, ($asset.size / 1MB))
    Invoke-WebRequest $asset.browser_download_url -OutFile $setup -UseBasicParsing
    $sum = 'sha256:' + (Get-FileHash $setup -Algorithm SHA256).Hash.ToLower()
    if ($sum -ne $asset.digest) { throw 'The download is damaged or was changed, so it was not installed. Try again.' }

    # Ask it to close first, so it can save; then make sure.
    $running = Get-Process Stashr, Fetchly -ErrorAction SilentlyContinue
    if ($running) {
      $running | ForEach-Object { [void]$_.CloseMainWindow() }
      Start-Sleep 3
      Get-Process Stashr, Fetchly -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    }

    Write-Host 'Installing (the old version is removed, your library stays)...'
    $p = Start-Process $setup -ArgumentList '/S' -Wait -PassThru
    if ($p.ExitCode -ne 0) { throw "The installer stopped with code $($p.ExitCode)." }

    # Old installers in Downloads
    $downloads = (New-Object -ComObject Shell.Application).NameSpace('shell:Downloads').Self.Path
    if ($downloads) {
      Get-ChildItem $downloads -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '^(Stashr|Fetchly)-Setup-[\d.]+( \(\d+\))?\.exe$' } |
        ForEach-Object { Remove-Item $_.FullName -ErrorAction SilentlyContinue; Write-Host "Removed old installer $($_.Name)" }
    }

    $key = Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*' -ErrorAction SilentlyContinue | Where-Object { $_.DisplayName -eq 'Stashr' } | Select-Object -First 1
    $exe = if ($key -and $key.UninstallString -match '^"([^"]+)\\[^\\"]+"') { Join-Path $Matches[1] 'Stashr.exe' }
    if ($exe -and (Test-Path $exe)) { Start-Process $exe }
    Write-Host "Done. Stashr $version is installed." -ForegroundColor Green
  } finally {
    Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
  }
}
