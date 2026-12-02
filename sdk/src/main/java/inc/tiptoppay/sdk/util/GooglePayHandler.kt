package inc.tiptoppay.sdk.util

import android.app.Activity
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import com.google.android.gms.tasks.Task
import com.google.android.gms.wallet.*
import io.ashdavies.rx.rxtasks.toSingle
import io.reactivex.Single
import inc.tiptoppay.sdk.configuration.PaymentConfiguration
import inc.tiptoppay.sdk.ui.PaymentActivity
import org.json.JSONArray
import org.json.JSONObject

internal class GooglePayHandler {
	companion object {

		internal fun buttonAllowedPaymentMethodsJson() =
			JSONArray().put(buttonCardPaymentMethod()).toString()

		fun present(
			configuration: PaymentConfiguration,
			gateway: String,
			activity: PaymentActivity,
			launcher: ActivityResultLauncher<Task<PaymentData>>
		): Boolean {
			if (gateway.isBlank()) {
				Log.e(TAG, "Google Pay is enabled but gateway name is missing")
				return false
			}

			val request = runCatching {
				PaymentDataRequest.fromJson(
					createPaymentDataRequestJson(configuration, gateway).toString()
				)
			}.getOrElse {
				Log.e(TAG, "Unable to create Google Pay payment data request", it)
				return false
			}

			val client = createPaymentsClient(activity, configuration.testMode)

			val task = runCatching { client.loadPaymentData(request) }.getOrElse {
				Log.e(TAG, "Unable to load Google Pay payment data", it)
				return false
			}

			task.addOnCompleteListener(activity) { completedTask ->
				launcher.launch(completedTask)
			}
			return true
		}

		fun isReadyToMakeGooglePay(activity: PaymentActivity, testMode: Boolean): Single<Boolean> {
			val request = IsReadyToPayRequest.fromJson(
				isReadyToPayRequestJson().toString()
			)
			return createPaymentsClient(activity, testMode)
				.isReadyToPay(request)
				.toSingle()
		}

		private fun createPaymentsClient(activity: Activity, testMode: Boolean): PaymentsClient {
			val walletOptions = Wallet.WalletOptions.Builder()
				.setEnvironment(
					if (testMode) WalletConstants.ENVIRONMENT_TEST
					else WalletConstants.ENVIRONMENT_PRODUCTION
				)
				.build()
			return Wallet.getPaymentsClient(activity, walletOptions)
		}

		private const val API_VERSION = 2
		private const val API_VERSION_MINOR = 0

		private fun baseRequest(): JSONObject = JSONObject()
			.put("apiVersion", API_VERSION)
			.put("apiVersionMinor", API_VERSION_MINOR)

		private fun allowedCardNetworks(): JSONArray =
			JSONArray(GOOGLE_PAY_SUPPORTED_NETWORKS_JSON)

		private fun allowedAuthMethods(): JSONArray =
			JSONArray(listOf("PAN_ONLY", "CRYPTOGRAM_3DS"))

		private fun baseCardPaymentMethod(): JSONObject {
			val parameters = JSONObject()
				.put("allowedAuthMethods", allowedAuthMethods())
				.put("allowedCardNetworks", allowedCardNetworks())
				.put("allowPrepaidCards", true)
				.put("billingAddressRequired", false)

			return JSONObject()
				.put("type", "CARD")
				.put("parameters", parameters)
		}

		private fun buttonCardPaymentMethod(): JSONObject = JSONObject()
			.put("type", "CARD")
			.put(
				"parameters", JSONObject()
					.put("allowedAuthMethods", allowedAuthMethods())
					.put("allowedCardNetworks", allowedCardNetworks())
			)

		private fun cardPaymentMethod(gateway: String, gatewayMerchantId: String): JSONObject {
			val tokenizationSpec = JSONObject()
				.put("type", "PAYMENT_GATEWAY")
				.put(
					"parameters", JSONObject()
						.put("gateway", gateway)
						.put("gatewayMerchantId", gatewayMerchantId)
				)
			return baseCardPaymentMethod().put("tokenizationSpecification", tokenizationSpec)
		}

		private fun isReadyToPayRequestJson(): JSONObject =
			baseRequest().put("allowedPaymentMethods", JSONArray().put(baseCardPaymentMethod()))

		private fun transactionInfo(configuration: PaymentConfiguration): JSONObject =
			JSONObject()
				.put("totalPrice", configuration.paymentData.amount)
				.put("totalPriceStatus", "FINAL")
				.put("currencyCode", configuration.paymentData.currency.code)

		private fun merchantInfo(): JSONObject =
			JSONObject().put("merchantName", GOOGLE_PAY_MERCHANT_NAME)

		private fun createPaymentDataRequestJson(
			configuration: PaymentConfiguration,
			gateway: String
		): JSONObject =
			baseRequest()
				.put(
					"allowedPaymentMethods",
					JSONArray().put(cardPaymentMethod(gateway, configuration.publicId))
				)
				.put("transactionInfo", transactionInfo(configuration))
				.put("merchantInfo", merchantInfo())
				.put("emailRequired", false)
				.put("shippingAddressRequired", false)
	}
}
