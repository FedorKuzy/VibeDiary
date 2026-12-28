import Foundation
import SwiftUI
import UIKit

@MainActor
final class MeshStore: ObservableObject {
    @Published var authToken: String = UserDefaults.standard.string(forKey: "vibe_ios_token") ?? ""
    @Published var profileId: String = UserDefaults.standard.string(forKey: "vibe_ios_profile_id") ?? ""
    @Published var studentId: String = UserDefaults.standard.string(forKey: "vibe_ios_student_id") ?? ""

    @Published var subjects: [IOSSubjectSummary] = []
    @Published var lessonsToday: [IOSLessonItem] = []
    @Published var homeworks: [IOSHomeworkItem] = []
    @Published var classRanks: [IOSClassRankItem] = []
    @Published var isLoading: Bool = false
    @Published var errorMessage: String?

    @Published var amoledDark: Bool = true
    @Published var liquidGlass: Bool = true
    @Published var accentHex: String = "#7AA2F7"
    @Published var mergeDoubleLessons: Bool = UserDefaults.standard.object(forKey: "vibe_ios_merge_double") as? Bool ?? true {
        didSet { UserDefaults.standard.set(mergeDoubleLessons, forKey: "vibe_ios_merge_double") }
    }

    var isAuthorized: Bool { !authToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    var accentColor: Color {
        switch accentHex {
        case "#CBA6F7": return Color(red: 0.80, green: 0.65, blue: 0.97) // Catppuccin Mocha
        case "#EB6F92": return Color(red: 0.92, green: 0.44, blue: 0.57) // Rosé Pine
        case "#FF7EDB": return Color(red: 1.00, green: 0.49, blue: 0.86) // Synthwave '84
        case "#00E676": return Color(red: 0.00, green: 0.90, blue: 0.46) // Emerald Neon
        default: return Color(red: 0.48, green: 0.64, blue: 0.97)        // Tokyo Night
        }
    }

    func saveCredentials(token: String, profileId: String, studentId: String) {
        self.authToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
        self.profileId = profileId.trimmingCharacters(in: .whitespacesAndNewlines)
        self.studentId = studentId.trimmingCharacters(in: .whitespacesAndNewlines)
        UserDefaults.standard.set(self.authToken, forKey: "vibe_ios_token")
        UserDefaults.standard.set(self.profileId, forKey: "vibe_ios_profile_id")
        UserDefaults.standard.set(self.studentId, forKey: "vibe_ios_student_id")
    }

    func signOut() {
        saveCredentials(token: "", profileId: "", studentId: "")
        subjects = []
        lessonsToday = []
        homeworks = []
        classRanks = []
    }

    func triggerGradeHaptic(_ grade: Int) {
        if grade >= 5 {
            UINotificationFeedbackGenerator().notificationOccurred(.success)
        } else if grade <= 2 {
            UINotificationFeedbackGenerator().notificationOccurred(.error)
        } else {
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        }
    }

    func refreshAll() async {
        guard isAuthorized, !studentId.isEmpty else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }

        do {
            try await fetchSubjectMarks()
        } catch {
            errorMessage = "Не удалось обновить данные МЭШ: \(error.localizedDescription)"
        }
    }

    private func makeRequest(urlString: String) throws -> URLRequest {
        guard let url = URL(string: urlString) else { throw URLError(.badURL) }
        var req = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalAndRemoteCacheData, timeoutInterval: 20)
        req.httpMethod = "GET"
        req.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
        req.setValue("Bearer \(authToken)", forHTTPHeaderField: "Authorization")
        req.setValue(authToken, forHTTPHeaderField: "Auth-Token")
        if !profileId.isEmpty {
            req.setValue(profileId, forHTTPHeaderField: "Profile-Id")
        }
        req.setValue("familymp", forHTTPHeaderField: "X-Mes-Subsystem")
        req.setValue("diary-mobile", forHTTPHeaderField: "client-type")
        return req
    }

    private func fetchSubjectMarks() async throws {
        let req = try makeRequest(urlString: "https://school.mos.ru/api/family/mobile/v1/subject_marks/for_student?student_id=\(studentId)")
        let (data, resp) = try await URLSession.shared.data(for: req)
        guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let payload = json["payload"] as? [[String: Any]] else {
            return
        }
        let parsed: [IOSSubjectSummary] = payload.compactMap { item in
            guard let name = item["subject_name"] as? String else { return nil }
            let avgStr = item["average"] as? String ?? "0"
            let avg = Double(avgStr.replacingOccurrences(of: ",", with: ".")) ?? 0.0
            let periods = item["periods"] as? [[String: Any]] ?? []
            let marksRaw = periods.last?["marks"] as? [[String: Any]] ?? []
            let marks: [IOSMarkItem] = marksRaw.enumerated().map { idx, m in
                let rawVal = (m["values"] as? [[String: Any]])?.first?["original"] as? String ?? "\(m["value"] ?? "")"
                let intVal = Int(rawVal.filter(\.isNumber)) ?? 0
                let w = (m["weight"] as? NSNumber)?.doubleValue ?? 1.0
                let date = m["date"] as? String ?? ""
                let cf = m["control_form_name"] as? String ?? ""
                return IOSMarkItem(id: "\(name)_\(idx)_\(date)", value: intVal, rawValue: rawVal, weight: w, date: date, controlFormName: cf)
            }
            let finalMark = periods.last?["fixed_value"] as? String
            return IOSSubjectSummary(subject: name, averageMark: avg, finalMark: finalMark, marks: marks)
        }
        self.subjects = parsed.sorted { $0.subject < $1.subject }
    }
}
