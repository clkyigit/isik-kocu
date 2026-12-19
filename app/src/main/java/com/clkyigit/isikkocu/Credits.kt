package com.clkyigit.isikkocu

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * YZ düzenleme kredileri: Play'de tüketilebilir uygulama içi ürünler.
 * Satın alma sunucuda doğrulanır, kredi hesaba eklenir, sonra satın alma tüketilir.
 * Giriş yapılmamışsa satın alma bekletilir; girişten sonra işlenir.
 */
object Credits {
    /** badge: 0 yok, 1 "En popüler", 2 "En avantajlı" */
    data class Pack(val id: String, val amount: Int, val badge: Int = 0)

    val packs = listOf(
        Pack("nayspic_credits_3", 3),
        Pack("nayspic_credits_10", 10),
        Pack("nayspic_credits_30", 30, badge = 1),
        Pack("nayspic_credits_100", 100, badge = 2)
    )
    private val ids = packs.map { it.id }.toSet()

    /** Ürün kimliği -> biçimlendirilmiş fiyat */
    val prices = mutableStateMapOf<String, String>()
    private val details = HashMap<String, ProductDetails>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())
    private val inFlight = HashSet<String>()

    fun loadDetails() {
        val c = Pro.client ?: return
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            packs.map {
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(it.id)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            }
        ).build()
        c.queryProductDetailsAsync(params) { _, res ->
            main.post {
                res.productDetailsList.forEach { d ->
                    details[d.productId] = d
                    d.oneTimePurchaseOfferDetails?.formattedPrice?.let { prices[d.productId] = it }
                }
            }
        }
    }

    fun buy(activity: Activity, id: String): Boolean {
        val d = details[id] ?: run { loadDetails(); return false }
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
        ).build()
        Leave.expected = true
        Pro.client?.launchBillingFlow(activity, params)
        return true
    }

    /** Pro ve kredi satın alımlarını sunucuya iletir. */
    fun onPurchases(list: List<Purchase>) {
        main.post { process(list) }
    }

    private fun process(list: List<Purchase>) {
        // Yalnızca Google hesabı bağlıysa: krediler hesapta güvende kalsın
        if (!Cloud.linked) return
        list.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }.forEach { p ->
            val product = p.products.firstOrNull() ?: return@forEach
            val isCredit = product in ids
            val isPro = product == Pro.PRODUCT_ID
            if (!isCredit && !isPro) return@forEach
            if (isPro && Prefs.proBonusDone(p.purchaseToken)) return@forEach
            if (!inFlight.add(p.purchaseToken)) return@forEach
            scope.launch {
                runCatching { Cloud.redeem(product, p.purchaseToken) }
                    .onSuccess {
                        if (isCredit) {
                            Pro.client?.consumeAsync(
                                ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()
                            ) { _, _ -> }
                        } else Prefs.setProBonusDone(p.purchaseToken)
                    }
                    .onFailure { Log.w("NaysPicCredits", "redeem", it) }
                inFlight.remove(p.purchaseToken)
            }
        }
    }

    /** Girişten sonra bekleyen (tüketilmemiş) satın alımları işler. */
    fun processPending() {
        Pro.client?.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { r, list -> if (r.responseCode == BillingClient.BillingResponseCode.OK) onPurchases(list) }
    }
}

/** Küçük yerel ayarlar. */
object Prefs {
    private val prefs get() = appContext?.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)
    var appContext: android.content.Context? = null

    fun proBonusDone(token: String) = prefs?.getBoolean("bonus_" + token.hashCode(), false) == true
    fun setProBonusDone(token: String) { prefs?.edit()?.putBoolean("bonus_" + token.hashCode(), true)?.apply() }

    var geminiKey: String
        get() = prefs?.getString("gemini_key", "") ?: ""
        set(v) { prefs?.edit()?.putString("gemini_key", v.trim())?.apply() }

    var geminiModel: String
        get() = prefs?.getString("gemini_model", "") ?: ""
        set(v) { prefs?.edit()?.putString("gemini_model", v.trim())?.apply() }

    var aiConsent: Boolean
        get() = prefs?.getBoolean("ai_consent", false) == true
        set(v) { prefs?.edit()?.putBoolean("ai_consent", v)?.apply() }
}
