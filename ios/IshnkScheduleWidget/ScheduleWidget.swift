import AppIntents
import SwiftUI
import WidgetKit

// MARK: - Параметры конфигурации виджета

enum SubgroupChoice: String, AppEnum {
    case first
    case second

    var intValue: Int { self == .second ? 2 : 1 }

    static var typeDisplayRepresentation: TypeDisplayRepresentation { "Своя подгруппа" }
    static var caseDisplayRepresentations: [SubgroupChoice: DisplayRepresentation] {
        [
            .first: "Подгруппа 1",
            .second: "Подгруппа 2"
        ]
    }
}

enum ThemeChoice: String, AppEnum {
    case dark
    case light

    static var typeDisplayRepresentation: TypeDisplayRepresentation { "Тема" }
    static var caseDisplayRepresentations: [ThemeChoice: DisplayRepresentation] {
        [
            .dark: "Тёмная",
            .light: "Светлая"
        ]
    }
}

enum NameFormatChoice: String, AppEnum {
    case initials
    case full
    case initialFirst

    var intValue: Int {
        switch self {
        case .initials: return 0
        case .full: return 1
        case .initialFirst: return 2
        }
    }

    static var typeDisplayRepresentation: TypeDisplayRepresentation { "Имя преподавателя" }
    static var caseDisplayRepresentations: [NameFormatChoice: DisplayRepresentation] {
        [
            .initials: "Иванов И.И.",
            .full: "Иванов Иван Иванович",
            .initialFirst: "И. Иван Иванович"
        ]
    }
}

enum PairFormatChoice: String, AppEnum {
    case roman
    case arabic
    case both

    var intValue: Int {
        switch self {
        case .roman: return 0
        case .arabic: return 1
        case .both: return 2
        }
    }

    static var typeDisplayRepresentation: TypeDisplayRepresentation { "Номер пары" }
    static var caseDisplayRepresentations: [PairFormatChoice: DisplayRepresentation] {
        [
            .roman: "Римская (II)",
            .arabic: "Арабская (2)",
            .both: "Оба вида (1/II)"
        ]
    }
}

/// Без App Groups основное приложение и расширение не делят UserDefaults,
/// поэтому виджет настраивается сам (сегмент группы, подгруппа, тема, форматы
/// и переключатели) и кэширует расписание в своём контейнере.
struct ScheduleWidgetConfiguration: WidgetConfigurationIntent {
    static var title: LocalizedStringResource { "Расписание ИНК" }
    static var description: IntentDescription { "Настройки виджета расписания" }

    @Parameter(title: "Сегмент группы", default: "550")
    var segment: String

    @Parameter(title: "Своя подгруппа")
    var subgroup: SubgroupChoice?

    @Parameter(title: "Тема")
    var theme: ThemeChoice?

    @Parameter(title: "Полное название предмета", default: false)
    var useFullSubject: Bool

    @Parameter(title: "Следующая пара: подгруппа и аудитория", default: true)
    var nextInfo: Bool

    @Parameter(title: "Следующая пара: преподаватель", default: true)
    var nextTeacher: Bool

    @Parameter(title: "Текущая пара: предмет и номер", default: true)
    var currentSubject: Bool

    @Parameter(title: "Имя преподавателя")
    var nameFormat: NameFormatChoice?

    @Parameter(title: "Номер пары")
    var pairFormat: PairFormatChoice?
}

// MARK: - Модель отображения

struct WidgetDisplay {
    let caption: String?
    let timeText: String
    let subjectText: String
    let infoText: String?
    let teacherText: String?
    let countdownEnd: Date?
    let showLiveClock: Bool
    let stateText: String?
    let currentText: String?
    let tomorrowText: String?
}

struct ScheduleEntry: TimelineEntry {
    let date: Date
    let isDark: Bool
    let display: WidgetDisplay
    let openIso: String
}

// MARK: - Логика (порт WidgetRefresher.kt)

enum WidgetBuilder {
    static let dayStartMin = 5 * 60
    static let schoolDaySearchDays = 14

