#!/bin/bash
# Installs or updates Stashr on a Mac with Apple Silicon. In Terminal:
#   curl -fsSL https://raw.githubusercontent.com/chunkymusk/stashr/main/install.sh | bash
# Removes the old version, keeps your library, playlists, settings and downloaded files.
set -euo pipefail

main() {
  local api='https://api.github.com/repos/chunkymusk/stashr/releases/latest'
  local apps='/Applications'
  fail() { echo "Error: $*" >&2; exit 1; }

  [ "$(uname -s)" = Darwin ] || fail 'this script is for Macs. On Windows use install.ps1.'
  # sysctl also answers 1 when Terminal itself runs under Rosetta
  [ "$(sysctl -n hw.optional.arm64 2>/dev/null || echo 0)" = 1 ] || fail 'Stashr needs a Mac with an Apple chip (M1 or newer).'

  tmp="$(mktemp -d)"
  mount="$tmp/mount"
  trap 'hdiutil detach "$mount" -quiet >/dev/null 2>&1 || true; rm -rf "$tmp"' EXIT

  echo 'Looking for the newest Stashr…'
  curl -fsSL "$api" -o "$tmp/release.json" || fail 'could not reach GitHub.'
  # In GitHub's answer each file lists its fingerprint before its address.
  local found url sum
  found="$(tr ',' '\n' < "$tmp/release.json" | awk -F'"' '
    /"digest"[ ]*:/ { d = $4 }
    /"browser_download_url"[ ]*:/ && /-mac-arm64\.dmg"/ { print d, $4; exit }')"
  sum="${found%% *}"; sum="${sum#sha256:}"
  url="${found##* }"
  case "$url" in
    https://github.com/chunkymusk/stashr/releases/download/*) ;;
    *) fail 'the newest release has no Mac version yet. Try again in a few minutes.' ;;
  esac
  [ "${#sum}" -eq 64 ] || fail 'the release has no fingerprint to check the download against.'

  echo "Downloading ${url##*/}…"
  curl -fL --progress-bar "$url" -o "$tmp/stashr.dmg"
  echo "$sum  $tmp/stashr.dmg" | shasum -a 256 -c - >/dev/null || fail 'the download is damaged or was changed, so it was not installed.'

  mkdir -p "$mount"
  hdiutil attach "$tmp/stashr.dmg" -nobrowse -readonly -quiet -mountpoint "$mount"
  [ -d "$mount/Stashr.app" ] || fail 'the disk image does not contain Stashr.'
  ditto "$mount/Stashr.app" "$tmp/Stashr.app"
  hdiutil detach "$mount" -quiet || true

  # The new copy is ready, so the old one can go. Ask it to quit first, so it can save.
  if pgrep -x Stashr >/dev/null 2>&1; then
    echo 'Closing Stashr…'
    osascript -e 'quit app "Stashr"' >/dev/null 2>&1 || true
    for _ in 1 2 3 4 5 6 7 8; do pgrep -x Stashr >/dev/null 2>&1 || break; sleep 1; done
    pkill -x Stashr >/dev/null 2>&1 || true
  fi
  [ -w "$apps" ] || { apps="$HOME/Applications"; mkdir -p "$apps"; }
  echo 'Installing (the old version is removed, your library stays)…'
  rm -rf "/Applications/Stashr.app" "/Applications/Fetchly.app" "$HOME/Applications/Stashr.app" "$HOME/Applications/Fetchly.app" 2>/dev/null || true
  ditto "$tmp/Stashr.app" "$apps/Stashr.app"
  # Stashr is not notarized by Apple; its fingerprint was checked above.
  xattr -cr "$apps/Stashr.app"

  # Old disk images in Downloads
  for old in "$HOME"/Downloads/Stashr-*-mac-*.dmg "$HOME"/Downloads/Fetchly-*.dmg; do
    if [ -f "$old" ]; then rm -f "$old" && echo "Removed old download ${old##*/}"; fi
  done

  open "$apps/Stashr.app"
  echo 'Done. Stashr is installed and open.'
}

main "$@"
