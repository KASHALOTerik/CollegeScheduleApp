# Расписание ИНК

Приложение и виджет для расписания Ишимбайского нефтяного колледжа (ishnk.ru): Android-версия (Kotlin) и iOS-порт (SwiftUI + WidgetKit).

- Полное дневное расписание с навигацией по датам.
- Напоминания за N минут до каждой пары (по умолчанию 5 минут).
- Виджет: следующая пара + обратный отсчёт + первая пара на завтра.
- Офлайн-кэш по датам, работа без интернета.
- Настройки: тема, сегмент группы, подгруппа, карточки пар, форматы, заголовок даты, виджет.
- Обратная связь (Telegram + очередь + локальный журнал + mailto) и проверка обновлений.

## Android: установка APK (sideload)

APK лежит в `app\build\outputs\apk\debug\app-debug.apk` и скопирован рядом с этим файлом как **Расписание ИНК.apk**.

1. На телефоне: **Настройки → Безопасность → Неизвестные источники** (или «Особые разрешения приложения» → этот файловый менеджер) — разрешить установку из неизвестных источников.
2. Скачайте `app-debug.apk` на телефон (через USB-кабель с режимом «Передача файлов», Google Drive, Telegram и т.п.).
3. Откройте APK проводником телефона → «Установить».
4. После первого запуска приложение само покажет список групп — выберите свою (РМ-26 = группа 550).

### Если установка блокируется

- **Android 8+**: при запуске нажмите «Настройки» в диалоге и разрешите для файлового менеджера.
- **«Приложение заблокировано из-за высокого уровня безопасности»** (MIUI/HyperOS): Настройки → Безопасность → Особые настройки приложений → неизвестные источники → включить.

### Что нужно приложению (Android)

- Сеть (для обновления расписания с сайта; кэш позволяет работать офлайн).
- Уведомления (для напоминаний — разрешите после запуска).
- Точный будильник (`setExactAndAllowWhileIdle`) — приложение само запросит, если ОС потребует.

## Android: сборка из исходников

```powershell
# Требуется JDK 17 и Android SDK (build-tools/platforms:android-34)
cd CollegeScheduleApp
$env:JAVA_HOME = 'C:\Путь\к\jdk-17'
$env:ANDROID_HOME = 'C:\...\Android\Sdk'
gradle clean assembleDebug
```

APK после сборки: `app\build\outputs\apk\debug\app-debug.apk`.

## iOS: установка IPA (sideload)

Готовый неподписанный IPA лежит в GitHub Releases: [v1.0.0-ios](https://github.com/KASHALOTerik/CollegeScheduleApp/releases/tag/v1.0.0-ios) (`IshnkSchedule-1.0.0.ipa`). Требуется iPhone с iOS 17.0 или новее.

1. Установите на компьютер **AltStore** (altstore.io) или **Sideloadly** (sideloadly.io). На TrollStore-совместимых iOS можно открыть IPA прямо через TrollStore.
2. Подключите iPhone и установите IPA через AltStore/Sideloadly. Подойдёт бесплатный Apple ID: приложение и виджет переподписываются на вашем устройстве. С бесплатным Apple ID подпись действует 7 дней — AltStore/Sideloadly продлевают её автоматически (раз в неделю нужен доступ к компьютеру/локальной сети).
3. Откройте приложение один раз — оно загрузит расписание. В настройках укажите сегмент группы (по умолчанию 550), подгруппу, тему и форматы.
4. Виджет: добавьте виджет «Расписание ИНК» на домашний экран (маленький или средний) и в его настройках укажите сегмент группы, подгруппу, тему, форматы и тумблеры. На iOS приложение и виджет не используют App Groups: у виджета свой кэш и своя конфигурация, он сам загружает расписание в окне 10:00–20:00.

### iOS: сборка из исходников

Собрать iOS-приложение можно только на macOS с Xcode (на Windows локальная сборка невозможна). В репозитории настроен CI: `.github/workflows/ios-build.yml` (GitHub Actions, `macos-15-intel`).

- Автоматически: push в `main` (при изменениях в `ios/**`, `samples/**`, workflow) или вручную (`workflow_dispatch`). IPA публикуется артефактом `IshnkSchedule-ipa`, а при push тега `v*-ios` — ещё и в GitHub Release.
- Вручную на Mac:

```bash
cd CollegeScheduleApp
xcodegen generate --spec ios/project.yml
xcodebuild -project ios/IshnkSchedule.xcodeproj -scheme IshnkSchedule \
  -configuration Release -sdk iphoneos -derivedDataPath build/DerivedData \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build
# затем упаковать build/DerivedData/Build/Products/Release-iphoneos/IshnkSchedule.app в Payload/ и zip → .ipa
```

- Проверка парсера без Xcode: `ios/Tests/ParserSelfTest.swift` (запускается в CI на Linux Swift и в macOS-job).

Документация: `WHAT.md` (что делает), `HOW.md` (как устроено), `PROC.md` (журнал шагов разработки).
