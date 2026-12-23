#!/usr/bin/env bash
# Liga um emulador no GitHub Actions, roda os testes de aparelho e guarda as capturas de tela.
set -euo pipefail
cd "$(dirname "$0")/.."
imagem="system-images;android-35;google_apis;x86_64"
sdk="$ANDROID_HOME/cmdline-tools/latest/bin"
echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm.rules >/dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --name-match=kvm
(yes || true) | "$sdk/sdkmanager" "$imagem" emulator platform-tools >/dev/null
echo no | "$sdk/avdmanager" create avd -n teste -k "$imagem" -d pixel_7_pro
"$ANDROID_HOME/emulator/emulator" -avd teste -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 >/dev/null 2>&1 &
adb="$ANDROID_HOME/platform-tools/adb"
timeout 300 "$adb" wait-for-device
timeout 300 "$adb" shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
"$adb" shell settings put global window_animation_scale 0
"$adb" install -r app/build/outputs/apk/debug/app-debug.apk
"$adb" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
pacote=io.github.gustavomorozi.bruninha
"$adb" logcat -c
"$adb" shell am instrument -w "$pacote.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/saida.txt
mkdir -p capturas
"$adb" pull "/sdcard/Android/data/$pacote/files/capturas/." capturas/ || true
"$adb" logcat -d -b crash > capturas/quedas.txt || true
grep -q '^OK (' /tmp/saida.txt
