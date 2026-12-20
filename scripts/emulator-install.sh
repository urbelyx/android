#!/usr/bin/env bash
# Единственный способ поставить приложение на эмулятор для проверки.
# 1) удаляет с эмулятора все пакеты ru.urbelyx.*;
# 2) собирает отладочную сборку из свежего origin/develop (отдельная чистая копия, без локальных правок) и ставит только её;
# 3) сверяет коммит, зашитый в APK, с develop и что на эмуляторе стоит именно этот файл — иначе останавливается;
# 4) открывает приложение и снимает экран входа.
# Запуск: scripts/emulator-install.sh [папка для снимка]   (по умолчанию ~/Downloads/urbelyx-app-shots)
set -euo pipefail

repo="$(cd "$(dirname "$0")/.." && pwd)"
shots="${1:-$HOME/Downloads/urbelyx-app-shots}"
package="ru.urbelyx.staff"
work="$(mktemp -d)"
trap 'git -C "$repo" worktree remove --force "$work/src" >/dev/null 2>&1 || true; rm -rf "$work"' EXIT

# adb и Java 17 берутся из Android SDK и системы, даже если их нет в PATH.
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
[ -d "$sdk/platform-tools" ] && export PATH="$sdk/platform-tools:$PATH"
[ -d "$sdk" ] && export ANDROID_HOME="$sdk"
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
  [ -n "$JAVA_HOME" ] && export JAVA_HOME
fi
command -v adb >/dev/null || { echo "Нет adb (нет Android SDK в $sdk)"; exit 1; }
adb get-state >/dev/null 2>&1 || { echo "Эмулятор не запущен"; exit 1; }

git -C "$repo" fetch -q origin develop
develop="$(git -C "$repo" rev-parse origin/develop)"
git -C "$repo" worktree add -q --detach "$work/src" "$develop"
echo "develop: $develop"

for installed in $(adb shell pm list packages | tr -d '\r' | sed -n 's/^package://p' | grep -i urbelyx || true); do
  echo "Удаляю $installed"
  adb uninstall "$installed" >/dev/null
done
left="$(adb shell pm list packages | tr -d '\r' | grep -i urbelyx || true)"
[ -z "$left" ] || { echo "Не удалились: $left"; exit 1; }

(cd "$work/src/android" && ./gradlew -q --no-daemon :app:assembleDebug)
apk="$(ls "$work"/src/android/app/build/outputs/apk/debug/*.apk | head -1)"

built="$(unzip -p "$apk" assets/build-commit.txt)"
[ "$built" = "$develop" ] || { echo "СТОП: в сборке коммит $built, а develop — $develop"; exit 1; }

adb install -r "$apk" >/dev/null
path="$(adb shell pm path "$package" | tr -d '\r' | sed -n 's/^package://p' | head -1)"
adb pull -q "$path" "$work/installed.apk" >/dev/null
[ "$(shasum -a 256 < "$apk")" = "$(shasum -a 256 < "$work/installed.apk")" ] || { echo "СТОП: на эмуляторе не тот файл"; exit 1; }

adb shell monkey -p "$package" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 6
mkdir -p "$shots"
shot="$shots/login-${develop:0:7}.png"
adb exec-out screencap -p > "$shot"
echo "Стоит: $package, коммит $develop"
echo "Снимок: $shot"
