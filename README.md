# DroidWeave Win.apk runtime (experimental fork)

Неофициальный AGPL-3.0 форк [Win.apk](https://github.com/israel2176/win.apk) на базе upstream `0e5555c3` с локальными исправлениями DroidWeave для ARM64-трансляции, ввода и запуска Android-приложений в окне Windows.

## Скачать и запустить

1. Откройте [Releases](../../releases) и скачайте `Win.apk-windows-x64.zip`.
2. Распакуйте архив целиком в любую папку.
3. Запустите `Win.apk/Win.apk.exe`.
4. Нажмите **Install app** или перетащите свой `.apk` / `.xapk` / `.apkm` / `.apks` в окно библиотеки.

Сборка не подписана: Windows SmartScreen может предупредить — «Подробнее» → «Выполнить в любом случае».

## Важно

- Приложения запускаются с правами вашего пользователя Windows **без песочницы**. Ставьте только APK из источников, которым доверяете.
- Поддерживаются `x86_64` и `arm64-v8a`; только `armeabi-v7a` не работает.
- Это экспериментальная сборка, а не официальный релиз Win.apk. Ошибки и отсутствие совместимости с конкретными приложениями возможны.
- Сборка: Windows x64, `WINAPK_SILENT_TEST=OFF` (обычный звук), ARM64 JIT включён.

## Лицензия

Исходники и бинарники форка распространяются по GNU AGPL v3.0 — см. [LICENSE](LICENSE) и [THIRD_PARTY_NOTICES.txt](THIRD_PARTY_NOTICES.txt). Upstream: https://github.com/israel2176/win.apk.
