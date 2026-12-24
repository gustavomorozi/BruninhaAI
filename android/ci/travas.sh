#!/usr/bin/env bash
# Confere o APK pronto: nada nele pode ler ou tocar a tela de outros aplicativos (banco, senhas).
# Decisão do dono em 24/12/2026: o app não tem Modo Piloto. Permissão nova só entra se for posta aqui de propósito.
set -euo pipefail
apk=$1
aapt=${2:-$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)/aapt2}

permitidas='INTERNET ACCESS_NETWORK_STATE ACCESS_LOCAL_NETWORK RECORD_AUDIO SYSTEM_ALERT_WINDOW FOREGROUND_SERVICE
FOREGROUND_SERVICE_SPECIAL_USE FOREGROUND_SERVICE_MICROPHONE POST_NOTIFICATIONS RECEIVE_BOOT_COMPLETED
SCHEDULE_EXACT_ALARM USE_EXACT_ALARM READ_CALENDAR WAKE_LOCK CAMERA WRITE_SETTINGS PACKAGE_USAGE_STATS TURN_SCREEN_ON'
# Quem tem um destes serviços lê a tela, as notificações, o que é digitado, ou manda no aparelho.
proibidos='BIND_ACCESSIBILITY_SERVICE|BIND_NOTIFICATION_LISTENER_SERVICE|BIND_INPUT_METHOD|BIND_DEVICE_ADMIN|BIND_AUTOFILL_SERVICE|BIND_CREDENTIAL_PROVIDER_SERVICE|BIND_VPN_SERVICE|mediaProjection'

permissoes=$("$aapt" dump permissions "$apk" | tr -d '\r')
manifesto=$("$aapt" dump xmltree --file AndroidManifest.xml "$apk" | tr -d '\r')
[ -n "$manifesto" ] && grep -q INTERNET <<<"$permissoes" || { echo "não consegui ler o APK"; exit 1; }

erro=0
while read -r p; do
  curta=${p##*.}
  [[ $p == *DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION ]] && continue
  if [[ $p != android.permission.* ]] || ! grep -qw -- "$curta" <<<"$permitidas"; then echo "::error::permissão fora da lista: $p"; erro=1; fi
done < <(sed -n "s/^uses-permission[^:]*: name='\([^']*\)'.*/\1/p" <<<"$permissoes")
if grep -E "$proibidos" <<<"$manifesto"; then echo "::error::serviço que alcança outros aplicativos"; erro=1; fi
# O Android oferece ao assistente o conteúdo da tela aberta; a sessão tem de recusar.
grep -rqE 'disabledShowContext = SHOW_WITH_ASSIST or SHOW_WITH_SCREENSHOT' "$(dirname "$0")/../app/src/main/java" ||
  { echo "::error::a sessão do assistente não recusa o conteúdo da tela"; erro=1; }
# 0x20 = mediaProjection: gravar ou fotografar a tela.
while read -r tipo; do
  if (( tipo & 0x20 )); then echo "::error::serviço que captura a tela"; erro=1; fi
done < <(sed -n 's/.*foregroundServiceType([^)]*)=\(0x[0-9a-f]*\).*/\1/p' <<<"$manifesto")
[ $erro = 0 ] && echo "travas: ok"
exit $erro
