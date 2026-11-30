package com.wordguessing.game

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.Purchase

/**
 * Google Play Billing for the non-consumable Remove Ads product.
 *
 * Product ID must match the one-time product configured in Play Console.
 */
object BillingManager {

    const val REMOVE_ADS_PRODUCT_ID = "remove_ads"

    private var billingClient: BillingClient? = null
    private var appContext: Context? = null
    private var productDetails: ProductDetails? = null
    private var connecting = false
    private var statusListener: ((String) -> Unit)? = null

    fun start(context: Context, onStatus: ((String) -> Unit)? = null) {
        statusListener = onStatus ?: statusListener
        val client = getClient(context)

        if (client.isReady) {
            refreshOwnedPurchases()
            queryRemoveAdsProduct()
            return
        }
        if (connecting) return

        connecting = true
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                connecting = false
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    refreshOwnedPurchases()
                    queryRemoveAdsProduct()
                } else {
                    statusListener?.invoke("Google Play billing is unavailable right now.")
                }
            }

            override fun onBillingServiceDisconnected() {
                connecting = false
            }
        })
    }

    fun purchase(activity: Activity) {
        val client = getClient(activity)
        if (!client.isReady) {
            start(activity)
            statusListener?.invoke("Connecting to Google Play. Please tap Remove Ads again in a moment.")
            return
        }

        if (productDetails == null) {
            queryRemoveAdsProduct {
                if (productDetails != null) launchPurchase(activity)
                else statusListener?.invoke("Remove Ads is not available yet. Please try again later.")
            }
        } else {
            launchPurchase(activity)
        }
    }

    fun restorePurchases(context: Context) {
        start(context)
        val client = getClient(context)
        if (!client.isReady) {
            statusListener?.invoke("Connecting to Google Play. Please try again in a moment.")
            return
        }
        queryOwnedPurchases(showRestoreMessage = true)
    }

    fun getPrice(): String? {
        val offer = productDetails?.oneTimePurchaseOfferDetailsList?.firstOrNull()
        return offer?.formattedPrice
    }

    private fun getClient(context: Context): BillingClient {
        val existing = billingClient
        if (existing != null) return existing
        appContext = context.applicationContext

        return BillingClient.newBuilder(context.applicationContext)
            .setListener { result, purchases ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
                    processPurchases(context.applicationContext, purchases)
                } else if (result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) {
                    statusListener?.invoke("The purchase could not be completed. Please try again.")
                }
            }
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .build()
            )
            .enableAutoServiceReconnection()
            .build()
            .also { billingClient = it }
    }

    private fun queryRemoveAdsProduct(onComplete: (() -> Unit)? = null) {
        val client = billingClient ?: run {
            onComplete?.invoke()
            return
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(REMOVE_ADS_PRODUCT_ID)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
                )
            )
            .build()

        client.queryProductDetailsAsync(params) { result, queryResult ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                productDetails = queryResult.productDetailsList.firstOrNull()
            }
            onComplete?.invoke()
            if (productDetails == null) {
                statusListener?.invoke("Remove Ads will appear here once the product is set up in Google Play.")
            } else {
                statusListener?.invoke("PRICE_UPDATED")
            }
        }
    }

    private fun launchPurchase(activity: Activity) {
        val details = productDetails ?: return
        val offer = details.oneTimePurchaseOfferDetailsList?.firstOrNull()
        if (offer == null) {
            statusListener?.invoke("The purchase option is not available for this Google Play account.")
            return
        }
        val offerToken = offer.offerToken
        if (offerToken.isNullOrBlank()) {
            statusListener?.invoke("Google Play did not provide a valid purchase offer. Please try again later.")
            return
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))
            .build()

        val result = billingClient?.launchBillingFlow(activity, flowParams)
        if (result?.responseCode != BillingClient.BillingResponseCode.OK) {
            statusListener?.invoke("Google Play could not open the purchase screen. Please try again.")
        }
    }

    private fun refreshOwnedPurchases() {
        queryOwnedPurchases(showRestoreMessage = false)
    }

    private fun queryOwnedPurchases(showRestoreMessage: Boolean) {
        val client = billingClient ?: return
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                val ownsRemoveAds = purchases.any {
                    it.products.contains(REMOVE_ADS_PRODUCT_ID) &&
                        it.purchaseState == Purchase.PurchaseState.PURCHASED
                }
                val safeContext = appContext ?: return@queryPurchasesAsync
                AdsManager.setAdsRemoved(safeContext, ownsRemoveAds)
                processPurchases(safeContext, purchases)
                statusListener?.invoke("")
                if (showRestoreMessage) {
                    statusListener?.invoke(
                        if (ownsRemoveAds) "Your Remove Ads purchase has been restored."
                        else "No Remove Ads purchase was found for this Google Play account."
                    )
                }
            } else if (showRestoreMessage) {
                statusListener?.invoke("Could not check purchases. Please try again.")
            }
        }
    }

    private fun processPurchases(context: Context, purchases: List<Purchase>) {
        purchases.forEach { purchase ->
            if (!purchase.products.contains(REMOVE_ADS_PRODUCT_ID)) return@forEach

            if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
                AdsManager.setAdsRemoved(context, true)
                if (!purchase.isAcknowledged) {
                    val params = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(purchase.purchaseToken)
                        .build()
                    billingClient?.acknowledgePurchase(params) { result ->
                        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                            statusListener?.invoke("Purchase successful. Ads have been removed!")
                        } else {
                            statusListener?.invoke("Purchase received. Google Play will retry confirmation.")
                        }
                    }
                } else {
                    statusListener?.invoke("Ads are removed on this account.")
                }
            } else if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
                statusListener?.invoke("Your payment is pending. Ads will be removed after Google confirms payment.")
            }
        }
    }
}
