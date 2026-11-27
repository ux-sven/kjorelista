import Foundation
import Observation
import RevenueCat

/// Planene i Kjørelista Pluss (pakkene `$rc_monthly`, `$rc_annual` og `$rc_lifetime` i offering `default`).
enum PlussPlan: String, CaseIterable, Identifiable, Sendable {
    case monthly, annual, lifetime

    var id: String { rawValue }
}

/// Et kjøpsvalg på paywallen. Prisen kommer alltid fra butikken (i demomodus: eksempelpriser).
struct PlussOption: Identifiable {
    let plan: PlussPlan
    /// Lokalisert pris fra butikken, f.eks. «199,00 kr»
    let price: String
    let priceValue: Decimal
    /// RevenueCat-pakken (nil i demomodus)
    let package: Package?

    var id: String { plan.id }
}

/// Kjørelista Pluss via RevenueCat. Eksport (PDF/CSV) krever entitlement `pluss`.
/// I demomodus brukes ikke RevenueCat: eksempelpriser, og «kjøp» slår på Pluss i minnet.
@MainActor
@Observable
final class PlussStore {
    static let entitlementID = "pluss"
    static let offeringID = "default"

    enum PurchaseOutcome {
        case purchased
        case cancelled
    }

    enum RestoreOutcome {
        case restored
        case nothingFound
    }

    let isDemo: Bool
    /// Sant når RevenueCat er konfigurert (API-nøkkel satt og ikke demomodus).
    let isConfigured: Bool

    /// Sant når kjøp kan gjøres (RevenueCat konfigurert, eller demomodus)
    var purchasesAvailable: Bool { isDemo || isConfigured }

    private(set) var isPluss = false
    private(set) var activePlan: PlussPlan?
    /// Neste fornyelse (abonnement) – nil for livstid
    private(set) var expirationDate: Date?
    /// Usann når abonnementet er sagt opp og bare løper ut
    private(set) var willRenew = false

    private(set) var options: [PlussOption] = []
    private(set) var loadingOptions = false
    /// Sant når valgene ikke kunne hentes (eller RevenueCat ikke er konfigurert)
    private(set) var optionsUnavailable = false

    @ObservationIgnored private var currentUserId: String?
    @ObservationIgnored private var streamTask: Task<Void, Never>?

    init(demo: Bool = Config.isDemo, apiKey: String = Config.revenueCatAPIKey) {
        isDemo = demo
        isConfigured = !demo && !apiKey.isEmpty
        if isConfigured {
            Purchases.logLevel = .warn
            Purchases.configure(withAPIKey: apiKey)
            let stream = Purchases.shared.customerInfoStream
            streamTask = Task { [weak self] in
                for await info in stream {
                    self?.apply(info)
                }
            }
        }
    }

    // MARK: - Identitet

    /// Kalles når innlogget bruker endres (nil = logget ut). Pluss følger Supabase-kontoen.
    func setUser(_ userId: String?) async {
        guard userId != currentUserId else { return }
        let previous = currentUserId
        currentUserId = userId
        guard isConfigured else {
            if userId == nil { reset() }
            return
        }
        do {
            if let userId {
                let result = try await Purchases.shared.logIn(userId)
                apply(result.customerInfo)
            } else if previous != nil {
                reset()
                // logOut feiler hvis brukeren allerede er anonym – det er greit
                if let info = try? await Purchases.shared.logOut() { apply(info) }
            }
        } catch {
            // Status hentes igjen via customerInfoStream; ingen melding til brukeren her
        }
    }

    // MARK: - Valg på paywallen

    func loadOptions() async {
        if isDemo {
            options = Self.demoOptions
            optionsUnavailable = false
            return
        }
        guard isConfigured else {
            optionsUnavailable = true
            return
        }
        if !options.isEmpty { return }
        loadingOptions = true
        defer { loadingOptions = false }
        do {
            let offerings = try await Purchases.shared.offerings()
            guard let offering = offerings.offering(identifier: Self.offeringID) ?? offerings.current else {
                optionsUnavailable = true
                return
            }
            let packages: [(PlussPlan, Package?)] = [
                (.monthly, offering.monthly),
                (.annual, offering.annual),
                (.lifetime, offering.lifetime),
            ]
            options = packages.compactMap { plan, package in
                guard let package else { return nil }
                return PlussOption(
                    plan: plan,
                    price: package.storeProduct.localizedPriceString,
                    priceValue: package.storeProduct.price,
                    package: package
                )
            }
            optionsUnavailable = options.isEmpty
        } catch {
            optionsUnavailable = true
        }
    }

