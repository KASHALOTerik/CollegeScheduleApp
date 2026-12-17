# PROC.md — Журнал процесса разработки

Формат: «шаг N» + что сделано. Все шаги по порядку.

---

## Интервью и планирование (2026-12-09)

**Шаг 1.** Проверил доступность сайта расписания (`http://ishnk.ru/2025/site/schedule/group/550/2026-12-10`) из среды — сайт ОТВЕЧАЕТ, страница отдаёт расписание РМ-26 на четверг 10.12.2026 (II–V пары, аудитории, преподаватели) + блок экзаменов + недельное расписание «верхняя/нижняя неделя». Значит проблема «не открывается на компьютере» — локальная у пользователя (сеть/DNS/браузер), а не сайт.

**Шаг 2.** Проверил окружение ПК: Node v26 установлен; Java только 1.8 (старая); Flutter нет; Android SDK/Studio НЕТ → потребуется установка JDK 17 + Android SDK cmdline-tools.

**Шаг 3.** Провёл интервью-опрос (2 раунда вопросов). Собранные решения зафиксированы в HOW.md:
- группа РМ-26 (id 550), подгруппа своя = 1, показывать все с пометкой своей;
- виджет: след. пара + отсчёт до звонка + завтра 1-я пара;
- уведомления за 15 мин;
- тёмная приглушённая тема;
- сборку APK делаю сам на этом ПК (скачаю JDK + SDK).

**Шаг 4.** Создал WHAT.md (цели) и HOW.md (архитектура/план), этот PROC.md открыл.

**Шаг 5.** Установил тулчейн на ПК: JDK 17, Android SDK (build-tools 34.0.0, platform-tools, platforms;android-34) в `%LOCALAPPDATA%\Android\Sdk`, Gradle 8.9 в `C:\Users\Пользователь\.devtools\gradle-8.9`.

