import Foundation

/// Подгруппа внутри пары.
/// - common == true — пара общая для всех подгрупп (обёрток subGroupN нет).
///   Тогда number == 0, и UI рисует её иначе, чем обычные подгруппы.
struct SubgroupLesson: Equatable, Hashable {
    let number: Int
    let teacher: String
    let room: String
    let common: Bool

    init(number: Int, teacher: String = "", room: String = "", common: Bool = false) {
        self.number = number
        self.teacher = teacher
        self.room = room
        self.common = common
    }
}

extension SubgroupLesson: Codable {
    enum CodingKeys: String, CodingKey {
        case number = "n"
        case teacher = "te"
        case room = "r"
        case common = "c"
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        number = try c.decode(Int.self, forKey: .number)
        teacher = try c.decodeIfPresent(String.self, forKey: .teacher) ?? ""
        room = try c.decodeIfPresent(String.self, forKey: .room) ?? ""
        common = try c.decodeIfPresent(Bool.self, forKey: .common) ?? false
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(number, forKey: .number)
        try c.encode(teacher, forKey: .teacher)
        try c.encode(room, forKey: .room)
        try c.encode(common, forKey: .common)
    }
}

/// Пара в один день. Может содержать несколько подгрупп (или быть общей).
struct Lesson: Equatable, Hashable {
    let pairNumber: Int
    let startTimeMin: Int
    let endTimeMin: Int
    let subject: String
    let subjectFull: String
    let topic: String
    let subgroups: [SubgroupLesson]
    /// Календарная дата пары YYYYMMDD (0 — неизвестна; проставляется из кэша).
    let date: Int
    /// Длительность перемены ПОСЛЕ этой пары в минутах (nil — перемены нет).
    let breakAfterMin: Int?

    init(
        pairNumber: Int,
        startTimeMin: Int,
        endTimeMin: Int,
        subject: String,
        subjectFull: String = "",
        topic: String = "",
        subgroups: [SubgroupLesson] = [],
        date: Int = 0,
        breakAfterMin: Int? = nil
    ) {
        self.pairNumber = pairNumber
        self.startTimeMin = startTimeMin
        self.endTimeMin = endTimeMin
        self.subject = subject
        self.subjectFull = subjectFull
        self.topic = topic
        self.subgroups = subgroups
        self.date = date
        self.breakAfterMin = breakAfterMin
    }

    func withDate(_ newDate: Int) -> Lesson {
        Lesson(
            pairNumber: pairNumber,
            startTimeMin: startTimeMin,
            endTimeMin: endTimeMin,
            subject: subject,
            subjectFull: subjectFull,
            topic: topic,
            subgroups: subgroups,
            date: newDate,
            breakAfterMin: breakAfterMin
        )
    }
}

extension Lesson: Codable {
    enum CodingKeys: String, CodingKey {
        case pairNumber = "p"
        case startTimeMin = "st"
        case endTimeMin = "en"
        case subject = "s"
        case subjectFull = "sf"
        case topic = "t"
        case breakAfterMin = "ba"
        case date = "dateIso"
        case subgroups = "sg"
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        pairNumber = try c.decode(Int.self, forKey: .pairNumber)
        startTimeMin = try c.decode(Int.self, forKey: .startTimeMin)
        endTimeMin = try c.decode(Int.self, forKey: .endTimeMin)
        subject = try c.decodeIfPresent(String.self, forKey: .subject) ?? ""
        subjectFull = try c.decodeIfPresent(String.self, forKey: .subjectFull) ?? ""
        topic = try c.decodeIfPresent(String.self, forKey: .topic) ?? ""
        subgroups = try c.decodeIfPresent([SubgroupLesson].self, forKey: .subgroups) ?? []
        date = try c.decodeIfPresent(Int.self, forKey: .date) ?? 0
        breakAfterMin = try c.decodeIfPresent(Int.self, forKey: .breakAfterMin)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(pairNumber, forKey: .pairNumber)
        try c.encode(startTimeMin, forKey: .startTimeMin)
        try c.encode(endTimeMin, forKey: .endTimeMin)
        try c.encode(subject, forKey: .subject)
        try c.encode(subjectFull, forKey: .subjectFull)
        try c.encode(topic, forKey: .topic)
        if let ba = breakAfterMin {
            try c.encode(ba, forKey: .breakAfterMin)
        }
        try c.encode(date, forKey: .date)
        try c.encode(subgroups, forKey: .subgroups)
    }
}

/// Статус пары относительно текущего времени.
enum LessonStatus: Equatable {
    case past
    case current
    case future
}

extension Lesson {
    /// Есть ли в паре своя подгруппа (с номером ownSubgroup).
    func hasOwnSubgroup(_ ownSubgroup: Int) -> Bool {
        subgroups.contains { !$0.common && $0.number == ownSubgroup }
    }

    /// Пара полезна пользователю: непустая и общая либо его подгруппа.
    func isRelevantFor(_ ownSubgroup: Int) -> Bool {
        !subject.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            subgroups.contains { $0.common || $0.number == ownSubgroup }
    }

    func status(nowMin: Int) -> LessonStatus {
        if nowMin >= endTimeMin { return .past }
        if nowMin >= startTimeMin { return .current }
        return .future
    }

    /// Короткое или полное название предмета.
    func displaySubject(useFull: Bool) -> String {
        if useFull && !subjectFull.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return subjectFull
        }
        return subject
    }
}

/// Номер пары римскими цифрами (I..VI), дальше — арабскими.
func romanPairNumber(_ n: Int) -> String {
    switch n {
    case 1: return "I"
    case 2: return "II"
    case 3: return "III"
    case 4: return "IV"
    case 5: return "V"
    case 6: return "VI"
    default: return String(n)
    }
}

/// Формат 08:30 из минут от полуночи.
func minutesToHHmm(_ mins: Int) -> String {
    String(format: "%02d:%02d", mins / 60, mins % 60)
}

private func tokenizeName(_ raw: String) -> [String] {
    raw.replacingOccurrences(of: "\u{00A0}", with: " ")
        .split(whereSeparator: { $0.isWhitespace })
        .map(String.init)
        .filter { !$0.isEmpty }
}

/// Отображение имени преподавателя:
/// 0 — «Иванов И.И.» (фамилия + инициалы, по умолчанию);
/// 1 — полное ФИО «Иванов Иван Иванович»;
/// 2 — «И. Иван Иванович» (инициал первого слова, остальное целиком).
func formatTeacherName(_ raw: String, _ format: Int) -> String {
    let parts = tokenizeName(raw)
    guard let first = parts.first else { return "" }
    switch format {
    case 1:
        return parts.joined(separator: " ")
    case 2:
        if parts.count == 1 { return first }
        let rest = parts.dropFirst().joined(separator: " ")
        return "\(first.prefix(1)). \(rest)"
    default:
        let initials = parts.dropFirst().map { "\($0.prefix(1))." }.joined()
        return initials.isEmpty ? first : "\(first) \(initials)"
    }
}

/// Метка номера пары: 0 — римская (I), 1 — арабская (1), 2 — оба «1/I».
func pairNumberLabel(_ n: Int, _ format: Int) -> String {
    switch format {
    case 1: return String(n)
    case 2: return "\(n)/\(romanPairNumber(n))"
    default: return romanPairNumber(n)
    }
}
