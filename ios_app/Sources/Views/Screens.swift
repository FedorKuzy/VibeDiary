import SwiftUI

struct AuthView: View {
    @EnvironmentObject private var store: MeshStore
    @State private var token: String = ""
    @State private var profileId: String = ""
    @State private var studentId: String = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("Вход в МЭШ (iOS)") {
                    SecureField("Auth-Token / JWT", text: $token)
                    TextField("Profile ID", text: $profileId)
                        .keyboardType(.numberPad)
                    TextField("Student ID", text: $studentId)
                        .keyboardType(.numberPad)
                }
                Section {
                    Button("Войти в VibeДневник") {
                        store.saveCredentials(token: token, profileId: profileId, studentId: studentId)
                        Task { await store.refreshAll() }
                    }
                    .disabled(token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .navigationTitle("VibeДневник iOS")
        }
    }
}

struct MarksView: View {
    @EnvironmentObject private var store: MeshStore
    @State private var showTableMode = false

    var body: some View {
        NavigationStack {
            Group {
                if showTableMode {
                    List {
                        HStack {
                            Text("Предмет").font(.caption.bold()).frame(maxWidth: .infinity, alignment: .leading)
                            Text("Сред.").font(.caption.bold()).frame(width: 54)
                            Text("Снайпер").font(.caption.bold()).frame(width: 96, alignment: .trailing)
                        }
                        ForEach(store.subjects) { s in
                            HStack {
                                Text(s.subject).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                                Text(String(format: "%.2f", s.averageMark)).monospacedDigit().bold().frame(width: 54)
                                Text(IOSSniperHelper.badge(for: s.marks) ?? "—")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .frame(width: 96, alignment: .trailing)
                            }
                        }
                    }
                } else {
                    List(store.subjects) { s in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(s.subject).font(.headline)
                                Spacer()
                                Text(String(format: "%.2f", s.averageMark))
                                    .font(.headline.monospacedDigit())
                                    .foregroundStyle(store.accentColor)
                            }
                            if let sniper = IOSSniperHelper.badge(for: s.marks) {
                                Text(sniper)
                                    .font(.caption.bold())
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 3)
                                    .background(store.accentColor.opacity(0.18), in: Capsule())
                            }
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 6) {
                                    ForEach(s.marks) { m in
                                        Text(m.rawValue)
                                            .font(.subheadline.bold().monospacedDigit())
                                            .frame(width: 34, height: 34)
                                            .background(markColor(m.value).opacity(0.22), in: RoundedRectangle(cornerRadius: 10))
                                            .foregroundStyle(markColor(m.value))
                                            .onTapGesture { store.triggerGradeHaptic(m.value) }
                                    }
                                }
                            }
                        }
                        .padding(.vertical, 4)
                    }
                }
            }
            .navigationTitle("Оценки")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(showTableMode ? "Карточки" : "Таблица") {
                        showTableMode.toggle()
                    }
                }
            }
            .refreshable { await store.refreshAll() }
        }
    }

    private func markColor(_ val: Int) -> Color {
        switch val {
        case 5: return .green
        case 4: return .blue
        case 3: return .orange
        case 2: return .red
        default: return .secondary
        }
    }
}

struct ScheduleView: View {
    @EnvironmentObject private var store: MeshStore

    private struct DisplayLesson: Identifiable {
        let id: String
        let lessonNumber: Int
        let subject: String
        let startTime: String
        let endTime: String
        let room: String
        let teacherName: String
        let mergedCount: Int
    }

    private var displayedLessons: [DisplayLesson] {
        let sorted = store.lessonsToday.sorted { $0.startTime < $1.startTime }
        guard store.mergeDoubleLessons, sorted.count > 1 else {
            return sorted.map {
                DisplayLesson(
                    id: $0.id, lessonNumber: $0.lessonNumber, subject: $0.subject,
                    startTime: $0.startTime, endTime: $0.endTime, room: $0.room,
                    teacherName: $0.teacherName, mergedCount: 1
                )
            }
        }
        var out: [DisplayLesson] = []
        var i = 0
        while i < sorted.count {
            let cur = sorted[i]
            var endT = cur.endTime
            var count = 1
            while i + 1 < sorted.count {
                let nxt = sorted[i + 1]
                let sameSubj = cur.subject.trimmingCharacters(in: .whitespacesAndNewlines)
                    .caseInsensitiveCompare(nxt.subject.trimmingCharacters(in: .whitespacesAndNewlines)) == .orderedSame
                let sameRoom = cur.room.isEmpty || nxt.room.isEmpty ||
                    cur.room.trimmingCharacters(in: .whitespacesAndNewlines)
                        .caseInsensitiveCompare(nxt.room.trimmingCharacters(in: .whitespacesAndNewlines)) == .orderedSame
                if sameSubj && sameRoom {
                    endT = nxt.endTime
                    count += 1
                    i += 1
                } else {
                    break
                }
            }
            out.append(
                DisplayLesson(
                    id: cur.id, lessonNumber: cur.lessonNumber, subject: cur.subject,
                    startTime: cur.startTime, endTime: endT, room: cur.room,
                    teacherName: cur.teacherName, mergedCount: count
                )
            )
            i += 1
        }
        return out
    }

