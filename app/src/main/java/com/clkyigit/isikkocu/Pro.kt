package com.clkyigit.isikkocu

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/**
 * Tek seferlik "NaysPic Pro" satın alımı (Google Play Billing).
 * Play Console'da ürün kimliği: nayspic_pro (uygulama içi ürün, tek seferlik).
 * Test (debug) sürümünde Pro açık gelir.
 */
object Pro {
    const val PRODUCT_ID = "nayspic_pro"

    var isPro by mutableStateOf(false)
        private set
    var price by mutableStateOf<String?>(null)
        private set

    internal var client: BillingClient? = null
        private set
    private var details: ProductDetails? = null
    private var prefs: SharedPreferences? = null
    private val main = Handler(Looper.getMainLooper())

    fun init(context: Context) {
        if (client != null) return
        val app = context.applicationContext
        prefs = app.getSharedPreferences("pro", Context.MODE_PRIVATE)
        isPro = BuildConfig.DEBUG || prefs?.getBoolean("owned", false) == true
        client = BillingClient.newBuilder(app)
            .setListener { result, purchases ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
                    handle(purchases, authoritative = false)
                }
            }
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .enableAutoServiceReconnection()
            .build()
        connect()
    }

    private fun connect() {
        client?.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    refresh()
                    loadDetails()
                    Credits.loadDetails()
                } else Log.w("NaysPicPro", "Billing kurulamadı: ${result.debugMessage}")
            }

            override fun onBillingServiceDisconnected() {}
        })
    }

    /** Satın alımları Play'den yeniden okur (geri yükleme). */
    fun refresh() {
        val c = client ?: return
        if (!c.isReady) { connect(); return }
        c.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        ) { result, list ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) handle(list, authoritative = true)
        }
    }

    private fun handle(list: List<Purchase>, authoritative: Boolean) {
        Credits.onPurchases(list)
        val mine = list.filter { PRODUCT_ID in it.products && it.purchaseState == Purchase.PurchaseState.PURCHASED }
        mine.filter { !it.isAcknowledged }.forEach { p ->
            client?.acknowledgePurchase(
                AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()
            ) { }
        }
        val owned = mine.isNotEmpty()
        if (owned || authoritative) setOwned(owned)
    }

    private fun setOwned(owned: Boolean) {
        prefs?.edit()?.putBoolean("owned", owned)?.apply()
        main.post { isPro = owned || BuildConfig.DEBUG }
    }

    private fun loadDetails() {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(PRODUCT_ID)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            )
        ).build()
        client?.queryProductDetailsAsync(params) { _, res ->
            details = res.productDetailsList.firstOrNull()
            main.post { price = details?.oneTimePurchaseOfferDetails?.formattedPrice }
        }
    }

    /** Satın alma ekranını açar; ürün bilgisi henüz yoksa false döner. */
    fun buy(activity: Activity): Boolean {
        val d = details ?: run { loadDetails(); return false }
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build())
        ).build()
        Leave.expected = true
        client?.launchBillingFlow(activity, params)
        return true
    }
}

@Composable
fun ProDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var msg by androidx.compose.runtime.remember { mutableStateOf<Int?>(null) }
    if (Pro.isPro) {
        AlertDialog(
            onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
            title = { Text(stringResource(R.string.pro_title)) },
            text = { Text(stringResource(R.string.pro_owned)) }
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pro_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listOf(
                    R.string.pro_f1, R.string.pro_f2, R.string.pro_f3,
                    R.string.pro_f4, R.string.pro_f5, R.string.pro_f6, R.string.pro_f7, R.string.pro_f8, R.string.pro_f9, R.string.pro_f10
                ).forEach { Text("✓ " + stringResource(it), fontSize = 15.sp) }
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.pro_once), fontSize = 13.sp)
                msg?.let { Spacer(Modifier.height(8.dp)); Text(stringResource(it), fontSize = 13.sp) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val act = context as? Activity
                if (act == null || !Pro.buy(act)) msg = R.string.pro_unavailable
            }) {
                Text(Pro.price?.let { stringResource(R.string.pro_buy_price, it) } ?: stringResource(R.string.pro_buy))
            }
        },
        dismissButton = {
            TextButton(onClick = { Pro.refresh(); msg = R.string.pro_restoring }) {
                Text(stringResource(R.string.pro_restore))
            }
        }
    )
}
