import Foundation

/// Минимальный толерантный HTML-парсер (без внешних зависимостей).
/// Заменяет Jsoup из Android-версии: строит дерево элементов/текста,
/// умеет искать потомков по предикату и нормализовать текст как Jsoup.
final class HTMLNode {
    /// Имя тега в нижнем регистре; nil — текстовый узел.
    let tag: String?
    var text: String
    var attrs: [String: String]
    var children: [HTMLNode] = []
    weak var parent: HTMLNode?

    init(tag: String?, text: String = "", attrs: [String: String] = [:]) {
        self.tag = tag
        self.text = text
        self.attrs = attrs
    }

    var isElement: Bool { tag != nil }

    var classAttr: String { attrs["class"] ?? "" }

    func hasClass(_ name: String) -> Bool {
        classAttr.split(whereSeparator: { $0 == " " || $0 == "\t" || $0 == "\n" || $0 == "\r" || $0 == "\u{0C}" })
            .map(String.init)
            .contains(name)
    }

    /// Содержит ли атрибут class подстроку (аналог Kotlin className().contains).
    func classContains(_ part: String) -> Bool {
        classAttr.contains(part)
    }

    /// Сырой текст всех потомков без нормализации (для склейки «08» + «30»).
    var rawText: String {
        if let t = tag {
            if t == "script" || t == "style" { return "" }
            return children.map { $0.rawText }.joined()
        }
        return text
    }

    /// Текст как Jsoup .text(): все текстовые узлы, пробелы схлопнуты, края обрезаны.
    var normalizedText: String {
        var parts: [String] = []
        func walk(_ n: HTMLNode) {
            if n.tag == nil {
                parts.append(n.text)
                return
            }
            if n.tag == "script" || n.tag == "style" { return }
            for c in n.children { walk(c) }
        }
        walk(self)
        return HTMLNode.normalizeWhitespace(parts.joined(separator: " "))
    }

    /// Собственный текст узла (прямые текстовые дети), нормализованный.
    var ownText: String {
        HTMLNode.normalizeWhitespace(children.filter { $0.tag == nil }.map { $0.text }.joined(separator: " "))
    }

    func descendants() -> [HTMLNode] {
        var out: [HTMLNode] = []
        func walk(_ n: HTMLNode) {
            for c in n.children where c.isElement {
                out.append(c)
                walk(c)
            }
        }
        walk(self)
        return out
    }

    func firstDescendant(where pred: (HTMLNode) -> Bool) -> HTMLNode? {
        for d in descendants() where pred(d) { return d }
        return nil
    }

    func allDescendants(where pred: (HTMLNode) -> Bool) -> [HTMLNode] {
        descendants().filter(pred)
    }

    static func normalizeWhitespace(_ s: String) -> String {
        let replaced = s.replacingOccurrences(of: "\u{00A0}", with: " ")
        return replaced.split(whereSeparator: { $0.isWhitespace }).joined(separator: " ")
    }
}

enum HTMLParser {
    private static let voidTags: Set<String> = [
        "area", "base", "br", "col", "embed", "hr", "img", "input",
        "link", "meta", "param", "source", "track", "wbr"
    ]

