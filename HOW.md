# HOW.md — Как это будет сделано (архитектура и план)

## Решения из интервью (2026-12-09)
| Вопрос | Ответ |
|---|---|
| Группа | РМ-26, id в URL = **550** (по умолчанию; меняется в настройках) |
| Подгруппы | Показывать все, **«свою» помечать**; свою подгруппу = **1**, её же использует виджет |
| Виджет | Следующая пара + обратный отсчёт до звонка + первая завтрашняя пара |
| Напоминания | Уведомление за **15 минут** до начала каждой пары |
| Тема | Тёмная, приглушённая палитра (низкоконтрастная, не режет глаза) |
| Сборка | Я сам скачиваю JDK + Android SDK и собираю APK на этом ПК |

## Технологический стек
- **Язык:** Kotlin.
- **UI:** классические XML-раскладки + Material Components (Compose не берём — меньше риска сборки, стабильнее).
- **Сеть:** OkHttp (HTTP, сайт без HTTPS → `usesCleartextTraffic` / network security config).
- **Парсинг HTML:** jsoup. Реклама сайта полностью игнорируется: селекторы узкие, парсим только блоки расписания.
- **Хранение:** кэш расписания в SharedPreferences (JSON) по датам — работает офлайн для виджета.
- **Обновление/таймеры:** AlarmManager (периодическое обновление виджета ~1 раз/мин в рабочее время + одноразовые будильники-уведомления за 15 минут до каждой пары). Без WorkManager — меньше зависимостей.

## Ключевые источники данных
Дневная страница расписания:
`http://ishnk.ru/2025/site/schedule/group/550/{YYYY-MM-DD}`

- Сайт сам отдаёт актуальный день (с учётом верхней/нижней недели) — считать недели не нужно.
- На странице есть разделы «Расписание занятий группы», «Расписание экзаменов», «Основное расписание» и т.д. Парсер берёт **только** блоки пар текущего дня; реклама и прочий мусор отбрасываются.
- Формат времени: `1000 - 1120` → `HH:mm`, перемены указываются в блоке пары.

## Структура приложения (модуль `app`)
```
com.example.ishnkschedule
├─ model/Lesson.kt, DaySchedule.kt        // данные: пара, время, предмет, ауд., препод, подгруппа
├─ net/ScheduleFetcher.kt                 // HTTP-загрузка дневной страницы (550 + дата)
├─ parse/DayPageParser.kt                 // jsoup-парсер; игнорирует рекламу
├─ cache/ScheduleCache.kt                 // JSON в SharedPreferences по дате
├─ ui/MainActivity.kt                     // список расписания выбранного дня + навигация датами
├─ ui/SettingsActivity.kt                 // номер группы, подгруппа, время напоминания
├─ widget/ScheduleWidgetProvider.kt       // RemoteViews: след. пара + отсчёт + завтра 1-я
├─ widget/WidgetUpdateReceiver.kt         // тик каждые ~60 сек → пересчёт отсчёта, обновление виджета
├─ alarm/AlarmScheduler.kt                // AlarmManager: обновление виджета, уведомления -15 мин
└─ service/BootReceiver.kt                // восстановление таймеров после перезагрузки
```

## Логика «следующей пары» и завтра
- При каждом обновлении (синк или тик): из кэша берём сегодня → первая пара с `start >= now`; если нет — следующая ближайшая со всех дней недели.
- Завтра: загружаем `YYYY-MM-DD tomorrow`, показываем первую пару (время, предмет, ауд., препод).
- Отсчёт «до звонка»: до начала следующей пары; внутри пары показываем оставшееся время до конца/перемены? — решено: **только до начала следующего** (проще и понятнее), в виджете крупно.

## Сборка на этом ПК
1. Скачать JDK 17 (Adoptium Temurin zip) → распаковать в `C:\Users\Пользователь\.devtools\jdk17`.
2. Скачать Android command-line tools → распаковать, `sdkmanager` ставит platform-tools + platforms;android-34 + build-tools.
3. Gradle wrapper скачает сам Gradle + зависимости с Maven (AGP 8.x, Kotlin).
4. `./gradlew assembleDebug` → APK в `app/build/outputs/apk/debug/`. Подпись — debug-ключ (генерируется keytool автоматически), годится для ручной установки.

