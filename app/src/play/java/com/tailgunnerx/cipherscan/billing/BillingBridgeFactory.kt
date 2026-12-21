package com.tailgunnerx.cipherscan.billing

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
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object BillingBridgeFactory {
    fun create(context: Context, onProUnlocked: () -> Unit): ProBillingBridge =
        PlayBillingBridge(context.applicationContext, onProUnlocked)
}

private class PlayBillingBridge(
    context: Context,
    private val onProUnlocked: () -> Unit
) : ProBillingBridge {

    private val _state = MutableStateFlow(BillingUiState())
    override val state: StateFlow<BillingUiState> = _state.asStateFlow()

    private var productDetails: ProductDetails? = null
    private var offerDetails: ProductDetails.OneTimePurchaseOfferDetails? = null

    private val client: BillingClient = BillingClient.newBuilder(context)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .setListener { result, purchases ->
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> handlePurchases(purchases.orEmpty())
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restorePurchases()
                BillingClient.BillingResponseCode.USER_CANCELED -> {
                    _state.update { it.copy(statusMessage = "Purchase canceled.") }
                }
                else -> {
                    _state.update { it.copy(statusMessage = "Google Play billing error (${result.responseCode}).") }
                }
            }
        }
        .build()

    override fun connect() {
        if (client.isReady) {
            queryCatalogAndOwned()
            return
        }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    _state.update { it.copy(billingAvailable = true, statusMessage = null) }
                    queryCatalogAndOwned()
                } else {
                    _state.update {
                        it.copy(
                            billingAvailable = false,
                            statusMessage = "Offline or Google Play unavailable — cached entitlement active."
                        )
                    }
                }
            }

            override fun onBillingServiceDisconnected() {
                _state.update { it.copy(billingAvailable = false) }
            }
        })
    }

    override fun launchPurchase(activity: Activity) {
        val details = productDetails
        if (!client.isReady || details == null) {
            _state.update {
                it.copy(statusMessage = "Product not configured in Play Console yet (${ProProductIds.PRO_LIFETIME}).")
            }
            return
        }
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .build()
        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()
        client.launchBillingFlow(activity, flowParams)
    }

    override fun restorePurchases() {
        if (!client.isReady) {
            connect()
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                handlePurchases(purchases)
            }
        }
    }

    override fun disconnect() {
        if (client.isReady) client.endConnection()
    }

    private fun queryCatalogAndOwned() {
        restorePurchases()
        val product = QueryProductDetailsParams.Product.newBuilder()
            .setProductId(ProProductIds.PRO_LIFETIME)
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(listOf(product))
            .build()
        client.queryProductDetailsAsync(params) { result, response ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetails = response.productDetailsList.firstOrNull {
                    it.productId == ProProductIds.PRO_LIFETIME
                }
                offerDetails = productDetails?.oneTimePurchaseOfferDetailsList?.firstOrNull()
                offerDetails?.formattedPrice?.let { price ->
                    _state.update { it.copy(priceDisplay = price) }
                }
            }
        }
    }

    private fun handlePurchases(purchases: List<Purchase>) {
        val proPurchase = purchases.firstOrNull {
            ProProductIds.PRO_LIFETIME in it.products &&
                it.purchaseState == Purchase.PurchaseState.PURCHASED
        }
        if (proPurchase != null) {
            if (!proPurchase.isAcknowledged) {
                val ack = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(proPurchase.purchaseToken)
                    .build()
                client.acknowledgePurchase(ack) { /* acknowledged */ }
            }
            _state.update { it.copy(isPro = true, statusMessage = "CipherScan Pro unlocked!") }
            onProUnlocked()
        }
    }
}
