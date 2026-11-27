# PadInk APK — Сборка нативного приложения для Xiaomi Pad 8 Pro

Проект реализует принцип работы **SuperDisplay** для **Xiaomi Pad 8 Pro + Xiaomi Focus Pen**:
- Нативный перехват стилуса Android `MotionEvent` (240 Гц history, `AXIS_TILT`, `AXIS_ORIENTATION`, `ACTION_HOVER_MOVE`, кнопка на корпусе, ластик).
- Прямой USB-C туннель через `adb reverse tcp:19420 tcp:19420` (задержка 1–3 мс) и резервный Wi-Fi режим.
- Режим **Экран-планшет (SuperDisplay)** со стримингом монитора Windows и режим **Чистый графический планшет (Wacom Intuos)** без видеопотока.
- Боковая панель **ExpressKeys** и аппаратная защита от ладони.

## Способ 1 — Сборка APK в Android Studio (самый простой)
1. Распакуйте архив `PadInk-Android-APK-Project.zip`.
2. Откройте папку `PadInk-Android` в **Android Studio**.
3. Дождитесь синхронизации Gradle и нажмите **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Готовый файл появится по пути: `app/build/outputs/apk/debug/app-debug.apk`.
5. Перенесите `app-debug.apk` на **Xiaomi Pad 8 Pro** и установите (либо `adb install app-debug.apk`).

## Способ 2 — Сборка APK в облаке через GitHub Actions (БЕЗ Android Studio!)
1. Создайте бесплатный репозиторий на GitHub и загрузите туда файлы из папки `PadInk-Android` (включая `.github/workflows/build-apk.yml`).
2. Перейдите во вкладку **Actions** → **Build PadInk Android APK** → нажмите **Run workflow**.
3. Через ~2 минуты скачайте готовый **`PadInk-XiaomiPad8Pro-APK`** (`app-debug.apk`) прямо из раздела Artifacts и установите на планшет!

## Подключение к Windows
1. На ПК с Windows распакуйте `PadInk-Windows-Host.zip` и запустите `start_padink_host.bat` (для нативного Windows Ink в Photoshop/Krita — от имени Администратора).
2. Подключите Xiaomi Pad 8 Pro кабелем **USB-C** (с включённой «Отладкой по USB») — нажмите **USB-C** в APK, или введите показанный Wi-Fi IP-адрес ПК.