## Палитра темы (приглушённая тёмная)
- Фон: `#16171A`, карточки: `#22242A`
- Текст: `#E9E6DF`, вторичный: `#A3A09A`
- Акцент: приглушённый серо-синий `#9FB2D8`; пара завершена — затемнённая карточка
- Никаких кричащих цветов; отсчёт спокойным акцентом.

## Установка на телефон
Пользователь скачивает APK на телефон → «Неизвестные источники» → установка. Инструкция будет в README проекта.

---

# План исправлений багов (10.12.2026, см. WHAT.md)

## 1–4, 5, 6 — данные и главный экран
- **Lesson.kt:** добавить `date: Int` (YYYYMMDD, для сверки «это сегодня?») и `breakAfterMin: Int?` (перемена ПОСЛЕ этой пары, минуты).
- **DayPageParser.kt:** парсить `<span class="pl-1">перемена N мин</span>` из card-header каждой карточки пары → `breakAfterMin`. Убрать эвристический расчёт «обед» по разрыву.
- **ScheduleCache.kt:** сериализовать/десериализовать `dateIso` и `ba` (breakAfterMin); при загрузке проставлять `Lesson.date` из ключа даты.
- **MainActivity.kt:**
  - Перемена рисуется чипсом item_break.xml СРАЗУ ПОСЛЕ пары, к которой привязана (`breakAfterMin`), текст «Перемена · N мин», тусклый и мелкий.
  - Статусы («Идёт сейчас» / рамка следующей) — только когда отображаемый день == сегодня; вчера/прошедшие дни — всё полупрозрачно без статусов; будущие — без статусов.
  - Анимация перехода между днями (fade/slide) при смене даты.

## 7, 8 — виджет
- **WidgetRefresher.kt:** «следующая пара» = первая ещё НЕ НАЧАВШАЯСЯ пара сегодня (start > now); если таких нет — текст «Дальше пар нет. Это последняя». Строка «Завтра» НИКОГДА не скрывается: при отсутствии кэша завтра — текст «Расписание ещё неизвестно»; при пустом завтрашнем дне — существующий «Завтра занятий нет».

## 9 — уведомления
- **AlarmScheduler.kt:** планировать уведомление за -15 мин от РЕАЛЬНОГО начала каждой пары сегодня (не «первая пара дня»).
- **NotificationReceiver.kt:** по extras (дата + номер пары) достать из кэша реальную пару, посчитать её время и текст: «Скоро начнётся II пара (10:00) — СД, ауд. 205» (римская цифра, реальное время старта, первая подгруппа с аудиторией).

## 10 — вёрстка
- **item_lesson.xml:** добавить marginStart у статус-чипа (отступ от номера пары).

## Сборка (после всех правок)
- JAVA_HOME = `C:\Users\Пользователь\.devtools\jdk-17.0.21.1+2` (фактический путь; Adoptium-пути из исходного плана на ПК нет), ANDROID_HOME = `%LOCALAPPDATA%\Android\Sdk`. Переменные задаются inline в одной команде PowerShell перед вызовом gradle.bat.
- Gradle 8.9 из установленного (`C:\Users\Пользователь\.devtools\gradle-8.9`), без gradlew wrapper; `clean assembleDebug`; при успехе скопировать APK в корень проекта как «Расписание ИШНК.apk».

## Статус плана исправлений — выполнен 11.12.2026
Все 10 пунктов плана реализованы (см. PROC.md, шаг 12). Финальная чистая сборка: BUILD SUCCESSFUL (32s). APK «Расписание ИШНК.apk» (6,45 МБ) обновлён в корне проекта. Не проверено на устройстве юзера.

---

# Роли и версионирование (12.12.2026)

## Роли файлов
Полный каталог ролей каждого файла — в WHAT.md, раздел «Роли файлов проекта». Здесь дублировать не нужно: сначала смотреть WHAT.md.

