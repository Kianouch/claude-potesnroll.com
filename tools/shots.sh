#!/bin/bash
# Captures d'écran de l'appli dans l'émulateur (job « captures-appli » de GitHub Actions).
# Parcourt : premier lancement, forum, feuille Plus, réglages, notification de test,
# mode nuit, visionneuse d'images, page hors ligne.
set -u
PKG=com.potesnroll.app
APK=$(ls apk/*.apk | head -1)
mkdir -p shots

shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; echo "capture $1"; }
tap() { python3 tools/uitap.py "$@" || echo "!! introuvable : $*"; }
back() { adb shell input keyevent BACK; sleep 1; }

adb install -r "$APK" || exit 1
adb logcat -c

adb shell am start -W -n $PKG/.MainActivity
shot 01-bienvenue 6
tap "Commencer" "C'est parti"; shot 02-notifications
tap "Activer les notifications"; sleep 2; tap "Allow" "Autoriser"; shot 03-batterie
tap "Plus tard"; shot 04-forum-jour 15

tap "Plus"; shot 05-plus-jour
tap "Réglages"; shot 06-reglages
adb shell input swipe 540 1700 540 500 300; sleep 1
tap "Réglages avancés"; shot 07-reglages-avances
tap "Tester les notifications"; sleep 10
adb shell cmd statusbar expand-notifications; shot 08-notification-test 3
adb shell cmd statusbar collapse; sleep 1
back; back

tap "Non lus"; shot 09-non-lus-jour 10

adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://youtu.be/dQw4w9WgXcQ" -n $PKG/.MainActivity
shot 09b-partage 8
back

adb shell cmd uimode night yes
shot 10-non-lus-nuit 12
tap "Accueil"; shot 11-forum-nuit 12
tap "Plus"; shot 12-plus-nuit
tap "Réglages"; shot 13-reglages-nuit
back

adb root; sleep 4; adb wait-for-device
adb shell am start -n $PKG/.ImageActivity --es url "https://www.gstatic.com/webp/gallery/1.jpg"
shot 14-image 8
back

adb shell svc wifi disable; adb shell svc data disable; sleep 3
adb shell am force-stop $PKG
adb shell am start -W -n $PKG/.MainActivity
shot 15-hors-ligne-nuit 8
adb shell svc wifi enable; adb shell svc data enable
adb shell cmd uimode night no

adb logcat -d -s AndroidRuntime:E > shots/plantages.txt
adb logcat -d | grep -iE "potesnroll|chromium" | tail -300 > shots/journal.txt
ls -la shots
