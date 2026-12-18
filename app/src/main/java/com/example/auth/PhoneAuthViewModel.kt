package com.example.auth

import android.app.Activity
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private const val TAG = "PhoneAuthViewModel"
private const val RESEND_TIMEOUT_SECONDS = 60

enum class PhoneAuthStep {
    ENTER_PHONE,
    ENTER_OTP
}

data class PhoneAuthUiState(
    val step: PhoneAuthStep = PhoneAuthStep.ENTER_PHONE,
    val countryCode: String = "+91",
    val phoneNumber: String = "",
    val otpCode: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
    val verificationId: String? = null,
    val resendSecondsLeft: Int = 0,
    val currentUserPhone: String? = null,
    val isSignedIn: Boolean = false
)

class PhoneAuthViewModel : ViewModel() {
    private val auth: FirebaseAuth? by lazy {
        runCatching { FirebaseAuth.getInstance() }.getOrElse {
            Log.e(TAG, "Failed to get FirebaseAuth instance", it)
            null
        }
    }

    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var countdownJob: Job? = null

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        _uiState.value = _uiState.value.copy(
            isSignedIn = user != null,
            currentUserPhone = user?.phoneNumber
        )
    }

    private val _uiState = MutableStateFlow(
        PhoneAuthUiState(
            isSignedIn = auth?.currentUser != null,
            currentUserPhone = auth?.currentUser?.phoneNumber
        )
    )
    val uiState: StateFlow<PhoneAuthUiState> = _uiState.asStateFlow()

    init {
        auth?.addAuthStateListener(authStateListener)
    }

    override fun onCleared() {
        super.onCleared()
        auth?.removeAuthStateListener(authStateListener)
        countdownJob?.cancel()
    }

    fun updateCountryCode(code: String) {
        val cleaned = if (code.startsWith("+")) code else "+$code"
        if (cleaned.length <= 5 && cleaned.drop(1).all { it.isDigit() }) {
            _uiState.value = _uiState.value.copy(
                countryCode = cleaned,
                errorMessage = null
            )
        }
    }

    fun updatePhoneNumber(number: String) {
        val digits = number.filter { it.isDigit() }.take(15)
        _uiState.value = _uiState.value.copy(
            phoneNumber = digits,
            errorMessage = null
        )
    }

    fun updateOtpCode(code: String) {
        val digits = code.filter { it.isDigit() }.take(6)
        _uiState.value = _uiState.value.copy(
            otpCode = digits,
            errorMessage = null
        )
    }

    fun changePhoneNumber() {
        countdownJob?.cancel()
        _uiState.value = _uiState.value.copy(
            step = PhoneAuthStep.ENTER_PHONE,
            otpCode = "",
            errorMessage = null,
            infoMessage = null,
            resendSecondsLeft = 0
        )
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    fun sendOtp(activity: Activity, isResend: Boolean = false) {
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            _uiState.value = _uiState.value.copy(
                errorMessage = "Firebase Auth is unavailable. Check google-services.json configuration."
            )
            return
        }

        val state = _uiState.value
        val fullNumber = "${state.countryCode}${state.phoneNumber}"
        if (state.phoneNumber.length < 7) {
            _uiState.value = state.copy(errorMessage = "Enter a valid phone number.")
            return
        }

        _uiState.value = state.copy(
            isLoading = true,
            errorMessage = null,
            infoMessage = if (isResend) "Sending a new OTP…" else "Requesting SMS code…"
        )

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                Log.d(TAG, "Phone verification auto-completed")
                signInWithCredential(credential)
            }

            override fun onVerificationFailed(e: FirebaseException) {
                Log.e(TAG, "Phone verification failed", e)
                val friendlyError = when {
                    e is FirebaseAuthInvalidCredentialsException ->
                        "Invalid phone number format. Include your country code (for example +91 or +1)."
                    e is FirebaseTooManyRequestsException ->
                        "SMS quota exceeded or too many attempts. Please wait and try again."
                    e is FirebaseAuthException && (
                        e.errorCode.equals("ERROR_OPERATION_NOT_ALLOWED", ignoreCase = true) ||
                            e.message.orEmpty().contains("not enabled", ignoreCase = true)
                        ) ->
                        "Phone sign-in isn't enabled yet in Firebase Console. Open Authentication → Sign-in method → Phone to enable it."
                    e is FirebaseAuthException && e.errorCode.equals("ERROR_APP_NOT_AUTHORIZED", ignoreCase = true) ->
                        "This app's SHA-1/SHA-256 fingerprint isn't authorized for Phone Auth in Firebase Console."
                    else -> e.localizedMessage ?: "Verification failed. Please try again."
                }
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    infoMessage = null,
                    errorMessage = friendlyError
                )
            }

            override fun onCodeSent(
                verificationId: String,
                token: PhoneAuthProvider.ForceResendingToken
            ) {
                Log.d(TAG, "SMS OTP sent successfully")
                resendToken = token
                _uiState.value = _uiState.value.copy(
                    step = PhoneAuthStep.ENTER_OTP,
                    verificationId = verificationId,
                    isLoading = false,
                    errorMessage = null,
                    infoMessage = "6-digit code sent to $fullNumber"
                )
                startResendCountdown()
            }
        }

        val optionsBuilder = PhoneAuthOptions.newBuilder(firebaseAuth)
            .setPhoneNumber(fullNumber)
            .setTimeout(RESEND_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)

        if (isResend && resendToken != null) {
            optionsBuilder.setForceResendingToken(resendToken!!)
        }

        try {
            PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
        } catch (e: Exception) {
            Log.e(TAG, "Exception starting verifyPhoneNumber", e)
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                infoMessage = null,
                errorMessage = e.localizedMessage ?: "Unable to start phone verification."
            )
        }
    }

    fun verifyOtp() {
        val state = _uiState.value
        val verificationId = state.verificationId
        if (verificationId.isNullOrBlank()) {
            _uiState.value = state.copy(errorMessage = "Please request an OTP code first.")
            return
        }
        if (state.otpCode.length != 6) {
            _uiState.value = state.copy(errorMessage = "Enter the 6-digit verification code.")
            return
        }

        _uiState.value = state.copy(
            isLoading = true,
            errorMessage = null,
            infoMessage = "Verifying code…"
        )
        val credential = PhoneAuthProvider.getCredential(verificationId, state.otpCode)
        signInWithCredential(credential)
    }

    private fun signInWithCredential(credential: PhoneAuthCredential) {
        val firebaseAuth = auth ?: return
        firebaseAuth.signInWithCredential(credential)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val user: FirebaseUser? = task.result?.user
                    countdownJob?.cancel()
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        isSignedIn = true,
                        currentUserPhone = user?.phoneNumber,
                        errorMessage = null,
                        infoMessage = "Signed in as ${user?.phoneNumber.orEmpty()}"
                    )
                } else {
                    Log.e(TAG, "signInWithCredential failed", task.exception)
                    val ex = task.exception
                    val message = if (ex is FirebaseAuthInvalidCredentialsException) {
                        "Incorrect verification code. Please check the SMS and try again."
                    } else {
                        ex?.localizedMessage ?: "Sign-in failed. Please try again."
                    }
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        infoMessage = null,
                        errorMessage = message
                    )
                }
            }
    }

    fun signOut() {
        countdownJob?.cancel()
        auth?.signOut()
        resendToken = null
        _uiState.value = PhoneAuthUiState(
            step = PhoneAuthStep.ENTER_PHONE,
            countryCode = _uiState.value.countryCode
        )
    }

    private fun startResendCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (remaining in RESEND_TIMEOUT_SECONDS downTo 0) {
                _uiState.value = _uiState.value.copy(resendSecondsLeft = remaining)
                if (remaining > 0) delay(1_000L)
            }
        }
    }
}
