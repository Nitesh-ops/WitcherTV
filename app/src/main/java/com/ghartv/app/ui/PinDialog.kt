package com.ghartv.app.ui

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.ghartv.app.R
import com.ghartv.app.databinding.DialogPinBinding

/**
 * Simple TV & phone friendly 4-digit PIN dialog for Parental Lock.
 */
class PinDialog(
    context: Context,
    private val isSettingNewPin: Boolean,
    private val expectedPin: String = "",
    private val onSuccess: (enteredPin: String) -> Unit
) : Dialog(context, R.style.TvDialog) {

    private lateinit var binding: DialogPinBinding

    override fun onStart() {
        super.onStart()
        val widthPx = (context.resources.displayMetrics.density * 380).toInt()
            .coerceAtMost((context.resources.displayMetrics.widthPixels * 0.90f).toInt())
        window?.setLayout(widthPx, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        binding = DialogPinBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.tvPinTitle.setText(
            if (isSettingNewPin) R.string.pin_set_title else R.string.pin_enter_title
        )
        binding.tvPinSubtitle.setText(
            if (isSettingNewPin) R.string.pin_set_hint else R.string.pin_enter_hint
        )

        val darkColor = ContextCompat.getColor(context, R.color.text_dark)
        val whiteColor = ContextCompat.getColor(context, R.color.text_primary)
        listOf(binding.btnPinCancel, binding.btnPinConfirm).forEach { btn ->
            btn.setOnFocusChangeListener { _, hasFocus ->
                btn.setTextColor(if (hasFocus) darkColor else whiteColor)
            }
        }

        binding.btnPinCancel.setOnClickListener {
            hideKeyboard()
            dismiss()
        }
        binding.btnPinConfirm.setOnClickListener {
            val entered = binding.etPinInput.text?.toString()?.trim().orEmpty()
            if (entered.length != 4 || !entered.all { it.isDigit() }) {
                binding.tvPinError.setText(R.string.pin_error_length)
                binding.tvPinError.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (!isSettingNewPin && entered != expectedPin) {
                binding.tvPinError.setText(R.string.pin_error_wrong)
                binding.tvPinError.visibility = View.VISIBLE
                binding.etPinInput.setText("")
                return@setOnClickListener
            }
            hideKeyboard()
            onSuccess(entered)
            dismiss()
        }

        binding.etPinInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_GO ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                binding.btnPinConfirm.performClick()
                true
            } else {
                false
            }
        }

        setOnDismissListener { hideKeyboard() }
        binding.etPinInput.requestFocus()
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etPinInput.windowToken, 0)
    }
}
