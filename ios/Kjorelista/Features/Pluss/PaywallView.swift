import SwiftUI

/// Egen paywall for Kjørelista Pluss i appens lilla/gull-profil (ingen RevenueCat-UI).
/// Lukker seg selv etter vellykket kjøp eller gjenoppretting; den som viser arket
/// sjekker `PlussStore.isPluss` i `onDismiss` og fullfører det brukeren holdt på med.
struct PaywallView: View {
    @Environment(AppSettings.self) private var settings
    @Environment(PlussStore.self) private var pluss
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    @State private var selected: PlussPlan = .annual
    @State private var purchasing = false
    @State private var restoring = false
    @State private var alert: AlertInfo?
    @State private var showPrivacy = false

    static let termsURL = URL(string: "https://www.apple.com/legal/internet-services/itunes/dev/stdeula/")!

    private var busy: Bool { purchasing || restoring }
    private var selectedOption: PlussOption? { pluss.options.first { $0.plan == selected } }

    var body: some View {
        let t = settings.t
        let s = settings.s

        ScrollView {
            VStack(spacing: 24) {
                header
                benefits
                options
                VStack(spacing: 14) {
                    continueButton
                    Text(s.plussAutoRenew)
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.7))
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                    links
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 8)
            .padding(.bottom, 24)
            .frame(maxWidth: 520)
            .frame(maxWidth: .infinity)
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            HStack {
                Spacer()
                Button {
                    dismiss()
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(.white.opacity(0.9))
                        .frame(width: 32, height: 32)
                        .background(Circle().fill(.white.opacity(0.15)))
                }
                .accessibilityLabel(t.general.close)
            }
            .padding(.horizontal, 16)
            .padding(.top, 12)
        }
        .background(AppColor.brandGradient.ignoresSafeArea())
        .interactiveDismissDisabled(busy)
        .task {
            await pluss.loadOptions()
            if selectedOption == nil, let first = pluss.options.first { selected = first.plan }
        }
        .alert(item: $alert) { info in
            Alert(title: Text(info.title), message: Text(info.message))
        }
        .sheet(isPresented: $showPrivacy) {
            NavigationStack {
                PrivacyView()
                    .toolbar {
                        ToolbarItem(placement: .confirmationAction) {
                            Button(t.general.close) { showPrivacy = false }
                        }
                    }
            }
            .preferredColorScheme(settings.theme.colorScheme)
        }
    }

    // MARK: - Deler

    private var header: some View {
        let s = settings.s
        return VStack(spacing: 10) {
            Image("Logo")
                .resizable()
                .scaledToFit()
                .frame(width: 76, height: 76)
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .shadow(color: .black.opacity(0.25), radius: 8, y: 4)
                .accessibilityHidden(true)
            Image("Wordmark")
                .resizable()
                .scaledToFit()
                .frame(maxWidth: 210)
                .padding(.top, 4)
                .accessibilityHidden(true)
            Text("PLUSS")
                .font(.system(size: 15, weight: .heavy))
                .tracking(4)
                .foregroundStyle(AppColor.onGold)
                .padding(.horizontal, 14)
                .padding(.vertical, 4)
                .background(Capsule().fill(AppColor.gold))
                .accessibilityHidden(true)
            Text(s.plussTitle)
                .font(.title2.weight(.bold))
                .foregroundStyle(.white)
                .padding(.top, 6)
                .accessibilityAddTraits(.isHeader)
            Text(s.plussSubtitle)
                .font(.subheadline)
                .foregroundStyle(.white.opacity(0.85))
                .multilineTextAlignment(.center)
            if pluss.isDemo {
                Text(s.plussDemoNote)
                    .font(.caption.weight(.semibold))
                    .padding(.horizontal, 8).padding(.vertical, 3)
                    .background(Capsule().fill(.white.opacity(0.15)))
                    .foregroundStyle(AppColor.gold)
            }
        }
    }

    private var benefits: some View {
        let s = settings.s
        return VStack(alignment: .leading, spacing: 16) {
            benefit("doc.richtext", s.plussBenefitPdf, s.plussBenefitPdfDetail)
            benefit("tablecells", s.plussBenefitCsv, s.plussBenefitCsvDetail)
            benefit("heart.fill", s.plussBenefitSupport, s.plussBenefitSupportDetail)
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 16).fill(.white.opacity(0.08)))
    }

    private func benefit(_ icon: String, _ title: String, _ detail: String) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Image(systemName: icon)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(AppColor.onGold)
                .frame(width: 34, height: 34)
                .background(Circle().fill(AppColor.gold))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.body.weight(.semibold)).foregroundStyle(.white)
                Text(detail).font(.subheadline).foregroundStyle(.white.opacity(0.75))
            }
        }
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder private var options: some View {
        let s = settings.s
        if pluss.loadingOptions && pluss.options.isEmpty {
            ProgressView()
                .tint(.white)
                .controlSize(.large)
                .frame(maxWidth: .infinity, minHeight: 120)
        } else if pluss.optionsUnavailable || pluss.options.isEmpty {
            VStack(spacing: 4) {
                Text(s.plussUnavailable).font(.headline).foregroundStyle(.white)
                Text(s.plussUnavailableDetail).font(.subheadline).foregroundStyle(.white.opacity(0.75))
            }
            .multilineTextAlignment(.center)
            .padding(18)
            .frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: 16).fill(.white.opacity(0.08)))
        } else {
            VStack(spacing: 10) {
                ForEach(pluss.options) { option in
                    optionRow(option)
                }
            }
        }
    }

    private func optionRow(_ option: PlussOption) -> some View {
        let s = settings.s
        let isSelected = option.plan == selected
        let name = switch option.plan {
        case .monthly: s.plussMonthly
        case .annual: s.plussAnnual
        case .lifetime: s.plussLifetime
        }
        let period = switch option.plan {
        case .monthly: s.plussPerMonth
        case .annual: s.plussPerYear
        case .lifetime: s.plussOneTime
        }
        let savings = option.plan == .annual ? pluss.annualSavingsPercent : nil
        let savingsText = savings.map { s.plussSave.replacingOccurrences(of: "{percent}", with: "\($0)") }

        return Button {
            Haptic.light.play()
            selected = option.plan
        } label: {
            HStack(spacing: 14) {
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 22))
                    .foregroundStyle(isSelected ? AppColor.gold : .white.opacity(0.5))
                HStack(spacing: 8) {
                    Text(name).font(.headline).foregroundStyle(.white)
                    if let savingsText {
                        Text(savingsText)
                            .font(.caption.weight(.bold))
                            .foregroundStyle(AppColor.onGold)
                            .padding(.horizontal, 8).padding(.vertical, 3)
                            .background(Capsule().fill(AppColor.gold))
                    }
                }
                Spacer(minLength: 8)
                VStack(alignment: .trailing, spacing: 1) {
                    Text(option.price).font(.headline).foregroundStyle(.white)
                    Text(period).font(.caption).foregroundStyle(.white.opacity(0.75))
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .background(RoundedRectangle(cornerRadius: 14).fill(.white.opacity(isSelected ? 0.16 : 0.07)))
            .overlay(
                RoundedRectangle(cornerRadius: 14)
                    .strokeBorder(isSelected ? AppColor.gold : .white.opacity(0.18), lineWidth: isSelected ? 2 : 1)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(busy)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([name, savingsText, option.price, period].compactMap { $0 }.joined(separator: ", "))
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
    }

    private var continueButton: some View {
        Button(action: purchase) {
            ZStack {
                if purchasing {
                    ProgressView().tint(AppColor.onGold)
                } else {
                    Text(settings.s.plussContinue).font(.headline)
                }
            }
            .foregroundStyle(AppColor.onGold)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(RoundedRectangle(cornerRadius: 14).fill(AppColor.gold))
        }
        .buttonStyle(.plain)
        .disabled(busy || selectedOption == nil)
        .opacity(selectedOption == nil ? 0.5 : 1)
    }

    private var links: some View {
        let t = settings.t
        let s = settings.s
        return VStack(spacing: 10) {
            Button(action: restore) {
                if restoring {
                    ProgressView().tint(.white)
                } else {
                    Text(s.plussRestore).font(.subheadline.weight(.semibold))
                }
            }
            .disabled(busy)
            HStack(spacing: 18) {
                Button(s.plussTerms) { openURL(Self.termsURL) }
                    .accessibilityAddTraits(.isLink)
                Text(verbatim: "·").accessibilityHidden(true)
                Button(t.footer.privacyPolicy) { showPrivacy = true }
                    .accessibilityAddTraits(.isLink)
            }
            .font(.footnote)
        }
        .foregroundStyle(.white.opacity(0.85))
        .buttonStyle(.plain)
    }

    // MARK: - Handlinger

    private func purchase() {
        guard let option = selectedOption else { return }
        purchasing = true
        Task {
            defer { purchasing = false }
            do {
                // Avbrutt kjøp er ikke en feil – ingen melding
                if try await pluss.purchase(option) == .purchased {
                    Haptic.success.play()
                    dismiss()
                }
            } catch {
                Haptic.error.play()
                alert = AlertInfo(title: settings.s.plussPurchaseError, message: error.localizedDescription)
            }
        }
    }

    private func restore() {
        guard pluss.purchasesAvailable else {
            alert = AlertInfo(title: settings.s.plussRestore, message: settings.s.plussUnavailable)
            return
        }
        restoring = true
        Task {
            defer { restoring = false }
            do {
                switch try await pluss.restore() {
                case .restored:
                    Haptic.success.play()
                    dismiss()
                case .nothingFound:
                    alert = AlertInfo(title: settings.s.plussRestore, message: settings.s.plussRestoreNone)
                }
            } catch {
                Haptic.error.play()
                alert = AlertInfo(title: settings.s.errorTitle, message: error.localizedDescription)
            }
        }
    }
}
