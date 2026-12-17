import Foundation

/// Настройки приложения (UserDefaults). Ключи и значения по умолчанию
/// совпадают с Android-версией (AppPrefs.kt).
final class Prefs: ObservableObject {
    static let shared = Prefs()

    private let defaults: UserDefaults

    // --- Группа, подгруппа, напоминания, предметы, тема ---
    @Published var groupSegment: String {
        didSet { defaults.set(groupSegment, forKey: "group_segment") }
    }
    @Published var ownSubgroup: Int {
        didSet { defaults.set(ownSubgroup, forKey: "own_subgroup") }
    }
    @Published var reminderLeadMin: Int {
        didSet {
            let clamped = min(max(reminderLeadMin, 1), 120)
            if clamped != reminderLeadMin {
                reminderLeadMin = clamped
            }
            defaults.set(clamped, forKey: "reminder_lead_min")
        }
    }
    @Published var useFullSubject: Bool {
        didSet { defaults.set(useFullSubject, forKey: "use_full_subject") }
    }
    /// true — тёмная тема (по умолчанию), false — светлая.
    @Published var darkTheme: Bool {
        didSet { defaults.set(darkTheme, forKey: "night_mode") }
    }

    // --- Карточки пар ---
    @Published var cardTime: Bool {
        didSet { defaults.set(cardTime, forKey: "card_time") }
    }
    @Published var cardPairNo: Bool {
        didSet { defaults.set(cardPairNo, forKey: "card_pair_no") }
    }
    @Published var cardRoom: Bool {
        didSet { defaults.set(cardRoom, forKey: "card_room") }
    }
    @Published var cardTeacher: Bool {
        didSet { defaults.set(cardTeacher, forKey: "card_teacher") }
    }
    @Published var cardBreaks: Bool {
        didSet { defaults.set(cardBreaks, forKey: "card_breaks") }
    }

    // --- Заголовок даты ---
    @Published var dhYear: Bool {
        didSet { defaults.set(dhYear, forKey: "dh_year") }
    }
    @Published var dhWeekday: Bool {
        didSet { defaults.set(dhWeekday, forKey: "dh_weekday") }
    }
    @Published var dhDate: Bool {
        didSet { defaults.set(dhDate, forKey: "dh_date") }
    }
    @Published var dhMonth: Bool {
        didSet { defaults.set(dhMonth, forKey: "dh_month") }
    }
    @Published var dhToday: Bool {
        didSet { defaults.set(dhToday, forKey: "dh_today") }
    }

    // --- Форматы ---
    @Published var nameFormat: Int {
        didSet { defaults.set(nameFormat, forKey: "name_format") }
    }
    @Published var pairNumberFormat: Int {
        didSet { defaults.set(pairNumberFormat, forKey: "pair_number_format") }
    }

    // --- Виджет ---
    @Published var wNextInfo: Bool {
        didSet { defaults.set(wNextInfo, forKey: "w_next_info") }
    }
    @Published var wNextTeacher: Bool {
        didSet { defaults.set(wNextTeacher, forKey: "w_next_teacher") }
    }
    @Published var wCurrentSubject: Bool {
        didSet { defaults.set(wCurrentSubject, forKey: "w_current_subject") }
    }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        let d = defaults
        func boolValue(_ key: String, _ fallback: Bool) -> Bool {
            guard d.object(forKey: key) != nil else { return fallback }
            return d.bool(forKey: key)
        }
        func intValue(_ key: String, _ fallback: Int) -> Int {
            guard d.object(forKey: key) != nil else { return fallback }
            return d.integer(forKey: key)
        }

        let storedSegment = (d.string(forKey: "group_segment") ?? "550").trimmingCharacters(in: .whitespacesAndNewlines)
        groupSegment = storedSegment.isEmpty ? "550" : storedSegment
        ownSubgroup = intValue("own_subgroup", 1) == 2 ? 2 : 1
        reminderLeadMin = min(max(intValue("reminder_lead_min", 5), 1), 120)
        useFullSubject = boolValue("use_full_subject", false)
        darkTheme = boolValue("night_mode", true)

        cardTime = boolValue("card_time", true)
        cardPairNo = boolValue("card_pair_no", true)
        cardRoom = boolValue("card_room", true)
        cardTeacher = boolValue("card_teacher", true)
        cardBreaks = boolValue("card_breaks", true)

        dhYear = boolValue("dh_year", true)
        dhWeekday = boolValue("dh_weekday", true)
        dhDate = boolValue("dh_date", true)
        dhMonth = boolValue("dh_month", true)
        dhToday = boolValue("dh_today", true)

        nameFormat = min(max(intValue("name_format", 0), 0), 2)
        pairNumberFormat = min(max(intValue("pair_number_format", 0), 0), 2)

        wNextInfo = boolValue("w_next_info", true)
        wNextTeacher = boolValue("w_next_teacher", true)
        wCurrentSubject = boolValue("w_current_subject", true)
    }

    // --- Автопроверка обновлений ---
    private static let autoCheckIntervalMs: Double = 24 * 60 * 60 * 1000

    func shouldAutoUpdateCheck() -> Bool {
        let last = defaults.double(forKey: "update_last_auto_check_ms")
        let nowMs = Date().timeIntervalSince1970 * 1000
        return nowMs - last >= Prefs.autoCheckIntervalMs
    }

    /// Ставит метку ДО запроса, чтобы при сбое не долбить GitHub чаще раза в 24 ч.
    func stampAutoUpdateCheck() {
        defaults.set(Date().timeIntervalSince1970 * 1000, forKey: "update_last_auto_check_ms")
    }
}