    static func parse(_ html: String) -> HTMLNode {
        let root = HTMLNode(tag: "#document")
        var stack: [HTMLNode] = [root]
        let chars = Array(html)
        let n = chars.count
        var i = 0

        func appendText(_ s: String) {
            if s.isEmpty { return }
            let node = HTMLNode(tag: nil, text: HTMLParser.decodeEntities(s))
            let parent = stack[stack.count - 1]
            node.parent = parent
            parent.children.append(node)
        }

        while i < n {
            guard let lt = chars[i...].firstIndex(of: "<") else {
                appendText(String(chars[i...]))
                break
            }
            if lt > i { appendText(String(chars[i..<lt])) }

            // Комментарий <!-- ... -->
            if lt + 3 < n, chars[lt + 1] == "!", chars[lt + 2] == "-", chars[lt + 3] == "-" {
                var j = lt + 4
                var found = false
                while j + 2 < n {
                    if chars[j] == "-" && chars[j + 1] == "-" && chars[j + 2] == ">" {
                        i = j + 3
                        found = true
                        break
                    }
                    j += 1
                }
                if !found { i = n }
                continue
            }

            // Декларация <!DOCTYPE ...> и т.п.
            if lt + 1 < n, chars[lt + 1] == "!" {
                var j = lt + 2
                while j < n && chars[j] != ">" { j += 1 }
                i = min(j + 1, n)
                continue
            }

            // Закрывающий тег </tag>
            if lt + 1 < n, chars[lt + 1] == "/" {
                var j = lt + 2
                while j < n && chars[j] != ">" { j += 1 }
                let inner = String(chars[(lt + 2)..<min(j, n)])
                let name = inner.trimmingCharacters(in: .whitespacesAndNewlines)
                    .lowercased()
                    .split(whereSeparator: { $0.isWhitespace })
                    .first.map(String.init) ?? ""
                if let k = stack.lastIndex(where: { $0.tag == name }), k > 0 {
                    stack.removeSubrange(k..<stack.count)
                }
                i = min(j + 1, n)
                continue
            }

            // Открывающий тег <tag attrs...>
            var j = lt + 1
            while j < n && isTagNameChar(chars[j]) { j += 1 }
            guard j > lt + 1 else {
                appendText("<")
                i = lt + 1
                continue
            }
            let tag = String(chars[(lt + 1)..<j]).lowercased()
            var attrs: [String: String] = [:]
            var selfClosing = false

            while j < n {
                while j < n && chars[j].isWhitespace { j += 1 }
                if j >= n { break }
                if chars[j] == ">" {
                    j += 1
                    break
                }
                if chars[j] == "/" && j + 1 < n && chars[j + 1] == ">" {
                    selfClosing = true
                    j += 2
                    break
                }
                let nameStart = j
                while j < n && !chars[j].isWhitespace && chars[j] != "=" && chars[j] != ">" && chars[j] != "/" {
                    j += 1
                }
                let attrName = String(chars[nameStart..<j]).lowercased()
                if attrName.isEmpty {
                    j += 1
                    continue
                }
                while j < n && chars[j].isWhitespace { j += 1 }
                var value = ""
                if j < n && chars[j] == "=" {
                    j += 1
                    while j < n && chars[j].isWhitespace { j += 1 }
                    if j < n && (chars[j] == "\"" || chars[j] == "'") {
                        let quote = chars[j]
                        j += 1
                        let valStart = j
                        while j < n && chars[j] != quote { j += 1 }
                        value = String(chars[valStart..<j])
                        if j < n { j += 1 }
                    } else {
                        let valStart = j
                        while j < n && !chars[j].isWhitespace && chars[j] != ">" { j += 1 }
                        value = String(chars[valStart..<j])
                    }
                }
                attrs[attrName] = HTMLParser.decodeEntities(value)
            }

            let node = HTMLNode(tag: tag, attrs: attrs)
            let parent = stack[stack.count - 1]
            node.parent = parent
            parent.children.append(node)
            i = j

            // Содержимое script/style пропускаем до закрывающего тега.
            if tag == "script" || tag == "style" {
                let closeSeq = Array("</\(tag)")
                var k = i
                var skipped = false
                while k + closeSeq.count <= n {
                    var match = true
                    for m in 0..<closeSeq.count where chars[k + m] != closeSeq[m] {
                        match = false
                        break
                    }
                    if match {
                        var e = k + closeSeq.count
                        while e < n && chars[e] != ">" { e += 1 }
                        i = min(e + 1, n)
                        skipped = true
                        break
                    }
                    k += 1
                }
                if !skipped { i = n }
                continue
            }

            if !selfClosing && !voidTags.contains(tag) {
                stack.append(node)
            }
        }
        return root
    }

    private static func isTagNameChar(_ c: Character) -> Bool {
        c.isLetter || c.isNumber || c == "-" || c == ":" || c == "_"
    }

    static func decodeEntities(_ s: String) -> String {
        guard s.contains("&") else { return s }
        var result = ""
        result.reserveCapacity(s.count)
        var i = s.startIndex
        while i < s.endIndex {
            let ch = s[i]
            if ch == "&", let semi = s[i...].firstIndex(of: ";"), s.distance(from: i, to: semi) <= 12 {
                let entity = String(s[s.index(after: i)..<semi])
                if let decoded = decodeEntity(entity) {
                    result.append(decoded)
                    i = s.index(after: semi)
                    continue
                }
            }
            result.append(ch)
            i = s.index(after: i)
        }
        return result
    }

    private static func decodeEntity(_ e: String) -> String? {
        if e.hasPrefix("#x") || e.hasPrefix("#X") {
            if let code = UInt32(e.dropFirst(2), radix: 16), let scalar = Unicode.Scalar(code) {
                return String(Character(scalar))
            }
            return nil
        }
        if e.hasPrefix("#") {
            if let code = UInt32(e.dropFirst(1)), let scalar = Unicode.Scalar(code) {
                return String(Character(scalar))
            }
            return nil
        }
        switch e.lowercased() {
        case "nbsp": return "\u{00A0}"
        case "amp": return "&"
        case "lt": return "<"
        case "gt": return ">"
        case "quot": return "\""
        case "apos": return "'"
        case "laquo": return "«"
        case "raquo": return "»"
        case "mdash": return "—"
        case "ndash": return "–"
        case "hellip": return "…"
        case "copy": return "©"
        default: return nil
        }
    }
}

