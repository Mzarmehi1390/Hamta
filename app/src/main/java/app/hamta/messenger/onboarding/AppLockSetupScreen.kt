package app.hamta.messenger.onboarding

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.hamta.messenger.R
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.HamtaElevation
import app.hamta.messenger.ui.theme.HamtaShapes
import app.hamta.messenger.ui.theme.claySurface
import app.hamta.messenger.ui.theme.extendedColors
import app.hamta.messenger.security.AppLockPreferenceManager

private enum class SetupSubStep { INTRO, SET_PIN, CONFIRM_PIN }

@Composable
fun AppLockSetupScreen(
    modifier: Modifier = Modifier,
    onComplete: () -> Unit
) {
    val context = LocalContext.current
    val activity = LocalContext.current as? FragmentActivity
    val colorScheme = MaterialTheme.colorScheme
    val extended = MaterialTheme.extendedColors

    val biometricManager = remember { BiometricManager.from(context) }
    val canUseBiometric = remember {
        biometricManager.canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    var subStep by remember { mutableStateOf(SetupSubStep.INTRO) }
    var enteredPin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }

    // Pre-fetch strings for use in non-Composable biometric callbacks
    val bioTitle = stringResource(R.string.app_lock_biometric_title)
    val bioSubtitle = stringResource(R.string.app_lock_biometric_subtitle)
    val setPinLabel = stringResource(R.string.app_lock_set_pin)
    val errMismatch = stringResource(R.string.app_lock_pin_mismatch)

    fun launchBiometric() {
        val act = activity ?: run { subStep = SetupSubStep.SET_PIN; return }
        val executor = ContextCompat.getMainExecutor(context)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                subStep = SetupSubStep.SET_PIN
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                // Includes "Set up PIN" negative button — proceed to PIN setup regardless
                subStep = SetupSubStep.SET_PIN
            }
            override fun onAuthenticationFailed() {}
        }
        val prompt = BiometricPrompt(act, executor, callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(bioTitle)
            .setSubtitle(bioSubtitle)
            .setNegativeButtonText(setPinLabel)
            .setAllowedAuthenticators(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
            .build()
        prompt.authenticate(info)
    }

    Box(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        when (subStep) {
            SetupSubStep.INTRO -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Scrollable content
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        // Header
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineLarge.copy(
                                    fontFamily = NunitoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 24.sp
                                ),
                                color = colorScheme.onBackground
                            )
                            Text(
                                text = stringResource(R.string.app_lock_protect_title),
                                fontSize = 12.sp,
                                fontFamily = NunitoFontFamily,
                                color = extended.textSecondary
                            )
                        }

                        // Lock icon
                        OnboardingBadge(
                            glyph = FaIcons.Lock,
                            tint = colorScheme.primary,
                            size = 60.dp,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )

                        // Biometric card (only if available)
                        if (canUseBiometric) {
                            OnboardingCard {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    FaIcon(
                                        glyph = FaIcons.Fingerprint,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        size = 18.dp
                                    )
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = stringResource(R.string.app_lock_biometric_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.app_lock_biometric_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = extended.textSecondary
                                        )
                                    }
                                }
                            }
                        }

                        // PIN card
                        OnboardingCard {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                FaIcon(
                                    glyph = FaIcons.Shield,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    size = 18.dp
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = stringResource(R.string.app_lock_set_pin),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.app_lock_protect_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extended.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    // Fixed bottom buttons
                    Column(
                        modifier = Modifier.padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OnboardingPrimaryButton(
                            text = stringResource(R.string.app_lock_enable),
                            icon = FaIcons.Lock,
                            onClick = {
                                if (canUseBiometric && activity != null) {
                                    launchBiometric()
                                } else {
                                    subStep = SetupSubStep.SET_PIN
                                }
                            }
                        )
                        OnboardingSecondaryButton(
                            text = stringResource(R.string.app_lock_not_now),
                            onClick = onComplete,
                            color = extended.textSecondary
                        )
                    }
                }
            }

            SetupSubStep.SET_PIN, SetupSubStep.CONFIRM_PIN -> {
                val isConfirm = subStep == SetupSubStep.CONFIRM_PIN
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontFamily = NunitoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            ),
                            color = colorScheme.onBackground
                        )
                        Text(
                            text = if (isConfirm)
                                stringResource(R.string.app_lock_confirm_pin)
                            else
                                stringResource(R.string.app_lock_set_pin),
                            fontSize = 12.sp,
                            fontFamily = NunitoFontFamily,
                            color = extended.textSecondary
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    // PIN dots (6 slots while choosing a 4–6 digit PIN, exact length on confirm)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.padding(bottom = 12.dp)
                    ) {
                        val dotCount = if (isConfirm) firstPin.length.coerceAtLeast(1) else 6
                        repeat(dotCount) { i ->
                            val filled = i < enteredPin.length
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .background(
                                        if (filled) colorScheme.primary else Color.Transparent,
                                        CircleShape
                                    )
                                    .border(
                                        1.5.dp,
                                        if (filled) colorScheme.primary
                                        else colorScheme.onBackground.copy(alpha = 0.35f),
                                        CircleShape
                                    )
                            )
                        }
                    }

                    // Error text (reserved height so dots don't jump)
                    Box(modifier = Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                        if (pinError != null) {
                            Text(
                                text = pinError!!,
                                color = colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    // "Continue" lets 4–5 digit PINs be confirmed (6 digits auto-advance)
                    Box(modifier = Modifier.height(36.dp), contentAlignment = Alignment.Center) {
                        if (!isConfirm && enteredPin.length in 4..5) {
                            TextButton(
                                onClick = {
                                    firstPin = enteredPin
                                    enteredPin = ""
                                    pinError = null
                                    subStep = SetupSubStep.CONFIRM_PIN
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.app_lock_continue),
                                    color = colorScheme.primary,
                                    fontFamily = NunitoFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    // Numpad
                    SetupNumpad(
                        onDigit = { digit ->
                            val maxLen = if (isConfirm) firstPin.length else 6
                            if (enteredPin.length < maxLen) {
                                enteredPin += digit
                                pinError = null
                                if (isConfirm && enteredPin.length == firstPin.length) {
                                    if (enteredPin == firstPin) {
                                        AppLockPreferenceManager.savePin(enteredPin)
                                        AppLockPreferenceManager.setEnabled(true)
                                        onComplete()
                                    } else {
                                        pinError = errMismatch
                                        enteredPin = ""
                                    }
                                } else if (!isConfirm && enteredPin.length == 6) {
                                    firstPin = enteredPin
                                    enteredPin = ""
                                    subStep = SetupSubStep.CONFIRM_PIN
                                }
                            }
                        },
                        onBackspace = {
                            if (enteredPin.isNotEmpty()) {
                                enteredPin = enteredPin.dropLast(1)
                                pinError = null
                            }
                        },
                        colorScheme = colorScheme
                    )

                    TextButton(
                        onClick = {
                            enteredPin = ""
                            pinError = null
                            subStep = if (isConfirm) SetupSubStep.SET_PIN else SetupSubStep.INTRO
                        },
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.cancel),
                            color = colorScheme.onBackground.copy(alpha = 0.5f),
                            fontFamily = NunitoFontFamily
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupNumpad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    colorScheme: ColorScheme
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("", "0", "⌫")
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { key ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1.6f)
                            .then(
                                if (key.isNotEmpty())
                                    Modifier
                                        .claySurface(
                                            shape = RoundedCornerShape(HamtaShapes.InputRadius),
                                            color = colorScheme.surface,
                                            elevation = HamtaElevation.Low
                                        )
                                        .clickable {
                                            if (key == "⌫") onBackspace() else onDigit(key)
                                        }
                                else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (key.isNotEmpty()) {
                            Text(
                                text = key,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Medium,
                                color = if (key == "⌫")
                                    colorScheme.onSurface.copy(alpha = 0.6f)
                                else
                                    colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
