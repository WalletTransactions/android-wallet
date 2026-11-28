#!/usr/bin/env bash
# Будит тестовый телефон и снимает блокировку «свайп» — перед проверками на устройстве.
#
#   bash tools/phone-wake.sh              — Huawei P20 Pro (основной тестовый)
#   bash tools/phone-wake.sh <serial>     — другое устройство (adb devices -l)
#
# Что делает: проверяет, что adb видит устройство (при «unauthorized» один раз
# перезапускает adb-сервер — на практике это зависшее соединение, а не отозванная
# авторизация), будит экран KEYCODE_WAKEUP, свайпом вверх снимает блокировку «Проведите
# вверх» и проверяет результат. С PIN, графическим ключом и биометрией не работает:
# в этом случае выходит с кодом 2 и ничего не вводит. Идемпотентен: бодрствующий
# разблокированный телефон не трогает.
#
# Интервал засыпания телефона — 10 минут (settings system screen_off_timeout 600000).
# Коды выхода: 0 — разбужен и разблокирован; 1 — устройство недоступно; 2 — блокировка
# осталась (PIN/ключ).
set -euo pipefail

SERIAL="${1:-${ANDROID_SERIAL:-WCR0218713001466}}"
ADB=(adb -s "$SERIAL")

state() { adb devices | awk -v s="$SERIAL" '$1 == s { print $2 }'; }

if [[ "$(state)" != "device" ]]; then
    echo "устройство $SERIAL: '$(state)' — перезапускаю adb-сервер"
    adb kill-server >/dev/null 2>&1 || true
    adb start-server >/dev/null 2>&1
    for _ in 1 2 3 4 5; do
        [[ "$(state)" == "device" ]] && break
        sleep 1
    done
fi
if [[ "$(state)" != "device" ]]; then
    echo "устройство $SERIAL недоступно (состояние: '$(state)'): подключите кабель" \
         "или подтвердите отладку по USB на телефоне" >&2
    exit 1
fi

awake()  { "${ADB[@]}" shell dumpsys power | grep -q 'mWakefulness=Awake'; }
locked() { "${ADB[@]}" shell dumpsys window policy | grep -m1 -q 'showing=true'; }

if ! awake; then
    "${ADB[@]}" shell input keyevent KEYCODE_WAKEUP
    sleep 1.5
fi
if locked; then
    "${ADB[@]}" shell input swipe 540 1900 540 500 300
    sleep 1.5
fi

if awake && ! locked; then
    echo "ok: $SERIAL бодрствует и разблокирован"
else
    echo "блокировка не снялась на $SERIAL (PIN или графический ключ?) — введите вручную" >&2
    exit 2
fi