    static func normalizedSegment(_ configuration: ScheduleWidgetConfiguration) -> String {
        let s = configuration.segment.trimmingCharacters(in: .whitespacesAndNewlines)
        return s.isEmpty ? "550" : s
    }

    static func build(
        now: Date,
        configuration: ScheduleWidgetConfiguration,
        lessonsToday: [Lesson]?,
        lessonsTomorrow: [Lesson]?,
        cache: ScheduleCache
    ) -> (display: WidgetDisplay, openIso: String) {
        let own = configuration.subgroup?.intValue ?? 1
        let useFull = configuration.useFullSubject
        let nameFormat = configuration.nameFormat?.intValue ?? 0
        let pairFormat = configuration.pairFormat?.intValue ?? 0

        let todayIso = DateUtil.todayIso(now: now)
        let tomorrowIso = DateUtil.plusOneDay(todayIso)
        let nowMin = DateUtil.minuteOfDay(now)
        let nowSec = DateUtil.secondOfDay(now)

        let relevantToday = (lessonsToday ?? []).filter { $0.isRelevantFor(own) }
        let endToday = relevantToday.map { $0.endTimeMin }.max()
        let night = nowMin < dayStartMin || (endToday != nil && nowMin > endToday!)

        func infoAndTeacher(_ lesson: Lesson?) -> (String?, String?) {
            guard let lesson = lesson, let sg = pickSubgroup(lesson, own: own) else { return (nil, nil) }
            var info: String? = nil
            if configuration.nextInfo {
                var parts: [String] = []
                if !sg.common { parts.append("Подгр. \(sg.number)") }
                let room = sg.room.trimmingCharacters(in: .whitespacesAndNewlines)
                if !room.isEmpty { parts.append("ауд. \(room)") }
                if !parts.isEmpty { info = parts.joined(separator: " · ") }
            }
            var teacher: String? = nil
            if configuration.nextTeacher && !sg.teacher.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                let name = formatTeacherName(sg.teacher, nameFormat)
                if !name.isEmpty { teacher = name }
            }
            return (info, teacher)
        }

        // Ночь: до 5:00 или после конца последней пары сегодня.
        if night {
            let targetIso = nowMin < dayStartMin ? todayIso : tomorrowIso
            let lessons = nowMin < dayStartMin ? lessonsToday : lessonsTomorrow
            let first = (lessons ?? []).filter { $0.isRelevantFor(own) }.min { $0.startTimeMin < $1.startTimeMin }
            let openIso = resolveSchoolDay(startIso: targetIso, own: own, cache: cache)

            if let first = first {
                let (info, teacher) = infoAndTeacher(first)
                let display = WidgetDisplay(
                    caption: nil,
                    timeText: minutesToHHmm(first.startTimeMin),
                    subjectText: first.displaySubject(useFull: useFull),
                    infoText: info,
                    teacherText: teacher,
                    countdownEnd: nil,
                    showLiveClock: false,
                    stateText: "обновление с 5:00",
                    currentText: nil,
                    tomorrowText: nil
                )
                return (display, openIso)
            }
            let display = WidgetDisplay(
                caption: nil,
                timeText: "",
                subjectText: lessons == nil ? "Расписание ещё неизвестно" : "Занятий нет",
                infoText: nil,
                teacherText: nil,
                countdownEnd: nil,
                showLiveClock: false,
                stateText: "обновление с 5:00",
                currentText: nil,
                tomorrowText: nil
            )
            return (display, openIso)
        }

        // День: ближайшая следующая пара, текущая пара, первая пара завтра.
        let openIso = resolveSchoolDay(startIso: todayIso, own: own, cache: cache)
        let nextPair = relevantToday
            .filter { $0.startTimeMin * 60 > nowSec }
            .min { $0.startTimeMin < $1.startTimeMin }
        let currentLesson = relevantToday.first {
            $0.startTimeMin * 60 <= nowSec && $0.endTimeMin * 60 > nowSec
        }

        var timeText = ""
        var subjectText = "Занятий нет"
        var infoText: String? = nil
        var teacherText: String? = nil
        var countdownEnd: Date? = nil
        var showLiveClock = false
        var stateText: String? = nil