## Версионирование через GitHub
- Remote: `https://github.com/KASHALOTerik/CollegeScheduleApp.git`, ветка `main`.
- Правило юзера (требование раунда от 12.12.2026): **перед** правками кода текущее состояние должно быть закоммичено и запушено на GitHub — чтобы в репозитории существовала каждая версия; **после** правок — поднять версию (`versionCode`/`versionName` в `app/build.gradle`) и снова закоммитить+запушить.
- Неотслеживаемое: `.gradle/`, `build/`, `app/build/`, `local.properties`, `*.apk` (см. `.gitignore`; артефакты сборки ранее были разархивированы из индекса).
- Аутентификация — Git Credential Manager, команды git работают non-interactively (без запроса пароля).

## Сборка (фактические пути на этом ПК)
- JAVA_HOME: `C:\Users\Пользователь\.devtools\jdk-17.0.21.1+2`; ANDROID_HOME: `%LOCALAPPDATA%\Android\Sdk`.
- Gradle 8.9 без wrapper: `C:\Users\Пользователь\.devtools\gradle-8.9\bin\gradle.bat clean assembleDebug`. Скрипты — только ASCII (PS 5.1 читает .ps1 как cp1251).

---

# План раунда от 12.12.2026 (7 багов)

## Общий подход
Свайпы дней переносим на ViewPager2 — это меняет MainActivity радикально, поэтому все остальные правки делаем ПЕРЕД ним (парсер, вёрстка кнопки), чтобы каждое изменение было проверено отдельно. Финальный порядок: парсер → «Сегодня» → ViewPager2/флипы/мигание → скорость → версия/APK/commit+push.

## Баг 1 — перемена после последней пары
- Парсер уже корректен: `breakAfterMin` = значение из `span.pl-1` «перемена N мин» в card-header той же карточки; у последней пары span.pl-1 нет → null.
- Проверить рендер: чип рисуется ДОДЬЯ по breakAfterMin > 0; артефакт — если чип привязан к индексу, а не к значению. Исправить в bindRow/renderLessons только если подтвердится.

## Баг 2 — мигание цвета/альфы при загрузке дня
- Кандидаты: (а) fade+translate анимация в `changeDay` @120–132; (б) toggling прогресса/пустоты строки; (в) сброс alpha строк в bindRow.
- Решение: убрать fade/alpha-анимации смены дня; оставшийся переход — только page-transformer ViewPager2 (без затемнения). Если мигание останется — искать источник в renderLessons.

## Баг 3 — кнопка «Сегодня» шире и по центру
- В activity_main.xml: `btn_today` из строкной панели вынести/расширить — ширина match_parent или значительная доля, гравитация center_horizontal; стрелки и дата остаются в верхней панели.

## Баг 4 — ViewPager2 вместо GestureDetector.onFling
- Фактов нет: фрагментов, RecyclerView и ViewPager2-зависимости в проекте нет → всё с нуля:
  - `DayPagerAdapter` (FragmentStateAdapter) на Int-ключи = индекс дня от даты (daysFromToday), чтобы позицииWere не дублировались;
  - `DayPageFragment` — рендерит день по кэшу/сети (логика showDate переезжает в фрагмент);
  - MainActivity: ViewPager2 вместо ScrollView+list, стрелки/«Сегодня» вызывают setCurrentItem(0)/smoothScrollToPosition.
- Зависимость: `implementation "androidx.viewpager2:viewpager2:<стабильная>"` в app/build.gradle.

## Баг 5 — скорость загрузки
- showDate уже network-first (кэш → фоновый fetch + re-render) — не ломать. Оптимизации: не ждать сеть при пустом кэше дольше таймаутов; проверить, что параллельные запросы дней (если есть) не блокируют UI; OkHttp-таймауты 15s/30s — сократить connect до ~8s если узкое место.

## Баг 7 — пропавшие преподаватели
- Доказано диагностикой: desktop `span.d-none.d-md-block.changesPair` («преп. ФИО», иногда без пробела после точки) НЕТ у части пар на ряде дат; мобильный `span.d-md-none.h5 … span.Staff[title=ФИО]` присутствует каждый день.
- Правка extractTeacher (@172–180): основной путь — как есть; fallback —mobile `span.Staff[title]`, срезанный по своему wrap (card/wrap), ФИО из атрибута title; допускать desktop-спаны без класса `changesPair` (по «преп.» префиксу или структуре).

