# AstroLife 0.1.1 — сборка APK

Проект Kotlin + WebView, JDK 17, Android SDK Platform 36, AGP 8.10.1, Gradle 8.11.1. Android 8+. Это исходники, не проверенный APK.

## Android Studio
1. Установите Android Studio с Android SDK Platform 36 и Build Tools 35.0.0 через SDK Manager, JDK 17.
2. Распакуйте архив, откройте папку AstroLife (в ней settings.gradle.kts). Для первой синхронизации нужен интернет.
3. Если Studio просит Gradle, выберите установленный Gradle 8.11.1 (https://gradle.org/releases/). Wrapper JAR не включён, поскольку не удалось получить его из сети. При наличии Gradle можно создать wrapper командой `gradle wrapper --gradle-version 8.11.1`.
4. Выберите Build → Generate App Bundles or APKs → Generate APKs (название зависит от версии Studio). Или выполните `gradle :app:assembleDebug`, `build-apk.bat` (Windows) / `./build-apk.sh` (Linux/macOS).
5. Файл: `app/build/outputs/apk/debug/app-debug.apk`. Установите на телефон или запустите в эмуляторе. Debug APK подписывается отладочным ключом и предназначен для теста.

## Без Android Studio — GitHub Actions
Создайте репозиторий (можно приватный), загрузите **содержимое** AstroLife, включая скрытую папку `.github`. Actions → AstroLife APK → Run workflow (или push в main). При успешной сборке скачайте артефакт AstroLife-debug-APK и распакуйте APK. Другой артефакт — неподписанный AAB. Workflow подготовлен, но здесь не запускался.

## Интернет
См. README.md: Node.js сервер, astronomy-engine, HTTPS reverse proxy. После развёртывания в приложении откройте Профиль → Интернет, задайте HTTPS адрес сервера и нажмите «Подключить». Ключ OpenAI задаётся на сервере; без настройки ИИ не работает. Не включайте публичный ИИ до внедрения авторизации/квот. Не передавайте ключ в APK.

## Публикация
В Android Studio используйте Generate Signed App Bundle, создайте собственный upload key, выберите release и AAB. Храните ключ и пароли отдельно, не в репозитории. Проверьте текущие требования Google Play, заполните Data safety, разместите политику конфиденциальности. Проверьте астрономические расчёты и сетевые сценарии на устройствах. Отладочную сборку не публикуйте.

## Проверки и ограничения
В этой среде нет Android SDK и Gradle, сетевое скачивание недоступно. Компиляция Kotlin, сборка APK/AAB, сервер и Android WebView на телефоне не проверены. Изменены версия AGP, конфигурация CI, скрипты сборки, отступы системных панелей и CSS. Основной функционал прежнего MVP сохранён; расширенные годовые и почасовые прогнозы не реализованы. Предпросмотр — Chromium, демонстрационные профили и локально подготовленные эфемериды Swiss Ephemeris, не ответы сервера Astronomy Engine. В приложении эти профили не вшиты.
