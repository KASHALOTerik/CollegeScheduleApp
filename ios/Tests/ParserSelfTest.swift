import Foundation
import Darwin

func check(_ cond: Bool, _ msg: String) {
    if !cond {
        FileHandle.standardError.write(("FAIL: " + msg + "\n").data(using: .utf8)!)
        exit(1)
    }
}

let samplesDir = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "samples"

let html08 = try String(contentsOfFile: samplesDir + "/page_2026-12-08.html", encoding: .utf8)
let html09 = try String(contentsOfFile: samplesDir + "/page_2026-12-09.html", encoding: .utf8)
let html10 = try String(contentsOfFile: samplesDir + "/page_2026-12-10.html", encoding: .utf8)

let l08 = ScheduleParser.parse(html08)
let l09 = ScheduleParser.parse(html09)
let l10 = ScheduleParser.parse(html10)

check(l08.count == 3, "12-08 count = \(l08.count), expected 3")
check(l09.count == 4, "12-09 count = \(l09.count), expected 4")
check(l10.count == 4, "12-10 count = \(l10.count), expected 4")

if l09.count == 4 {
    let first = l09[0]
    check(first.pairNumber == 1, "12-09 first pairNumber")
    check(first.startTimeMin == 510 && first.endTimeMin == 590, "12-09 first time")
    check(first.subject == "Биология", "12-09 first subject = \(first.subject)")
    check(first.subjectFull == "Биология", "12-09 first subjectFull = \(first.subjectFull)")
    check(first.breakAfterMin == 10, "12-09 first break = \(String(describing: first.breakAfterMin))")
    check(first.subgroups.count == 1, "12-09 first subgroups count")
    let sg = first.subgroups[0]
    check(sg.common && sg.number == 0, "12-09 first subgroup common")
    check(sg.teacher == "Иванова Кристина Алексеевна", "12-09 first teacher = \(sg.teacher)")
    check(sg.room == "УК312", "12-09 first room = \(sg.room)")

    let fourth = l09[3]
    check(fourth.pairNumber == 4 && fourth.startTimeMin == 805 && fourth.endTimeMin == 885, "12-09 fourth time")
    check(fourth.subgroups.count == 1 && fourth.subgroups[0].number == 1 && !fourth.subgroups[0].common, "12-09 fourth subgroup")
    check(fourth.subgroups[0].room == "УК208", "12-09 fourth room = \(fourth.subgroups[0].room)")
    check(fourth.subgroups[0].teacher == "Мукалляпова Альбина Ильгизовна", "12-09 fourth teacher")
    check(fourth.breakAfterMin == 10, "12-09 fourth break")
}

if l08.count == 3 {
    let second = l08[1]
    check(second.subject == "Обществозн", "12-08 second subject = \(second.subject)")
    check(second.subjectFull == "Обществознание", "12-08 second subjectFull = \(second.subjectFull)")
    check(second.breakAfterMin == 15, "12-08 second break = \(String(describing: second.breakAfterMin))")
    let third = l08[2]
    check(third.subject == "Ин.яз." && third.subjectFull == "Иностранный язык", "12-08 third subject = \(third.subject)/\(third.subjectFull)")
    check(third.subgroups.count == 1 && third.subgroups[0].number == 1, "12-08 third subgroup")
    check(third.subgroups[0].room == "ПК302", "12-08 third room = \(third.subgroups[0].room)")
}

if l10.count == 4 {
    let first = l10[0]
    check(first.pairNumber == 2 && first.startTimeMin == 600 && first.endTimeMin == 680, "12-10 first time")
    check(first.subgroups.count == 1 && first.subgroups[0].common, "12-10 first common")
    check(first.subgroups[0].teacher == "Маркелова Нелли Валериевна", "12-10 first teacher = \(first.subgroups[0].teacher)")
    check(first.subgroups[0].room == "УК307", "12-10 first room = \(first.subgroups[0].room)")
    let last = l10[3]
    check(last.pairNumber == 5 && last.startTimeMin == 895 && last.endTimeMin == 975, "12-10 last time")
    check(last.subject == "Рус.яз." && last.subjectFull == "Русский язык", "12-10 last subject = \(last.subject)/\(last.subjectFull)")
}

// Форматтеры
check(minutesToHHmm(510) == "08:30", "minutesToHHmm")
check(romanPairNumber(4) == "IV", "romanPairNumber")
check(pairNumberLabel(2, 0) == "II", "pairNumberLabel roman")
check(pairNumberLabel(2, 1) == "2", "pairNumberLabel arabic")
check(pairNumberLabel(2, 2) == "2/II", "pairNumberLabel both")
check(formatTeacherName("Иванова Кристина Алексеевна", 0) == "Иванова К.А.", "formatTeacherName 0")
check(formatTeacherName("Иванова Кристина Алексеевна", 1) == "Иванова Кристина Алексеевна", "formatTeacherName 1")
check(formatTeacherName("Иванова Кристина Алексеевна", 2) == "И. Кристина Алексеевна", "formatTeacherName 2")

// Кэш: сохранение/загрузка/свежесть/очистка
let suiteName = "ishnk.selftest." + UUID().uuidString
let defaults = UserDefaults(suiteName: suiteName)!
let cache = ScheduleCache(defaults: defaults)
let stamped = l09.map { $0.withDate(20261209) }
cache.save(dateIso: "2026-12-09", lessons: stamped)
let loaded = cache.load(dateIso: "2026-12-09")
check(loaded != nil && loaded!.count == 4, "cache load count")
if let loaded = loaded {
    check(loaded[0].subject == "Биология", "cache subject")
    check(loaded[0].date == 20261209, "cache date")
    check(loaded[0].breakAfterMin == 10, "cache break")
    check(loaded[3].subgroups[0].room == "УК208", "cache subgroup room")
    check(loaded[3].subgroups[0].common == false, "cache subgroup common")
}
check(cache.isFresh(dateIso: "2026-12-09"), "cache fresh after save")
check(!cache.isFresh(dateIso: "2026-12-08"), "cache not fresh when absent")
cache.clearAll()
check(cache.load(dateIso: "2026-12-09") == nil, "cache cleared")
defaults.removePersistentDomain(forName: suiteName)

print("PARSER SELFTEST OK: 12-08=\(l08.count), 12-09=\(l09.count), 12-10=\(l10.count)")
