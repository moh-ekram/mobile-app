package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.IndigoPrimary
import com.example.ui.theme.LocalAppPalette
import com.example.ui.theme.PoppinsFontFamily

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun LoginScreen(
    errorMessage: String? = null,
    infoMessage: String? = null,
    isLoading: Boolean = false,
    phoneVerificationId: String? = null,
    pendingPhoneNumber: String = "",
    canDismiss: Boolean = false,
    onClearMessages: () -> Unit = {},
    onEmailLogin: (email: String, password: String, isSignUp: Boolean) -> Unit,
    onForgotPassword: (email: String) -> Unit = {},
    onRequestPhoneOtp: (activity: Activity?, phone: String) -> Unit,
    onVerifyPhoneOtp: (code: String) -> Unit,
    onResendPhoneOtp: (activity: Activity?) -> Unit = {},
    onResetPhoneStep: () -> Unit = {},
    onGoogleLogin: (activity: Activity?) -> Unit,
    onSkip: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalAppPalette.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    if (canDismiss && onBack != null) {
        BackHandler(enabled = !isLoading) {
            onBack()
        }
    }

    var authTab by remember { mutableStateOf("email") }
    var isSignUpMode by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var phone by remember(pendingPhoneNumber) { mutableStateOf(pendingPhoneNumber) }
    var otpCode by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .padding(top = 8.dp),
            horizontalArrangement = if (canDismiss && onBack != null) Arrangement.SpaceBetween else Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canDismiss && onBack != null) {
                IconButton(
                    onClick = onBack,
                    enabled = !isLoading,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("login_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.textPrimary
                    )
                }
            }
            TextButton(
                onClick = onSkip,
                enabled = !isLoading,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("skip_login_button")
            ) {
                Text(
                    text = if (canDismiss) "Continue as Guest" else "Skip",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (authTab == "email" && isSignUpMode) "Create account" else "Sign in",
                fontFamily = PoppinsFontFamily,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                letterSpacing = (-0.5).sp
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = if (authTab == "email" && isSignUpMode) {
                    "Register with email to sync progress across devices"
                } else {
                    "Use email, phone, or Google to sync your progress"
                },
                fontFamily = PoppinsFontFamily,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Normal,
                color = palette.textMuted
            )

            Spacer(modifier = Modifier.height(26.dp))

            // Method Switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                AuthMethodTab(
                    label = "Email",
                    selected = authTab == "email",
                    onClick = {
                        authTab = "email"
                        onClearMessages()
                    },
                    accentColor = IndigoPrimary,
                    mutedColor = palette.textMuted,
                    modifier = Modifier.testTag("auth_tab_email")
                )
                AuthMethodTab(
                    label = "Phone",
                    selected = authTab == "phone",
                    onClick = {
                        authTab = "phone"
                        onClearMessages()
                    },
                    accentColor = IndigoPrimary,
                    mutedColor = palette.textMuted,
                    modifier = Modifier.testTag("auth_tab_phone")
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = palette.border.copy(alpha = 0.45f)
            )

            Spacer(modifier = Modifier.height(16.dp))

            val transparentFieldColors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
                errorIndicatorColor = Color.Transparent,
                focusedTextColor = palette.textPrimary,
                unfocusedTextColor = palette.textPrimary,
                cursorColor = IndigoPrimary
            )

            if (authTab == "email") {
                Text(
                    text = "Email",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted
                )
                TextField(
                    value = email,
                    onValueChange = {
                        email = it
                        onClearMessages()
                    },
                    enabled = !isLoading,
                    placeholder = {
                        Text(
                            text = "name@example.com",
                            fontSize = 15.sp,
                            color = palette.textMuted.copy(alpha = 0.55f)
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next
                    ),
                    colors = transparentFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("user_id_input")
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = palette.border.copy(alpha = 0.6f)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Password",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textMuted
                )
                TextField(
                    value = password,
                    onValueChange = {
                        password = it
                        onClearMessages()
                    },
                    enabled = !isLoading,
                    placeholder = {
                        Text(
                            text = if (isSignUpMode) "At least 6 characters" else "Enter password",
                            fontSize = 15.sp,
                            color = palette.textMuted.copy(alpha = 0.55f)
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                tint = palette.textMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isLoading) onEmailLogin(email, password, isSignUpMode)
                        }
                    ),
                    colors = transparentFieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("password_input")
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = palette.border.copy(alpha = 0.6f)
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            isSignUpMode = !isSignUpMode
                            onClearMessages()
                        },
                        enabled = !isLoading,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toggle_signup_button")
                    ) {
                        Text(
                            text = if (isSignUpMode) "Have an account? Sign in" else "New user? Create account",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = IndigoPrimary
                        )
                    }

                    if (!isSignUpMode) {
                        TextButton(
                            onClick = { onForgotPassword(email) },
                            enabled = !isLoading,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("forgot_password_button")
                        ) {
                            Text(
                                text = "Forgot password?",
                                fontSize = 12.5.sp,
                                color = palette.textMuted
                            )
                        }
                    }
                }
            } else {
                if (phoneVerificationId == null) {
                    Text(
                        text = "Phone number",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textMuted
                    )
                    TextField(
                        value = phone,
                        onValueChange = {
                            phone = it
                            onClearMessages()
                        },
                        enabled = !isLoading,
                        placeholder = {
                            Text(
                                text = "+880 1XXX-XXXXXX",
                                fontSize = 15.sp,
                                color = palette.textMuted.copy(alpha = 0.55f)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isLoading) onRequestPhoneOtp(activity, phone)
                            }
                        ),
                        colors = transparentFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_input")
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = palette.border.copy(alpha = 0.6f)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Include country code (e.g. +8801XXXXXXXXX)",
                        fontSize = 11.5.sp,
                        color = palette.textMuted
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "OTP sent to $pendingPhoneNumber",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary
                        )
                        TextButton(
                            onClick = {
                                otpCode = ""
                                onResetPhoneStep()
                            },
                            enabled = !isLoading,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("change_phone_button")
                        ) {
                            Text("Change", fontSize = 12.5.sp, color = IndigoPrimary)
                        }
                    }

                    Text(
                        text = "6-digit verification code",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.textMuted
                    )
                    TextField(
                        value = otpCode,
                        onValueChange = {
                            otpCode = it.filter { ch -> ch.isDigit() }.take(6)
                            onClearMessages()
                        },
                        enabled = !isLoading,
                        placeholder = {
                            Text(
                                text = "123456",
                                fontSize = 15.sp,
                                color = palette.textMuted.copy(alpha = 0.55f)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!isLoading) onVerifyPhoneOtp(otpCode)
                            }
                        ),
                        colors = transparentFieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("otp_input")
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = palette.border.copy(alpha = 0.6f)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { onResendPhoneOtp(activity) },
                            enabled = !isLoading,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("resend_otp_button")
                        ) {
                            Text("Resend OTP", fontSize = 12.5.sp, color = IndigoPrimary)
                        }
                    }
                }
            }

            if (!infoMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = infoMessage,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = EmeraldSuccess,
                    modifier = Modifier.testTag("login_info_text")
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorMessage,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFDC2626),
                    modifier = Modifier.testTag("login_error_text")
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    if (authTab == "email") {
                        onEmailLogin(email, password, isSignUpMode)
                    } else if (phoneVerificationId == null) {
                        onRequestPhoneOtp(activity, phone)
                    } else {
                        onVerifyPhoneOtp(otpCode)
                    }
                },
                enabled = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag(if (authTab == "phone" && phoneVerificationId != null) "verify_otp_button" else "login_submit_button"),
                shape = RoundedCornerShape(10.dp),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp
                ),
                colors = ButtonDefaults.buttonColors(
                    containerColor = IndigoPrimary,
                    contentColor = Color.White
                )
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Please wait...",
                        fontFamily = PoppinsFontFamily,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    val btnLabel = when {
                        authTab == "email" && isSignUpMode -> "Create Account"
                        authTab == "email" -> "Sign In"
                        phoneVerificationId == null -> "Send OTP"
                        else -> "Verify & Sign In"
                    }
                    Text(
                        text = btnLabel,
                        fontFamily = PoppinsFontFamily,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    thickness = 0.5.dp,
                    color = palette.border.copy(alpha = 0.45f)
                )
                Text(
                    text = "or",
                    modifier = Modifier.padding(horizontal = 12.dp),
                    fontSize = 12.sp,
                    color = palette.textMuted
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    thickness = 0.5.dp,
                    color = palette.border.copy(alpha = 0.45f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = { onGoogleLogin(activity) },
                enabled = !isLoading,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, palette.border),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = palette.surface,
                    contentColor = palette.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("google_login_button")
            ) {
                GoogleLogoBadge(size = 18.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Continue with Google",
                    fontFamily = PoppinsFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textPrimary
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Cloud sync runs automatically when signed in. Tap Skip anytime to use offline mode.",
                fontSize = 11.5.sp,
                color = palette.textMuted,
                lineHeight = 16.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AuthMethodTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentColor: Color,
    mutedColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            fontFamily = PoppinsFontFamily,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accentColor else mutedColor,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp)
        )
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(2.dp)
                .background(if (selected) accentColor else Color.Transparent)
        )
    }
}

@Composable
internal fun GoogleLogoBadge(
    size: Dp = 18.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val strokeWidth = this.size.minDimension * 0.22f
        val inset = strokeWidth / 2f
        val arcSize = Size(this.size.width - strokeWidth, this.size.height - strokeWidth)
        val topLeft = Offset(inset, inset)

        // Google 4-color ring arcs
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -145f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 35f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -5f,
            sweepAngle = 52f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
        )
        // Crossbar of 'G'
        val y = center.y
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(center.x, y),
            end = Offset(this.size.width - inset * 0.45f, y),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Butt
        )
    }
}
