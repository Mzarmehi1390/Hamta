package com.roman.zemzeme.ui

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.roman.zemzeme.R
import com.roman.zemzeme.security.AppLockManager
import com.roman.zemzeme.security.AppLockPreferenceManager
import com.roman.zemzeme.ui.theme.ClayIconButton
import com.roman.zemzeme.ui.theme.FaIcon
import com.roman.zemzeme.ui.theme.FaIcons
import com.roman.zemzeme.ui.theme.ZemzemeElevation
import com.roman.zemzeme.ui.theme.claySurface
import com.roman.zemzeme.ui.theme.motionMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val MAX_ATTEMPTS = AppLockPreferenceManager.MAX_PIN_ATTEMPTS
private const val WARNING_ATTEMPTS = 3

@Composable
fun AppLockScreen(
    activity: FragmentActivity,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.background.red + colorScheme.background.green + colorScheme.background.blue < 1.5f

    val pinLength = remember { AppLockPreferenceManager.getPinLength() }
    var enteredPin by remember { mutableStateOf("") }
    var wrongAttempts by remember { mutableIntStateOf(AppLockPreferenceManager.getFailedPinAttempts()) }
    var showPinError by remember { mutableStateOf(false) }
    var errorNonce by remember { mutableIntStateOf(0) }
    var verifying by remember { mutableStateOf(false) }
    var cooldownEndTime by remember {
        mutableLongStateOf(System.currentTimeMillis() + AppLockPreferenceManager.getRemainingLockoutMs())
    }
    var remainingCooldown by remember {
        mutableIntStateOf(((AppLockPreferenceManager.getRemainingLockoutMs() + 999) / 1000).toInt())
    }
    var showPinFallback by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val shake = remember { Animatable(0f) }
    val lockIconScale = remember { Animatable(0.82f) }

    LaunchedEffect(Unit) {
        lockIconScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow)
        )
    }

    LaunchedEffect(errorNonce) {
        if (errorNonce > 0) {
            shake.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 360
                    0f at 0
                    -12f at 60
                    12f at 120
                    -8f at 180
                    8f at 240
                    0f at 300
                }
            )
        }
    }

    val biometricManager = remember { BiometricManager.from(context) }
    val canUseBiometric = remember {
        biometricManager.canAuthenticate(BIOMETRIC_STRONG or BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    // Cooldown countdown timer (persisted, so it survives restarts)
    LaunchedEffect(cooldownEndTime) {
        if (cooldownEndTime > 0) {
            while (System.currentTimeMillis() < cooldownEndTime) {
                remainingCooldown =
                    ((cooldownEndTime - System.currentTimeMillis()) / 1000).toInt() + 1
                delay(500)
            }
            remainingCooldown = 0
            cooldownEndTime = 0
            enteredPin = ""
            wrongAttempts = 0
            showPinError = false
        }
    }

    fun launchBiometric() {
        if (!canUseBiometric) {
            showPinFallback = true
            return
        }
        val executor = ContextCompat.getMainExecutor(context)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                AppLockManager.unlock()
                onUnlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                showPinFallback = true
            }

            override fun onAuthenticationFailed() {
                // Fingerprint not recognized; keep biometric prompt open
            }
        }
        val prompt = BiometricPrompt(activity, executor, callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(context.getString(R.string.app_lock_biometric_title))
            .setNegativeButtonText(context.getString(R.string.app_lock_use_pin))
            .setAllowedAuthenticators(BIOMETRIC_STRONG or BIOMETRIC_WEAK)
            .build()
        prompt.authenticate(info)
    }

    // Auto-fire biometric on first composition
    LaunchedEffect(Unit) {
        if (canUseBiometric) {
            launchBiometric()
        } else {
            showPinFallback = true
        }
    }

    // Auto-submit when PIN reaches required length.
    // On a wrong PIN the dots are cleared immediately so the user can retry right
    // away; the error state never blocks the numpad.
    LaunchedEffect(enteredPin) {
        if (enteredPin.length == pinLength && remainingCooldown == 0 && !verifying) {
            verifying = true
            val pinToCheck = enteredPin
            val isCorrect = withContext(Dispatchers.Default) {
                AppLockPreferenceManager.verifyPin(pinToCheck)
            }
            verifying = false
            if (isCorrect) {
                AppLockManager.unlock()
                onUnlocked()
            } else {
                val lockoutMs = AppLockPreferenceManager.recordFailedPin()
                wrongAttempts = AppLockPreferenceManager.getFailedPinAttempts()
                enteredPin = ""
                showPinError = true
                errorNonce++
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (lockoutMs > 0L) {
                    wrongAttempts = 0
                    cooldownEndTime = System.currentTimeMillis() + lockoutMs
                    remainingCooldown = (lockoutMs / 1000).toInt().coerceAtLeast(1)
                } else {
                    val nonceAtFailure = errorNonce
                    scope.launch {
                        delay(1800)
                        if (errorNonce == nonceAtFailure) showPinError = false
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        scaleX = lockIconScale.value
                        scaleY = lockIconScale.value
                    }
                    .claySurface(
                        shape = CircleShape,
                        color = colorScheme.surface,
                        elevation = ZemzemeElevation.High
                    ),
                contentAlignment = Alignment.Center
            ) {
                FaIcon(
                    glyph = FaIcons.Lock,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    size = 38.dp
                )
            }

            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colorScheme.onBackground
            )

            when {
                remainingCooldown > 0 -> {
                    Text(
                        text = stringResource(R.string.app_lock_cooldown, remainingCooldown),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFF3B30)
                    )
                }

                showPinFallback -> {
                    // PIN dot indicators
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.graphicsLayer { translationX = shake.value }
                    ) {
                        repeat(pinLength) { i ->
                            val filled = i < enteredPin.length
                            val dotColor by animateColorAsState(
                                targetValue = when {
                                    showPinError -> Color(0xFFFF3B30)
                                    filled -> colorScheme.primary
                                    else -> colorScheme.onBackground.copy(alpha = 0.25f)
                                },
                                animationSpec = tween(durationMillis = motionMillis(180)),
                                label = "pinDotColor"
                            )
                            val dotScale by animateFloatAsState(
                                targetValue = if (filled) 1f else 0.82f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "pinDotScale"
                            )
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .graphicsLayer {
                                        scaleX = dotScale
                                        scaleY = dotScale
                                    }
                                    .background(dotColor, CircleShape)
                            )
                        }
                    }

                    if (showPinError && wrongAttempts > 0) {
                        Text(
                            text = if (wrongAttempts >= WARNING_ATTEMPTS)
                                stringResource(
                                    R.string.app_lock_too_many_attempts,
                                    MAX_ATTEMPTS - wrongAttempts
                                )
                            else
                                stringResource(R.string.app_lock_wrong_pin),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFF3B30)
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.app_lock_enter_pin),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onBackground.copy(alpha = 0.6f)
                        )
                    }
                }

                else -> {
                    // Biometric waiting state
                    FaIcon(
                        glyph = FaIcons.Fingerprint,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        size = 60.dp
                    )
                    Text(
                        text = stringResource(R.string.app_lock_biometric_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                }
            }

            // PIN numpad — visible in PIN fallback mode when not in cooldown
            if (showPinFallback && remainingCooldown == 0) {
                PinNumpad(
                    onDigit = { digit ->
                        if (enteredPin.length < pinLength && !verifying) {
                            if (showPinError) showPinError = false
                            enteredPin += digit
                        }
                    },
                    onBackspace = {
                        if (enteredPin.isNotEmpty() && !verifying) {
                            enteredPin = enteredPin.dropLast(1)
                        }
                    },
                    isDark = isDark
                )

                // Retry biometric button
                if (canUseBiometric) {
                    TextButton(onClick = { launchBiometric() }) {
                        FaIcon(
                            glyph = FaIcons.Fingerprint,
                            contentDescription = null,
                            size = 16.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.app_lock_biometric_title),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // "Use PIN" shortcut shown when biometric prompt is active
            if (!showPinFallback && remainingCooldown == 0) {
                TextButton(onClick = { showPinFallback = true }) {
                    Text(
                        text = stringResource(R.string.app_lock_use_pin),
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun PinNumpad(
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    isDark: Boolean
) {
    val colorScheme = MaterialTheme.colorScheme
    val buttonColor = colorScheme.surface
    val textColor = colorScheme.onSurface

    @Composable
    fun NumKey(label: String, onClick: () -> Unit) {
        ClayIconButton(
            onClick = onClick,
            size = 72.dp,
            shape = CircleShape,
            containerColor = buttonColor
        ) {
            Text(
                text = label,
                fontSize = 22.sp,
                fontWeight = FontWeight.Medium,
                color = textColor
            )
        }
    }

    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("", "0", "back")
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { label ->
                    when (label) {
                        "" -> Spacer(modifier = Modifier.size(72.dp))
                        "back" -> Surface(
                            modifier = Modifier.size(72.dp),
                            shape = CircleShape,
                            color = Color.Transparent,
                            onClick = onBackspace
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                FaIcon(
                                    glyph = FaIcons.DeleteLeft,
                                    contentDescription = stringResource(R.string.cd_backspace),
                                    tint = textColor.copy(alpha = 0.7f),
                                    size = 24.dp
                                )
                            }
                        }
                        else -> NumKey(label) { onDigit(label) }
                    }
                }
            }
        }
    }
}