## Версия и релиз раунда
- Bump versionCode/versionName в app/build.gradle → `clean assembleDebug` → APK в корень как «Расписание ИШНК.apk» → commit+push. Промежуточный commit-push — до правок (сделано: HEAD 88e3c76).

## Итог раунда (12.12.2026)
- Реализовано всё по плану выше; детали кода — PROC.md «Шаг 14c». Версия bumped до versionCode 2 / «1.1», viewpager2:1.1.0. Сборка BUILD SUCCESSFUL (~22s). APK в корне проекта. Финальный commit+push выполнен.

---

# Система обратной связи (16.12.2026, PA-0.11 → PA-0.12)

- **Основной канал:** Telegram Bot API `sendMessage`. Токен и chat_id — константы в `net/FeedbackSender.kt` (репозиторий публичный; риск принят пользователем). Контекст (версия, Android, устройство) подставляется автоматически, пользователь вводит только текст.
- **Офлайн:** `net/FeedbackQueue.kt` — SharedPreferences + JSON, до 50 записей (старейшие вытесняются). Flush при следующем успешном сетевом цикле: DayPageFragment (после fetchAndSave) и WidgetUpdateReceiver.fetchAndCache (после save в кэш).
- **Фолбэк без VPN (PA-0.12):** Telegram блокируется в РФ без VPN, поэтому при его недоступности сообщение дублируется в локальный файл `/storage/emulated/0/Android/data/com.example.ishnkschedule/files/feedback_outbox.txt` (`net/FeedbackLog.kt`, видно через USB/файловый менеджер) и открывается mailto-черновик письма на `valeeverikink@mail.ru` (EMAIL в FeedbackSender). Без почтового клиента остаётся очередь + файл; flush до сих пор досылает только в Telegram.

---

# iOS-порт (17.12.2026, версия 1.0.0)

## Стек и структура
- **SwiftUI**, минимальная версия iOS 17.0, только iPhone, только портрет. Проект генерируется XcodeGen из `ios/project.yml` (сам `.xcodeproj` в git не хранится).
- `ios/Shared/` — общий код приложения и виджета: `Models.swift` (Lesson, Subgroup, LessonStatus, форматирование ФИО/номера пары), `DateUtil.swift` (даты, окно загрузки 10–20, school day), `ScheduleParser.swift` (порт `DayPageParser.kt`), `ScheduleCache.swift` (UserDefaults-кэш `day_<iso>`/`fetch_<iso>`, TTL 60 мин, KEEP_DAYS 60, `clearAll`), `ScheduleApi.swift` (HTTP `http://ishnk.ru/...`, ATS-исключение для ishnk.ru).
- `ios/IshnkSchedule/` — приложение: `IshnkApp` + `AppDelegate` (UNUserNotificationCenter delegate, deep link `ishnk://`), `AppState` (выбранная дата, revision, обновления), `ScheduleLoader`, `RootView` + `DayPageView` (TabView-пейджер дней, кэш-первый, сеть только для видимой страницы и только в окне 10–20, предзагрузка завтра от сегодня, retry), `LessonCardView`, `SettingsView`, `FeedbackDialogView`, `Prefs`, `Theme`, `Reminders`, `UpdateChecker`, `Feedback`.
- `ios/IshnkScheduleWidget/ScheduleWidget.swift` — WidgetKit-расширение (`AppIntentConfiguration`, `AppIntentTimelineProvider`, `.systemSmall`/`.systemMedium`). Все настройки Android-виджета перенесены в AppIntent-параметры (сегмент группы, подгруппа, тема, форматы, тумблеры). **App Groups не используются**: виджет хранит свой кэш в `UserDefaults.standard` и сам ходит на сайт, если кэш не свежий и сейчас окно 10–20; основное приложение после загрузки вызывает `WidgetCenter.shared.reloadAllTimelines()`. Поэтому у виджета своя конфигурация (задаётся при добавлении/долгом нажатии на виджет).
- Таймлайн виджета: шаг 15 минут от now до min(now+6ч, now+24ч) плюс границы (полночь, 5:00, начало/конец пар сегодня/завтра), не больше 64 записей, policy `.atEnd`. Отсчёт — `Text(timerInterval:countsDown:)`.
- Напоминания: `UNUserNotificationCenter`, идентификаторы `ishnk-reminder-<iso>-<pair>`, лимит 60, планирование на сегодня и завтра по кэшу, при тапе — открытие нужной даты.
- Обновления: `https://raw.githubusercontent.com/KASHALOTerik/CollegeScheduleApp/main/ios-update.json` (отдельный манифест, Android `update.json` не тронут). Сравнение `version_code` с `CFBundleVersion`; автопроверка при запуске в окне 17:00–07:30 и не чаще раза в 24 ч; ручная проверка тоже ставит отметку времени. «Скачать» открывает `download_url` (IPA в GitHub Releases) во внешнем браузере; при пустом URL — тост.
- Обратная связь: `FeedbackService` — Telegram Bot API, очередь `feedback_queue` (до 50), журнал `Documents/feedback_outbox.txt`, mailto-фолбэк `valeeverikink@mail.ru`; контекст `ИНК <версия> · iOS <версия ОС> · <модель>`.
- Android-код, `update.json` и Gradle-файлы не изменялись.

