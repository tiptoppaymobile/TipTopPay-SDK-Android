package inc.tiptoppay.sdk.ui.dialogs

import android.content.DialogInterface
import android.os.Bundle
import android.text.Editable
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.core.content.ContextCompat
import androidx.core.view.isGone
import androidx.fragment.app.viewModels
import com.google.android.gms.wallet.button.ButtonConstants
import com.google.android.gms.wallet.button.ButtonOptions
import com.google.android.material.checkbox.MaterialCheckBox
import inc.tiptoppay.sdk.R
import inc.tiptoppay.sdk.databinding.DialogTtpsdkPaymentOptionsBinding
import inc.tiptoppay.sdk.models.ApiError
import inc.tiptoppay.sdk.ui.PaymentActivity
import inc.tiptoppay.sdk.ui.dialogs.base.BasePaymentBottomSheetFragment
import inc.tiptoppay.sdk.util.GooglePayHandler.Companion.buttonAllowedPaymentMethodsJson
import inc.tiptoppay.sdk.util.InjectorUtils
import inc.tiptoppay.sdk.util.TextWatcherAdapter
import inc.tiptoppay.sdk.util.emailIsValid
import inc.tiptoppay.sdk.util.hideKeyboard
import inc.tiptoppay.sdk.viewmodel.PaymentOptionsViewModel
import inc.tiptoppay.sdk.viewmodel.PaymentOptionsViewState