    var body: some View {
        NavigationStack {
            List(displayedLessons) { lesson in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text("\(lesson.lessonNumber). \(lesson.subject)").font(.headline)
                        if lesson.mergedCount > 1 {
                            Text("Пара ×\(lesson.mergedCount)")
                                .font(.caption2.bold())
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(store.accentColor.opacity(0.22), in: Capsule())
                                .foregroundStyle(store.accentColor)
                        }
                        Spacer()
                        Text("\(lesson.startTime)–\(lesson.endTime)").font(.caption.monospacedDigit())
                    }
                    Text("каб. \(lesson.room) • \(lesson.teacherName)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .overlay {
                if displayedLessons.isEmpty {
                    ContentUnavailableView("Расписание", systemImage: "calendar", description: Text("Потяни вниз, чтобы обновить расписание МЭШ"))
                }
            }
            .navigationTitle("Расписание")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(store.mergeDoubleLessons ? "⛓ Пары" : "Раздельно") {
                        store.mergeDoubleLessons.toggle()
                    }
                }
            }
        }
    }
}

struct HomeworkView: View {
    @EnvironmentObject private var store: MeshStore

    var body: some View {
        NavigationStack {
            List(store.homeworks) { hw in
                HStack {
                    Image(systemName: hw.isDone ? "checkmark.circle.fill" : "circle")
                        .foregroundStyle(hw.isDone ? .green : .secondary)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(hw.subject).font(.headline)
                        Text(hw.description).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            .overlay {
                if store.homeworks.isEmpty {
                    ContentUnavailableView("Домашние задания", systemImage: "checklist", description: Text("Активные задания появятся после синхронизации"))
                }
            }
            .navigationTitle("ДЗ")
        }
    }
}

struct RatingView: View {
    @EnvironmentObject private var store: MeshStore
    @State private var anonymousMode = false

    var body: some View {
        NavigationStack {
            List(Array(store.classRanks.enumerated()), id: \.element.id) { idx, row in
                HStack {
                    Text("#\(row.rankPlace)").bold().monospacedDigit().frame(width: 34, alignment: .leading)
                    Text(anonymousMode ? (row.isCurrentUser ? "Вы" : "Ученик \(idx + 1)") : row.studentName)
                        .fontWeight(row.isCurrentUser ? .bold : .regular)
                    Spacer()
                    Text(String(format: "%.2f", row.averageMark)).monospacedDigit().bold()
                }
            }
            .navigationTitle("Рейтинг")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(anonymousMode ? "Показать" : "Анонимно") {
                        anonymousMode.toggle()
                    }
                }
            }
        }
    }
}

struct SettingsView: View {
    @EnvironmentObject private var store: MeshStore
    @State private var latestTag: String?
    @State private var latestChangelog: String?
    @State private var isCheckingUpdate = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Дизайн-студия iOS") {
                    Toggle("AMOLED Чёрный", isOn: $store.amoledDark)
                    Toggle("Liquid Glass", isOn: $store.liquidGlass)
                    Picker("Тема GitHub", selection: $store.accentHex) {
                        Text("Tokyo Night").tag("#7AA2F7")
                        Text("Catppuccin Mocha").tag("#CBA6F7")
                        Text("Rosé Pine").tag("#EB6F92")
                        Text("Synthwave '84").tag("#FF7EDB")
                        Text("Emerald Neon").tag("#00E676")
                    }
                }
                Section("Обновление с GitHub") {
                    Button(isCheckingUpdate ? "Проверяем..." : "Проверить обновления и ченжлог") {
                        Task { await checkGitHubRelease() }
                    }
                    .disabled(isCheckingUpdate)
                    if let tag = latestTag {
                        Text("Последний релиз: \(tag)")
                            .font(.subheadline.bold())
                            .foregroundStyle(store.accentColor)
                    }
                    if let notes = latestChangelog, !notes.isEmpty {
                        Text(notes)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
                Section("Вибро-отклик Taptic Engine") {
                    HStack {
                        ForEach([5, 4, 3, 2], id: \.self) { g in
                            Button("Тест «\(g)»") { store.triggerGradeHaptic(g) }
                                .buttonStyle(.bordered)
                        }
                    }
                }
                Section {
                    Button("Выйти из аккаунта", role: .destructive) {
                        store.signOut()
                    }
                }
            }
            .navigationTitle("Дизайн")
        }
    }

    private func checkGitHubRelease() async {
        isCheckingUpdate = true
        defer { isCheckingUpdate = false }
        guard let url = URL(string: "https://api.github.com/repos/FedorKuzy/VibeDiary/releases/latest") else { return }
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalAndRemoteCacheData, timeoutInterval: 12)
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        guard let (data, _) = try? await URLSession.shared.data(for: req),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        latestTag = json["tag_name"] as? String
        let rawBody = (json["body"] as? String ?? "")
            .replacingOccurrences(of: "### ", with: "")
            .replacingOccurrences(of: "## ", with: "")
            .replacingOccurrences(of: "**", with: "")
            .replacingOccurrences(of: "`", with: "")
        latestChangelog = rawBody.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
