package inc.tiptoppay.sdk.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.wallet.PaymentData
import com.google.android.gms.wallet.contract.TaskResultContracts
import inc.tiptoppay.sdk.Constants
import inc.tiptoppay.sdk.R
import inc.tiptoppay.sdk.api.TipTopPayApi
import inc.tiptoppay.sdk.api.models.ExternalPaymentMethods
import inc.tiptoppay.sdk.configuration.PaymentConfiguration
import inc.tiptoppay.sdk.configuration.TipTopPaySDK
import inc.tiptoppay.sdk.dagger2.DaggerTipTopPayComponent
import inc.tiptoppay.sdk.dagger2.TipTopPayComponent
import inc.tiptoppay.sdk.dagger2.TipTopPayModule
import inc.tiptoppay.sdk.dagger2.TipTopPayNetModule
import inc.tiptoppay.sdk.databinding.ActivityTtpsdkPaymentBinding
import inc.tiptoppay.sdk.log.TipTopPaySendLogHttpClient
import inc.tiptoppay.sdk.log.TipTopPayUncaughtExceptionHandler
import inc.tiptoppay.sdk.models.ApiError
import inc.tiptoppay.sdk.models.SDKConfiguration
import inc.tiptoppay.sdk.ui.dialogs.PaymentCardFragment
import inc.tiptoppay.sdk.ui.dialogs.PaymentFinishFragment
import inc.tiptoppay.sdk.ui.dialogs.PaymentFinishStatus
import inc.tiptoppay.sdk.ui.dialogs.PaymentOptionsFragment
import inc.tiptoppay.sdk.ui.dialogs.PaymentProcessFragment
import inc.tiptoppay.sdk.ui.dialogs.base.BasePaymentBottomSheetFragment
import inc.tiptoppay.sdk.util.GooglePayHandler
import inc.tiptoppay.sdk.util.nextFragment
import io.reactivex.android.schedulers.AndroidSchedulers
import io.reactivex.disposables.Disposable
import org.json.JSONObject
import javax.inject.Inject

