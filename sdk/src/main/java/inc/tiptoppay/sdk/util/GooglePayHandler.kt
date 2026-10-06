package inc.tiptoppay.sdk.util

import android.app.Activity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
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

		fun present(
			configuration: PaymentConfiguration,
			gateway: String,
			activity: PaymentActivity,
			launcher: ActivityResultLauncher<Task<PaymentData>>
		) {
			val request = PaymentDataRequest.fromJson(
				createPaymentDataRequestJson(configuration, gateway).toString()
			)

			val client = createPaymentsClient(activity)

			val task = client.loadPaymentData(request)

			task.addOnCompleteListener(activity) { completedTask ->
				launcher.launch(completedTask)
			}
		}

		fun isReadyToMakeGooglePay(activity: PaymentActivity): Single<Boolean> {
			val request = IsReadyToPayRequest.fromJson(
				isReadyToPayRequestJson().toString()
			)
			return createPaymentsClient(activity)
				.isReadyToPay(request)
				.toSingle()
		}

		private fun createPaymentsClient(activity: Activity): PaymentsClient {
			val walletOptions = Wallet.WalletOptions.Builder()
				.setEnvironment(GOOGLE_PAY_ENVIRONMENT)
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