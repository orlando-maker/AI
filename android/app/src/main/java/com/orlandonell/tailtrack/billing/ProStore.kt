package com.orlandonell.tailtrack.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.orlandonell.tailtrack.data.AppLog
import com.orlandonell.tailtrack.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

object ProductIds {
    const val MONTHLY = "com.orlandonell.tailtrack.pro.monthly"
    const val YEARLY = "com.orlandonell.tailtrack.pro.yearly"
    const val LIFETIME = "com.orlandonell.tailtrack.pro.lifetime"
    val subscriptions = listOf(MONTHLY, YEARLY)
}

/** A purchasable product with the offer Play Billing chose for this user. */
data class ProPlan(
    val productId: String,
    val details: ProductDetails,
    val offerToken: String?,
    val price: String,
    val isSubscription: Boolean,
    /** "7 days" when this user is eligible for the free trial offer. */
    val freeTrial: String?,
    val priceMicros: Long,
)

/**
 * TailTrack Pro entitlement and purchases on Google Play Billing 7.
 * Products: monthly and yearly subscriptions (each with a 7-day free-trial offer)
 * and a one-time lifetime in-app product. Mirrors the iOS StoreKit ProStore.
 */
class ProStore(private val context: Context, private val scope: CoroutineScope, private val settings: SettingsStore) {

    private val _isPro = MutableStateFlow(false)
    val isPro: StateFlow<Boolean> = _isPro.asStateFlow()
    private val _hasChecked = MutableStateFlow(false)
    val hasCheckedEntitlement: StateFlow<Boolean> = _hasChecked.asStateFlow()
    private val _plans = MutableStateFlow<List<ProPlan>>(emptyList())
    val plans: StateFlow<List<ProPlan>> = _plans.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val purchaseError: StateFlow<String?> = _error.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _loading.asStateFlow()

    /** Debug builds only: lets Pro screens be exercised without a Play Billing setup. */
    private val _debugPro = MutableStateFlow(false)
    val debugProOverride: StateFlow<Boolean> = _debugPro.asStateFlow()
    fun setDebugPro(v: Boolean) {
        if (!com.orlandonell.tailtrack.BuildConfig.DEBUG) return
        _debugPro.value = v
        if (v) _isPro.value = true else scope.launch { refreshEntitlement() }
    }

    val trialLength: String? get() = _plans.value.firstNotNullOfOrNull { it.freeTrial }

    private val listener = PurchasesUpdatedListener { result, purchases ->
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> scope.launch { purchases?.forEach { handle(it) }; refreshEntitlement() }
            BillingClient.BillingResponseCode.USER_CANCELED -> {}
            else -> { AppLog.log("billing", "purchase failed (code ${result.responseCode})"); _error.value = result.debugMessage.ifEmpty { "Purchase failed." } }
        }
    }

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener(listener)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    init {
        scope.launch { settings.proCache.collect { cached -> if (!_hasChecked.value) _isPro.value = cached } }
        connect()
    }

    private fun connect(then: (suspend () -> Unit)? = null) {
        if (client.isReady) { scope.launch { then?.invoke() ?: run { loadProducts(); refreshEntitlement() } }; return }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    scope.launch { then?.invoke() ?: run { loadProducts(); refreshEntitlement() } }
                } else { _hasChecked.value = true }
            }
            override fun onBillingServiceDisconnected() {}
        })
    }

    suspend fun loadProducts() {
        if (_plans.value.isNotEmpty() || !client.isReady) return
        _loading.value = true
        val out = ArrayList<ProPlan>()
        fun products(type: String, ids: List<String>) = QueryProductDetailsParams.newBuilder().setProductList(
            ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() }).build()

        val subs = client.queryProductDetails(products(BillingClient.ProductType.SUBS, ProductIds.subscriptions))
        subs.productDetailsList?.forEach { d ->
            val offers = d.subscriptionOfferDetails ?: return@forEach
            // Prefer an offer that starts with a free phase (Play only returns offers this user is eligible for).
            val trialOffer = offers.firstOrNull { o -> o.pricingPhases.pricingPhaseList.firstOrNull()?.priceAmountMicros == 0L }
            val offer = trialOffer ?: offers.firstOrNull { it.pricingPhases.pricingPhaseList.size == 1 } ?: offers.first()
            val phases = offer.pricingPhases.pricingPhaseList
            val recurring = phases.last()
            val trial = phases.firstOrNull()?.takeIf { it.priceAmountMicros == 0L }?.let { trialDescription(it.billingPeriod) }
            out += ProPlan(d.productId, d, offer.offerToken, recurring.formattedPrice, true, trial, recurring.priceAmountMicros)
        }
        val inapp = client.queryProductDetails(products(BillingClient.ProductType.INAPP, listOf(ProductIds.LIFETIME)))
        inapp.productDetailsList?.forEach { d ->
            val p = d.oneTimePurchaseOfferDetails ?: return@forEach
            out += ProPlan(d.productId, d, null, p.formattedPrice, false, null, p.priceAmountMicros)
        }
        _plans.value = out.sortedBy { it.priceMicros }
        _loading.value = false
        if (out.isEmpty()) _error.value = "Couldn't load products. Check your connection and Google Play account."
    }

    /** ISO-8601 period such as P7D or P1W → "7 days". */
    private fun trialDescription(iso: String): String {
        val m = Regex("P(?:(\\d+)Y)?(?:(\\d+)M)?(?:(\\d+)W)?(?:(\\d+)D)?").matchEntire(iso) ?: return iso
        val (y, mo, w, d) = (1..4).map { m.groupValues[it].toIntOrNull() ?: 0 }
        return when {
            y > 0 -> if (y == 1) "1 year" else "$y years"
            mo > 0 -> if (mo == 1) "1 month" else "$mo months"
            else -> "${w * 7 + d} days"
        }
    }

    suspend fun refreshEntitlement() {
        if (!client.isReady) return
        var entitled = false
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build())
            if (result.billingResult.responseCode != BillingClient.BillingResponseCode.OK) continue
            for (p in result.purchasesList) {
                if (p.purchaseState == Purchase.PurchaseState.PURCHASED && p.products.any { it in ProductIds.subscriptions || it == ProductIds.LIFETIME }) {
                    handle(p); entitled = true
                }
            }
        }
        if (com.orlandonell.tailtrack.BuildConfig.DEBUG && _debugPro.value) entitled = true
        _isPro.value = entitled
        _hasChecked.value = true
        settings.setProCache(entitled)
    }

    private suspend fun handle(p: Purchase) {
        if (p.purchaseState == Purchase.PurchaseState.PURCHASED && !p.isAcknowledged) {
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build())
        }
    }

    fun purchase(activity: Activity, plan: ProPlan) {
        _error.value = null
        val pd = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(plan.details)
            .apply { plan.offerToken?.let { setOfferToken(it) } }.build()
        val result = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(pd)).build())
        if (result.responseCode != BillingClient.BillingResponseCode.OK && result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) {
            _error.value = result.debugMessage.ifEmpty { "Couldn't start the purchase." }
        }
    }

    /** Restore Purchases: re-queries Google Play for this account's active purchases. */
    suspend fun restorePurchases() {
        _error.value = null
        if (!client.isReady) { suspendCoroutine { c -> connect { c.resume(Unit) } } }
        loadProducts()
        refreshEntitlement()
        if (!_isPro.value) _error.value = "No active purchases were found for this Google account."
    }

    fun clearError() { _error.value = null }
}
