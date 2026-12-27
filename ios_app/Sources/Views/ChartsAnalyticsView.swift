import SwiftUI
import Charts

struct GradeSlice: Identifiable {
    let id = UUID()
    let grade: String
    let count: Int
    let color: Color
}

struct ControlFormBar: Identifiable {
    let id = UUID()
    let name: String
    let average: Double
    let count: Int
}

struct ChartsAnalyticsView: View {
    @EnvironmentObject private var store: MeshStore
    @State private var limit5: Double = 4.60
    @State private var limit4: Double = 3.60
    @State private var showClassBreakdown = false
    @State private var selectedClassGrade: Int? = nil

    private var predictedGrades: [Int] {
        store.subjects.compactMap { s in
            if let f = s.finalMark, let n = Int(f.filter(\.isNumber)), (2...5).contains(n) { return n }
            guard s.averageMark > 0 else { return nil }
            if s.averageMark >= limit5 { return 5 }
            if s.averageMark >= limit4 { return 4 }
            if s.averageMark >= 2.60 { return 3 }
            return 2
        }
    }

    private var gradeSlices: [GradeSlice] {
        [
            GradeSlice(grade: "5", count: predictedGrades.filter { $0 == 5 }.count, color: .green),
            GradeSlice(grade: "4", count: predictedGrades.filter { $0 == 4 }.count, color: .blue),
            GradeSlice(grade: "3", count: predictedGrades.filter { $0 == 3 }.count, color: .orange),
            GradeSlice(grade: "2", count: predictedGrades.filter { $0 == 2 }.count, color: .red)
        ].filter { $0.count > 0 }
    }

    private var controlFormBars: [ControlFormBar] {
        let allMarks = store.subjects.flatMap(\.marks).filter { (2...5).contains($0.value) }
        var buckets: [String: (sum: Double, w: Double, cnt: Int)] = [:]
        for m in allMarks {
            let low = m.controlFormName.lowercased()
            let key: String
            if low.contains("контр") { key = "Контрольные" }
            else if low.contains("самост") { key = "Самост." }
            else if low.contains("тест") || low.contains("цдз") { key = "Тесты/ЦДЗ" }
            else if low.contains("устн") || low.contains("ответ") { key = "Устные" }
            else if low.contains("дом") { key = "ДЗ" }
            else { key = "Прочие" }
            let cur = buckets[key] ?? (0, 0, 0)
            let w = max(m.weight, 0.1)
            buckets[key] = (cur.sum + Double(m.value) * w, cur.w + w, cur.cnt + 1)
        }
        return buckets.map { k, v in
            ControlFormBar(name: k, average: v.w > 0 ? v.sum / v.w : 0, count: v.cnt)
        }.sorted { $0.average > $1.average }
    }