## Сборка и релиз (CI)
- `.github/workflows/ios-build.yml`:
  - job `parser-test` — `ubuntu-latest` + контейнер `swift:6.0`, компилирует `Shared/*.swift` + `ParserSelfTest.swift` (копируется в `main.swift`) и запускает самотест на `samples/` (12-08=3, 12-09=4, 12-10=4).
  - job `build` — `macos-15-intel` (Xcode 16.4): XcodeGen 2.49.1 скачивается готовым zip с GitHub Releases (не `brew install` — на раннере он идёт минутами), `xcodegen generate --spec ios/project.yml`, `xcodebuild -configuration Release -sdk iphoneos ... CODE_SIGNING_ALLOWED=NO`, упаковка `Payload/IshnkSchedule.app` → `IshnkSchedule-<version>.ipa`, artifact `IshnkSchedule-ipa`, при failure — artifact `xcodebuild-log`. На push тега `v*-ios` — `gh release create` с IPA (permissions `contents: write`).
- Bundle ID: `com.ishnk.schedule` и `com.ishnk.schedule.widget`; `MARKETING_VERSION` 1.0.0, `CURRENT_PROJECT_VERSION` 1; `ios-update.json`: `version_code` 1, `version_name` 1.0.0, `download_url` = релиз `v1.0.0-ios` / `IshnkSchedule-1.0.0.ipa`.
- Грабли CI: `macos-14` GitHub больше не поддерживает (мгновенный cancel, аннотация «configuration not supported»); `macos-15` (arm64) простоял в очереди 15 минут и упал по capacity («job was not acquired by Runner»); `macos-15-intel` запускается сразу. В Linux-контейнере `swift:6.0` shell по умолчанию `sh`, поэтому для шага нужен `shell: bash` (иначе `set -o pipefail` падает). В Swift `await` нельзя использовать справа от `&&` (ошибка «'await' cannot appear to the right of a non-assignment operator»).
- Локально на Windows iOS-сборка невозможна: нужен macOS + Xcode. На реальном устройстве приложение не запускалось.

## Роли iOS-файлов
- `ios/project.yml` — спецификация XcodeGen (таргеты, Info.plist, зависимости, схемы).
- `ios/Shared/*.swift` — общая логика (модели, парсер, кэш, API, даты).
- `ios/IshnkSchedule/*.swift` — UI и логика приложения; `Info.plist`, `Assets.xcassets/AppIcon.appiconset`.
- `ios/IshnkScheduleWidget/ScheduleWidget.swift`, `Info.plist` — виджет.
- `ios/Tests/ParserSelfTest.swift` — самотест парсера на `samples/`.
- `ios-update.json` — манифест обновлений iOS.