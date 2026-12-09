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