/// Разбор HTML-страницы расписания ishnk.ru в список пар.
/// Правила 1:1 с Android-версией (DayPageParser.kt):
/// - только секция после div.header3 «Расписание занятий…» до следующего header3;
/// - карточки div.card.myCard с card-header и номером пары span.h3 (I..VI);
/// - время span.pl-2.h4 со <sup>; перемена span.pl-1 в card-header;
/// - подгруппы div.card-body > div.d-flex.flex-column[.subGroup1|.subGroup2];
/// - предмет div.px-3.py-1.h5; преподаватель — три фолбэка; аудитория — span «ауд.».
enum ScheduleParser {

    private static let roman: [String: Int] = [
        "I": 1, "II": 2, "III": 3, "IV": 4, "V": 5, "VI": 6
    ]

    private static func isPlaceholder(_ s: String) -> Bool {
        let t = s.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty { return true }
        return t.allSatisfy { $0 == "." || $0 == "~" || $0 == "-" }
    }

    static func parse(_ html: String) -> [Lesson] {
        let doc = HTMLParser.parse(html)

        // 1. Начало секции расписания группы.
        guard let sectionHeader = doc.firstDescendant(where: { node in
            node.tag == "div" && node.hasClass("header3") &&
                node.normalizedText.hasPrefix("Расписание занятий")
        }) else { return [] }

        // 2. Карточки пары из секции до следующего header3.
        var cards: [HTMLNode] = []
        if let parent = sectionHeader.parent,
           let idx = parent.children.firstIndex(where: { $0 === sectionHeader }) {
            var i = idx + 1
            while i < parent.children.count {
                let node = parent.children[i]
                if node.isElement {
                    if node.classContains("header3") { break }
                    if node.tag == "div" && node.classContains("myCard") { cards.append(node) }
                }
                i += 1
            }
        }

        // Запасной путь: если обёртка иная — сканируем весь документ.
        let pairCards: [HTMLNode]
        if cards.isEmpty {
            pairCards = doc.allDescendants(where: { $0.tag == "div" && $0.hasClass("card") && $0.hasClass("myCard") })
        } else {
            pairCards = cards
        }

        var lessons: [Lesson] = []
        for card in pairCards {
            if let lesson = parsePairCard(card) {
                lessons.append(lesson)
            }
        }
        return lessons.sorted { $0.pairNumber < $1.pairNumber }
    }

