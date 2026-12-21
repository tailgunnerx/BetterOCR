package com.tailgunnerx.cipherscan.billing

import android.app.Activity
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object BillingBridgeFactory {
    fun create(context: Context, onProUnlocked: () -> Unit): ProBillingBridge =
        FossBillingBridge()
}

private class FossBillingBridge : ProBillingBridge {
    private val _state = MutableStateFlow(
        BillingUiState(
            isPro = false,
            priceDisplay = "$9.99 (Play)",
            billingAvailable = false,
            statusMessage = "FOSS offline build — Play Billing disabled. Use Dev Pro Preview toggle in Settings to test Pro features."
        )
    )
    override val state: StateFlow<BillingUiState> = _state.asStateFlow()
    override fun connect() = Unit
    override fun launchPurchase(activity: Activity) = Unit
    override fun restorePurchases() = Unit
    override fun disconnect() = Unit
}
