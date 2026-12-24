package com.nextgentool.nudgy.auth

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.components.NudgyLogoMark
import com.nextgentool.nudgy.ui.screens.PRIVACY_POLICY_URL
import com.nextgentool.nudgy.ui.screens.PrivacyPolicyScreen
import com.nextgentool.nudgy.ui.screens.TERMS_OF_SERVICE_URL
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyDeleteBorder
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyErrorContainer
import com.nextgentool.nudgy.ui.theme.NudgyInk
import com.nextgentool.nudgy.ui.components.NudgyIcons
import kotlinx.coroutines.CoroutineScope

/**
 * SignInScreen — Design fix 10: the prototype sign-in is ONE centred
 * column (scr-signin), not a hero + bottom sheet. Logo mark +
 * "Welcome to Nudgy" + sub-copy, then the two buttons, the guest
 * footnote, and the Terms line: "Terms of Service" opens the
 * hosted terms page in the browser, "Privacy Policy" opens the
 * in-app Privacy screen as a local overlay (this screen lives
 * outside the NavHost, so there is no route to navigate to). No mascot, no floating chips (Sprint 7 spec §3.1),
 * no entrance animation — the prototype is static.
 * Copy uses planner framing only — Nudgy is a daily planner.
 * All copy lives in strings.xml (EN + bn), never hardcoded.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignInScreen(
    authManager: AuthManager,
    scope: CoroutineScope,
    isLoading: Boolean,
    errorMessage: String?,
    onSignInSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val snackbarHostState = remember { SnackbarHostState() }
    var showPrivacy by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            snackbarHostState.showSnackbar(errorMessage)
            authManager.clearError()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NudgyCanvas)
    ) {
        if (showPrivacy) {
            PrivacyPolicyScreen(
                onBackClick = { showPrivacy = false },
                onWebClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
                    )
                }
            )
        } else {
            // PR-B (item 7): prototype P:81 — centred as one group,
            // pad 28 top / 36 bottom, no large empty bottom.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(
                        start = NudgyTokens.screenPadding,
                        end = NudgyTokens.screenPadding,
                        top = 28.dp,
                        bottom = 36.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // ---------- HERO ----------
                // PR-B: prototype 72px logo box restored, mark
                // centred (drawn size stays Batch 8a D1 49x21).
                Box(
                    modifier = Modifier.size(72.dp),
                    contentAlignment = Alignment.Center
                ) {
                    NudgyLogoMark(width = 49.dp, height = 21.dp)
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.signin_title),
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = 26.sp
                    ),
                    color = NudgyCharcoal,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.signin_subtitle),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 13.5.sp),
                    color = NudgyMuted,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(30.dp))

                // ---------- ERROR BANNER (above the buttons) ----------
                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = NudgyErrorContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, NudgyDeleteBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = NudgyIcons.Info,
                                contentDescription = "Error",
                                tint = NudgyError,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyError,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Google Sign-In Button (official light style, prototype .gbtn)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .border(1.5.dp, NudgyCardBorder, RoundedCornerShape(100.dp))
                        .clickable(
                            enabled = !isLoading && activity != null,
                            role = Role.Button
                        ) {
                            if (activity != null) {
                                authManager.signInWithGoogle(
                                    activity = activity,
                                    scope = scope,
                                    onSuccess = onSignInSuccess
                                )
                            }
                        },
                    color = NudgyCard,
                    shape = RoundedCornerShape(100.dp),
                    shadowElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = NudgyPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.signin_signing_in),
                                style = MaterialTheme.typography.titleMedium,
                                color = NudgyCharcoal
                            )
                        } else {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_google_logo),
                                contentDescription = "Google Logo",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.signin_continue_google),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 15.sp
                                ),
                                color = NudgyCharcoal
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Guest entry — prototype SI-3: a teal-soft button
                // with teal-dark text (52dp), not an outlined coral
                // button. The soft button keeps the same tap target
                // and the same "Continue as guest" label.
                Button(
                    onClick = {
                        authManager.continueAsGuest()
                        onSignInSuccess()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.nudgy_teal_soft),
                        contentColor = colorResource(R.color.nudgy_teal_dark)
                    )
                ) {
                    Icon(
                        imageVector = NudgyIcons.Person,
                        contentDescription = null,
                        tint = colorResource(R.color.nudgy_teal_dark),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.signin_continue_guest),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp
                        )
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = stringResource(R.string.signin_guest_note),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = NudgyMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                // Terms line: "Terms of Service" opens the hosted
                // terms page in the browser (same ACTION_VIEW
                // pattern as the privacy web link); "Privacy
                // Policy" opens the in-app Privacy screen overlay
                // above. Both links teal. FlowRow, not Row, so the
                // line wraps cleanly on narrow screens / large
                // fonts instead of clipping. The gaps between the
                // pieces are explicit Spacers: edge spaces inside
                // string resources are stripped by aapt, so the
                // copy must not rely on them (EN + bn alike).
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = stringResource(R.string.signin_terms_prefix),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = NudgyMuted
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.signin_terms_of_service),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = NudgyPrimary,
                        modifier = Modifier
                            .testTag("signin_terms_link")
                            .clickable(role = Role.Button) {
                                // No browser installed/enabled must
                                // not crash sign-in.
                                try {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse(TERMS_OF_SERVICE_URL)
                                        )
                                    )
                                } catch (e: android.content.ActivityNotFoundException) {
                                    // Stay on sign-in; nothing else to do.
                                }
                            }
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.signin_terms_and),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = NudgyMuted
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.signin_privacy_policy),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = NudgyPrimary,
                        modifier = Modifier
                            .testTag("signin_privacy_link")
                            .clickable(role = Role.Button) { showPrivacy = true }
                    )
                    Text(
                        text = stringResource(R.string.signin_terms_suffix),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = NudgyMuted
                    )
                }
            }
        }

        // Phase 3 (issue 3) — the sign-in snackbar is white bg +
        // black text, like every toast in the app (the M3 default
        // is a dark inverseSurface bar with white text).
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
            snackbar = { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Color.White,
                    contentColor = NudgyInk
                )
            }
        )
    }
}
