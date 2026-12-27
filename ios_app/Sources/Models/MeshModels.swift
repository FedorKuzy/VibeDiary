import Foundation
import SwiftUI

struct IOSMarkItem: Identifiable, Codable, Hashable {
    let id: String
    let value: Int
    let rawValue: String
    let weight: Double
    let date: String
    let controlFormName: String
}

struct IOSSubjectSummary: Identifiable, Codable, Hashable {
    var id: String { subject }
    let subject: String
    let averageMark: Double
    let finalMark: String?
    let marks: [IOSMarkItem]
}

struct IOSLessonItem: Identifiable, Codable, Hashable {
    let id: String
    let lessonNumber: Int
    let subject: String
    let startTime: String
    let endTime: String
    let room: String
    let teacherName: String
    let isCanceled: Bool
}

struct IOSHomeworkItem: Identifiable, Codable, Hashable {
    let id: String
    let subject: String
    let description: String
    let dueDate: String
    var isDone: Bool
    let hasDigitalTest: Bool
}

struct IOSClassRankItem: Identifiable, Codable, Hashable {
    var id: String { "\(rankPlace)_\(studentName)" }
    let rankPlace: Int
    let studentName: String
    let averageMark: Double
    let isCurrentUser: Bool
}

enum IOSSniperHelper {
    static func badge(for marks: [IOSMarkItem], limit5: Double = 4.60, limit4: Double = 3.60) -> String? {
        let valid = marks.filter { (2...5).contains($0.value) }
        guard !valid.isEmpty else { return nil }
        let sum = valid.reduce(0.0) { $0 + Double($1.value) * max($1.weight, 0.1) }
        let w = valid.reduce(0.0) { $0 + max($1.weight, 0.1) }
        guard w > 0 else { return nil }
        let avg = sum / w
        if avg < limit5 {
            let target = avg < limit4 ? limit4 : limit5
            let grade = avg < limit4 ? 4 : 5
            let needed = Int(ceil((target * w - sum) / (5.0 - target) - 1e-9))
            if (1...4).contains(needed) { return "+\(needed)×5 → \(grade)" }
        } else {
            let after4 = (sum + 4.0) / (w + 1.0)
            if after4 < limit5 { return "Риск: −1×4" }
        }
        return nil
    }
}
