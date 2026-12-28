import SwiftUI
import WearSyncCore

struct HealthView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let health = model.health
        List {
            if !health.isAvailable {
                Text("Apple Health is not available on this device.")
            } else {
                if health.needsRequest {
                    Section {
                        HStack {
                            Button(health.authorized.isEmpty ? "Connect to Apple Health" : "Allow the new data types") { Task { await health.requestAuthorization() } }
                            Spacer()
                            if health.isRequesting { ProgressView() }
                        }
                    } footer: {
                        Text("WearSync writes what your watch measured. Here, it only asks to read your weight, to leave the energy your body uses at rest out of workouts.")
                    }
                }
                today(health.summary)
                Section {
                    Toggle("Show on watch", isOn: Binding { model.summary.isEnabled } set: { model.summary.setEnabled($0) })
                    if model.summary.isRequesting { ProgressView().frame(maxWidth: .infinity) }
                } footer: {
                    Text("Show your day in Apple Health on the watch: steps, distance, energy, heart rate and last night. It goes to your watch, nowhere else. iOS does not tell WearSync what you refused.")
                }
                sync(health)
                kinds(health)
            }
        }
        .navigationTitle("Health")
        .refreshable { health.resume() }
        .task { await health.refreshSummary() }
    }

    private func today(_ summary: HealthWriter.Summary) -> some View {
        Section {
            LabeledContent { Text(summary.steps.map { $0.formatted() } ?? "—") } label: { Label("Steps", systemImage: "figure.walk") }
            LabeledContent { Text(summary.heartRate.map { "\($0) BPM" } ?? "—") } label: { Label("Heart rate", systemImage: "heart.fill") }
            LabeledContent {
                Text(summary.sleep.map { Duration.seconds($0).formatted(.units(allowed: [.hours, .minutes], width: .narrow)) } ?? "—")
            } label: { Label("Sleep", systemImage: "bed.double.fill") }
            LabeledContent { Text(summary.workouts.formatted()) } label: { Label("Workouts", systemImage: "figure.run") }
        } header: {
            Text("Today, from your watch")
        } footer: {
            Text("Only what WearSync saved. Apple Health merges it with the steps your iPhone counts, without counting them twice.")
        }
    }

    private func sync(_ health: HealthModel) -> some View {
        Section("Synchronization") {
            LabeledContent("Last saved") {
                if let date = health.lastSaved { Text(date, format: .relative(presentation: .named)) } else { Text("—") }
            }
            LabeledContent("Waiting on the watch", value: health.status.map { $0.pending.formatted() } ?? "—")
            if let problem = health.problem { ErrorBanner(message: problem) }
            Button("Sync now") { health.resume() }.disabled(model.link.state != .ready)
        }
    }

    private func kinds(_ health: HealthModel) -> some View {
        Section {
            ForEach(HealthKind.allCases.filter { $0 != .recordedWorkout }, id: \.self) { kind in
                LabeledContent(name(kind)) { Text(state(kind, health)).multilineTextAlignment(.trailing) }
            }
        } header: {
            Text("Data types")
        } footer: {
            Text("Change what WearSync may write in the Health app: your profile picture > Apps > WearSync.")
        }
    }

    private func state(_ kind: HealthKind, _ health: HealthModel) -> LocalizedStringKey {
        guard let status = health.status else { return "Watch not connected yet" }
        if !status.available.contains(kind) { return "Not offered by this watch" }
        if !status.permitted.contains(kind) { return "Allow it on the watch" }
        if !health.authorized.contains(kind) { return "Not allowed in Apple Health" }
        guard kind == .sleep else { return "On" }
        switch status.sleep {
        case .sessions: return "On, from a sleep app"
        case .systemState: return "On, without stages"
        case .none: return "No sleep app shares data yet"
        }
    }

    private func name(_ kind: HealthKind) -> LocalizedStringKey {
        switch kind {
        case .heartRate: "Heart rate"
        case .steps: "Steps"
        case .distance: "Distance"
        case .floors: "Floors"
        case .activeEnergy: "Active energy"
        case .restingHeartRate: "Resting heart rate"
        case .oxygenSaturation: "Blood oxygen"
        case .vo2Max: "VO₂ max"
        case .respiratoryRate: "Respiratory rate"
        case .mindfulness: "Mindful minutes"
        case .water: "Water"
        case .sleep: "Sleep"
        case .workout, .recordedWorkout: "Workouts"
        }
    }
}