internal class PaymentActivity : FragmentActivity(),
    BasePaymentBottomSheetFragment.IPaymentFragment,
    PaymentOptionsFragment.IPaymentOptionsFragment, PaymentCardFragment.IPaymentCardFragment,
    PaymentProcessFragment.IPaymentProcessFragment, PaymentFinishFragment.IPaymentFinishFragment {

    val SDKConfiguration: SDKConfiguration = SDKConfiguration()

    private var disposable: Disposable? = null

    @Inject
    lateinit var api: TipTopPayApi

    private val gPayLauncher =
        registerForActivityResult(TaskResultContracts.GetPaymentDataResult()) { taskResult ->

            when (taskResult.status.statusCode) {

                CommonStatusCodes.SUCCESS -> {
                    val paymentData = taskResult.result

                    if (paymentData != null) {
                        handleGooglePaySuccess(paymentData)
                    } else {
                        handleGooglePayFailure()
                    }
                }

                CommonStatusCodes.CANCELED -> {
                    showPaymentOptions()
                }

                else -> {
                    handleGooglePayFailure()
                }
            }
        }

    companion object {
        private const val EXTRA_CONFIGURATION = "EXTRA_CONFIGURATION"

        fun getStartIntent(context: Context, configuration: PaymentConfiguration): Intent {
            val intent = Intent(context, PaymentActivity::class.java)
            intent.putExtra(EXTRA_CONFIGURATION, configuration)
            return intent
        }
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.ttpsdk_fade_in, R.anim.ttpsdk_fade_out)
    }

    internal val component: TipTopPayComponent by lazy {

        val apiUrl = Constants.baseApiUrl

        DaggerTipTopPayComponent
            .builder()
            .tipTopPayModule(TipTopPayModule())
            .tipTopPayNetModule(TipTopPayNetModule(paymentConfiguration!!.publicId, apiUrl))
            .build()
    }

    val paymentConfiguration by lazy {
        intent.getParcelableExtra<PaymentConfiguration>(EXTRA_CONFIGURATION)
    }

    private lateinit var binding: ActivityTtpsdkPaymentBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        Thread.setDefaultUncaughtExceptionHandler(TipTopPayUncaughtExceptionHandler.getInstance(this))
        super.onCreate(savedInstanceState)

        TipTopPaySendLogHttpClient.setPublicId(paymentConfiguration?.publicId.toString())

        binding = ActivityTtpsdkPaymentBinding.inflate(layoutInflater)
        val view = binding.root
        setContentView(view)

        component.inject(this)

        getPublicKey()
    }

    override fun onDestroy() {
        super.onDestroy()

        disposable?.dispose()
        disposable = null
    }

    private fun getPublicKey() {
        disposable = api.getPublicKey()
            .toObservable()
            .observeOn(AndroidSchedulers.mainThread())
            .map { response ->

                SDKConfiguration.publicKey.pem = response.pem
                SDKConfiguration.publicKey.version = response.version

                paymentConfiguration?.let { getMerchantConfiguration(it.publicId) }
            }
            .onErrorReturn {
                onInternetConnectionError()
            }
            .subscribe()
    }

    private fun getMerchantConfiguration(publicId: String) {
        disposable = api.getMerchantConfiguration(publicId)
            .toObservable()
            .observeOn(AndroidSchedulers.mainThread())
            .map { response ->
                if (response.success == true) {
                    val googlePayMethod = response.model?.externalPaymentMethods
                        .orEmpty()
                        .firstOrNull {
                            it.type == ExternalPaymentMethods.GOOGLE_PAY && it.enabled == true
                        }
                    val gateway = googlePayMethod?.gPayGatewayName?.trim().orEmpty()

                    SDKConfiguration.terminalConfiguration.gPayGatewayName = gateway
                    SDKConfiguration.availablePaymentMethods.googlePayAvailable =
                        gateway.isNotEmpty()

                    SDKConfiguration.terminalConfiguration.isSaveCard =
                        response.model?.features?.isSaveCard
                    SDKConfiguration.terminalConfiguration.skipExpiryValidation =
                        response.model?.skipExpiryValidation
                    SDKConfiguration.terminalConfiguration.terminalName = response.model?.terminalName

                    prepareGooglePay()

                } else {
                    Toast.makeText(this, response.message, Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            .onErrorReturn {
                onInternetConnectionError()
            }
            .subscribe()
    }

    private fun prepareGooglePay() {

        if (!SDKConfiguration.availablePaymentMethods.googlePayAvailable) {
            showUi()
            return
        }

        if (supportFragmentManager.backStackEntryCount == 0) {
            GooglePayHandler.isReadyToMakeGooglePay(this, paymentConfiguration?.testMode == true)
                .toObservable()
                .observeOn(AndroidSchedulers.mainThread())
                .map {
                    SDKConfiguration.availablePaymentMethods.googlePayAvailable = it
                    showUi()
                }
                .onErrorReturn {
                    SDKConfiguration.availablePaymentMethods.googlePayAvailable = false
                    showUi()
                }
                .subscribe()
        }
    }

    private fun showUi() {
        binding.layoutProgress.isVisible = false
        val fragment = PaymentOptionsFragment.newInstance()
        fragment.show(supportFragmentManager, "")
    }

    override fun onBackPressed() {
        val fragment = supportFragmentManager.findFragmentById(R.id.frame_content)
        if (fragment is BasePaymentBottomSheetFragment<*, *>) {
            fragment.handleBackButton()
        } else {
            super.onBackPressed()
        }
    }

    override fun runCardPayment() {
        val fragment = PaymentCardFragment.newInstance()
        fragment.show(supportFragmentManager, "")
    }

    override fun runGooglePay(): Boolean {
        return GooglePayHandler.present(
            paymentConfiguration!!, 
            SDKConfiguration.terminalConfiguration.gPayGatewayName,
            this, 
            gPayLauncher
        )
    }

    override fun onPayCardClicked(cryptogram: String) {
        val fragment = PaymentProcessFragment.newInstance(cryptogram)
        fragment.show(supportFragmentManager, "")
    }

    override fun onPaymentFinished(transactionId: Long) {
        setResult(Activity.RESULT_OK, Intent().apply {
            putExtra(TipTopPaySDK.IntentKeys.TransactionId.name, transactionId)
            putExtra(
                TipTopPaySDK.IntentKeys.TransactionStatus.name,
                TipTopPaySDK.TransactionStatus.Succeeded
            )
        })
    }

    override fun onPaymentFailed(transactionId: Long, reasonCode: Int?) {
        setResult(Activity.RESULT_OK, Intent().apply {
            putExtra(TipTopPaySDK.IntentKeys.TransactionId.name, transactionId)
            putExtra(
                TipTopPaySDK.IntentKeys.TransactionStatus.name,
                TipTopPaySDK.TransactionStatus.Failed
            )
            reasonCode?.let { putExtra(TipTopPaySDK.IntentKeys.TransactionReasonCode.name, it) }
        })
    }

    fun onInternetConnectionError() {
        val fragment = PaymentFinishFragment.newInstance(
            PaymentFinishStatus.Failed,
            ApiError.CODE_ERROR_CONNECTION,
            false
        )
        fragment.show(supportFragmentManager, "")
    }

    override fun finishPayment() {
        finish()
    }

    override fun retryPayment() {
        setResult(Activity.RESULT_CANCELED, Intent())
        showUi()
    }

    override fun paymentWillFinish() {
        finish()
    }

    private fun handleGooglePaySuccess(paymentData: PaymentData?) {

        val token = paymentData?.toJson()?.let { json ->
            runCatching {
                JSONObject(json)
                    .getJSONObject("paymentMethodData")
                    .getJSONObject("tokenizationData")
                    .getString("token")
            }.getOrNull()
        }

        if (!token.isNullOrBlank()) {
            val runnable = {
                val fragment = PaymentProcessFragment.newInstance(token)
                nextFragment(fragment, true, R.id.frame_content)
            }
            Handler().postDelayed(runnable, 1000)
        } else {
            handleGooglePayFailure()
        }
    }

    private fun handleGooglePayFailure() {
        showPaymentOptions()
    }

    fun showPaymentOptions() {
        showUi()
    }
}
