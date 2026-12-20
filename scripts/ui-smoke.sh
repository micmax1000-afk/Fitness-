#!/bin/bash
# Prova dell'app su un telefono virtuale: installa, riempie l'app con dati finti, apre le schermate e fa tocchi casuali.
set -u
APK=${1:-app-debug.apk}
PKG=com.micmax.cibo
OUT=ui-shots
mkdir -p "$OUT"
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb install -r -g "$APK" || exit 1
adb logcat -c
shot() { sleep "${2:-4}"; adb exec-out screencap -p > "$OUT/$1.png"; echo "schermata: $1"; }
alive() { adb shell pidof $PKG >/dev/null; }
why() { adb logcat -d -s AndroidRuntime:E | tail -60; adb logcat -d -s AndroidRuntime:E | tail -60 > "$OUT/crash.txt" || true; }
start() { adb shell am start -W -n $PKG/.MainActivity "$@" >/dev/null; }

start
shot 01-home 6
alive || { echo "::error::L'app si e' chiusa all'avvio"; why; exit 1; }

start --es action backup
for i in $(seq 1 15); do sleep 2; adb logcat -d -s CIBO_SELFTEST:* | grep -q 'BACKUP' && break; done
BK=$(adb logcat -d -s CIBO_SELFTEST:* | grep -o 'BACKUP.*' | tail -1)
echo "Dati: $BK"
case "$BK" in
  BACKUP\ bytes=*importati=0/0*) ;;
  *) echo "::error::Esporta/importa non funziona ($BK)"; adb logcat -d -s AndroidRuntime:E | tail -30; exit 1;;
esac

start --es action reminders
for i in $(seq 1 15); do sleep 2; adb logcat -d -s CIBO_SELFTEST:* | grep -q 'REMINDERS' && break; done
RM=$(adb logcat -d -s CIBO_SELFTEST:* | grep -o 'REMINDERS.*' | tail -1)
echo "Promemoria: $RM"
case "$RM" in
  REMINDERS\ count=4\ meds=1\ visite=1\ pdf=true\ peso=62.0*) ;;
  *) echo "::error::I promemoria o il referto non funzionano ($RM)"; adb logcat -d -s AndroidRuntime:E | tail -30; exit 1;;
esac

start --es action reminders
for i in $(seq 1 15); do sleep 2; adb logcat -d -s CIBO_SELFTEST:* | grep -q 'TRAIN' && break; done
TR=$(adb logcat -d -s CIBO_SELFTEST:* | grep -o 'TRAIN.*' | tail -1)
echo "Allenamento: $TR"
case "$TR" in
  TRAIN\ settimana=[0-9]*\ tabata=235\ scheda=19) ;;
  *) echo "::error::I conti dell'allenamento non tornano ($TR)"; exit 1;;
esac

for i in $(seq 1 10); do sleep 1; adb logcat -d -s CIBO_SELFTEST:* | grep -q 'ACQUA' && break; done
AQ=$(adb logcat -d -s CIBO_SELFTEST:* | grep -o 'ACQUA.*' | tail -1)
echo "Acqua: $AQ"
[ "$AQ" = "ACQUA accesi=5 ririaccesi=5 spenti=0" ] || { echo "::error::I promemoria per bere non tornano ($AQ)"; exit 1; }

for a in homefitness homehealth homefood steps sleep train plans runplan generator moves coach coachchat kitchenchat challenges challenge fittest moveinfo equip tabata acts hc body meds visits emergency report diary water calc recipes recipe cooking menu shopping settings progress reminderslist startworkout addmeal web; do
  start --es action $a
  shot "02-$a" 6
  alive || { echo "::error::L'app si e' chiusa nella schermata $a"; why; exit 1; }
  adb shell input keyevent KEYCODE_BACK
  adb shell input keyevent KEYCODE_BACK
  sleep 1
done
start
shot 03-home-con-dati 4

# tema scuro: home, Progressi e Impostazioni devono restare leggibili anche di notte (1.9.0, 1.11.0)
adb shell cmd uimode night yes >/dev/null 2>&1 || true
start --es action homefood
shot 04-home-scuro 5
start --es action homefitness
shot 04-home-fitness-scuro 5
alive || { echo "::error::L'app si e' chiusa nella home Fitness in tema scuro"; why; exit 1; }
alive || { echo "::error::L'app si e' chiusa in tema scuro"; why; exit 1; }
start --es action progress
shot 04-progressi-scuro 5
alive || { echo "::error::L'app si e' chiusa nei Progressi in tema scuro"; why; exit 1; }
adb shell input keyevent KEYCODE_BACK; sleep 1
start --es action settings
shot 04-impostazioni-scuro 5
alive || { echo "::error::L'app si e' chiusa nelle Impostazioni in tema scuro"; why; exit 1; }
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell cmd uimode night no >/dev/null 2>&1 || true
start --es action homefood
shot 05-home-chiaro 4

# carattere grande (1.3x): Progressi e Impostazioni non devono tagliarsi ne' chiudersi (1.11.0)
adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
start --es action homefitness
shot 06-home-fitness-font-grande 5
alive || { echo "::error::L'app si e' chiusa nella home Fitness con carattere grande"; why; exit 1; }
start --es action progress
shot 06-progressi-font-grande 5
alive || { echo "::error::L'app si e' chiusa nei Progressi con carattere grande"; why; exit 1; }
adb shell input keyevent KEYCODE_BACK; sleep 1
start --es action settings
shot 06-impostazioni-font-grande 5
alive || { echo "::error::L'app si e' chiusa nelle Impostazioni con carattere grande"; why; exit 1; }
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
start --es action homefood
shot 07-home-font-normale 4

adb shell monkey -p $PKG --throttle 150 --ignore-timeouts --pct-syskeys 0 --pct-appswitch 0 -s 7 300 >"$OUT/monkey.txt" 2>&1
tail -3 "$OUT/monkey.txt"
alive || { echo "::error::L'app si e' chiusa durante i tocchi casuali"; why; exit 1; }
echo "Prova completata"
