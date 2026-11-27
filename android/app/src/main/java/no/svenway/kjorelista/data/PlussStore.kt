package no.svenway.kjorelista.data

import android.app.Activity
import android.content.Context
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PackageType
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesException
import com.revenuecat.purchases.PurchasesTransactionException
import com.revenuecat.purchases.awaitCustomerInfo
import com.revenuecat.purchases.awaitLogIn
import com.revenuecat.purchases.awaitLogOut
import com.revenuecat.purchases.awaitOfferings
import com.revenuecat.purchases.awaitPurchase
import com.revenuecat.purchases.awaitRestore
import com.revenuecat.purchases.interfaces.UpdatedCustomerInfoListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Konfigurasjon for Kjørelista Pluss (RevenueCat). Se «Kjørelista Pluss» i docs/spesifikasjon.md.
 *
 * [API_KEY] er den offentlige Android-SDK-nøkkelen fra RevenueCat (`goog_…`). Tom streng betyr
 * «ikke konfigurert»: appen fungerer, men paywallen viser «Kjøp er ikke tilgjengelig ennå».
 */
object PlussConfig {
    const val API_KEY = ""
    const val ENTITLEMENT = "pluss"
    const val OFFERING = "default"
    const val MANAGE_SUBSCRIPTIONS_URL =
        "https://play.google.com/store/account/subscriptions?package=no.svenway.kjorelista"
}

enum class PlussPlan { MONTHLY, ANNUAL, LIFETIME }

/** Status for innlogget bruker. [renewsOrExpires] er fornyelses-/utløpsdato (null for livstid). */
data class PlussStatus(
    val isPluss: Boolean = false,
    val plan: PlussPlan? = null,
    val renewsOrExpires: LocalDate? = null,
    val willRenew: Boolean = false,
)

/** Ett kjøpsvalg på paywallen. Prisen kommer alltid fra butikken (eller demodata). */
data class PlussOption(
    val plan: PlussPlan,
    val price: String,
    val priceMicros: Long,
    internal val rcPackage: Package? = null,
)

sealed interface PlussOffers {
    data object Loading : PlussOffers
    /** Ingen API-nøkkel eller ingen produkter i butikken ennå. */
    data object Unavailable : PlussOffers
    data class Error(val message: String) : PlussOffers
    data class Ready(val options: List<PlussOption>) : PlussOffers
}

/**
 * Kjørelista Pluss: RevenueCat-identitet, entitlement «pluss», offering «default» og kjøp.
 * I demomodus brukes ikke RevenueCat: eksempelpriser og «kjøp» som bare slår på Pluss i minnet.
 */
