#!/usr/bin/env bash
# Build Aria and put it on a phone. Works inside the devcontainer and on a plain Linux host.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
ADB_MODE="${ADB_MODE:-local}"        # host | usb | local
ADB_PORT="${ANDROID_ADB_SERVER_PORT:-5037}"
SERIAL="${ANDROID_SERIAL:-}"
VARIANT=debug

die() { printf 'error: %s\n' "$*" >&2; exit 1; }
info() { printf '==> %s\n' "$*" >&2; }

usage() {
  cat <<'USAGE'
Usage: scripts/phone.sh [--release] [-s SERIAL] COMMAND

  run                 build, install and start (default)
  build               build the APK only
  install             install the already built APK
  test [args]         unit tests
  ci [ARGS]           unit tests + build APK (for CI)
  logs                logcat of the running app
  why                 why did the app or its playback die (use --release for the official app)
  devices             list phones seen by adb
  pair IP:PORT [CODE] pair over Wi-Fi (Android 11+), once per computer
  connect IP:PORT     connect over Wi-Fi
  doctor              check the environment

The debug build is "Aria Dev" (ru.muz.dev) and lives next to the official app.
A release build needs ARIA_KEYSTORE, ARIA_KEYSTORE_PASSWORD, ARIA_KEY_ALIAS, ARIA_KEY_PASSWORD.

ADB_MODE: host  use the adb server of the host (default devcontainer)
          usb   run the server as root inside the container (usb devcontainer)
          local ordinary adb
USAGE
}

package_name() { [[ $VARIANT == debug ]] && echo ru.muz.dev || echo ru.muz; }
apk_path() { echo "$ROOT/app/build/outputs/apk/$VARIANT/app-$VARIANT.apk"; }

# Version of the running adb server (for example 41), empty if nothing listens.
server_version() {
  local reply
  reply="$(
    exec 2>/dev/null
    exec 3<>"/dev/tcp/127.0.0.1/$ADB_PORT" || exit 0
    printf '000chost:version' >&3
    timeout 3 head -c 12 <&3
  )" || true
  [[ $reply =~ ^OKAY0004([0-9a-fA-F]{4})$ ]] && echo $((16#${BASH_REMATCH[1]}))
  return 0
}

client_version() { "$ADB" version | sed -n '1s/.*version [0-9]*\.[0-9]*\.\([0-9]*\).*/\1/p'; }

ensure_adb() {
  command -v "$ADB" >/dev/null || die "adb not found"
  local server client
  case $ADB_MODE in
    host)
      server="$(server_version)"
      # Any adb command would silently start a server in the container, which has no USB access.
      [[ -n $server ]] || die "no adb server on 127.0.0.1:$ADB_PORT. Run 'adb start-server' on the HOST.
       (Needs Docker Engine on Linux; with Docker Desktop or rootless Docker 'host' network is not your host.)"
      client="$(client_version)"
      # On a mismatch adb kills the host server and starts its own.
      [[ $server == "$client" ]] || die "adb versions differ: host server 1.0.$server, container 1.0.$client.
       Update platform-tools on the host, or rebuild the container without cache."
      ;;
    usb)
      if [[ -z $(server_version) ]]; then
        mkdir -p "$HOME/.android"
        [[ -f $HOME/.android/adbkey ]] || "$ADB" keygen "$HOME/.android/adbkey"
        info "starting adb server as root (needed to open USB nodes)"
        sudo env HOME="$HOME" "$(command -v "$ADB")" start-server
      fi
      ;;
    local) "$ADB" start-server >/dev/null ;;
    *) die "unknown ADB_MODE: $ADB_MODE" ;;
  esac
}

