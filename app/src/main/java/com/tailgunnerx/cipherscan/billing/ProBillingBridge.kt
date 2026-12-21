package com.tailgunnerx.cipherscan.billing

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow

data class BillingUiState(
    val isPro: Boolean = false,
    val priceDisplay: String = "$9.99",
    val billingAvailable: Boolean = false,
    val statusMessage: String? = null
)

interface ProBillingBridge {
    val state: StateFlow<BillingUiState>
    fun connect()
    fun launchPurchase(activity: Activity)
    fun restorePurchases()
    fun disconnect()
}

object ProProductIds {
    const val PRO_LIFETIME = "cipherscan_pro_lifetime"
}