        if let nextPair = nextPair {
            timeText = minutesToHHmm(nextPair.startTimeMin)
            subjectText = nextPair.displaySubject(useFull: useFull)
            let (info, teacher) = infoAndTeacher(nextPair)
            infoText = info
            teacherText = teacher
            var comps = Calendar.current.dateComponents([.year, .month, .day], from: now)
            comps.hour = 0
            comps.minute = 0
            comps.second = 0
            if let dayStart = Calendar.current.date(from: comps) {
                let startDate = dayStart.addingTimeInterval(TimeInterval(nextPair.startTimeMin * 60))
                if startDate > now {
                    countdownEnd = startDate
                    stateText = "до \(minutesToHHmm(nextPair.startTimeMin))"
                }
            }
            if countdownEnd == nil {
                showLiveClock = true
            }
        } else {
            showLiveClock = true
        }

        var currentText: String? = nil
        if configuration.currentSubject, let cur = currentLesson {
            currentText = "\(cur.displaySubject(useFull: useFull)) · \(pairNumberLabel(cur.pairNumber, pairFormat))"
        }

        let tomorrowText: String
        if let lessonsTomorrow = lessonsTomorrow {
            let firstTomorrow = lessonsTomorrow
                .filter { $0.isRelevantFor(own) }
                .min { $0.pairNumber < $1.pairNumber }
            if let first = firstTomorrow {
                tomorrowText = "Завтра в \(minutesToHHmm(first.startTimeMin)) — \(first.displaySubject(useFull: useFull))"
            } else {
                tomorrowText = "Завтра занятий нет"
            }
        } else {
            tomorrowText = "Расписание ещё неизвестно"
        }

        let display = WidgetDisplay(
            caption: "Ближайшая следующая пара",
            timeText: timeText,
            subjectText: subjectText,
            infoText: infoText,
            teacherText: teacherText,
            countdownEnd: countdownEnd,
            showLiveClock: showLiveClock,
            stateText: stateText,
            currentText: currentText,
            tomorrowText: tomorrowText
        )
        return (display, openIso)
    }

    /// Ближайший учебный день (до 14 дней вперёд): первый день в кэше с полезной парой.
    static func resolveSchoolDay(startIso: String, own: Int, cache: ScheduleCache) -> String {
        var day = startIso
        for _ in 0..<schoolDaySearchDays {
            if let lessons = cache.load(dateIso: day), lessons.contains(where: { $0.isRelevantFor(own) }) {
                return day
            }
            day = DateUtil.plusOneDay(day)
        }
        return startIso
    }

    /// Своя подгруппа → общая → первая любая.
    static func pickSubgroup(_ lesson: Lesson, own: Int) -> SubgroupLesson? {
        lesson.subgroups.first(where: { !$0.common && $0.number == own })
            ?? lesson.subgroups.first(where: { $0.common })
            ?? lesson.subgroups.first
    }
}

// MARK: - Провайдер

struct Provider: AppIntentTimelineProvider {
    typealias Entry = ScheduleEntry
    typealias Intent = ScheduleWidgetConfiguration

    func placeholder(in context: Context) -> ScheduleEntry {
        ScheduleEntry(
            date: Date(),
            isDark: true,
            display: WidgetDisplay(
                caption: "Ближайшая следующая пара",
                timeText: "08:30",
                subjectText: "Биология",
                infoText: "ауд. УК312",
                teacherText: "Иванова К.А.",
                countdownEnd: Date().addingTimeInterval(47 * 60),
                showLiveClock: false,
                stateText: "до 08:30",
                currentText: nil,
                tomorrowText: "Завтра в 08:30 — Литература"
            ),
            openIso: DateUtil.todayIso()
        )
    }

    func snapshot(for configuration: ScheduleWidgetConfiguration, in context: Context) async -> ScheduleEntry {
        if context.isPreview {
            return placeholder(in: context)
        }
        let now = Date()
        let data = await loadData(configuration: configuration, now: now)
        return makeEntry(configuration: configuration, entryDate: now, baseDay: DateUtil.todayIso(now: now), lessonsToday: data.today, lessonsTomorrow: data.tomorrow)
    }