internal enum class PaymentOptionsStatus {
	Waiting,
	Failed;
}
internal class PaymentOptionsFragment :
	BasePaymentBottomSheetFragment<PaymentOptionsViewState, PaymentOptionsViewModel>() {
	interface IPaymentOptionsFragment {
		fun runCardPayment()
		fun runGooglePay(): Boolean
	}

	companion object {
		fun newInstance() = PaymentOptionsFragment().apply {
			arguments = Bundle()
		}
	}

	private var _binding: DialogTtpsdkPaymentOptionsBinding? = null

	private val binding get() = _binding!!

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		_binding = DialogTtpsdkPaymentOptionsBinding.inflate(inflater, container, false)
		return binding.root
	}

	override fun onDestroyView() {
		super.onDestroyView()
		_binding = null
	}

	override val viewModel: PaymentOptionsViewModel by viewModels {
		InjectorUtils.providePaymentOptionsViewModelFactory(
			paymentConfiguration!!.paymentData,
			paymentConfiguration!!.isUseDualMessagePayment())
	}

	override fun render(state: PaymentOptionsViewState) {

		if (sdkConfig?.availablePaymentMethods?.googlePayAvailable == true) {
			binding.buttonGooglepay.visibility = View.VISIBLE
		} else {
			binding.buttonGooglepay.visibility = View.GONE
		}

		updateWith(state.status, state.reasonCode)
	}

	private fun updateWith(status: PaymentOptionsStatus, errorCode: String? = null) {

		var status = status

		when (status) {
			PaymentOptionsStatus.Waiting -> {

			}
			PaymentOptionsStatus.Failed -> {
				enableAllButtons()

				if (errorCode == ApiError.CODE_ERROR_CONNECTION) {
					val listener = requireActivity() as? PaymentActivity
					listener?.onInternetConnectionError()
					dismiss()
					return
				}
			}
		}
	}

	private fun initGooglePayButton() {
		val allowedPaymentMethods = buttonAllowedPaymentMethodsJson()

		binding.buttonGooglepay.initialize(
			ButtonOptions.newBuilder()
				.setButtonType(ButtonConstants.ButtonType.PAY)
				.setButtonTheme(ButtonConstants.ButtonTheme.DARK)
				.setCornerRadius(resources.getDimensionPixelSize(R.dimen.ttpsdk_button_corner_radius))
				.setAllowedPaymentMethods(allowedPaymentMethods)
				.build()
		)
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		activity().component.inject(viewModel)

		checkSaveCardState()

		initGooglePayButton()

		binding.editEmail.setText(paymentConfiguration!!.paymentData.email)

		errorMode(
			!binding.editEmail.hasFocus() && !emailIsValid(binding.editEmail.text.toString()),
			binding.editEmail, binding.textFieldEmail
		)

		binding.editEmail.setOnFocusChangeListener { _, hasFocus ->
			errorMode(
				!hasFocus && !emailIsValid(binding.editEmail.text.toString()),
				binding.editEmail, binding.textFieldEmail
			)
		}

		binding.editEmail.addTextChangedListener(object : TextWatcherAdapter() {
			override fun afterTextChanged(s: Editable?) {
				super.afterTextChanged(s)
				updateStateButtons()
			}
		})

		if (paymentConfiguration!!.requireEmail) {
			binding.checkboxSendReceipt.visibility = View.GONE
			binding.textFieldEmail.visibility = View.VISIBLE
			binding.textEmailRequire.visibility = View.VISIBLE
		} else {
			binding.checkboxSendReceipt.visibility = View.VISIBLE
			if (paymentConfiguration!!.paymentData.email.isNullOrEmpty()) {
				binding.checkboxSendReceipt.checkedState = MaterialCheckBox.STATE_UNCHECKED
				binding.textFieldEmail.visibility = View.GONE
			} else {
				binding.checkboxSendReceipt.checkedState = MaterialCheckBox.STATE_CHECKED
				binding.textFieldEmail.visibility = View.VISIBLE
			}
			binding.textEmailRequire.visibility = View.GONE
		}

		binding.checkboxSendReceipt.setOnCheckedChangeListener { _, isChecked ->
			binding.textFieldEmail.isGone = !isChecked
			requireActivity().hideKeyboard()
			updateStateButtons()
		}

		updateStateButtons()

		binding.buttonPayCard.setOnClickListener {
			updateEmail()
			updateSaveCard()

			val listener = requireActivity() as? IPaymentOptionsFragment
			listener?.runCardPayment()
			dismiss()
		}

		binding.buttonGooglepay.setOnClickListener {

			updateEmail()
			updateSaveCard()

			val listener = requireActivity() as? IPaymentOptionsFragment
			if (listener?.runGooglePay() == true) {
				dismiss()
			}
		}

		binding.buttonSaveCardPopup.setOnClickListener {
			showPopupSaveCardInfo()
		}

		binding.buttonCardBeSavedPopup.setOnClickListener {
			showPopupSaveCardInfo()
		}
	}

	private fun checkSaveCardState () {

		paymentConfiguration?.paymentData?.accountId?.let { accountId ->
			if (accountId.isNotEmpty()) {
				if (paymentConfiguration?.paymentData?.jsonDataHasRecurrent() == true && sdkConfig?.terminalConfiguration?.isSaveCard == 1) {
					setSaveCardHintVisible()
				}
				if (paymentConfiguration?.paymentData?.jsonDataHasRecurrent() == true && sdkConfig?.terminalConfiguration?.isSaveCard == 2) {
					setSaveCardHintVisible()
				}
				if (paymentConfiguration?.paymentData?.jsonDataHasRecurrent() == false && sdkConfig?.terminalConfiguration?.isSaveCard == 2) {
					setSaveCardCheckBoxVisible()
				}
				if (sdkConfig?.terminalConfiguration?.isSaveCard == 3) {
					setSaveCardHintVisible()
				}
			}
		}
	}

	private fun updateSaveCard() {
		if (binding.checkboxSaveCard.visibility == View.VISIBLE) {
			sdkConfig?.saveCard = binding.checkboxSaveCard.isChecked
		}
	}

	private fun setSaveCardCheckBoxVisible() {
		binding.checkboxSaveCard.visibility = View.VISIBLE
		binding.buttonSaveCardPopup.visibility = View.VISIBLE
		binding.checkboxSaveCard.checkedState = MaterialCheckBox.STATE_UNCHECKED
	}

	private fun setSaveCardHintVisible() {
		binding.textCardBeSaved.visibility = View.VISIBLE
		binding.buttonCardBeSavedPopup.visibility = View.VISIBLE
	}

	private fun showPopupSaveCardInfo() {
		val popupView = layoutInflater.inflate(R.layout.popup_ttpsdk_save_card_info, null)

		val wid = LinearLayout.LayoutParams.WRAP_CONTENT
		val high = LinearLayout.LayoutParams.WRAP_CONTENT
		val focus= true
		val popupWindow = PopupWindow(popupView, wid, high, focus)

		val background = activity?.let { ContextCompat.getDrawable(it, R.drawable.ttpsdk_bg_popup) }
		popupView.background = background

		popupWindow.showAtLocation(view, Gravity.CENTER, 0, 0)
	}

	private fun updateEmail() {
		if (paymentConfiguration!!.requireEmail || binding.checkboxSendReceipt.isChecked) {
			paymentConfiguration?.paymentData?.email = binding.editEmail.text.toString()
		} else {
			paymentConfiguration?.paymentData?.email = ""
		}
	}

	private fun updateStateButtons() {
		if (paymentConfiguration!!.requireEmail) {
			if (isValid()) {
				enableAllButtons()
			} else {
				disableAllButtons()
			}
		} else {
			if (binding.checkboxSendReceipt.checkedState == MaterialCheckBox.STATE_CHECKED) {
				if (isValid()) {
					enableAllButtons()
				} else {
					disableAllButtons()
				}
			} else {
				enableAllButtons()
			}
		}
	}
	private fun isValid(): Boolean {

		val valid = if (paymentConfiguration!!.requireEmail) {
			emailIsValid(binding.editEmail.text.toString())
		} else {
			!binding.checkboxSendReceipt.isChecked || emailIsValid(binding.editEmail.text.toString())
		}

		return valid
	}

	private fun disableAllButtons() {
		binding.viewBlockButtons.visibility = View.VISIBLE
	}

	private fun enableAllButtons() {
		binding.viewBlockButtons.visibility = View.GONE
	}

	override fun onCancel(dialog: DialogInterface) {
		super.onCancel(dialog)
		activity?.finish()
	}
}