    private var certificateLabel: String {
        let c2 = predictedGrades.filter { $0 == 2 }.count
        let c3 = predictedGrades.filter { $0 == 3 }.count
        let c4 = predictedGrades.filter { $0 == 4 }.count
        if predictedGrades.isEmpty { return "Нет данных" }
        if c2 == 0 && c3 == 0 && c4 == 0 { return "Красный аттестат • Золотая медаль" }
        if c2 == 0 && c3 == 0 && c4 <= 2 { return "Серебряная медаль (≤ 2 четвёрок)" }
        if c2 == 0 && c3 == 0 { return "Без троек — отличный аттестат" }
        return "Средний аттестата: \(String(format: "%.2f", Double(predictedGrades.reduce(0, +)) / Double(predictedGrades.count)))"
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    // 1. Кольцевая диаграмма итоговых оценок (Donut Chart)
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Статистика итоговых оценок")
                            .font(.headline)
                        Text(certificateLabel)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        if gradeSlices.isEmpty {
                            Text("Загрузи оценки, чтобы увидеть диаграмму")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        } else {
                            Chart(gradeSlices) { slice in
                                SectorMark(
                                    angle: .value("Кол-во", slice.count),
                                    innerRadius: .ratio(0.58),
                                    angularInset: 2
                                )
                                .foregroundStyle(slice.color)
                                .cornerRadius(6)
                            }
                            .frame(height: 190)

                            HStack(spacing: 12) {
                                ForEach(gradeSlices) { s in
                                    HStack(spacing: 4) {
                                        Circle().fill(s.color).frame(width: 8, height: 8)
                                        Text("«\(s.grade)»: \(s.count)").font(.caption.bold())
                                    }
                                }
                            }
                        }
                    }
                    .padding()
                    .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 20))

                    // 2. Диаграмма предметов с порогом «5» (Bar + RuleMark)
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Средний балл по предметам")
                            .font(.headline)
                        Chart {
                            ForEach(store.subjects.filter { $0.averageMark > 0 }.prefix(12)) { subj in
                                BarMark(
                                    x: .value("Предмет", String(subj.subject.prefix(6))),
                                    y: .value("Балл", subj.averageMark)
                                )
                                .foregroundStyle(subj.averageMark >= limit5 ? Color.green : store.accentColor)
                                .cornerRadius(6)
                            }
                            RuleMark(y: .value("Порог 5", limit5))
                                .lineStyle(StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
                                .foregroundStyle(.green)
                        }
                        .chartYScale(domain: 2...5)
                        .frame(height: 200)
                    }
                    .padding()
                    .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 20))

                    // 3. Диаграмма форм контроля (КР / СР / ЦДЗ / Устные)
                    if !controlFormBars.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Формы контроля (где выше балл)")
                                .font(.headline)
                            Chart(controlFormBars) { item in
                                BarMark(
                                    x: .value("Балл", item.average),
                                    y: .value("Форма", item.name)
                                )
                                .foregroundStyle(store.accentColor.gradient)
                                .cornerRadius(6)
                            }
                            .chartXScale(domain: 2...5)
                            .frame(height: CGFloat(max(140, controlFormBars.count * 36)))
                        }
                        .padding()
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 20))
                    }

                    // 4. Распределение рейтинга класса (тап раскрывает, у кого какая итоговая оценка выходит!)
                    if !store.classRanks.isEmpty {
                        let sortedClass = store.classRanks.sorted { $0.rankPlace < $1.rankPlace }
                        VStack(alignment: .leading, spacing: 10) {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("Итоговые оценки класса (\(sortedClass.count) чел.)")
                                        .font(.headline)
                                    Text(showClassBreakdown ? "Нажми на фильтр ниже" : "Нажми — кто выходит на 5 / 4 / 3 / 2")
                                        .font(.caption)
                                        .foregroundStyle(store.accentColor)
                                }
                                Spacer()
                                Image(systemName: showClassBreakdown ? "chevron.up" : "chevron.down")
                                    .foregroundStyle(.secondary)
                            }
                            .contentShape(Rectangle())
                            .onTapGesture {
                                withAnimation(.spring()) { showClassBreakdown.toggle() }
                            }

                            Chart(sortedClass) { row in
                                BarMark(
                                    x: .value("Место", "#\(row.rankPlace)"),
                                    y: .value("Балл", row.averageMark)
                                )
                                .foregroundStyle(row.isCurrentUser ? Color.green : store.accentColor.opacity(0.65))
                                .cornerRadius(4)
                            }
                            .chartYScale(domain: 2...5)
                            .frame(height: 190)

                            if showClassBreakdown {
                                Divider()
                                ForEach(sortedClass) { row in
                                    let grade = row.averageMark >= limit5 ? 5 : (row.averageMark >= limit4 ? 4 : (row.averageMark >= 2.60 ? 3 : 2))
                                    HStack {
                                        Text("#\(row.rankPlace) \(row.isCurrentUser ? "\(row.studentName) (Вы)" : row.studentName)")
                                            .font(.caption)
                                            .fontWeight(row.isCurrentUser ? .bold : .regular)
                                        Spacer()
                                        Text("\(String(format: "%.2f", row.averageMark)) → «\(grade)»")
                                            .font(.caption.bold().monospacedDigit())
                                            .foregroundStyle(grade == 5 ? .green : (grade == 4 ? .blue : (grade == 3 ? .orange : .red)))
                                    }
                                }
                            }
                        }
                        .padding()
                        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 20))
                    }
                }
                .padding()
            }
            .navigationTitle("Диаграммы")
        }
    }
}
