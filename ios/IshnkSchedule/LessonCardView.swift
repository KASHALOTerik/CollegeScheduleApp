import SwiftUI

/// Карточка одной пары (аналог item_lesson.xml + LessonAdapter из DayPageFragment).
struct LessonCardView: View {
    let lesson: Lesson
    let isToday: Bool
    let isPastDay: Bool
    let highlight: Bool
    let nowMin: Int
    let theme: Theme
    let prefs: Prefs

    var body: some View {
        let status = lesson.status(nowMin: nowMin)
        let belongsToMe = lesson.hasOwnSubgroup(prefs.ownSubgroup) || lesson.subgroups.contains { $0.common }
        let subjectDimmed = !belongsToMe && status != .past
        let subjectText = lesson.displaySubject(useFull: prefs.useFullSubject)

        VStack(alignment: .leading, spacing: 0) {
            headerRow(status: status)

            Text(subjectText)
                .font(.system(size: 15))
                .foregroundColor(subjectDimmed ? theme.textDim : theme.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 6)

            let topic = lesson.topic.trimmingCharacters(in: .whitespacesAndNewlines)
            if !topic.isEmpty {
                Text(topic)
                    .font(.system(size: 13))
                    .foregroundColor(theme.textDim)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 3)
            }

            subgroupRows()
                .padding(.top, 8)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 14)
                .fill(theme.card)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 14)
                .stroke(highlight ? theme.accentBorder : Color.clear, lineWidth: 2)
        )
        .opacity(cardOpacity(status: status))
    }

    private func cardOpacity(status: LessonStatus) -> Double {
        if isPastDay { return 0.45 }
        if isToday && status == .past { return 0.55 }
        return 1.0
    }

    // MARK: - Шапка карточки

    @ViewBuilder
    private func headerRow(status: LessonStatus) -> some View {
        let showTime = prefs.cardTime
        let showPair = prefs.cardPairNo
        let showCurrent = isToday && status == .current

        if showTime || showPair || showCurrent {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                if showTime {
                    Text("\(minutesToHHmm(lesson.startTimeMin)) – \(minutesToHHmm(lesson.endTimeMin))")
                        .font(.system(size: 17, weight: .bold))
                        .foregroundColor(theme.textPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
                if showPair {
                    Text("\(pairNumberLabel(lesson.pairNumber, prefs.pairNumberFormat)) пара")
                        .font(.system(size: 13))
                        .foregroundColor(theme.textDim)
                        .lineLimit(1)
                }
                if showCurrent {
                    Text("Идёт сейчас")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundColor(theme.bg)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Capsule().fill(theme.accent))
                        .fixedSize()
                }
                Spacer(minLength: 0)
            }
        }
    }

    // MARK: - Строки подгрупп

    @ViewBuilder
    private func subgroupRows() -> some View {
        let sorted = lesson.subgroups.sorted { $0.number < $1.number }
        if !sorted.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(sorted.indices, id: \.self) { i in
                    let sg = sorted[i]
                    let line = subgroupLine(sg)
                    if !line.isEmpty {
                        let own = !sg.common && sg.number == prefs.ownSubgroup
                        Text(line)
                            .font(.system(size: 13))
                            .foregroundColor(own ? theme.accent : theme.textDim)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.vertical, 3)
                            .padding(.leading, 2)
                            .padding(.trailing, 4)
                            .background(
                                RoundedRectangle(cornerRadius: 6)
                                    .fill(own ? theme.ownSubgroupBg : Color.clear)
                            )
                    }
                }
            }
        }
    }

    private func subgroupLine(_ sg: SubgroupLesson) -> String {
        var parts: [String] = []
        if !sg.common {
            parts.append("Подгр. \(sg.number)")
        }
        if prefs.cardTeacher {
            let name = formatTeacherName(sg.teacher, prefs.nameFormat)
            if !name.isEmpty {
                parts.append(name)
            }
        }
        if prefs.cardRoom {
            let room = sg.room.trimmingCharacters(in: .whitespacesAndNewlines)
            if !room.isEmpty {
                parts.append("ауд. \(room)")
            }
        }
        return parts.joined(separator: " · ")
    }
}