    private static func parsePairCard(_ card: HTMLNode) -> Lesson? {
        guard let header = card.firstDescendant(where: { $0.tag == "div" && $0.hasClass("card-header") }) else {
            return nil
        }

        // Номер пары.
        guard let romanSpan = header.firstDescendant(where: { $0.tag == "span" && $0.hasClass("h3") }) else {
            return nil
        }
        guard let pairNumber = roman[romanSpan.normalizedText.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()] else {
            return nil
        }

        // Время: склеиваем текст + sup → «0830 - 0950».
        guard let timeSpan = header.firstDescendant(where: { $0.tag == "span" && $0.hasClass("pl-2") && $0.hasClass("h4") }) else {
            return nil
        }
        let rawTime = timeSpan.rawText
        guard let tm = rawTime.firstMatch(of: #/(\d{1,2})(\d{2})?\s*[-–]\s*(\d{1,2})(\d{2})?/#) else {
            return nil
        }
        let startH = Int(tm.output.1) ?? 0
        let startM = tm.output.2.flatMap { Int($0) } ?? 0
        let endH = Int(tm.output.3) ?? 0
        let endM = tm.output.4.flatMap { Int($0) } ?? 0
        let startMin = startH * 60 + startM
        let endMin = endH * 60 + endM

        // Перемена ПОСЛЕ этой пары: span.pl-1 «перемена N мин» в card-header.
        var breakAfterMin: Int? = nil
        if let breakSpan = header.firstDescendant(where: { $0.tag == "span" && $0.hasClass("pl-1") }) {
            let t = breakSpan.normalizedText
            if let m = t.firstMatch(of: #/перемена\s+(\d+)\s*мин/#), let v = Int(m.output.1), (1...240).contains(v) {
                breakAfterMin = v
            }
        }

        // Обёртки подгрупп в card-body.
        guard let body = card.firstDescendant(where: { $0.tag == "div" && $0.hasClass("card-body") }) else {
            return nil
        }
        let wraps = body.children.filter { node in
            node.tag == "div" && node.hasClass("d-flex") && node.hasClass("flex-column")
        }

        var subgroups: [SubgroupLesson] = []
        var lessonSubject: String? = nil
        var lessonSubjectFull: String? = nil

        for wrap in wraps {
            let sgNum: Int
            if wrap.classContains("subGroup1") {
                sgNum = 1
            } else if wrap.classContains("subGroup2") {
                sgNum = 2
            } else {
                sgNum = 0
            }

            guard let subjectRow = wrap.firstDescendant(where: {
                $0.tag == "div" && $0.hasClass("px-3") && $0.hasClass("py-1") && $0.hasClass("h5")
            }) else { continue }

            let bold = subjectRow.firstDescendant(where: { $0.tag == "b" })
            let mobileDiv = subjectRow.firstDescendant(where: {
                $0.tag == "div" && $0.hasClass("d-md-none") && $0.attrs["title"] != nil
            })
            let mobileAny = subjectRow.firstDescendant(where: { $0.attrs["title"] != nil })

            var subject = bold?.normalizedText ?? ""
            if subject.isEmpty {
                subject = mobileDiv?.ownText ?? ""
            }
            if subject.isEmpty {
                subject = subjectRow.normalizedText
            }

            var full = subjectRow.firstDescendant(where: { $0.tag == "small" })?.normalizedText ?? ""
            if full.isEmpty {
                full = HTMLNode.normalizeWhitespace(mobileAny?.attrs["title"] ?? "")
            }

            if isPlaceholder(subject) { continue }

            let teacher = extractTeacher(wrap)
            let room = extractRoom(wrap)

            if lessonSubject == nil { lessonSubject = subject }
            if lessonSubjectFull == nil && !isPlaceholder(full) { lessonSubjectFull = full }

            subgroups.append(SubgroupLesson(number: sgNum, teacher: teacher, room: room, common: sgNum == 0))
        }

        if lessonSubject == nil && subgroups.isEmpty { return nil }

        let shortSubject = lessonSubject ?? ""
        return Lesson(
            pairNumber: pairNumber,
            startTimeMin: startMin,
            endTimeMin: endMin,
            subject: shortSubject,
            subjectFull: lessonSubjectFull ?? shortSubject,
            topic: "",
            subgroups: subgroups,
            date: 0,
            breakAfterMin: breakAfterMin
        )
    }

    /// ФИО преподавателя: три последовательных фолбэка в пределах обёртки подгруппы.
    private static func extractTeacher(_ wrap: HTMLNode) -> String {
        func isDesktopTeacherSpan(_ node: HTMLNode) -> Bool {
            node.tag == "span" && node.hasClass("d-none") && node.hasClass("d-md-block")
        }
        let span = wrap.firstDescendant(where: { node in
            isDesktopTeacherSpan(node) && node.hasClass("changesPair") &&
                node.parent?.tag == "div" && (node.parent?.hasClass("d-flex") ?? false)
        })
            ?? wrap.firstDescendant(where: { node in
                isDesktopTeacherSpan(node) && node.hasClass("changesPair")
            })
            ?? wrap.firstDescendant(where: { node in
                isDesktopTeacherSpan(node) && node.parent?.tag == "div" && (node.parent?.hasClass("d-flex") ?? false)
            })
            ?? wrap.firstDescendant(where: { node in
                isDesktopTeacherSpan(node)
            })

        if let span = span {
            var t = span.normalizedText
            if t.hasPrefix("преп.") {
                t = String(t.dropFirst(5)).trimmingCharacters(in: .whitespacesAndNewlines)
            }
            let n = HTMLNode.normalizeWhitespace(t)
            if !n.isEmpty { return n }
        }

        if let staff = wrap.firstDescendant(where: { $0.tag == "span" && $0.hasClass("Staff") && $0.attrs["title"] != nil }) {
            let n = HTMLNode.normalizeWhitespace(staff.attrs["title"] ?? "")
            if !n.isEmpty { return n }
        }
        return ""
    }

    /// Аудитория из span «ауд.XXX»; внутренние пробелы сохраняются («мал зал»).
    private static func extractRoom(_ wrap: HTMLNode) -> String {
        for span in wrap.allDescendants(where: { $0.tag == "span" }) {
            let t = span.normalizedText
            if t.hasPrefix("ауд.") {
                let rest = String(t.dropFirst(4))
                return HTMLNode.normalizeWhitespace(rest).uppercased()
            }
        }
        return ""
    }
}