pick_device() {
  ensure_adb
  local list ready=() serial state
  list="$("$ADB" devices | tail -n +2)"
  while read -r serial state _; do
    [[ -n ${serial:-} ]] || continue
    if [[ -n $SERIAL && $serial != "$SERIAL" ]]; then continue; fi
    case $state in
      device) ready+=("$serial") ;;
      unauthorized) info "$serial: confirm the USB debugging prompt on the phone" ;;
      no) info "$serial: no permissions, add a udev rule on the host" ;;
      *) info "$serial: $state" ;;
    esac
  done <<<"$list"
  ((${#ready[@]} > 0)) || die "no ready phone. USB: enable USB debugging. Wi-Fi: use 'pair' and 'connect'."
  ((${#ready[@]} == 1)) || die "several devices (${ready[*]}), choose one with -s SERIAL"
  SERIAL="${ready[0]}"
}

gradle() {
  cd "$ROOT"
  if [[ -f local.properties ]] && grep -q '^sdk\.dir=' local.properties; then
    local dir
    dir="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n1 | tr -d '\r')"
    [[ -d $dir ]] || die "local.properties points to a missing SDK ($dir). Remove the sdk.dir line."
  fi
  bash ./gradlew "$@"
}

build() {
  if [[ $VARIANT == release && ! -f ${ARIA_KEYSTORE:-} ]]; then
    info "ARIA_KEYSTORE is not set: the release APK will be signed with the debug key"
  fi
  gradle ":app:assemble${VARIANT^}" "$@"
  [[ -f $(apk_path) ]] || die "APK not found: $(apk_path)"
  info "APK: $(apk_path)"
}

install_apk() {
  local apk out
  apk="$(apk_path)"
  [[ -f $apk ]] || die "build first: $apk is missing"
  pick_device
  info "installing on $SERIAL"
  if ! out="$("$ADB" -s "$SERIAL" install -r "$apk" 2>&1)"; then
    printf '%s\n' "$out" >&2
    case $out in
      *INSTALL_FAILED_UPDATE_INCOMPATIBLE*)
        die "the installed $(package_name) is signed with another key. Nothing was removed.
       To replace it (ALL APP DATA IS LOST): adb -s $SERIAL uninstall $(package_name)" ;;
      *INSTALL_FAILED_USER_RESTRICTED*)
        die "the phone forbids installs over adb: allow 'Install via USB' in developer options" ;;
      *) die "install failed" ;;
    esac
  fi
  printf '%s\n' "$out"
}

start_app() { "$ADB" -s "$SERIAL" shell am start -n "$(package_name)/ru.muz.MainActivity" >/dev/null; }

logs() {
  pick_device
  local pid
  pid="$("$ADB" -s "$SERIAL" shell pidof -s "$(package_name)" | tr -d '\r')" || true
  [[ -n $pid ]] || die "$(package_name) is not running"
  exec "$ADB" -s "$SERIAL" logcat --pid="$pid"
}

why() {
  pick_device
  local pkg
  pkg="$(package_name)"
  echo "### Last process exits of $pkg (newest first)"
  "$ADB" -s "$SERIAL" shell dumpsys activity exit-info "$pkg" | head -n 80
  echo "### Crash buffer"
  "$ADB" -s "$SERIAL" logcat -b crash -d -t 150
  echo "### Foreground service, audio hardening, kills"
  "$ADB" -s "$SERIAL" logcat -b main,system -d |
    grep -E "AudioHardening|ForegroundServiceStartNotAllowed|ForegroundServiceDidNotStart|(Killing|am_kill|Process).*${pkg//./\\.}([^.]|$)" |
    tail -n 80 || echo "nothing found (the log may already have rotated)"
}

doctor() {
  echo "mode:        $ADB_MODE"
  echo "java:        $(java -version 2>&1 | grep -m1 version || echo missing)"
  echo "ANDROID_HOME: ${ANDROID_HOME:-not set}"
  echo "adb client:  1.0.$(client_version)"
  local server; server="$(server_version)"
  echo "adb server:  ${server:+1.0.}${server:-not running}"
  ensure_adb
  "$ADB" devices -l
}

while (($#)); do
  case $1 in
    --release) VARIANT=release; shift ;;
    -s) [[ $# -ge 2 ]] || die "-s needs a serial"; SERIAL="$2"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    *) break ;;
  esac
done

command_name="${1:-run}"
(($#)) && shift

case $command_name in
  run) pick_device; build; install_apk; start_app; info "started $(package_name)" ;;
  build) build "$@" ;;
  install) install_apk ;;
  test) gradle testDebugUnitTest "$@" ;;
  ci) gradle testDebugUnitTest ":app:assemble${VARIANT^}" "$@" ;;
  logs) logs ;;
  why) why ;;
  devices) ensure_adb; "$ADB" devices -l ;;
  pair) [[ $# -ge 1 ]] || die "pair IP:PORT [CODE]"; ensure_adb; "$ADB" pair "$@" ;;
  connect) [[ $# -eq 1 ]] || die "connect IP:PORT"; ensure_adb; "$ADB" connect "$1" ;;
  doctor) doctor ;;
  *) usage >&2; die "unknown command: $command_name" ;;
esac
