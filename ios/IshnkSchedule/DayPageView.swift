import SwiftUI
import WidgetKit

/// Одна страница-день: список карточек пар с кэшем и загрузкой с сайта.
/// Логика повторяет DayPageFragment.kt:
/// - если день есть в кэше — показываем сразу (без спиннера);
/// - если кэш не свежий и сейчас окно 10:00–20:00 — обновляем из сети;
/// - вне окна без кэша — экран ошибки (не спиннер);
/// - после обработки страницы предзагружаем только завтрашний день.
struct DayPageView: View {
    let dateIso: String

    @EnvironmentObject private var app: AppState
    @EnvironmentObject private var prefs: Prefs

    @State private var lessons: [Lesson]?
    @State private var failed = false
    @State private var retryToken = 0

    private var theme: Theme { Theme.make(dark: prefs.darkTheme) }

    /// Видима ли именно эта страница (а не соседняя, заранее созданная пейджером).
    private var isCurrent: Bool {
        dateIso == app.selectedDate
    }

    private var taskKey: String {
        "\(dateIso)|\(isCurrent ? 1 : 0)|\(app.revision)|\(prefs.groupSegment)|\(retryToken)"
    }

    var body: some View {
        ZStack {
            theme.bg
            content
        }
        .task(id: taskKey) {
            await load()
        }
    }

    // MARK: - Загрузка

    @MainActor
    private func load() async {
        let cache = app.cache
        let rawSegment = prefs.groupSegment.trimmingCharacters(in: .whitespacesAndNewlines)
        let segment = rawSegment.isEmpty ? "550" : rawSegment
        let iso = dateIso

        let cached = cache.load(dateIso: iso)
        lessons = cached
        failed = false

        // Сеть трогает только видимая страница. Соседние страницы пейджер
        // создаёт заранее — они показывают кэш и не создают лишних запросов.
        if !isCurrent { return }

        let windowOpen = DateUtil.isWithinFetchWindow()
        let fresh = cached != nil && cache.isFresh(dateIso: iso)

        // Вне окна загрузки и без кэша — сразу экран ошибки, без спиннера.
        if cached == nil && !windowOpen {
            failed = true
            return
        }

        if windowOpen && !fresh {
            let fetched = await ScheduleLoader.shared.fetch(dateIso: iso, segment: segment, cache: cache)
            if Task.isCancelled { return }
            if let fetched = fetched {
                lessons = fetched
                failed = false
                WidgetCenter.shared.reloadAllTimelines()
                if iso == app.todayIso {
                    await Reminders.shared.reschedule(cache: cache, prefs: prefs)
                }
                Task { _ = await FeedbackService.shared.flushQueue() }
            } else if lessons == nil {
                failed = true
            }
        }

        if Task.isCancelled { return }

        // Предзагрузка только завтрашнего дня (для виджета); прошлые и далёкие
        // дни не трогаем. Тоже только внутри окна загрузки 10–20.
        let tomorrow = DateUtil.plusOneDay(app.todayIso)
        if DateUtil.isWithinFetchWindow() && !cache.isFresh(dateIso: tomorrow) {
            let prefetched = await ScheduleLoader.shared.fetch(dateIso: tomorrow, segment: segment, cache: cache)
            if Task.isCancelled { return }
            if prefetched != nil {
                WidgetCenter.shared.reloadAllTimelines()
                Task { _ = await FeedbackService.shared.flushQueue() }
            }
        }
    }

    // MARK: - Контент

    @ViewBuilder
    private var content: some View {
        if let lessons = lessons {
            if lessons.isEmpty {
                emptyDayView
            } else {
                lessonsList(lessons)
            }
        } else if failed {
            errorView
        } else {
            ProgressView()
                .progressViewStyle(.circular)
                .tint(theme.accent)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func lessonsList(_ lessons: [Lesson]) -> some View {
        let nowMin = DateUtil.minuteOfDay(app.now)
        let dayInt = DateUtil.dayInt(dateIso)
        let todayInt = DateUtil.dayInt(app.todayIso)
        let isPastDay = dayInt > 0 && dayInt < todayInt
        let isToday = dateIso == app.todayIso
        let nextPairIndex = lessons.firstIndex { $0.status(nowMin: nowMin) == .future }
        let lastIndex = lessons.count - 1

        return ScrollView {
            LazyVStack(spacing: 0) {
                ForEach(lessons.indices, id: \.self) { index in
                    let lesson = lessons[index]
                    let status = lesson.status(nowMin: nowMin)
                    let highlight = isToday && status == .future && nextPairIndex == index
                    LessonCardView(
                        lesson: lesson,
                        isToday: isToday,
                        isPastDay: isPastDay,
                        highlight: highlight,
                        nowMin: nowMin,
                        theme: theme,
                        prefs: prefs
                    )
                    .padding(.bottom, 8)

                    if prefs.cardBreaks, index < lastIndex, let gap = lesson.breakAfterMin, gap > 0 {
                        Text("Перемена · \(gap) мин")
                            .font(.system(size: 12))
                            .foregroundColor(theme.textDim)
                            .frame(maxWidth: .infinity, alignment: .center)
                            .padding(.vertical, 4)
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.top, 6)
            .padding(.bottom, 14)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var emptyDayView: some View {
        Text("Расписание ещё не опубликовано или занятий на этот день нет")
            .font(.system(size: 15))
            .foregroundColor(theme.textDim)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 28)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var errorView: some View {
        VStack(spacing: 14) {
            Text("Не удалось загрузить расписание.\nПроверьте интернет и попробуйте ещё раз.")
                .font(.system(size: 15))
                .foregroundColor(theme.textDim)
                .multilineTextAlignment(.center)
            if DateUtil.isWithinFetchWindow() {
                Button("Повторить") { retryToken += 1 }
                    .font(.system(size: 14, weight: .medium))
                    .foregroundColor(theme.accent)
            }
        }
        .padding(.horizontal, 28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