    /// «Spar X %» for årlig sammenlignet med 12 × månedspris (rundet ned).
    var annualSavingsPercent: Int? {
        guard let monthly = options.first(where: { $0.plan == .monthly })?.priceValue,
              let annual = options.first(where: { $0.plan == .annual })?.priceValue,
              monthly > 0 else { return nil }
        let ratio = NSDecimalNumber(decimal: annual / (monthly * 12)).doubleValue
        let percent = Int(((1 - ratio) * 100).rounded(.down))
        return percent > 0 ? percent : nil
    }

    // MARK: - Kjøp

    func purchase(_ option: PlussOption) async throws -> PurchaseOutcome {
        if isDemo {
            try await Task.sleep(for: .milliseconds(600))
            activateDemo(option.plan)
            return .purchased
        }
        guard isConfigured, let package = option.package else {
            throw AppError(message: "Purchases are not configured")
        }
        do {
            let result = try await Purchases.shared.purchase(package: package)
            if result.userCancelled { return .cancelled }
            apply(result.customerInfo)
            return isPluss ? .purchased : .cancelled
        } catch {
            if (error as? ErrorCode) == .purchaseCancelledError { return .cancelled }
            throw error
        }
    }

    func restore() async throws -> RestoreOutcome {
        if isDemo {
            try await Task.sleep(for: .milliseconds(400))
            return isPluss ? .restored : .nothingFound
        }
        guard isConfigured else { throw AppError(message: "Purchases are not configured") }
        let info = try await Purchases.shared.restorePurchases()
        apply(info)
        return isPluss ? .restored : .nothingFound
    }

    /// Apples ark for å administrere abonnementer. Faller tilbake til App Store-lenken.
    func showManageSubscriptions() async -> Bool {
        guard isConfigured else { return false }
        do {
            try await Purchases.shared.showManageSubscriptions()
            return true
        } catch {
            return false
        }
    }

    /// Bare i demomodus: slår av Pluss igjen, slik at flyten kan testes på nytt.
    func deactivateDemo() {
        guard isDemo else { return }
        reset()
    }

    // MARK: - Status

    private func apply(_ info: CustomerInfo) {
        guard let entitlement = info.entitlements[Self.entitlementID], entitlement.isActive else {
            reset()
            return
        }
        isPluss = true
        expirationDate = entitlement.expirationDate
        willRenew = entitlement.willRenew
        let product = entitlement.productIdentifier.lowercased()
        if entitlement.expirationDate == nil || product.contains("lifetime") {
            activePlan = .lifetime
            expirationDate = nil
        } else if product.contains("annual") || product.contains("year") {
            activePlan = .annual
        } else {
            activePlan = .monthly
        }
    }

    private func reset() {
        isPluss = false
        activePlan = nil
        expirationDate = nil
        willRenew = false
    }

    private func activateDemo(_ plan: PlussPlan) {
        isPluss = true
        activePlan = plan
        switch plan {
        case .monthly:
            expirationDate = Calendar.current.date(byAdding: .month, value: 1, to: Date())
            willRenew = true
        case .annual:
            expirationDate = Calendar.current.date(byAdding: .year, value: 1, to: Date())
            willRenew = true
        case .lifetime:
            expirationDate = nil
            willRenew = false
        }
    }

    /// Eksempelpriser i demomodus (fra spesifikasjonen)
    private static let demoOptions: [PlussOption] = {
        let formatter = NumberFormatter()
        formatter.numberStyle = .currency
        formatter.currencyCode = "NOK"
        formatter.locale = Locale(identifier: "nb_NO")
        formatter.maximumFractionDigits = 0
        func option(_ plan: PlussPlan, _ value: Int) -> PlussOption {
            let price = formatter.string(from: NSNumber(value: value)) ?? "\(value) kr"
            return PlussOption(plan: plan, price: price, priceValue: Decimal(value), package: nil)
        }
        return [option(.monthly, 29), option(.annual, 199), option(.lifetime, 399)]
    }()
}