    func timeline(for configuration: ScheduleWidgetConfiguration, in context: Context) async -> Timeline<ScheduleEntry> {
        let now = Date()
        let baseDay = DateUtil.todayIso(now: now)
        let data = await loadData(configuration: configuration, now: now)

        let cal = Calendar.current
        let dayStart = cal.startOfDay(for: now)
        let nextMidnight = dayStart.addingTimeInterval(24 * 60 * 60)
        let horizon = min(now.addingTimeInterval(6 * 3600), now.addingTimeInterval(24 * 3600))

        var times: [Date] = [now]
        var t = now.addingTimeInterval(15 * 60)
        while t < horizon {
            times.append(t)
            t = t.addingTimeInterval(15 * 60)
        }
        // Границы смены состояния: полночь, 5:00, начало/конец пар.
        if nextMidnight > now && nextMidnight <= horizon { times.append(nextMidnight) }
        let fiveAm = dayStart.addingTimeInterval(5 * 60 * 60)
        if fiveAm > now && fiveAm <= horizon { times.append(fiveAm) }
        for lesson in (data.today ?? []) {
            for m in [lesson.startTimeMin, lesson.endTimeMin] {
                let d = dayStart.addingTimeInterval(TimeInterval(m * 60))
                if d > now && d <= horizon { times.append(d) }
            }
        }
        for lesson in (data.tomorrow ?? []) {
            for m in [lesson.startTimeMin, lesson.endTimeMin] {
                let d = nextMidnight.addingTimeInterval(TimeInterval(m * 60))
                if d > now && d <= horizon { times.append(d) }
            }
        }

        let sorted = Array(Set(times)).sorted().prefix(64)
        var entries: [ScheduleEntry] = []
        for date in sorted {
            entries.append(makeEntry(configuration: configuration, entryDate: date, baseDay: baseDay, lessonsToday: data.today, lessonsTomorrow: data.tomorrow))
        }
        if entries.isEmpty {
            entries.append(makeEntry(configuration: configuration, entryDate: now, baseDay: baseDay, lessonsToday: data.today, lessonsTomorrow: data.tomorrow))
        }
        return Timeline(entries: entries, policy: .atEnd)
    }

    private func loadData(configuration: ScheduleWidgetConfiguration, now: Date) async -> (today: [Lesson]?, tomorrow: [Lesson]?) {
        let cache = ScheduleCache(defaults: .standard)
        let seg = WidgetBuilder.normalizedSegment(configuration)
        let today = DateUtil.todayIso(now: now)
        let tomorrow = DateUtil.plusOneDay(today)
        if DateUtil.isWithinFetchWindow(now) {
            if !cache.isFresh(dateIso: today) {
                _ = await ScheduleApi.fetchAndSave(cache: cache, segment: seg, dateIso: today)
            }
            if !cache.isFresh(dateIso: tomorrow) {
                _ = await ScheduleApi.fetchAndSave(cache: cache, segment: seg, dateIso: tomorrow)
            }
            cache.pruneOld(now: now)
        }
        return (cache.load(dateIso: today), cache.load(dateIso: tomorrow))
    }

    private func makeEntry(
        configuration: ScheduleWidgetConfiguration,
        entryDate: Date,
        baseDay: String,
        lessonsToday: [Lesson]?,
        lessonsTomorrow: [Lesson]?
    ) -> ScheduleEntry {
        let cache = ScheduleCache(defaults: .standard)
        let entryToday = DateUtil.todayIso(now: entryDate)
        let lt: [Lesson]?
        let ltm: [Lesson]?
        if entryToday == baseDay {
            lt = lessonsToday
            ltm = lessonsTomorrow
        } else if entryToday == DateUtil.plusOneDay(baseDay) {
            lt = lessonsTomorrow
            ltm = cache.load(dateIso: DateUtil.plusDays(entryToday, 1))
        } else {
            lt = cache.load(dateIso: entryToday)
            ltm = cache.load(dateIso: DateUtil.plusDays(entryToday, 1))
        }
        let built = WidgetBuilder.build(
            now: entryDate,
            configuration: configuration,
            lessonsToday: lt,
            lessonsTomorrow: ltm,
            cache: cache
        )
        let isDark = (configuration.theme ?? .dark) == .dark
        return ScheduleEntry(date: entryDate, isDark: isDark, display: built.display, openIso: built.openIso)
    }
}