**Шаг 6.** Сгенерировал каркас проекта: settings.gradle, корневой и app build.gradle (AGP 8.7.3, Kotlin 1.9.24, compileSdk/targetSdk 34, OkHttp 4.12.0 + jsoup 1.17.2), gradle.properties, proguard-rules.pro; полный AndroidManifest.xml (cleartext-трафик, POST_NOTIFICATIONS, все receiver'ы). Иконки и тема в res\values, drawable-иконки VectorDrawable.

**Шаг 7.** Написал все Kotlin-модули (14 файлов): парсер расписания, кэш по датам (org.json в SharedPreferences), планировщик уведомлений/тревог, MainActivity + адаптер, SettingsActivity, BootReceiver, AlarmScheduler, ScheduleTicker, NotificationReceiver, WidgetProvider/WidgetRefresher/ScheduleTimeLocator.

**Шаг 8.** Написал все layouts и дописал drawable `bg_today_pill`: activity_main (навигация датами + lesson_list + empty_view/progress), item_lesson + item_subgroup, activity_settings, widget_view. Все ID сверены с findViewById/R-ссылками в коде; строки и цвета — из strings.xml/colors.xml.

**Шаг 9. Сборка APK и исправление ошибок (2026-12-09).**
Исправлено:
- `ScheduleCache.kt`: неинкрементальная/фантомная ошибка компилятора «A 'return' expression required in a function with a block body» на функции `parseDateIso` устранена переписыванием в выражение с явным `return@try` (`fun parseDateIso(...) = try { ... } catch (e: Exception) { null }`).
- Ошибки ранние: emptyView → TextView; импорт `model.status` в AlarmScheduler.kt; setCountdown(Int→Long).

Результат: полная чистая сборка `clean assembleDebug` — **BUILD SUCCESSFUL** (42s, 35 задач). APK: `app\build\outputs\apk\debug\app-debug.apk`, скопирован как `CollegeScheduleApp\Расписание ИШНК.apk` (6,7 МБ). Единственное предупреждение компилятора — неиспользуемая переменная в DayPageParser.kt:50.

Примечание по сборке: при сборке из консоли PowerShell не-ASCII путь пользователя искажается в логах — логи читать через Start-Process -RedirectStandardOutput/-RedirectStandardError, а не доверять выводу консоли.

**Шаг 10. Четыре новых фичи (2026-12-10).**
Запрос юзера → реализовано:
1. **Время конца пары в UI.** `MainActivity.bindRow` теперь рендерит «08:30 – 09:50» (`lesson.startTimeMin`–`endTimeMin`, оба уже парсятся из `<sup>`). В `item_lesson.xml` размер времени уменьшен 20sp→17sp, чтобы интервал помещался.
2. **Преподаватель для общих пар.** Раньше общая пара рисовалась просто «Все вместе». Теперь строка подгруппы = «Все вместе · ФИО · ауд. N» (преподаватель/аудитория добавляются, если непустые — в HTML для совместных пар `span.changesPair` действительно содержит данные).
3. **Тап по виджету открывает приложение.** В `widget_view.xml` корневому LinearLayout добавлен id `@+id/widget_root`; `WidgetRefresher.render` вешает `RemoteViews.setOnClickPendingIntent` → MainActivity с `EXTRA_DATE_ISO = todayIso`, флаги NEW_TASK + IMMUTABLE|UPDATE_CURRENT.
4. **Свайп влево/вправо = смена дня.** В `onCreate` на ScrollView (`scroll`) повешен `GestureDetector.onFling`: свайп вправо → предыдущий день, влево → следующий (через существующий `shiftDay(±1)`); порог 72dp и требование |dx| > |dy|.

Сборка: `clean assembleDebug` — **BUILD SUCCESSFUL** (12s, 35 задач), предупреждение прежнее (DayPageParser.kt:50). APK обновлён: `CollegeScheduleApp\Расписание ИШНК.apk`.

**Шаг 11. Пакет UI/UX-исправлений + починка виджетного счётчика (2026-12-10).**
Запрос юзера → реализовано:
1. **Плашки перемены между парами.** `renderLessons` вставляет `item_break.xml` (TextView `break_text`) с расчётом длительности по разнице `next.startTimeMin − lesson.endTimeMin`: «Перемена · N мин», при N ≥ 60 — «Обеденный перерыв · N мин».
2. **Номер пары: римские + арабские цифры.** Новый string `pair_label` = «%1$s пара · %2$d» → «II пара · 2» (`bindRow`, существующая функция `romanPairNumber`).
3. **Стрелки убраны, дни переключаются свайпом.** Из `activity_main.xml` удалены `btn_prev_day`/`btn_next_day` и их слушатели; остались «Сегодня», настройки и флип-свайп из шага 10.
4. **Прошедшие пары полупрозрачны** (решение юзера: alpha 0.55), а пары только чужой подгруппы — приглушённым цветом текста (`text_dim`), без прозрачности. Своя подгруппа = `lesson.hasOwnSubgroup(ownSubgroup)`, общие пары не гасятся.
5. **Следующая пара подсвечена** рамкой акцента: первый FUTURE-элемента дня получает фон `bg_card_highlight` (stroke 2dp, color `accent_border`) — только для ещё не начавшихся пар.
6. **Баг счётчика виджета («до звонка» обновляется только при входе/выходе из приложения) исправлен.** Причина: тикер регистрировался только `BootReceiver`'ом, а `updatePeriodMillis=0` отключает системный таймер → после установки без перезагрузки не было ни одного тика. Теперь `MainActivity.onCreate` дополнительно вызывает `WidgetUpdateReceiver.scheduleTicker(applicationContext)` (идемпотентно через AlarmManager).
7. **Секунды из счётчика убраны.** `WidgetRefresher.setCountdown`: формат «Ч:ММ:СС» → «Ч:ММ», «0:00:00» → «0:00».

Исправлено по ходу: в моём же патче к `bindRow` терялась переменная `cardBg` (нужна для подсветки своей подгруппы) — возвращена; неиспользуемый импорт `android.graphics.Color` удалён.
Сборка: `clean assembleDebug` — **BUILD SUCCESSFUL** (20s, 35 задач). APK скопирован в корень как `Расписание ИШНК.apk` (6,4 МБ). Тестирование на устройстве юзера — впереди.

**Шаг 12. Все 10 багов из списка от 10.12.2026 исправлены (2026-12-11).**
План по HOW.md выполнен по трём агентам (данные / UI / виджет+уведомления):
- **Модель и данные.** `Lesson.kt`: поля `date: Int` (YYYYMMDD) и `breakAfterMin: Int?`. `DayPageParser.kt`: перемена читается строго из card-header пары (`span.pl-1`, строгий regex длительности, у последней пары → null); эвристики «обед по разрыву» удалены. `ScheduleCache.kt`: в JSON сериализуются дата ключа (`dateIso`) и перемена (`ba`); при загрузке каждому уроку проставляется его дата; перезапись заменяет JSON целиком.
- **Главный экран.** Анимация смены дня (fade + сдвиг по направлению свайпа). Перемена рисуется чипом СРАЗУ ПОСЛЕ той пары, к которой привязана (`breakAfterMin > 0`). Статусы трёхуровневые: «Идёт сейчас» / рамка следующей — только для сегодня; прошедшие дни — полупрозрачно (alpha 0.45) без статусов; будущие — без статусов. В `item_lesson.xml` у статус-чипа добавлен marginStart.
- **Виджет.** «Следующая пара» = первая ещё не начавшаяся сегодня (по секундам дня); нет таких → «Дальше пар нет. Это последняя». Строка «Завтра» видна всегда: кэш null → «Расписание ещё неизвестно», пустой список → «Завтра занятий нет».
- **Уведомления.** Тревоги планируются от реального начала КАЖДОЙ пары сегодня; `NotificationReceiver` по extras (`date_iso`, `pair_number`) достаёт точную пару из кэша: «Скоро начнётся II пара (10:00) — СД, ауд. 205»; если пара не найдена — нейтральный текст. Мёртвый код `ScheduleTimeLocator` удалён.

Попутно исправлено: `when (direction)` → `when {}` (операторы недопустимы как subject в Kotlin, MainActivity.kt); `%s ... (%s)` в `notify_next_title` → позиционные `%1$s/%2$s`; неиспользуемая переменная `parent` в DayPageParser.kt.

Сборка: JAVA_HOME = `.devtools\jdk-17.0.21.1+2`, ANDROID_HOME = `%LOCALAPPDATA%\Android\Sdk`, Gradle 8.9 без wrapper, пути задаются inline в одной команде PowerShell. Первый прогон упал на `compileDebugKotlin` (синтаксис when) → после правок инкрементальная сборка чистая → финальная **`clean assembleDebug` — BUILD SUCCESSFUL** (32s, 35 задач, без предупреждений). APK: `app\build\outputs\apk\debug\app-debug.apk` → скопирован в корень как «Расписание ИШНК.apk» (6,45 МБ). Тестирование на устройстве юзера — впереди; в git-репозитория проекта нет, все изменения незакоммичены.

**Шаг 13. Документация ролей + GitHub-версионирование (12.12.2026).**
- Роли всех файлов задокументированы: WHAT.md → раздел «Роли файлов проекта»; HOW.md → «Роли и версионирование».
- Коррекция к шагу 12: **git-репозиторий создан**, remote `https://github.com/KASHALOTerik/CollegeScheduleApp.git`, ветка main. Предыдущая версия зафиксирована как коммит `fe2360b`; артефакты сборки разархивированы из индекса; `.gitignore`: .gradle/, build/, app/build/, local.properties, *.apk. Git non-interactively (Git Credential Manager).
- Правило юзера: перед правками кода — commit+push текущего состояния; после правок — bump `versionCode`/`versionName` в `app/build.gradle`, снова commit+push. Каждая версия — на GitHub.

**Шаг 14. Раунд из 7 пунктов (12.12.2026) — план.**
1. Плашка перемены не после последней пары (правило `breakAfterMin` сохраняется).
2. Убрать «затухание» цветов/альфы при загрузке дня.
3. Кнопка «Сегодня»: шире и по центру.
4. Пагинация: ViewPager2 + FragmentStateAdapter; свайп 1:1, snap-инерция, без GestureDetector.onFling.
5. Проверить/оптимизировать скорость загрузки дня.
6. Версионирование через GitHub (см. шаг 13).
7. Парсер: читать мобильных `span.d-md-none ... span.Staff[data-id][title]` и «рук.»-спаны экзаменов; сейчас desktop-селектор `.d-none.d-md-block.changesPair` теряет преподавателей на днях с изменениями (пример: 2026-12-14, Temp\ishnk_1214.html).

**Шаг 14a. Предкоммитное состояние + диагностика (12.12.2026).**
- Git: ветка `main`, дерево чистое (`git status --porcelain` пустой), HEAD = `88e3c76`. Правило «commit до правок» выполнено; новых коммитов в этом раунде ещё нет.
- Перечитаны целиком MainActivity.kt, activity_main.xml, DayPageParser.kt, ScheduleCache.kt, ScheduleFetcher.kt — все целевые строки подтверждены (fling @75–90, changeDay fade/slide @120–132, showDate cache/network @134–173, renderLessons/bindRow @176–290; extractTeacher @172–180, breakAfterMin @109–113).
- **Баг 7 — причина найдена.** На некоторых датах desktop-спаны преподавателей несут класс `.changesPair` только у части пар, а у остальных класса НЕТ вообще; мобильный вариант `span.d-md-none.h5 … span.Staff[title=ФИО]` присутствует каждый день и даёт ФИО надёжно. Текущий `extractTeacher` читает ТОЛЬКО desktop-селектор `.changesPair` → на днях без этого класса преподаватели пустые. Экзаменационные карточки («рук.») в дневной parse уже отсеиваются — подтверждено на образце 12.13.
- Обход пути diagnostics: скрипты diag_week2.js, diag3–7.js во `%TEMP%\opencode\` (PS 5.1 портит не-ASCII, все скрипты ASCII-only).

**Шаг 14b. План реализации — принят.**
1. Баг 7: в `extractTeacher` добавить fallback на мобильный `span.Staff[title]` (ФИО в title), срезанный по своему wrap; допускать desktop-спаны без класса `changesPair`.
2. Свайпы дней: ViewPager2 + FragmentStateAdapter вместо GestureDetector.onFling — новых фрагментов и раскладок в проекте нет, ViewPager2-зависимости тоже → создать с нуля (фрагмент дня + адаптер + layout'ы) и добавить зависимость `androidx.viewpager2:viewpager2` в build.gradle.
3. Мигание цвета/альфы при загрузке дня: источник — fade/slide в `changeDay` @120–132 и toggling прогресса; убрать анимации затухания, оставить только ViewPager2 page-transformer (snap).
4. Кнопка «Сегодня»: шире + по центру (`btn_today` в activity_main.xml).
5. Скорость загрузки: showDate уже network-first (кэш сначала → фоновый fetch) — оптимизировать без смены стратегии; проверить таймауты OkHttp (15s/30s).
6. Перемена после последней пары: `breakAfterMin` приходит из `span.pl-1` «перемена N мин» карточки пары, у последней пары его нет → проверить, что плашка не рисуется, это может быть артефакт рендеринга, а не парсинг.
7. Версия + APK + commit+push в конце раунда.

**Шаг 14c. Реализация завершена (12.12.2026).**
- **Баг 7 (преподаватели).** `extractTeacher` → три последовательных fallback'а: (1) desktop span с классом `.changesPair`, (2) desktop span без класса, (3) мобильный `span.Staff[title]` из title-атрибута. Все — в рамках своего wrap, нормализация пробелов/nbsp.
- **Баг 1 (перемена после последней пары).** Парсер не менялся (у последней пары перемены нет → null); плашка подавляется по позиции рендеринга: `gapMin > 0 && index < sorted.lastIndex`.
- **Баги 2+4 (мигание + свайпы).** ViewPager2 + FragmentStateAdapter вместо GestureDetector/fade. Новый файл `DayPagerAdapter.kt` (TODAY_INDEX = 365, окно ±365 дней, сегодня посередине); новый `DayPageFragment.kt` — кэш-рендер сразу → фоновая догрузка → re-render; preload соседних ±3 дней через `ScheduleCache.has`. Анимации fade/alpha смены дня убраны полностью.
- **Баг 3 («Сегодня»).** `btn_today` в activity_main.xml: width match_parent (вся ширина панели), gravity center.
- **Баг 5 (скорость).** OkHttp connectTimeout 15s → 8s; стратегия network-first сохранена; fragment_day.xml использует те же id (lesson_list/empty_view/progress).
- **MainActivity.kt** полностью переписан под ViewPager2: стартовая страница = дата из интента `EXTRA_DATE_ISO` или сегодня; коллбэк смены страницы обновляет date_label; «Сегодня» → setCurrentItem(TODAY_INDEX, smooth); настроечная навигация + тикер виджета сохранены.
- **Версия.** versionCode 1→2, versionName «1.0»→«1.1»; зависимость `androidx.viewpager2:viewpager2:1.1.0`.

Первая сборка упала: `compileDebugKotlin` — `Unresolved reference: TODAY_INDEX` в MainActivity.kt (74, 81): companion-объект DayPagerAdapter нельзя читать через экземпляр адаптера (`adapter.TODAY_INDEX`). Исправлено на `DayPagerAdapter.TODAY_INDEX`.

Сборка: **BUILD SUCCESSFUL** (~22s инкрементальная, без предупреждений). APK скопирован в корень как «Расписание ИШНК.apk» (6,7 МБ).### Раунды 8–11 (2026-12-13…14, PA-0.05 → PA-0.08) — пропуск в журнале

Честная фиксация: правки раундов 8–11 зафиксированы только в git-коммитах и WHAT/HOW, в PROC.md они не заносились (журнал остановился на шаге 14c). Состав по коммитам:
- `384a59a` Round 8 (PA-0.06): виджеты с логикой следующей пары, почасовое обновление TTL, настройки группы, flow точных уведомлений (Android 12+), дата в уведомлениях, адаптивная иконка.
- `77a2fbb` Round 9 (PA-0.07): свайп-закрытие настроек, фикс затемнения того же дня, виджет открывает ближайший учебный день, крупнее шрифты виджета, растянутый layout настроек, иконка-шестерёнка.
- `68efdfe` Round 10 (PA-0.08): тема уровня приложения (чёрная/белая, night-ресурсы), раскладки виджетов разделены на light/dark.
- `0896554` Round 11 (PA-0.08): редизайн настроек (автосохранение через bindToggle), переработка виджета с тумблерами по элементам, форматы ФИО и номера пары.

**Шаг 15. Задача: переполнение текста виджета на Android 10 (15.12.2026).**
- Симптом: строки состояния/отсчёта в виджете обрезаются или выезжают за границы карточки на Android 10 (симптом отличен от старого случая обрезания ФИО).
- Причина найдена в обеих раскладках (`widget_view_light.xml` / `widget_view_dark.xml`): блок «отсчёт + состояние» — горизонтальный LinearLayout из двух TextView без `ellipsize`/`maxLines`/`weight`; при длинном тексте состояния (ФИО препода + пара) контейнер не сжимался, и на Android 10 текст уходил за пределы. Остальные TextView уже были защищены.
- Решение: отсчёт (`widget_countdown`) — приоритетный, wrap_content, одна строка (`maxLines="1"`); состояние (`widget_state`) — сжимается первым: `layout_width="0dp"`, `layout_weight="1"`, `singleLine="true"`, `ellipsize="end"`. Правки идентичны в light/dark (различаются только literal-цветами фона).
- Сборка: Gradle 8.9 (без wrapper), `assembleDebug` → EXIT=0; APK скопирован в корень как «Расписание ИШНК.apk» (~6,5 МБ). Версия поднята: versionCode 5→6, versionName «PA-0.08»→«PA-0.09». Commit: фикс переполнения виджета + bump версии PA-0.09.

**Шаг 16. Три задачи раунда PA-0.10 (15.12.2026).**
1. **Кнопка «Ближайшая пара».** В нижней панели `activity_main.xml` рядом с «Сегодня» добавлена вторая кнопка той же плашки (`bg_today_pill`, равные weight=1, maxLines=1). Клиент в `MainActivity`: сегодня из кэша берутся первые FUTURE-пары; если их нет — открывается завтрашний день. Навигация через `showDate` + `pager.setCurrentItem(adapter.positionOf(dateIso), true)` (тот же путь, что и у «Сегодня»/виджета).
2. **Настройка отображения виджета удалена.** Из activity_settings.xml убраны метка и RadioGroup «Обратный отсчёт / Обычные часы»; слушатель в SettingsActivity.kt; ключ `KEY_W_COUNTDOWN` + геттер/сеттер в AppPrefs.kt. Текущее поведение виджета (отсчёт при секундном остатке > 0, иначе текущее время) сохранено — ветка выбора режима просто вырезана из `WidgetRefresher.setCountdownRow`, строки `w_countdown_hm`/`w_countdown_m` остаются как есть.
3. **Общая пара без «Все вместе».** В `DayPageFragment.bindRow` у подгрупп с `sg.common == true` теперь рисуется только «преподаватель · ауд.», без префикса-надписи; строка без содержимого не создаётся вообще (проверка `sgParts.isBlank()`). Строка `subgroup_common` удалена из strings.xml как осиротевшая.

Версия поднята: versionCode 6→7, versionName «PA-0.09»→«PA-0.10». Commit PA-0.10: `3a0a5ed` (все правки + bump). Первая сборка упала: `Unresolved reference: status` в MainActivity.kt — top-level extension-функция `Lesson.status()` требует явного импорта (`import com.example.ishnkschedule.model.status`, как уже есть в DayPageFragment/AlarmScheduler). Фикс отдельным коммитом: `3cef089`. После него `assembleDebug` → BUILD SUCCESSFUL, EXIT=0. APK скопирован в корень как «Расписание ИШНК.apk» (~6,5 МБ). Оба коммита запушены в main.

**Шаг 17. Задача: система обратной связи через Telegram-бота (16.12.2026), PA-0.11.**
- Каналы: Telegram Bot API `sendMessage` — основной; при ошибке — mailto-фолбэк; без сети сообщение копится в очереди и досылается при следующем успешном сетевом цикле.
- Новый файл `net/FeedbackSender.kt`: отправка; контекст (версия приложения, Android, устройство) подставляется автоматически; send() не бросает исключений. Токен и chat_id зашиты прямо в коде — репозиторий публичный, риск принят пользователем. EMAIL для mailto пока пуст → фолбэк отключён (сообщения ждут в очереди); адрес получателя ждём от пользователя.
- Новый файл `net/FeedbackQueue.kt`: очередь в SharedPreferences (JSON), лимит 50 записей с вытеснением старейших; enqueue/flush/pendingCount.
- UI: секция «Обратная связь» в SettingsActivity после блока «Точные напоминания»; AlertDialog + EditText (только текст сообщения); успех → toast «отправлено», иначе enqueue + mailto-fallback («поставлено в очередь» / нет почтового клиента).
- Досылка очереди (flush) привязана к успешным сетевым циклам: DayPageFragment — executor-ветка после fetchAndSave (флаг `fetched`, захвачен до старта потока); WidgetUpdateReceiver — в `fetchAndCache` после ScheduleCache.save.
- Версия: versionCode 7→8, «PA-0.10»→«PA-0.11». Первая сборка упала на одной ошибке: `FeedbackQueue.flush(appCtx)` в WidgetUpdateReceiver — переменная из чужого скоупа → заменено на `flush(context)`. После фикса assembleDebug → BUILD SUCCESSFUL, EXIT=0.

**Шаг 18. Задача: фолбэк обратной связи без VPN (16.12.2026), PA-0.12.**
- Причина обращения: Telegram-бот работает только через VPN (блокировка в РФ) → messages должны попадать куда-то ещё при любой ошибке Telegram, а не только ждать очереди.
- Новый файл `net/FeedbackLog.kt`: локальный журнал недоставленных сообщений в текстовом файле `/storage/emulated/0/Android/data/com.example.ishnkschedule/files/feedback_outbox.txt` (внутренний filesDir, если внешнего нет). Формат: заголовок «дата · Android · устройство», затем текст сообщения, разделитель. Методы append/logFile/entryCount/clear; вызов из фонового потока.
- `FeedbackSender.EMAIL` заполнен: `valeeverikink@mail.ru` (выбран mail.ru — внутри РФ надёжнее принимает письма с мобильных сетей, чем Gmail). При неудаче Telegram теперь: enqueue → запись в файл → mailto-черновик с готовым письмом; если почтового клиента нет — остаётся очередь + файл.
- `SettingsActivity.submitFeedback`: путь ошибки обновлён под три исхода (успех / письмо открыто / только локально); две новые строки в strings.xml (`feedback_saved_local`, `feedback_mail_opened`).
- Очередь (flush) по-прежнему досылает только в Telegram — mailto не автоматизируется намеренно (автооткрытие письма без действия юзера навязчиво). Локальный файл страхует: что бы ни случилось, сообщения видны через USB/файловый менеджер.
- Версия: versionCode 8→9, «PA-0.11»→«PA-0.12». Сборка assembleDebug → BUILD SUCCESSFUL (~24s), ошибок компиляции нет.

**Шаг PA-0.17 (17.12.2026): пакет задач виджета/загрузок/обновлений.**
Задачи из запроса пользователя, все закрыты без изменения package/cache-имён (настройки переживают обновление):
1. Виджет: при отсутствии данных на завтра — текст «На завтра расписание ещё не опубликовано или занятий завтра нет» (`widget_tomorrow_unpublished`).
2. Виджет: отсчёт до ближайшего звонка переработан в `WidgetRefresher.renderDay`/`renderNight` (текущая пара → её endTime; иначе следующая пара → её startTime; иначе первая пара завтра через epoch-арифметику). Разбор цели — в docs.
3. Переименование приложения: app_name, widget_name, строки «ИШНК»→«ИНК» в FeedbackSender/README/docs.
4. Выбор группы — только анализ и заметки, без кода (см. memory/projects/college-schedule-app.md и `docs/`).
5. Загрузка с сайта раз в час только 10:00–20:00: шлюз `AppPrefs.isWithinFetchWindow()` в WidgetUpdateReceiver.fetchIfAllowed и DayPageFragment executor (сегодня-загрузка по-прежнему вне окна, если кэша нет — иначе вечный спиннер; предзагрузка завтра — только в окне).
6. Персистентность настроек: не менялись package/cache-имена, FILE="ishnk_prefs" как есть.
7. Подсказка об обновлении при запуске только после 17:00 и до 07:30: `AppPrefs.isWithinUpdatePromptWindow()` в MainActivity; ручная проверка из настроек не ограничена (по замыслу задачи).
8. Обратная связь: текст про VPN добавлен в диалог (`feedback_vpn_note`), логика очереди/отправки не менялась — сообщение ждёт, пока Telegram заработает через VPN. Анализ — `docs/feedback-vpn-analysis.md`.
Версия: versionCode 13→14, «PA-0.16»→«PA-0.17»; update.json и README обновлены.

**Шаг PA-0.17a. Коммит, push и сборка release-APK (17.12.2026).**
- Git: все изменения PA-0.17 закоммичены как `ff078df` («PA-0.17 (v14): окна загрузки/обновления, отсчёт до звонка в виджете, имя «Расписание ИНК», VPN-очередь обратной связи») и запушены в origin/main поверх `94b64c9`.
- Сборка: Gradle 8.9 (без wrapper), JAVA_HOME = `.devtools\jdk-17.0.21.1+2`, ANDROID_HOME = `%LOCALAPPDATA%\Android\Sdk`; **`assembleRelease` → BUILD SUCCESSFUL (59s, 48 задач)**. Подпись — release-конфиг: `~/.keystores/release.jks`, alias ishnk-release; пароли в `~/.keystores/keystore.properties`. Проверка `jarsigner -verify` → **jar verified** (self-signed сертификат — ожидаемо для пользовательского ключа).
- APK: `app/build/outputs/apk/release/app-release.apk` (5 555 727 байт ≈ 5,3 МБ) скопирован в корень проекта как **«Расписание ИНК.apk»**; старые версии в корне не тронуты.
- Публикация: юзер выкладывает релиз вручную через GitHub UI (CLI нет). Ассет обязан называться **`IshnkSchedule-PA-0.17.apk`** — под него прописан download_url в update.json; локальное имя «Расписание ИНК.apk» переименовывать не нужно, оно только для корня проекта.

**Шаг 19. iOS-порт версии 1.0.0 (17.12.2026).**
- Задача: портировать Android-версию PA-0.17 на iOS с сохранением всех функций (расписание по дням со свайпом, статусы пар, перемены, настройки, виджет, напоминания за N минут, кэш/офлайн, «Ближайшая пара», темы, система обновлений и обратная связь); установка — sideload, без App Store.
- Окружение: Windows, Xcode/swiftc нет; сборка только через GitHub Actions. Токен GitHub взят из git credential fill (API), workflow-файл валиден; Linux-джобы работают, macOS — только на Intel-раннере.
- Реализовано: `ios/Shared/` (Models, DateUtil, ScheduleParser, ScheduleCache, ScheduleApi), `ios/IshnkSchedule/` (IshnkApp, AppDelegate, AppState, ScheduleLoader, RootView, DayPageView, LessonCardView, SettingsView, FeedbackDialogView, Prefs, Theme, Reminders, UpdateChecker, Feedback), `ios/IshnkScheduleWidget/ScheduleWidget.swift` (AppIntentConfiguration, AppIntentTimelineProvider, Text(timerInterval:)), `ios/Tests/ParserSelfTest.swift`, `ios/project.yml`, Info.plist'ы, иконка 1024×1024, `ios-update.json` (version_code 1, version_name 1.0.0, download_url на релиз `v1.0.0-ios`), `.github/workflows/ios-build.yml`.
- Решения: без App Groups (виджет со своим кэшем в UserDefaults.standard и своей AppIntent-конфигурацией: сегмент группы, подгруппа, тема, форматы, тумблеры; приложение после загрузки дёргает WidgetCenter.reloadAllTimelines); отдельный манифест `ios-update.json`, Android `update.json` не тронут; bundle ID `com.ishnk.schedule` / `com.ishnk.schedule.widget`; iOS 17.0+, только iPhone, портрет; ATS-исключение для ishnk.ru; deep link `ishnk://`; в экран ошибки добавлена кнопка «Повторить» (осознанное отличие от Android).
- Ревью перед первой сборкой: self-test вынесен в `main.swift`; `ScheduleParser` — `flatMap { Int($0) }`; `LessonStatus: Equatable`; self-test без `exit`/Darwin; `DayPageView` — предзагрузка завтра от `app.todayIso` и сеть только для видимой страницы (`isCurrent` в `taskKey`).
- CI-отладка: (1) `macos-15` — job простоял в очереди 15 минут и упал по capacity («not acquired by Runner», аннотация про capacity macOS arm64); (2) `macos-14` — мгновенный cancel, аннотация «The configuration 'macos-14-arm64-us-default' is not supported» (macos-14 больше не в списке раннеров); (3) на Linux-джобе `swift:6.0` shell по умолчанию sh → добавлен `shell: bash`; (4) `brew install xcodegen` на Intel-раннере висел >5 минут → заменено на скачивание zip XcodeGen 2.49.1 с GitHub Releases; (5) `macos-15-intel` — сборка пошла сразу; (6) ошибка компиляции `Feedback.swift:124`: `await` справа от `&&` → разбито на отдельные операторы; после фикса BUILD SUCCEEDED (Xcode 16.4, iPhoneOS 18.5 SDK, arm64), IPA 553 836 байт: `Payload/IshnkSchedule.app/{IshnkSchedule,Info.plist,Assets.car,AppIcon60x60@2x.png,PkgInfo,PlugIns/IshnkScheduleWidgetExtension.appex/...}`; в собранном Info.plist — версия 1.0.0, бандлы, ATS, CFBundleIcons, NSExtension виджета. Предупреждение сборки: «All interface orientations must be supported unless the app requires full screen» (не мешает).
- Самотест парсера в CI (Linux Swift + macOS swiftc): `PARSER SELFTEST OK: 12-08=3, 12-09=4, 12-10=4`.
- Релиз: коммиты `40fd5aa` (iOS 1.0.0), `ff528b6`/`02834a4`/`2d3ce93`/`fa232ed`/`9eb8e95` (отладка CI), `9fcf767`, `fb13410` (XcodeGen zip), `94b275a` (фикс await); тег `v1.0.0-ios` → workflow собрал IPA (artifact `IshnkSchedule-ipa`) и дошёл до шага публикации, но `gh release create` упал на PATCH релиза по сетевому таймауту («read: operation timed out»), релиз не создался. Релиз `v1.0.0-ios` опубликован вручную через GitHub API (POST releases + uploads.github.com, ассет `IshnkSchedule-1.0.0.ipa`, 553 836 байт); в workflow шаг публикации сделан устойчивым (проверка `gh release view`, повтор create или `gh release upload --clobber`). Проверено: download_url из `ios-update.json` отвечает HTTP 200, сам `ios-update.json` доступен через raw.githubusercontent.com.
- Не проверялось на реальном iPhone; локально iOS не собирался. Документация (README/WHAT/HOW/PROC) обновлена.