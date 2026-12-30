package local.drift.vault.ui.lock

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import local.drift.vault.security.PinManager
import local.drift.vault.security.PinVerifyResult
import local.drift.vault.ui.theme.BrandHeading
import local.drift.vault.ui.theme.DriftColors
import local.drift.vault.ui.theme.OneUiShapes
import local.drift.vault.ui.theme.nothingDotGrid
import kotlin.math.roundToInt

enum class LockMode {
    UNLOCK,
    SETUP,
    CHANGE_VERIFY,
    CHANGE_NEW
}

@Composable
fun LockScreen(
    pinManager: PinManager,
    mode: LockMode,
    biometricAvailable: Boolean,
    onAuthenticated: () -> Unit,
    onTriggerBiometric: () -> Unit,
    onCancelChange: (() -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    val shake = remember { Animatable(0f) }

    var input by remember(mode) { mutableStateOf("") }
    var firstPin by remember(mode) { mutableStateOf<String?>(null) }
    var currentMode by remember(mode) { mutableStateOf(mode) }
    var selectedLength by remember { mutableIntStateOf(4) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableLongStateOf(pinManager.remainingLockoutSeconds()) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    val targetLength = when (currentMode) {
        LockMode.UNLOCK, LockMode.CHANGE_VERIFY -> pinManager.getPinLength()
        LockMode.SETUP, LockMode.CHANGE_NEW -> firstPin?.length ?: selectedLength
    }

    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger > 0) {
            for (dx in listOf(-22f, 22f, -16f, 16f, -8f, 8f, 0f)) {
                shake.animateTo(dx, tween(45))
            }
        }
    }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0L) {
            delay(1000L)
            lockoutSeconds = pinManager.remainingLockoutSeconds()
        }
    }

    // Automatically prompt biometric once when unlocking.
    LaunchedEffect(currentMode, biometricAvailable) {
        if (currentMode == LockMode.UNLOCK && biometricAvailable &&
            pinManager.isBiometricEnabled && lockoutSeconds == 0L
        ) {
            delay(250L)
            onTriggerBiometric()
        }
    }

    fun triggerError(message: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        errorText = message
        input = ""
        shakeTrigger++
    }

    fun submit(pin: String) {
        when (currentMode) {
            LockMode.UNLOCK -> {
                when (val res = pinManager.verifyPin(pin)) {
                    PinVerifyResult.Success -> {
                        errorText = null
                        onAuthenticated()
                    }
                    is PinVerifyResult.WrongPin -> {
                        triggerError("Wrong PIN • ${res.attemptsRemainingBeforeCooldown} tries before cooldown")
                    }
                    is PinVerifyResult.LockedOut -> {
                        lockoutSeconds = res.remainingSeconds
                        triggerError("Too many attempts")
                    }
                }
            }
            LockMode.CHANGE_VERIFY -> {
                when (val res = pinManager.verifyPin(pin)) {
                    PinVerifyResult.Success -> {
                        errorText = null
                        input = ""
                        firstPin = null
                        currentMode = LockMode.CHANGE_NEW
                    }
                    is PinVerifyResult.WrongPin -> {
                        triggerError("Wrong current PIN")
                    }
                    is PinVerifyResult.LockedOut -> {
                        lockoutSeconds = res.remainingSeconds
                        triggerError("Locked out for ${res.remainingSeconds}s")
                    }
                }
            }
            LockMode.SETUP, LockMode.CHANGE_NEW -> {
                val expected = firstPin
                if (expected == null) {
                    firstPin = pin
                    input = ""
                    errorText = null
                } else if (expected == pin) {
                    pinManager.setPin(pin)
                    errorText = null
                    onAuthenticated()
                } else {
                    firstPin = null
                    triggerError("PINs did not match • Try again")
                }
            }
        }
    }

    fun onDigit(d: String) {
        if (lockoutSeconds > 0L) return
        if (input.length >= 8) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        errorText = null
        val next = input + d
        input = next
        if ((currentMode == LockMode.UNLOCK || currentMode == LockMode.CHANGE_VERIFY || firstPin != null) &&
            next.length == targetLength
        ) {
            submit(next)
        } else if ((currentMode == LockMode.SETUP || currentMode == LockMode.CHANGE_NEW) &&
            firstPin == null && next.length == selectedLength
        ) {
            submit(next)
        }
    }

    val title = when (currentMode) {
        LockMode.UNLOCK -> "Drift Vault"
        LockMode.CHANGE_VERIFY -> "Enter current PIN"
        LockMode.SETUP -> if (firstPin == null) "Create your PIN" else "Confirm your PIN"
        LockMode.CHANGE_NEW -> if (firstPin == null) "Choose new PIN" else "Confirm new PIN"
    }

    val subtitle = when {
        lockoutSeconds > 0L -> "Try again in ${lockoutSeconds}s"
        errorText != null -> errorText!!
        currentMode == LockMode.UNLOCK -> "Enter your ${pinManager.getPinLength()}-digit PIN to unlock"
        currentMode == LockMode.CHANGE_VERIFY -> "Verify before setting a new PIN"
        firstPin == null -> "Locks photos, videos, and browser"
        else -> "Re-enter your PIN to confirm"
    }

    val colors = DriftColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.Black)
            .nothingDotGrid()
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // Header + Dots
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(DriftColors.AccentContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Locked",
                tint = DriftColors.Accent,
                modifier = Modifier.size(32.dp)
            )
        }

            Spacer(modifier = Modifier.height(20.dp))

            BrandHeading(
                text = title,
                fontSize = if (colors.isNothing) 28.sp else 26.sp,
                showRedDot = false
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (colors.isNothing) subtitle.uppercase() else subtitle,
                color = if (errorText != null || lockoutSeconds > 0L) colors.Danger else colors.Muted,
                fontFamily = colors.BodyFont,
                fontSize = if (colors.isNothing) 11.sp else 14.sp,
                textAlign = TextAlign.Center
            )

            if ((currentMode == LockMode.SETUP || currentMode == LockMode.CHANGE_NEW) && firstPin == null) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(4, 6).forEach { len ->
                        val active = selectedLength == len
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) DriftColors.AccentContainer else DriftColors.SurfaceElevated)
                                .border(
                                    1.dp,
                                    if (active) DriftColors.Accent.copy(alpha = 0.5f) else DriftColors.Border,
                                    RoundedCornerShape(16.dp)
                                )
                                .clickable {
                                    selectedLength = len
                                    input = ""
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "$len digits",
                                color = if (active) DriftColors.Accent else DriftColors.Muted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Animated PIN dots
            Row(
                modifier = Modifier.offset { IntOffset(shake.value.roundToInt(), 0) },
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(targetLength) { index ->
                    val filled = index < input.length
                    val dotColor by animateColorAsState(
                        targetValue = when {
                            errorText != null -> DriftColors.Danger.copy(alpha = 0.45f)
                            filled -> DriftColors.Accent
                            else -> Color.Transparent
                        },
                        label = "dotColor"
                    )
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(
                                width = 1.5.dp,
                                color = when {
                                    errorText != null -> DriftColors.Danger
                                    filled -> DriftColors.Accent
                                    else -> DriftColors.Muted.copy(alpha = 0.55f)
                                },
                                shape = CircleShape
                            )
                    )
                }
            }
        }

        // Numeric keypad
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9")
            )
            rows.forEach { rowDigits ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    rowDigits.forEach { digit ->
                        PinKey(label = digit, enabled = lockoutSeconds == 0L) {
                            onDigit(digit)
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left action: Biometric (when unlocking) or empty
                if (currentMode == LockMode.UNLOCK && biometricAvailable && pinManager.isBiometricEnabled) {
                    IconPinKey(
                        icon = Icons.Rounded.Fingerprint,
                        contentDescription = "Unlock with biometric",
                        tint = DriftColors.Accent,
                        enabled = lockoutSeconds == 0L,
                        onClick = onTriggerBiometric
                    )
                } else {
                    Spacer(modifier = Modifier.size(76.dp))
                }

                PinKey(label = "0", enabled = lockoutSeconds == 0L) {
                    onDigit("0")
                }

                // Right action: Backspace or Check
                if (input.isNotEmpty()) {
                    IconPinKey(
                        icon = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = "Backspace",
                        tint = DriftColors.Ink,
                        enabled = true,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            input = input.dropLast(1)
                        }
                    )
                } else {
                    IconPinKey(
                        icon = Icons.Rounded.Check,
                        contentDescription = "Confirm",
                        tint = DriftColors.Muted.copy(alpha = 0.3f),
                        enabled = false,
                        onClick = {}
                    )
                }
            }

            if (onCancelChange != null && (currentMode == LockMode.CHANGE_VERIFY || currentMode == LockMode.CHANGE_NEW)) {
                TextButton(onClick = onCancelChange) {
                    Text("Cancel", color = DriftColors.Muted)
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun PinKey(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = DriftColors
    Box(
        modifier = Modifier
            .size(78.dp)
            .clip(CircleShape)
            .background(colors.Surface)
            .then(
                if (colors.isNothing) {
                    Modifier.border(1.dp, colors.Border, CircleShape)
                } else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (enabled) colors.Ink else colors.Muted.copy(alpha = 0.4f),
            fontFamily = colors.DisplayFont,
            fontSize = if (colors.isNothing) 32.sp else 28.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun IconPinKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.3f),
            modifier = Modifier.size(30.dp)
        )
    }
}