// MARK: - Вид виджета

struct ScheduleWidgetEntryView: View {
    var entry: ScheduleEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        let theme = Theme.make(dark: entry.isDark)
        let small = family == .systemSmall
        let display = entry.display

        VStack(alignment: .leading, spacing: 0) {
            if let caption = display.caption {
                Text(caption)
                    .font(.system(size: small ? 11 : 12))
                    .foregroundColor(theme.textDim)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            if !display.timeText.isEmpty {
                Text(display.timeText)
                    .font(.system(size: small ? 28 : 34, weight: .bold))
                    .foregroundColor(theme.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .padding(.top, display.caption == nil ? 0 : 1)
            }
            Text(display.subjectText)
                .font(.system(size: small ? 15 : 18))
                .foregroundColor(theme.textPrimary)
                .lineLimit(2)
                .minimumScaleFactor(0.8)
                .padding(.top, 3)
            if let info = display.infoText {
                Text(info)
                    .font(.system(size: small ? 13 : 15))
                    .foregroundColor(theme.textDim)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.top, 2)
            }
            if let teacher = display.teacherText {
                Text(teacher)
                    .font(.system(size: small ? 13 : 15))
                    .foregroundColor(theme.textDim)
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                    .padding(.top, 1)
            }
            Spacer(minLength: 4)
            countdownRow(theme: theme, small: small)
            if let current = display.currentText {
                Text(current)
                    .font(.system(size: small ? 12 : 14))
                    .foregroundColor(theme.textDim)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.top, 4)
            }
            if let tomorrow = display.tomorrowText {
                Text(tomorrow)
                    .font(.system(size: small ? 12 : 13))
                    .foregroundColor(theme.textDim)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.top, 4)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .widgetURL(URL(string: "ishnk://day/\(entry.openIso)"))
    }

    @ViewBuilder
    private func countdownRow(theme: Theme, small: Bool) -> some View {
        let display = entry.display
        let countdownSize: CGFloat = small ? 17 : 20
        if let end = display.countdownEnd, end > entry.date {
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                HStack(spacing: 3) {
                    Text("Через")
                    Text(timerInterval: entry.date...end, countsDown: true)
                        .monospacedDigit()
                }
                .font(.system(size: countdownSize, weight: .bold))
                .foregroundColor(theme.accent)
                .lineLimit(1)
                .minimumScaleFactor(0.7)

                if let state = display.stateText {
                    Text(state)
                        .font(.system(size: 13))
                        .foregroundColor(theme.textDim)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                }
                Spacer(minLength: 0)
            }
            .padding(.top, 6)
        } else if display.showLiveClock {
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                Text(minutesToHHmm(DateUtil.minuteOfDay(entry.date)))
                    .font(.system(size: countdownSize, weight: .bold))
                    .foregroundColor(theme.accent)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                Spacer(minLength: 0)
            }
            .padding(.top, 6)
        } else if let state = display.stateText {
            Text(state)
                .font(.system(size: 13))
                .foregroundColor(theme.textDim)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .padding(.top, 6)
        }
    }
}

// MARK: - Виджет и точка входа расширения

struct ScheduleWidget: Widget {
    let kind: String = "IshnkScheduleWidget"

    var body: some WidgetConfiguration {
        AppIntentConfiguration(
            kind: kind,
            intent: ScheduleWidgetConfiguration.self,
            provider: Provider()
        ) { entry in
            ScheduleWidgetEntryView(entry: entry)
                .containerBackground(for: .widget) {
                    Color(hex: entry.isDark ? 0x22242A : 0xFFFFFF)
                }
        }
        .configurationDisplayName("Расписание ИНК")
        .description("Следующая пара, аудитория и преподаватель")
        .supportedFamilies([.systemSmall, .systemMedium])
        .contentMarginsDisabled()
    }
}

@main
struct IshnkScheduleWidgetBundle: WidgetBundle {
    var body: some Widget {
        ScheduleWidget()
    }
}