class PlussStore(
    context: Context,
    val isDemo: Boolean,
    private val scope: CoroutineScope,
    apiKey: String = PlussConfig.API_KEY,
) {
    /** RevenueCat er konfigurert (ikke demo og nøkkel satt). */
    val isConfigured: Boolean

    private val _status = MutableStateFlow(PlussStatus())
    val status: StateFlow<PlussStatus> = _status

    private val _offers = MutableStateFlow<PlussOffers>(PlussOffers.Loading)
    val offers: StateFlow<PlussOffers> = _offers

    private var currentUserId: String? = null

    init {
        isConfigured = !isDemo && apiKey.isNotBlank()
        if (isConfigured) {
            if (!Purchases.isConfigured) {
                Purchases.configure(PurchasesConfiguration.Builder(context.applicationContext, apiKey).build())
            }
            Purchases.sharedInstance.updatedCustomerInfoListener = UpdatedCustomerInfoListener { apply(it) }
        }
    }

    /** Kalles av AppStore når innlogget bruker endres (null = logget ut). */
    fun onUserChanged(userId: String?) {
        if (userId == currentUserId) return
        val previous = currentUserId
        currentUserId = userId
        if (isDemo) {
            if (userId == null) _status.value = PlussStatus()
            return
        }
        if (!isConfigured) return
        scope.launch {
            try {
                val purchases = Purchases.sharedInstance
                if (userId != null) {
                    apply(purchases.awaitLogIn(userId).customerInfo)
                } else {
                    _status.value = PlussStatus()
                    if (previous != null && !purchases.isAnonymous) purchases.awaitLogOut()
                }
            } catch (_: PurchasesException) {
                // Nettverksfeil o.l.: status oppdateres ved neste kall eller via lytteren
            }
        }
    }

    /** Henter offering «default». Trygt å kalle flere ganger. */
    fun loadOffers() {
        if (isDemo) {
            _offers.value = PlussOffers.Ready(DEMO_OPTIONS)
            return
        }
        if (!isConfigured) {
            _offers.value = PlussOffers.Unavailable
            return
        }
        if (_offers.value is PlussOffers.Ready) return
        _offers.value = PlussOffers.Loading
        scope.launch {
            _offers.value = try {
                val offerings = Purchases.sharedInstance.awaitOfferings()
                val offering = offerings[PlussConfig.OFFERING] ?: offerings.current
                val options = offering?.availablePackages.orEmpty().mapNotNull { pkg ->
                    val plan = when (pkg.packageType) {
                        PackageType.MONTHLY -> PlussPlan.MONTHLY
                        PackageType.ANNUAL -> PlussPlan.ANNUAL
                        PackageType.LIFETIME -> PlussPlan.LIFETIME
                        else -> null
                    } ?: return@mapNotNull null
                    PlussOption(plan, pkg.product.price.formatted, pkg.product.price.amountMicros, pkg)
                }.sortedBy { it.plan.ordinal }
                if (options.isEmpty()) PlussOffers.Unavailable else PlussOffers.Ready(options)
            } catch (e: PurchasesException) {
                PlussOffers.Error(e.message)
            }
        }
    }

    /** Oppdaterer status fra RevenueCat (f.eks. når Innstillinger åpnes). */
    fun refreshStatus() {
        if (!isConfigured || currentUserId == null) return
        scope.launch { runCatching { apply(Purchases.sharedInstance.awaitCustomerInfo()) } }
    }

    /**
     * Kjøper valget. Returnerer true når Pluss er aktivt, false hvis brukeren avbrøt (ikke en feil).
     * Andre feil kastes som [PlussException].
     */
    suspend fun purchase(activity: Activity, option: PlussOption): Boolean {
        if (isDemo) {
            delay(600)
            val expires = when (option.plan) {
                PlussPlan.MONTHLY -> LocalDate.now().plusMonths(1)
                PlussPlan.ANNUAL -> LocalDate.now().plusYears(1)
                PlussPlan.LIFETIME -> null
            }
            _status.value = PlussStatus(true, option.plan, expires, willRenew = option.plan != PlussPlan.LIFETIME)
            return true
        }
        val pkg = option.rcPackage ?: throw PlussException(null)
        return try {
            val result = Purchases.sharedInstance.awaitPurchase(PurchaseParams.Builder(activity, pkg).build())
            apply(result.customerInfo)
            _status.value.isPluss
        } catch (e: PurchasesTransactionException) {
            if (e.userCancelled) false else throw PlussException(e.message)
        } catch (e: PurchasesException) {
            throw PlussException(e.message)
        }
    }

    /** Gjenoppretter kjøp. Returnerer om Pluss er aktivt etterpå. */
    suspend fun restore(): Boolean {
        if (isDemo) {
            delay(400)
            return _status.value.isPluss
        }
        if (!isConfigured) throw PlussException(null)
        return try {
            apply(Purchases.sharedInstance.awaitRestore())
            _status.value.isPluss
        } catch (e: PurchasesException) {
            throw PlussException(e.message)
        }
    }

    private fun apply(info: CustomerInfo) {
        val entitlement = info.entitlements[PlussConfig.ENTITLEMENT]
        if (entitlement == null || !entitlement.isActive) {
            _status.value = PlussStatus()
            return
        }
        val product = entitlement.productIdentifier.lowercase()
        val expiration = entitlement.expirationDate
        val plan = when {
            expiration == null || "lifetime" in product -> PlussPlan.LIFETIME
            "annual" in product || "year" in product -> PlussPlan.ANNUAL
            else -> PlussPlan.MONTHLY
        }
        _status.value = PlussStatus(
            isPluss = true,
            plan = plan,
            renewsOrExpires = expiration?.toInstant()?.atZone(ZoneId.systemDefault())?.toLocalDate(),
            willRenew = entitlement.willRenew,
        )
    }

    companion object {
        /** Eksempelpriser i demomodus (spesifikasjonen): 29 kr/mnd, 199 kr/år, 399 kr livstid. */
        val DEMO_OPTIONS = listOf(
            PlussOption(PlussPlan.MONTHLY, "29 kr", 29_000_000),
            PlussOption(PlussPlan.ANNUAL, "199 kr", 199_000_000),
            PlussOption(PlussPlan.LIFETIME, "399 kr", 399_000_000),
        )

        /** «Spar X %» for årlig sammenlignet med 12 × månedspris (rundet ned), eller null. */
        fun annualSavingsPercent(options: List<PlussOption>): Int? {
            val monthly = options.firstOrNull { it.plan == PlussPlan.MONTHLY }?.priceMicros ?: return null
            val annual = options.firstOrNull { it.plan == PlussPlan.ANNUAL }?.priceMicros ?: return null
            if (monthly <= 0) return null
            val percent = ((1.0 - annual.toDouble() / (monthly * 12.0)) * 100).toInt()
            return percent.takeIf { it > 0 }
        }
    }
}

/** Kjøpsfeil som skal vises for brukeren. [message] er null når feilen ikke har en beskrivelse. */
class PlussException(message: String?) : Exception(message)
