package com.nextgentool.nudgy.ui.navigation

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ads.CompletionSource
import com.nextgentool.nudgy.ads.InterstitialTrigger
import com.nextgentool.nudgy.MainActivity
import com.nextgentool.nudgy.domain.startOfDayMillis
import com.nextgentool.nudgy.intent.IncomingIntent
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.AppLockPrompt
import com.nextgentool.nudgy.settings.DataExporter
import com.nextgentool.nudgy.settings.DataRestorer
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.screens.CalendarScreen
import com.nextgentool.nudgy.ui.screens.ChatScreen
import com.nextgentool.nudgy.ui.screens.FocusScreen
import com.nextgentool.nudgy.ui.screens.GroupsScreen
import com.nextgentool.nudgy.ui.screens.groupErrorStringRes
import com.nextgentool.nudgy.ui.screens.HELP_FEEDBACK_EMAIL
import com.nextgentool.nudgy.ui.screens.OnboardingScreen
import com.nextgentool.nudgy.ui.screens.PRIVACY_POLICY_URL
import com.nextgentool.nudgy.ui.screens.PlanScreen
import com.nextgentool.nudgy.ui.screens.PrivacyPolicyScreen
import com.nextgentool.nudgy.ui.screens.SearchScreen
import com.nextgentool.nudgy.ui.screens.SettingsShell
import com.nextgentool.nudgy.ui.screens.StatsScreen
import com.nextgentool.nudgy.ui.screens.TasksScreen
import com.nextgentool.nudgy.ui.screens.TemplatesScreen
import com.nextgentool.nudgy.ui.screens.TodayScreen
import com.nextgentool.nudgy.ui.screens.WeeklyReviewScreen
import com.nextgentool.nudgy.ui.screens.WidgetScreen
import com.nextgentool.nudgy.ui.sheets.CreateTaskSheet
import com.nextgentool.nudgy.ui.sheets.QuickChatSheet
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyIsDarkTheme
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTealBright
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyTealContainerDark
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.CalendarViewModel
import com.nextgentool.nudgy.ui.viewmodel.ChatViewModel
import com.nextgentool.nudgy.ui.viewmodel.GroupTaskError
import com.nextgentool.nudgy.ui.viewmodel.GroupsViewModel
import com.nextgentool.nudgy.ui.viewmodel.HabitViewModel
import com.nextgentool.nudgy.ui.viewmodel.QuickAddViewModel
import com.nextgentool.nudgy.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nextgentool.nudgy.ui.viewmodel.ShareIntentViewModel
import com.nextgentool.nudgy.ui.components.CoachMarkTourOverlay
import com.nextgentool.nudgy.ui.components.CoachTourStep
import com.nextgentool.nudgy.ui.components.NudgyToast
import com.nextgentool.nudgy.ui.components.NudgyToastHost
import com.nextgentool.nudgy.ui.components.NudgyTopBar
import com.nextgentool.nudgy.ui.components.NudgyIcons

/**
 * Sprint 0 — NavHost + bottom navigation for the scratch rebuild (v2).
 * Sprint 1-0 made this the app root: MainActivity only calls
 * NudgyApp(). NudgyApp() also owns the theme (NudgyTheme, system
 * dark/light) so MainActivity stays a one-line root.
 *
 * Bottom nav (locked): Today | Calendar | centre Quick Chat (+) |
 * Groups | Settings. The centre button IS the chat: it opens the
 * compact Quick Chat sheet (Sprint 3-1); the first message sent
 * there, or the expand button, moves to the full-screen chat
 * destination. The sheet and the full chat share one Activity-scoped
 * ChatViewModel (owned by NudgyApp), so history survives leaving and
 * re-entering the sheet.
 *
 * Today is a nested graph ("today_graph"): TodayScreen + the Plan
 * route ("today/plan"). Back from Plan returns to Today.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NudgyApp(
    // Sprint 6-0 — the live theme mode ("system" | "light" |
    // "dark"), collected from the SettingsPreferences flow by
    // MainActivity. Default "system" keeps older call sites on the
    // previous behaviour (follow the system); the store is the only
    // writer, so this value is never stale.
    themeMode: String = SettingsPreferences.THEME_SYSTEM,
    // Sprint 5-3 — a pending group-notification tap: MainActivity
    // feeds the notified group id (from the poll worker's launch
    // intent); the Groups destination opens that group's detail and
    // consumes the id. Null in every other flow.
    openGroupId: String? = null,
    onOpenGroupIdConsumed: () -> Unit = {},
    // Sprint 6-5 (step 3b) — a pending widget "+" tap: MainActivity
    // feeds the one-shot flag (from the widget's launch action); the
    // app navigates to Today and the quick-add field focuses there,
    // then the Today destination consumes the flag. False in every
    // other flow.
    openQuickAdd: Boolean = false,
    onOpenQuickAddConsumed: () -> Unit = {},
    // Sprint 6-5 (step 3d) — a pending widget agenda-row tap:
    // MainActivity feeds the tapped task id (from the row's launch
    // action); the app navigates to Tasks and the detail sheet
    // opens there, then the Tasks destination consumes the id —
    // the same 2e deep-link path the search tap uses. Null in
    // every other flow.
    openTaskId: String? = null,
    onOpenTaskIdConsumed: () -> Unit = {},
    // Ads placement — the interstitial trigger (Hilt singleton via
    // MainActivity). Null in previews/tests: no collector, no ads.
    interstitialTrigger: InterstitialTrigger? = null,
    // Coach-mark tour (spec §2): pending only for new installs
    // (MainActivity/SettingsPreferences own the flag). Defaults
    // keep previews/tests tour-free.
    hasSeenCoachTour: Boolean = true,
    onCoachTourFinished: () -> Unit = {},
    onCoachTourReplay: () -> Unit = {},
    // Hoisted to MainActivity (above the app-lock gate) so a
    // lock/unlock cycle mid-tour keeps the step instead of
    // restarting at Quick Add.
    coachStepOrdinal: Int = 0,
    onCoachStepChange: (Int) -> Unit = {},
    // Top-bar status pill honesty: a guest's data never leaves the
    // device, so the pill must not read as synced/online. MainActivity
    // feeds the live auth state; default false keeps previews/tests
    // on the signed-in rendering.
    isGuest: Boolean = false
) {
    val navController = rememberNavController()
    // Sprint 2-3 — share-to-task (Feature 12): the Activity-scoped
    // view model (the Activity is the ViewModelStoreOwner at this
    // root, so this is the SAME instance MainActivity feeds intents
    // into). The sheet renders over whatever tab the user was on —
    // the share flow is route-independent.
    val shareViewModel: ShareIntentViewModel = hiltViewModel()
    val pendingShare by shareViewModel.pendingShare.collectAsState()
    // Sprint 2-4 — date links + create-event intents: they open the
    // Calendar, so a pending one navigates there first (singleTop —
    // a no-op when already on Calendar); the Calendar destination
    // acts on the link and consumes it.
    val pendingDateLink by shareViewModel.pendingDateLink.collectAsState()
    val pendingInsertEvent by shareViewModel.pendingInsertEvent.collectAsState()
    LaunchedEffect(pendingDateLink, pendingInsertEvent) {
        if (pendingDateLink != null || pendingInsertEvent != null) {
            navigateTo(navController, NudgyRoute.Calendar)
        }
    }
    // Sprint 5-3 — a group-notification tap navigates to the Groups
    // tab first (singleTop — a no-op when already on Groups); the
    // Groups destination acts on the id and consumes it.
    LaunchedEffect(openGroupId) {
        if (openGroupId != null) {
            navigateTo(navController, NudgyRoute.Groups)
        }
    }
    // Sprint 6-5 (step 3b) — a widget "+" tap navigates to the Today
    // tab first (singleTop — a no-op when already on Today); the
    // Today destination focuses the quick-add field and consumes it.
    LaunchedEffect(openQuickAdd) {
        if (openQuickAdd) {
            navigateTo(navController, NudgyRoute.Today)
        }
    }
    // Sprint 6-5 (step 3d) — a widget agenda-row tap navigates to
    // the Tasks screen first (singleTop — a no-op when already on
    // Tasks); the Tasks destination opens the detail sheet and
    // consumes the id. Same pattern as the group and "+" effects
    // above, and the same 2e deep-link path the search tap uses.
    LaunchedEffect(openTaskId) {
        if (openTaskId != null) {
            navigateTo(navController, NudgyRoute.Tasks)
        }
    }
    // Ads placement — interstitial show collector. The trigger
    // decides on a task completion; here the show waits ~900 ms so
    // the completion feedback (checkbox + list reflow) settles
    // first, then re-checks the activity is resumed and not
    // finishing. Backgrounded/finishing in that window drops the
    // show (counter kept, next completion retries) — never show on
    // return-to-app, that reads as a launch ad.
    val adsActivity = LocalContext.current as? Activity
    LaunchedEffect(interstitialTrigger, adsActivity) {
        val trigger = interstitialTrigger ?: return@LaunchedEffect
        trigger.showEvents.collect {
            delay(900)
            val activity = adsActivity
            val resumed = activity != null && !activity.isFinishing &&
                !activity.isDestroyed &&
                (activity as? androidx.lifecycle.LifecycleOwner)
                    ?.lifecycle?.currentState ==
                androidx.lifecycle.Lifecycle.State.RESUMED
            if (resumed && activity != null) {
                trigger.attemptShow(activity)
            } else {
                trigger.onShowDropped()
            }
        }
    }
    // Sprint 6-0 — the theme is resolved here from the live mode
    // (v1's rule: "light" never dark, "dark" always dark, anything
    // else follows the system). Before this, NudgyTheme was called
    // with no argument, so the app was system-only even though the
    // dark tokens were complete.
    NudgyTheme(darkTheme = SettingsPreferences.resolveDarkTheme(themeMode, isSystemInDarkTheme())) {
        // Sprint 3-1 — the ChatViewModel is Activity-scoped (same
        // instance the Chat route uses): the Quick Chat sheet and the
        // full chat share it, so history survives leaving and
        // re-entering the sheet. Same precedent as ShareIntentViewModel
        // above (the Activity is the ViewModelStoreOwner at this root).
        val chatViewModel: ChatViewModel = hiltViewModel()
        // Batch 4 PR-2 — the QuickAddViewModel is Activity-scoped
        // the same way (spec §7): Today and Tasks render the one
        // state, so a running turn/card survives switching
        // screens. The engine inside it is the DI singleton Chat
        // uses — never a second engine.
        val quickAddViewModel: QuickAddViewModel = hiltViewModel()
        var quickChatOpen by rememberSaveable { mutableStateOf(false) }
        // Batch 3 PR-4 — hoisted from NudgyNavHost so the Quick
        // Chat sheet host (here) and the destinations (there) share
        // the one open-task deep-link state.
        val searchOpenTaskIdState =
            rememberSaveable { mutableStateOf<String?>(null) }
        var searchOpenTaskId by searchOpenTaskIdState
        // Device findings 2026-12-13 (item 2): tapping the Groups
        // tab while already in Groups resets its internal detail
        // (selectedGroup / selectedSharedList live in GroupsScreen,
        // not on the nav stack) — the counter is the signal.
        var groupsResetSignal by rememberSaveable { mutableStateOf(0) }
        // Sprint 6-3 — the tutorial re-view (spec §6): the Settings
        // row opens the same OnboardingScreen over the whole app
        // (re-view mode — no sample offer, no re-seed, the flag is
        // already true). The first launch shows it from MainActivity
        // instead; this state only ever opens from Settings.
        var showOnboarding by rememberSaveable { mutableStateOf(false) }
        // Coach-mark tour (spec §2): anchors measured from the real
        // layout (Quick Add card in TodayScreen, centre/Groups/
        // Settings in the bottom nav), keyed by step. The tour
        // shows only on Today — first Today after sign-in/guest
        // (T4), or after a Settings replay navigates back here
        // (T2). Step is saveable so a mid-tour process death
        // resumes the tour instead of losing it (T3); the flag is
        // written only on finish/skip.
        val coachAnchors = remember {
            mutableStateMapOf<CoachTourStep, androidx.compose.ui.geometry.Rect>()
        }
        // Step state itself is hoisted (see the params above).
        val coachBackStackEntry by navController.currentBackStackEntryAsState()
        val coachCurrentRoute =
            NudgyRoute.fromRoute(coachBackStackEntry?.destination?.route)
        val showCoachTour = !hasSeenCoachTour &&
            coachCurrentRoute == NudgyRoute.Today && !showOnboarding
        // Q7(a): the bottom nav hides while the keyboard is open — the
        // chat gets the full height, one less inset layer in the
        // keyboard-gap equation (S3-8 diagnoses the gap itself).
        val isImeVisible = WindowInsets.isImeVisible
        // Design fix 1 — the prototype's persistent top bar (logo +
        // "Nudgy" + status pill + search). It lives in the Scaffold's
        // topBar slot, so it shows on every screen inside NudgyApp;
        // Onboarding and Sign-in render in MainActivity (outside
        // NudgyApp), so the prototype's hide rule holds structurally.
        val isOnline by rememberIsOnline()
        Scaffold(
            topBar = {
                NudgyTopBar(
                    isOnline = isOnline,
                    isGuest = isGuest,
                    // The hero magnifier's old wiring, moved to the top
                    // bar (spec §4): plain navigate, back pops to Today.
                    onSearchClick = { navController.navigate(NudgyRoute.Search.route) }
                )
            },
            bottomBar = {
                if (shouldShowBottomNav(isImeVisible)) {
                    NudgyBottomNav(
                        navController,
                        onCentreChatClick = { quickChatOpen = true },
                        onGroupsReselect = { groupsResetSignal++ },
                        onCoachAnchor = { step, rect ->
                            if (coachAnchors[step] != rect) {
                                coachAnchors[step] = rect
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
            // Phase 3 (issue 3) — the shared in-app toast host sits
            // in a Box over the NavHost content, so a toast floats
            // just above the bottom nav on every route. The Box
            // takes the Scaffold's inner padding (the toast never
            // covers the nav) and the NavHost fills it as before.
            Box(modifier = Modifier.padding(innerPadding)) {
                NudgyNavHost(
                    navController,
                    Modifier.fillMaxSize(),
                    chatViewModel = chatViewModel,
                    quickAddViewModel = quickAddViewModel,
                pendingDateLink = pendingDateLink,
                onDateLinkConsumed = { shareViewModel.consumeDateLink() },
                pendingInsertEvent = pendingInsertEvent,
                onInsertEventConsumed = { shareViewModel.consumeInsertEvent() },
                pendingOpenGroupId = openGroupId,
                onOpenGroupIdConsumed = onOpenGroupIdConsumed,
                // Sprint 6-5 (step 3b) — the widget "+" quick-add
                // (the Today destination focuses the field, then
                // consumes the flag).
                pendingOpenQuickAdd = openQuickAdd,
                onOpenQuickAddConsumed = onOpenQuickAddConsumed,
                // Sprint 6-5 (step 3d) — the widget agenda-row tap
                // (the Tasks destination opens the detail sheet,
                // then consumes the id).
                pendingOpenTaskId = openTaskId,
                onOpenTaskIdConsumed = onOpenTaskIdConsumed,
                // Sprint 6-3 — the Settings row opens the tutorial
                // re-view (no sample offer, no re-seed).
                onShowOnboardingClick = { showOnboarding = true },
                onShowCoachTourClick = {
                    onCoachStepChange(0)
                    onCoachTourReplay()
                    // Pop to the Today root itself: navigateTo would
                    // restore a saved stack (e.g. Tasks opened from
                    // Today), and the tour only shows on Today.
                    if (!navController.popBackStack(
                            NudgyRoute.Today.route, false
                        )
                    ) {
                        navigateTo(navController, NudgyRoute.Today)
                    }
                },
                onCoachAnchor = { step, rect ->
                    if (coachAnchors[step] != rect) coachAnchors[step] = rect
                },
                groupsResetSignal = groupsResetSignal,
                searchOpenTaskIdState = searchOpenTaskIdState
                )
                // Batch 8a (D7): 21dp above the custom nav puts the
                // toast ~104dp from the screen bottom (proto P:231;
                // 83 bar + 21). Duration/wrap keep (partial).
                NudgyToastHost(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 21.dp)
                )
            }
        }
        // Sprint 3-1 — Quick Chat sheet over the current tab.
        if (quickChatOpen) {
            val sheetMessages by chatViewModel.messages.collectAsState()
            val sheetThinking by chatViewModel.isThinking.collectAsState()
            val sheetListening by chatViewModel.isListening.collectAsState()
            // Sprint 3-4 — the sheet's mic shows Stop while a dump
            // session is open, even between utterances.
            val sheetBrainDumpActive by chatViewModel.isBrainDumpActive.collectAsState()
            // Sprint 3-7 — the EN/বাংলা voice toggle, shared with the
            // full chat through the same ViewModel.
            val sheetVoiceLanguage by chatViewModel.voiceLanguage.collectAsState()
            // Batch 3 PR-4 — engine card (pills/Undo), plan apply
            // card and TIME picker in the sheet, same ViewModel state
            // as the full chat.
            val sheetTurnState by chatViewModel.chatTurnState.collectAsState()
            // Chat UX PR-3 (U6): past-turn history in the sheet —
            // same flag + expanded state as full Chat.
            val sheetEngineV2 by chatViewModel.chatEngineV2.collectAsState()
            val sheetExpandedHistoryId by
                chatViewModel.expandedHistoryMessageId.collectAsState()
            // CodeRabbit PR #276: refresh the flag snapshot on
            // sheet entry (same backstop as the Chat route), so a
            // Remote Config flip since the last refresh is what
            // the history menu obeys — rollback hides it at once.
            LaunchedEffect(Unit) { chatViewModel.refreshCapState() }
            val sheetPlanDrafts by chatViewModel.pendingPlanDrafts.collectAsState()
            val sheetPlanMessageId by chatViewModel.pendingPlanMessageId.collectAsState()
            val sheetTimePickTaskId by chatViewModel.timePickTaskId.collectAsState()
            // Open Task pill tapped in the sheet (any tab): consume
            // the request here too, not only on the Chat route.
            val sheetOpenTask by chatViewModel.openTaskRequest.collectAsState()
            LaunchedEffect(sheetOpenTask) {
                sheetOpenTask?.let { task ->
                    searchOpenTaskId = task.id
                    chatViewModel.clearOpenTaskRequest()
                    quickChatOpen = false
                    navigateTo(navController, NudgyRoute.Tasks)
                }
            }
            QuickChatSheet(
                messages = sheetMessages,
                isThinking = sheetThinking,
                isListening = sheetListening || sheetBrainDumpActive,
                onSendMessage = { chatViewModel.sendMessage(it) },
                onExpandToFullChat = {
                    quickChatOpen = false
                    navigateTo(navController, NudgyRoute.Chat)
                },
                onDismiss = { quickChatOpen = false },
                onStartVoice = { chatViewModel.startVoice(sheetVoiceLanguage.code) },
                onStopVoice = { chatViewModel.stopVoice() },
                voiceLanguage = sheetVoiceLanguage,
                onToggleVoiceLanguage = { chatViewModel.toggleVoiceLanguage() },
                chatTurnState = sheetTurnState,
                onChatPillTap = { option, pillActivity ->
                    chatViewModel.onChatPillTap(option, pillActivity)
                },
                onChatUndoTap = { chatViewModel.onChatUndoTap() },
                onTurnItemClick = { chatViewModel.onTurnItemClick(it) },
                chatEngineV2 = sheetEngineV2,
                expandedHistoryMessageId = sheetExpandedHistoryId,
                onToggleHistoryMessage = {
                    chatViewModel.toggleHistoryMessage(it)
                },
                pendingPlanDrafts = sheetPlanDrafts,
                pendingPlanMessageId = sheetPlanMessageId,
                onConfirmPlan = { chatViewModel.confirmPlan() },
                onDiscardPlan = { chatViewModel.discardPlan() },
                timePickTaskId = sheetTimePickTaskId,
                onEngineTimePicked = { hour, minute ->
                    chatViewModel.onEngineTimePicked(hour, minute)
                },
                onEngineTimePickDismissed = {
                    chatViewModel.onEngineTimePickDismissed()
                }
            )
        }
        // Sprint 6-3 — the tutorial re-view, full-screen over the
        // app (same overlay pattern as the Quick Chat sheet above):
        // finishing or skipping only dismisses it — no seeding, no
        // flag change (the flag is already true; the first launch
        // never reaches this path).
        if (showOnboarding) {
            OnboardingScreen(
                isReView = true,
                onFinish = { showOnboarding = false }
            )
        }
        // Coach-mark tour overlay (spec §2): above the Scaffold
        // (so the ring can sit on the bottom nav), modal — the
        // overlay consumes every tap except Next/Skip, and Back is
        // held while it runs. Finish (Next on step 4) and Skip are
        // the only exits; both write the seen flag (T3).
        if (showCoachTour) {
            val coachStep = CoachTourStep.entries[
                coachStepOrdinal.coerceIn(0, CoachTourStep.entries.lastIndex)
            ]
            BackHandler { /* modal tour: Next/Skip are the exits */ }
            val coachEngineV2 by quickAddViewModel.hintEngineV2
                .collectAsState()
            CoachMarkTourOverlay(
                step = coachStep,
                quickAddEngineV2 = coachEngineV2,
                anchorInRoot = coachAnchors[coachStep],
                onNext = {
                    val next = coachStep.next()
                    if (next == null) {
                        onCoachStepChange(0)
                        onCoachTourFinished()
                    } else {
                        onCoachStepChange(next.ordinal)
                    }
                },
                onSkip = {
                    onCoachStepChange(0)
                    onCoachTourFinished()
                },
            )
        }
        val share = pendingShare
        if (share != null) {
            CreateTaskSheet(
                onDismiss = { shareViewModel.dismissShare() },
                onSaveTask = { title, description, due, priority, category, reminderSet ->
                    shareViewModel.confirmShare(
                        title = title,
                        description = description,
                        dueEpochMillis = due,
                        priority = priority,
                        category = category,
                        reminderSet = reminderSet
                    )
                },
                // i18n PR-5: headerTitle omitted — the sheet's
                // resourced default ("New Task") applies.
                headerSubtitle = stringResource(R.string.sheet_shared_from_another_app),
                initialTitle = share.title,
                initialDescription = share.description ?: "",
                initialHasNoDueDate = true,
                initialReminderSet = false
            )
        }
    }
}

@Composable
fun NudgyNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    // Sprint 3-1 — the shared Activity-scoped ChatViewModel (owned by
    // NudgyApp): the same instance the Quick Chat sheet uses, so the
    // sheet and the full chat never diverge.
    chatViewModel: ChatViewModel,
    // Batch 4 PR-2 — the shared Activity-scoped QuickAddViewModel
    // (owned by NudgyApp), forwarded to the Today and Tasks
    // destinations. Nullable so a NavHost without it keeps
    // today's QuickAddTask path on both screens.
    quickAddViewModel: QuickAddViewModel? = null,
    // Sprint 2-4 — a pending date link / create-event intent, passed
    // to the Calendar destination (which acts on it, then consumes
    // it). Null in every other flow.
    pendingDateLink: com.nextgentool.nudgy.intent.IncomingIntent.DateLink? = null,
    onDateLinkConsumed: () -> Unit = {},
    pendingInsertEvent: com.nextgentool.nudgy.intent.IncomingIntent.InsertEvent? = null,
    onInsertEventConsumed: () -> Unit = {},
    // Sprint 5-3 — a pending group-notification tap, passed to the
    // Groups destination (which opens the detail, then consumes it).
    // Null in every other flow.
    pendingOpenGroupId: String? = null,
    onOpenGroupIdConsumed: () -> Unit = {},
    // Sprint 6-5 (step 3b) — a pending widget "+" tap, passed to the
    // Today destination (which focuses the quick-add field, then
    // consumes it). False in every other flow.
    pendingOpenQuickAdd: Boolean = false,
    onOpenQuickAddConsumed: () -> Unit = {},
    // Sprint 6-5 (step 3d) — a pending widget agenda-row tap, passed
    // to the Tasks destination (which opens the detail sheet, then
    // consumes it). Null in every other flow.
    pendingOpenTaskId: String? = null,
    onOpenTaskIdConsumed: () -> Unit = {},
    // Sprint 6-3 — the Settings row opens the tutorial re-view
    // (NudgyApp owns the state; this route only reports the tap).
    onShowOnboardingClick: () -> Unit = {},
    // Coach-mark tour (spec §2 T2): Settings replay row.
    onShowCoachTourClick: () -> Unit = {},
    // Coach-mark tour anchor reports (Quick Add card bounds).
    onCoachAnchor: (CoachTourStep, androidx.compose.ui.geometry.Rect) -> Unit =
        { _, _ -> },
    // Device findings 2026-12-13 (item 2): Groups-tab reselection
    // counter, forwarded to GroupsScreen (see NudgyApp).
    groupsResetSignal: Int = 0,
    // Batch 3 PR-4 — open-task deep-link state, owned by NudgyApp
    // (the Quick Chat sheet host sets it too).
    searchOpenTaskIdState: androidx.compose.runtime.MutableState<String?> =
        androidx.compose.runtime.mutableStateOf(null)
) {
    // Sprint 6-4 (step 2c) — a search tap on a group opens that
    // group's detail: the same openGroupId mechanism as the
    // notification tap (S5-3), but set locally by the Search
    // destination instead of by MainActivity's launch intent.
    // Cleared when the Groups destination consumes it (below).
    var searchOpenGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    // Sprint 6-4 (step 2e) — a search tap on a task opens that
    // task's detail sheet: the same state pattern as the group
    // deep-link above. The Tasks destination selects the task and
    // consumes the id (below); the NavHost never clears it itself.
    var searchOpenTaskId by searchOpenTaskIdState
    // Sprint 6-4 (step 2f) — a search tap on a schedule opens that
    // event's edit dialog: the same state pattern as the task
    // deep-link above. The id alone is not enough — the Calendar
    // list is day-scoped, so the event's day travels with it (the
    // screen jumps the strip to that day, then selects the event
    // once the day's list emits). Both are cleared when the
    // Calendar destination consumes them (below).
    var searchOpenEventId by rememberSaveable { mutableStateOf<String?>(null) }
    var searchOpenEventDayMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    // Device finding item 5 (D1) — Plan's no-candidates CTA: set
    // locally, Plan pops to Today, and the Today destination focuses
    // the quick-add field through the SAME focus signal the widget
    // "+" uses (pendingOpenQuickAdd), then consumes both flags.
    var planOpenQuickAdd by rememberSaveable { mutableStateOf(false) }
    NavHost(
        navController = navController,
        startDestination = TODAY_GRAPH_ROUTE,
        modifier = modifier
    ) {
        navigation(
            startDestination = NudgyRoute.Today.route,
            route = TODAY_GRAPH_ROUTE
        ) {
            composable(NudgyRoute.Today.route) {
                // Sprint 4-2 — the Habits section's ViewModel lives in
                // the NavHost (same as the share/chat ViewModels above):
                // TodayScreen takes it nullable so non-Hilt tests that
                // render Today without it keep working.
                val habitViewModel: HabitViewModel = hiltViewModel()
                TodayScreen(
                    onPlanClick = { navController.navigate(NudgyRoute.Plan.route) },
                    onAllTasksClick = { navController.navigate(NudgyRoute.Tasks.route) },
                    // Focus: the "More in Nudgy" tile is its only
                    // entry (simplification S3).
                    onFocusClick = { navController.navigate(NudgyRoute.Focus.route) },
                    // Design fix 2 — the progress ring opens the
                    // Statistics screen; simplification S3 made it
                    // Stats' only entry.
                    onStatisticsClick = { navController.navigate(NudgyRoute.Stats.route) },
                    // Sprint 6-5 (step 3b) — the widget "+" quick-add:
                    // the quick-add field focuses on entry and
                    // consumes the flag once.
                    focusQuickAdd = pendingOpenQuickAdd || planOpenQuickAdd,
                    onFocusQuickAddConsumed = {
                        onOpenQuickAddConsumed()
                        planOpenQuickAdd = false
                    },
                    habitViewModel = habitViewModel,
                    quickAddViewModel = quickAddViewModel,
                    // Batch 4 PR-2 — the non-create note's Open
                    // Chat pill lands on the full chat.
                    onOpenChatClick = {
                        navigateTo(navController, NudgyRoute.Chat)
                    },
                    // Chat UX PR-2: Quick Add result row tap —
                    // same deep link as Chat's task tap.
                    onOpenTaskClick = { taskId ->
                        searchOpenTaskId = taskId
                        navController.navigate(NudgyRoute.Tasks.route)
                    },
                    onQuickAddAnchor = { rect ->
                        onCoachAnchor(CoachTourStep.QUICK_ADD, rect)
                    },
                    onPlanAnchor = { rect ->
                        onCoachAnchor(CoachTourStep.PLAN, rect)
                    }
                )
            }
            composable(NudgyRoute.Plan.route) {
                PlanScreen(
                    onBackClick = { navController.popBackStack() },
                    onAddTaskClick = {
                        planOpenQuickAdd = true
                        navController.popBackStack()
                    }
                )
            }
        }
        // Sprint 4-1 — Focus timer. NOT a bottom destination: no tab is
        // highlighted while it is open (see NudgyRoute.all).
        composable(NudgyRoute.Focus.route) {
            FocusScreen(onBackClick = { navController.popBackStack() })
        }
        // Sprint 4-4 — Weekly review. NOT a bottom destination either:
        // the same screen from the Today progress ring and from
        // Settings (spec §7, Q9=(a)).
        composable(NudgyRoute.WeeklyReview.route) {
            WeeklyReviewScreen(onBackClick = { navController.popBackStack() })
        }
        // Sprint 7 — Statistics. NOT a bottom destination either:
        // no tab is highlighted while it is open (see NudgyRoute.all).
        // No entry point wires here yet (see NudgyRoute.Stats) — the
        // screen reuses the WeeklyReviewStats data, so it stays fresh
        // the same way the review does.
        composable(NudgyRoute.Stats.route) {
            StatsScreen(onBackClick = { navController.popBackStack() })
        }
        // Design fix 7 — Widget preview screen. NOT a bottom
        // destination either: reached from the Settings
        // "Home-screen widget" row; Back pops to Settings.
        composable(NudgyRoute.Widget.route) {
            WidgetScreen(onBackClick = { navController.popBackStack() })
        }
        // Sprint 1-1 — Tasks list. NOT a bottom destination: no tab is
        // highlighted while it is open (see NudgyRoute.all).
        composable(NudgyRoute.Tasks.route) {
            TasksScreen(
                onBackClick = { navController.popBackStack() },
                onNavigateToTemplates = { navController.navigate(NudgyRoute.Templates.route) },
                // Sprint 6-4 (step 2e) — search deep-link: the id a
                // search tap set (above) opens that task's detail
                // sheet on entry; TasksScreen consumes it once.
                // Sprint 6-5 (step 3d) — the widget agenda-row tap
                // feeds the SAME openTaskId (pendingOpenTaskId): one
                // source wins when both are set, and consuming
                // clears both — the two can never be set at once
                // (one user tap at a time), so nothing is lost.
                openTaskId = searchOpenTaskId ?: pendingOpenTaskId,
                onOpenTaskIdConsumed = {
                    searchOpenTaskId = null
                    onOpenTaskIdConsumed()
                },
                // Sprint 3-5 — the detail sheet's "Break down" button:
                // the split starts at once on the shared ChatViewModel
                // and the user lands on Chat, where the preview card
                // appears. The sheet's task is dismissed by the
                // navigation itself (leaving Tasks pops the sheet).
                onSplitTask = { taskId ->
                    chatViewModel.startSplit(taskId)
                    navigateTo(navController, NudgyRoute.Chat)
                },
                quickAddViewModel = quickAddViewModel,
                // Batch 4 PR-2 — the non-create note's Open Chat
                // pill lands on the full chat.
                onOpenChatClick = {
                    navigateTo(navController, NudgyRoute.Chat)
                }
            )
        }
        // Sprint 1-4 — Templates. NOT a bottom destination either.
        composable(NudgyRoute.Templates.route) {
            TemplatesScreen(onBack = { navigateBackToTasks(navController) })
        }
        // Sprint 6-4 — Global search (S6-4): the query lives in the
        // SearchViewModel and the groups show the Room LIKE results
        // (tasks in step 2b; schedules, notes and groups in step 2c).
        // Tap on a task result opens that task's detail sheet (step
        // 2e): the id is set here and the Tasks destination selects
        // it on entry, through the same state pattern as the group
        // deep-link below — there is no task-detail route (the sheet
        // lives in TasksScreen behind TasksViewModel.selectTask).
        // Tap on a schedule result opens that event's edit dialog
        // (step 2f): the id + the event's day are set here and the
        // Calendar destination jumps to that day and selects the
        // event once the day's list emits, through the same state
        // pattern. Tap on a group result opens that group's detail
        // through the S5-3 openGroupId mechanism (set here, consumed
        // by the Groups destination). NOT a bottom destination (see
        // NudgyRoute.all).
        composable(NudgyRoute.Search.route) {
            SearchScreen(
                onBackClick = { navController.popBackStack() },
                onTaskClick = { task ->
                    searchOpenTaskId = task.id
                    navController.navigate(NudgyRoute.Tasks.route)
                },
                onScheduleClick = { event ->
                    searchOpenEventId = event.id
                    searchOpenEventDayMillis = startOfDayMillis(event.startEpochMillis)
                    navigateTo(navController, NudgyRoute.Calendar)
                },
                onGroupClick = { group ->
                    searchOpenGroupId = group.groupId
                    navigateTo(navController, NudgyRoute.Groups)
                }
            )
        }
        // Step 5b — Privacy Policy as an in-app screen (polish
        // item 2): the Settings privacy row navigates here instead
        // of opening the browser. NOT a bottom destination (see
        // NudgyRoute.all). Back pops to Settings; the footer row
        // opens the hosted page in the browser as the canonical
        // reference.
        composable(NudgyRoute.PrivacyPolicy.route) {
            val privacyContext = LocalContext.current
            PrivacyPolicyScreen(
                onBackClick = { navController.popBackStack() },
                onWebClick = {
                    privacyContext.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
                    )
                },
            )
        }
        // Sprint 2-1 — Calendar is wired: the real screen on the
        // CalendarViewModel (Hilt). The route owns the permission
        // launcher; the ViewModel owns sync triggers and state. The
        // screen only renders.
        composable(NudgyRoute.Calendar.route) {
            val viewModel: CalendarViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsState()
            // Design fix 5 — the week card's rows and the Schedule
            // card's free slots live on separate flows (the uiState
            // combine must stay at 5).
            val weekItems by viewModel.weekItems.collectAsState()
            val freeSlots by viewModel.freeSlots.collectAsState()
            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                if (grants.values.all { it }) {
                    viewModel.onCalendarPermissionGranted()
                }
            }
            CalendarScreen(
                events = uiState.events,
                suggestedSlot = uiState.suggestedSlot,
                isCalendarConnected = uiState.isCalendarConnected,
                isSyncing = uiState.isSyncing,
                errorMessage = uiState.errorMessage,
                onDismissError = { viewModel.dismissError() },
                onConnectGoogleCalendar = {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        )
                    )
                },
                onSyncNow = { viewModel.syncNow() },
                onBlockFocusTime = { start, end, title ->
                    viewModel.blockFocusTime(title, start, end)
                },
                onAddEvent = { title, start, end, location, type ->
                    viewModel.addEvent(title, start, end, location, type)
                },
                onUpdateEvent = { eventId, title, start, end, location, type ->
                    viewModel.updateEvent(eventId, title, start, end, location, type)
                },
                onDeleteEvent = { eventId -> viewModel.deleteEvent(eventId) },
                onSelectDay = { dayMillis -> viewModel.selectDay(dayMillis) },
                groupNames = uiState.groupNames,
                // Sprint 2-2 — drag-to-slot: the strip + grid state and
                // the drop callbacks (the ViewModel writes plannedStart
                // / plannedDate and owns the busy-slot warn, Q3(a)).
                stripTasks = uiState.stripTasks,
                placedTasks = uiState.placedTasks,
                pendingConflict = uiState.pendingConflict,
                // Sprint 7 — month-grid dots (daysWithItems).
                daysWithItems = uiState.daysWithItems,
                // Design fix 5 — the week card's rows, the Schedule
                // card's free slots, and a task row's tap: the tap
                // follows the Search pattern (searchOpenTaskId + the
                // Tasks route opens the detail sheet for that id).
                weekItems = weekItems,
                freeSlotStarts = freeSlots,
                onTaskClick = { task ->
                    searchOpenTaskId = task.id
                    navController.navigate(NudgyRoute.Tasks.route)
                },
                onDropTask = { task, slotStart -> viewModel.dropTaskAtSlot(task, slotStart) },
                onAcceptSuggestedSlot = { viewModel.acceptSuggestedSlot() },
                onDismissConflict = { viewModel.dismissConflict() },
                // Sprint 2-4 — date link / create-event: the screen
                // jumps to the link's day (+ slot highlight) and opens
                // the add-event dialog prefilled, then consumes them.
                pendingDateLink = pendingDateLink,
                onDateLinkConsumed = onDateLinkConsumed,
                pendingInsertEvent = pendingInsertEvent,
                onInsertEventConsumed = onInsertEventConsumed,
                // Sprint 6-4 (step 2f) — search deep-link: the id +
                // day a search tap set (above) opens that event's
                // edit dialog on entry; CalendarScreen consumes
                // them once.
                openEventId = searchOpenEventId,
                openEventDayMillis = searchOpenEventDayMillis,
                onOpenEventIdConsumed = {
                    searchOpenEventId = null
                    searchOpenEventDayMillis = null
                }
            )
        }
        // Sprint 3-0 — Chat is wired: the real ChatScreen on the
        // shared Activity-scoped ChatViewModel (owned by NudgyApp —
        // the same instance the Quick Chat sheet uses). The route owns
        // no state; the ViewModel owns the send pipeline (guardrails →
        // prefilter → local fallback) and the reply sound. The
        // ChatShell placeholder is deleted (S3-1); the sheet lives in
        // NudgyApp and the approved restyle is in ChatScreen.
        composable(NudgyRoute.Chat.route) {
            val viewModel = chatViewModel
            // Chat UX PR-1 (U8) backstop: entering Chat re-fetches
            // the server cap once (guest/flag-off fetch nothing),
            // so a cap spent on any other path reconciles here.
            LaunchedEffect(Unit) { viewModel.refreshCapState() }
            val messages by viewModel.messages.collectAsState()
            val isThinking by viewModel.isThinking.collectAsState()
            val isSpeaking by viewModel.isSpeaking.collectAsState()
            val isListening by viewModel.isListening.collectAsState()
            val thinkingText by viewModel.thinkingText.collectAsState()
            // Sprint 3-2 — the pending draft lives in the ViewModel; the
            // screen only renders its preview card and reports the
            // card's actions back.
            val pendingDraft by viewModel.pendingDraft.collectAsState()
            val pendingDraftMessageId by viewModel.pendingDraftMessageId.collectAsState()
            // Sprint 3-4 — the brain-dump card, the live transcript,
            // and the rewarded entry. The rewarded show call needs an
            // Activity: this route reads it from LocalContext (used
            // for this call only, never stored in the ViewModel).
            val isBrainDumpActive by viewModel.isBrainDumpActive.collectAsState()
            val brainDumpTranscript by viewModel.brainDumpTranscript.collectAsState()
            val pendingBrainDumpDrafts by viewModel.pendingBrainDumpDrafts.collectAsState()
            val pendingBrainDumpMessageId by viewModel.pendingBrainDumpMessageId.collectAsState()
            // Chat fix (2026-12-03) — the combined card's header
            // ("Split" vs "Brain dump") and the one-time Tip flag.
            val brainDumpCardIsTypedSplit by viewModel.pendingBrainDumpIsTypedSplit.collectAsState()
            val hasSeenChatTip by viewModel.hasSeenChatTip.collectAsState()
            // Sprint 3-6 — the day-plan card and the priority Apply
            // card, same pattern as the brain-dump card above.
            val pendingPlanDrafts by viewModel.pendingPlanDrafts.collectAsState()
            val pendingPlanMessageId by viewModel.pendingPlanMessageId.collectAsState()
            val pendingPriorityMessageId by viewModel.pendingPriorityMessageId.collectAsState()
            val chatCapState by viewModel.chatCapState.collectAsState()
            // Batch 3 PR-3 — engine-v2 turn state + server cap.
            val chatTurnState by viewModel.chatTurnState.collectAsState()
            val serverCapState by viewModel.serverCapState.collectAsState()
            val chatEngineV2 by viewModel.chatEngineV2.collectAsState()
            val expandedHistoryMessageId by
                viewModel.expandedHistoryMessageId.collectAsState()
            val timePickTaskId by viewModel.timePickTaskId.collectAsState()
            val openTaskRequest by viewModel.openTaskRequest.collectAsState()
            // CREATE_SUBTASK parent-open pill (B9): same deep-link
            // pattern as Search above.
            LaunchedEffect(openTaskRequest) {
                openTaskRequest?.let { task ->
                    searchOpenTaskId = task.id
                    viewModel.clearOpenTaskRequest()
                    navController.navigate(NudgyRoute.Tasks.route)
                }
            }
            val adsEnabled by viewModel.adsEnabled.collectAsState()
            val rewardedAdReady by viewModel.rewardedAdReady.collectAsState()
            val rewardedLoadError by viewModel.rewardedLoadError.collectAsState()
            // Sprint 3-7 — the EN/বাংলা voice toggle.
            val voiceLanguage by viewModel.voiceLanguage.collectAsState()
            // Sprint 5 fix round 4 — ChatViewModel.user is a StateFlow
            // now, so the screen follows a sign-in flip.
            val chatUser by viewModel.user.collectAsState()
            val activity = LocalContext.current as? Activity
            ChatScreen(
                user = chatUser,
                messages = messages,
                isListening = isListening,
                isSpeaking = isSpeaking,
                isThinking = isThinking,
                thinkingText = thinkingText,
                onSendMessage = { viewModel.sendMessage(it) },
                onStartVoice = { viewModel.startVoice(voiceLanguage.code) },
                onStopVoice = { viewModel.stopVoice() },
                voiceLanguage = voiceLanguage,
                onToggleVoiceLanguage = { viewModel.toggleVoiceLanguage() },
                onBlockFocusTime = { start, end, title, messageId ->
                    viewModel.onBlockFocusTime(start, end, title, messageId)
                },
                pendingDraft = pendingDraft,
                pendingDraftMessageId = pendingDraftMessageId,
                onConfirmDraft = { viewModel.confirmDraft() },
                onDiscardDraft = { viewModel.discardDraft() },
                onDraftEdited = { viewModel.editDraft(it) },
                // Sprint 3-5 — per-item remove on the split preview card.
                onRemoveSplitSubtask = { viewModel.removeSplitSubtask(it) },
                isBrainDumpActive = isBrainDumpActive,
                brainDumpTranscript = brainDumpTranscript,
                pendingBrainDumpDrafts = pendingBrainDumpDrafts,
                pendingBrainDumpMessageId = pendingBrainDumpMessageId,
                onConfirmBrainDump = { viewModel.confirmBrainDump() },
                onDiscardBrainDump = { viewModel.discardBrainDump() },
                onRemoveBrainDumpDraft = { viewModel.removeBrainDumpDraft(it) },
                // Chat fix (2026-12-03) — per-item Edit on the
                // combined card, the typed-split header, and the
                // one-time Tip flag.
                onBrainDumpDraftEdited = { index, draft -> viewModel.editBrainDumpDraft(index, draft) },
                brainDumpCardIsTypedSplit = brainDumpCardIsTypedSplit,
                hasSeenChatTip = hasSeenChatTip,
                onChatTipShown = { viewModel.markChatTipShown() },
                // Sprint 3-6 — day-plan card + priority Apply card.
                pendingPlanDrafts = pendingPlanDrafts,
                pendingPlanMessageId = pendingPlanMessageId,
                onConfirmPlan = { viewModel.confirmPlan() },
                onDiscardPlan = { viewModel.discardPlan() },
                onRemovePlanDraft = { viewModel.removePlanDraft(it) },
                pendingPriorityMessageId = pendingPriorityMessageId,
                onApplyPriorityOrder = { viewModel.applyPriorityOrder() },
                onDismissPriorityOrder = { viewModel.dismissPriorityOrder() },
                chatCapState = chatCapState,
                adsEnabled = adsEnabled,
                rewardedAdReady = rewardedAdReady,
                rewardedLoadError = rewardedLoadError,
                onWatchRewardedAd = { activity?.let { viewModel.watchRewardedAd(it) } },
                onRetryRewardedAd = { viewModel.retryRewardedAd() },
                // Sprint 7 — the backbar goes to the Today tab
                // (prototype scr-chat: back → Today).
                onNavigateBack = { navigateTo(navController, NudgyRoute.Today) },
                chatTurnState = chatTurnState,
                serverCapState = serverCapState,
                chatEngineV2 = chatEngineV2,
                onChatPillTap = { option, pillActivity ->
                    viewModel.onChatPillTap(option, pillActivity)
                },
                onChatUndoTap = { viewModel.onChatUndoTap() },
                onTurnItemClick = { viewModel.onTurnItemClick(it) },
                expandedHistoryMessageId = expandedHistoryMessageId,
                onToggleHistoryMessage = {
                    viewModel.toggleHistoryMessage(it)
                },
                timePickTaskId = timePickTaskId,
                onEngineTimePicked = { hour, minute ->
                    viewModel.onEngineTimePicked(hour, minute)
                },
                onEngineTimePickDismissed = { viewModel.onEngineTimePickDismissed() },
                onTaskClick = { task ->
                    searchOpenTaskId = task.id
                    navController.navigate(NudgyRoute.Tasks.route)
                }
            )
        }
        composable(
            route = NudgyRoute.Groups.route,
            deepLinks = GROUP_JOIN_DEEP_LINKS
        ) { backStackEntry ->
            // Sprint 5-1 — Groups tab (spec §4): the v1 screen wired to
            // the S5-0 repository through GroupsViewModel. The deep-link
            // join code is a one-shot prefill (the user still taps Join).
            // Sprint 5-2 — group tasks (spec §5, Q3=(b) admin-only):
            // the task/schedule sections are on; delete/leave stay
            // gated for S5-4. Failed group-task writes toast (the
            // sheets close on submit, so there is no inline result).
            val groupsViewModel: GroupsViewModel = hiltViewModel()
            val joinCode = backStackEntry.arguments?.getString("code")
            LaunchedEffect(joinCode) {
                if (joinCode != null) groupsViewModel.setPrefillJoinCode(joinCode)
            }
            val context = LocalContext.current
            LaunchedEffect(groupsViewModel) {
                groupsViewModel.groupTaskError.collect { error ->
                    // i18n PR-2 (§4.5): repository failures arrive as
                    // codes and are localized here; sign-in failures
                    // carry the auth layer's own text verbatim.
                    val message = when (error) {
                        is GroupTaskError.Coded -> context.getString(groupErrorStringRes(error.error))
                        is GroupTaskError.Raw -> error.message
                    }
                    NudgyToast.show(message, long = true)
                }
            }
            // Sprint 5 fix round — the Groups "Sign in" button was dead
            // (onSignInClick defaulted to {}): the Activity + scope the
            // Credential Manager flow needs.
            val signInScope = rememberCoroutineScope()
            val groupsUiState by groupsViewModel.uiState.collectAsState()
            val completions by groupsViewModel.observeCompletions()
                .collectAsState(initial = emptyMap())
            GroupsScreen(
                user = groupsUiState.user,
                groups = groupsUiState.groups,
                allTasks = groupsUiState.allTasks,
                allEvents = groupsUiState.allEvents,
                pendingWriteCount = groupsUiState.pendingWriteCount,
                onRetryPendingWrites = { groupsViewModel.retryPendingWrites() },
                onCreateGroup = { name -> groupsViewModel.createGroup(name) },
                onJoinGroup = { code -> groupsViewModel.joinGroup(code) },
                onSignInClick = {
                    (context as? Activity)?.let { groupsViewModel.signIn(it, signInScope) }
                },
                onCreateGroupTask = { groupId, title, description, due, priority, category, reminderSet ->
                    groupsViewModel.createGroupTask(
                        groupId, title, description, due, priority, category, reminderSet
                    )
                },
                onCreateGroupSchedule = { groupId, title, start, end, location, type ->
                    groupsViewModel.createGroupSchedule(
                        groupId, title, start, end, location, type
                    )
                },
                onUpdateGroupTask = { groupId, task ->
                    groupsViewModel.updateGroupTask(groupId, task)
                },
                onDeleteGroupItem = { groupId, itemId, isTask ->
                    groupsViewModel.deleteGroupItem(groupId, itemId, isTask)
                },
                onObserveMembers = { groupId -> groupsViewModel.observeMembers(groupId) },
                onRefreshMembers = { groupId -> groupsViewModel.refreshMembers(groupId) },
                onToggleTask = { task -> groupsViewModel.toggleGroupTask(task) },
                onToggleTaskFromDetail = { task ->
                    groupsViewModel.toggleGroupTask(task, CompletionSource.UI_DETAIL)
                },
                completions = completions,
                groupTasksEnabled = true,
                // Sprint 5-4 — delete/leave (feature 33, spec §7):
                // creator delete cascade + member leave/rejoin, with
                // confirm dialogs. The buttons live behind
                // groupWorkEnabled in the screen.
                groupWorkEnabled = true,
                onDeleteGroup = { groupsViewModel.deleteGroup(it) },
                onLeaveGroup = { groupsViewModel.leaveGroup(it) },
                // Sprint 5-3 — notices (feature 32, Q2=(a) text-only)
                // + the notification-tap entry point (feature 34).
                groupNoticesEnabled = true,
                onObserveNotices = { groupId -> groupsViewModel.observeNotices(groupId) },
                onRefreshNotices = { groupId -> groupsViewModel.refreshNotices(groupId) },
                onSendNotice = { groupId, text -> groupsViewModel.sendNotice(groupId, text) },
                // Sprint 5-5 — assign + activity history (feature 36,
                // Q10=(a)): creator-only assign + the Activity card.
                groupAssignEnabled = true,
                onObserveActivity = { groupId -> groupsViewModel.observeActivity(groupId) },
                onRefreshActivity = { groupId -> groupsViewModel.refreshActivity(groupId) },
                onAssignGroupTask = { groupId, itemId, assigneeUid ->
                    groupsViewModel.assignGroupTask(groupId, itemId, assigneeUid)
                },
                // Shared lists (micro-task 3): the detail section +
                // inline create card (any member may create — Q1=(a)).
                onObserveSharedLists = { groupId -> groupsViewModel.observeSharedLists(groupId) },
                onCreateSharedList = { groupId, name -> groupsViewModel.createSharedList(groupId, name) },
                onGetSharedListCounts = { listId -> groupsViewModel.getSharedListCounts(listId) },
                // Shared lists (micro-task 4): the list detail screen
                // (items + add + toggle + delete + activity).
                onObserveSharedListItems = { listId -> groupsViewModel.observeSharedListItems(listId) },
                onAddSharedListItem = { groupId, listId, text -> groupsViewModel.addSharedListItem(groupId, listId, text) },
                onToggleSharedListItem = { groupId, listId, item -> groupsViewModel.toggleSharedListItem(groupId, listId, item) },
                onDeleteSharedListItem = { groupId, listId, itemId -> groupsViewModel.deleteSharedListItem(groupId, listId, itemId) },
                // Shared lists (micro-task 6): the list delete.
                onDeleteSharedList = { groupId, listId -> groupsViewModel.deleteSharedList(groupId, listId) },
                // Shared lists (micro-task 5): the item sheet (Mark
                // done / assign / comments / activity).
                onObserveSharedListComments = { itemId -> groupsViewModel.observeSharedListComments(itemId) },
                // Design Batch 3 (D5): per-item comment counts for the row chip.
                onObserveSharedListCommentCounts = { listId -> groupsViewModel.observeSharedListCommentCounts(listId) },
                onAssignSharedListItem = { groupId, listId, itemId, assigneeUid -> groupsViewModel.assignSharedListItem(groupId, listId, itemId, assigneeUid) },
                onAddSharedListComment = { groupId, listId, itemId, text -> groupsViewModel.addSharedListComment(groupId, listId, itemId, text) },
                onDeleteSharedListComment = { groupId, listId, itemId, commentId -> groupsViewModel.deleteSharedListComment(groupId, listId, itemId, commentId) },
                openGroupId = pendingOpenGroupId ?: searchOpenGroupId,
                onOpenGroupIdConsumed = {
                    // Sprint 6-4 (step 2c) — the search tap's id is
                    // consumed the same way as the notification tap's
                    // (S5-3): once, when the detail opens (or the id
                    // proves stale).
                    searchOpenGroupId = null
                    onOpenGroupIdConsumed()
                },
                prefillJoinCode = groupsUiState.prefillJoinCode,
                onPrefillJoinCodeConsumed = { groupsViewModel.consumePrefillJoinCode() },
                resetSignal = groupsResetSignal
            )
        }
        composable(NudgyRoute.Settings.route) {
            // Sprint 6-1 — Settings core (spec §4–§5): the wired rows
            // (profile/sign-in, Memories, BYOK, Privacy, Help &
            // feedback, calendar, delete). Sprint 6-2 adds the
            // notifications / appearance / language rows below.
            val viewModel: SettingsViewModel = hiltViewModel()
            val user by viewModel.user.collectAsState()
            val memories by viewModel.memories.collectAsState()
            val byokKey by viewModel.byokKey.collectAsState()
            val calendarConnected by viewModel.calendarConnected.collectAsState()
            val isCalendarSyncing by viewModel.isCalendarSyncing.collectAsState()
            val isDeleting by viewModel.isDeleting.collectAsState()
            // Step 2-2 — the Profile Edit rename state (name only).
            val isRenaming by viewModel.isRenaming.collectAsState()
            // Sprint 6-2 — the notification toggles, theme mode and
            // language (spec §2 Q8/Q9/Q10), live from the store.
            val morningBriefEnabled by viewModel.morningBriefEnabled.collectAsState()
            val soundEnabled by viewModel.soundEnabled.collectAsState()
            // Design fix 11 (SE-5) — the two new notification toggles.
            val taskRemindersEnabled by viewModel.taskRemindersEnabled.collectAsState()
            val repeatUntilDoneEnabled by viewModel.repeatUntilDoneEnabled.collectAsState()
            val settingsThemeMode by viewModel.themeMode.collectAsState()
            val settingsLanguage by viewModel.language.collectAsState()
            // Sprint 6-6 (step 4d) — the app lock state (spec §2 Q6),
            // live from the store.
            val appLockEnabled by viewModel.appLockEnabled.collectAsState()
            val context = LocalContext.current
            LaunchedEffect(viewModel) {
                viewModel.settingsError.collect { message ->
                    NudgyToast.show(message, long = true)
                }
            }
            // The Activity + scope the Credential Manager flow needs
            // (Groups route pattern).
            val signInScope = rememberCoroutineScope()
            // The Calendar route's permission launcher pattern: the
            // route owns the launcher, the ViewModel owns the state.
            val calendarPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { grants ->
                if (grants.values.all { it }) {
                    viewModel.onCalendarPermissionGranted()
                }
            }
            // Sprint 6-6 (step 4d) — the backup & restore pickers
            // (spec §2 Q7): the route owns the launchers (the
            // calendar permission launcher's pattern), the ViewModel
            // owns the export/restore work. The pickers themselves
            // are device-gated — CI compile + the batch-end device
            // test.
            val dataScope = rememberCoroutineScope()
            val exportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
                val uri = result.data?.data ?: return@rememberLauncherForActivityResult
                dataScope.launch {
                    val ok = viewModel.exportToUri(context, uri)
                    NudgyToast.show(
                        if (ok) context.getString(R.string.settings_export_done)
                        else context.getString(R.string.settings_export_failed),
                        long = true
                    )
                }
            }
            val restoreLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
                val uri = result.data?.data ?: return@rememberLauncherForActivityResult
                dataScope.launch {
                    val message = when (val outcome = viewModel.restoreFromUri(context, uri)) {
                        is DataRestorer.RestoreOutcome.Restored -> context.getString(
                            R.string.settings_restore_done,
                            outcome.summary.totalInserted,
                            outcome.summary.totalSkipped
                        )
                        DataRestorer.RestoreOutcome.NotAnExportFile ->
                            context.getString(R.string.settings_restore_not_export)
                        DataRestorer.RestoreOutcome.ReadFailed ->
                            context.getString(R.string.settings_restore_failed)
                    }
                    NudgyToast.show(message, long = true)
                }
            }
            SettingsShell(
                // Sprint 4-4 — the Settings entry to the weekly review
                // screen (spec §7). It used to share its callback with
                // the Today progress ring; design fix 2 moved the ring
                // to Statistics, so the two entries are separate now.
                onWeeklyReviewClick = { navController.navigate(NudgyRoute.WeeklyReview.route) },
                // Design fix 7 — the Widget row opens the Widget
                // preview screen.
                onWidgetClick = { navController.navigate(NudgyRoute.Widget.route) },
                user = user,
                memories = memories,
                byokKey = byokKey,
                calendarConnected = calendarConnected,
                isCalendarSyncing = isCalendarSyncing,
                isDeleting = isDeleting,
                deleteCompleted = viewModel.deleteCompleted,
                onSignInClick = {
                    (context as? Activity)?.let { viewModel.signIn(it, signInScope) }
                },
                onSignOutClick = { viewModel.signOut() },
                onDeleteAccountClick = { viewModel.deleteAccount() },
                onCalendarConnectClick = {
                    calendarPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        )
                    )
                },
                onCalendarSyncClick = { viewModel.syncCalendarNow() },
                onSaveByokKey = { key -> viewModel.saveByokKey(key) },
                onResetByokKey = { viewModel.resetByokKey() },
                // Step 5b — the privacy row opens the in-app
                // screen now (the hosted page stays reachable from
                // the screen's footer row as the canonical reference).
                onPrivacyClick = {
                    navController.navigate(NudgyRoute.PrivacyPolicy.route)
                },
                onHelpFeedbackClick = {
                    val mailIntent = Intent(
                        Intent.ACTION_SENDTO,
                        Uri.parse("mailto:$HELP_FEEDBACK_EMAIL")
                    ).apply {
                        putExtra(Intent.EXTRA_SUBJECT, "Nudgy feedback")
                    }
                    context.startActivity(mailIntent)
                },
                onAddMemory = { content -> viewModel.addMemory(content) },
                onDeleteMemory = { memoryId -> viewModel.deleteMemory(memoryId) },
                // Sprint 6-2 — notifications / appearance / language.
                taskRemindersEnabled = taskRemindersEnabled,
                repeatUntilDoneEnabled = repeatUntilDoneEnabled,
                morningBriefEnabled = morningBriefEnabled,
                soundEnabled = soundEnabled,
                themeMode = settingsThemeMode,
                language = settingsLanguage,
                onTaskRemindersChange = { enabled -> viewModel.setTaskRemindersEnabled(enabled) },
                onRepeatUntilDoneChange = { enabled -> viewModel.setRepeatUntilDoneEnabled(enabled) },
                onMorningBriefChange = { enabled -> viewModel.setMorningBriefEnabled(enabled) },
                onSoundChange = { enabled -> viewModel.setSoundEnabled(enabled) },
                onThemeModeChange = { mode -> viewModel.setThemeMode(mode) },
                onLanguageChange = { code ->
                    viewModel.setLanguage(code)
                    // The new locale only reaches already-inflated
                    // resources through a restart (AppLocale).
                    (context as? Activity)?.let { AppLocale.applyAndRecreate(it, code) }
                },
                // Sprint 6-6 (step 4d) — the app lock toggle + the
                // backup & restore taps. Turning the lock ON asks
                // for biometric/PIN once (the 4a KDoc's enable-time
                // prompt — prove it is the owner); on success the
                // session counts as unlocked, so the lock overlay
                // does not appear at once. OFF writes at once: the
                // user is already inside an unlocked session. When
                // the device has no usable authenticator the toggle
                // stays OFF with a toast — enabling a lock nobody
                // can open would be worse than no lock.
                appLockEnabled = appLockEnabled,
                onAppLockChange = { enabled ->
                    if (!enabled) {
                        viewModel.setAppLockEnabled(false)
                    } else {
                        val activity = context as? FragmentActivity
                        if (activity == null || !AppLockPrompt.canAuthenticate(activity)) {
                            NudgyToast.show(
                                context.getString(R.string.settings_app_lock_unavailable),
                                long = true
                            )
                        } else {
                            AppLockPrompt.show(activity, onSuccess = {
                                viewModel.setAppLockEnabled(true)
                                (context as? MainActivity)?.markAppLockUnlocked()
                            })
                        }
                    }
                },
                onExportClick = {
                    exportLauncher.launch(
                        DataExporter.createExportDocumentIntent(DataExporter.defaultFileName())
                    )
                },
                onRestoreClick = { restoreLauncher.launch(DataRestorer.createOpenDocumentIntent()) },
                // Step 2-2 — Profile Edit (name only): the dialog
                // closes on renameCompleted; a failure toasts via
                // settingsError and the dialog stays open.
                isRenaming = isRenaming,
                renameCompleted = viewModel.renameCompleted,
                onEditDisplayName = { name -> viewModel.updateDisplayName(name) },
                // Sprint 6-3 — the tutorial re-view (spec §6): the
                // row opens the same OnboardingScreen over the app.
                onShowOnboardingClick = onShowOnboardingClick,
                onShowCoachTourClick = onShowCoachTourClick
            )
        }
    }
}

private data class BottomNavEntry(
    val route: NudgyRoute,
    // Sprint 6-2 — the label is a string resource (the language
    // setting renders it in বাংলা when "bn" is chosen).
    val titleRes: Int,
    val icon: ImageVector,
    val isCentreChat: Boolean = false
)

private val bottomNavEntries = listOf(
    BottomNavEntry(NudgyRoute.Today, R.string.nav_today, NudgyIcons.Home),
    BottomNavEntry(NudgyRoute.Calendar, R.string.nav_calendar, NudgyIcons.Calendar),
    BottomNavEntry(NudgyRoute.Chat, R.string.nav_chat, NudgyIcons.Add, isCentreChat = true),
    BottomNavEntry(NudgyRoute.Groups, R.string.nav_groups, NudgyIcons.Groups),
    BottomNavEntry(NudgyRoute.Settings, R.string.nav_settings, NudgyIcons.Sliders)
)

/**
 * Sprint 3-1 — Q7(a): the bottom nav hides while the keyboard is open,
 * on every tab (the chat gets the full height). A pure function so the
 * rule is unit-testable: a live IME cannot be driven in Robolectric,
 * so the flip itself is a device-test item (spec §10.15).
 */
internal fun shouldShowBottomNav(isImeVisible: Boolean): Boolean = !isImeVisible

/**
 * Design fix 1 — reactive network state for the top-bar status pill.
 * The pill is network online/offline (prototype JS index.html:2219-2224),
 * so a one-shot check is not enough: a NetworkCallback keeps the pill
 * live as connectivity changes. The initial value is the same one-shot
 * check SystemLlmConnectivity uses (active network + INTERNET
 * capability), so the first frame is already correct.
 */
@Composable
private fun rememberIsOnline(): State<Boolean> {
    val context = LocalContext.current
    val isOnline = remember { mutableStateOf(isNetworkOnline(context)) }
    DisposableEffect(context) {
        val manager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                isOnline.value = true
            }

            override fun onLost(network: Network) {
                // Another network may still be up — re-check instead
                // of assuming offline.
                isOnline.value = isNetworkOnline(context)
            }

            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                isOnline.value =
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        }
        if (manager != null) {
            manager.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                callback
            )
        }
        onDispose {
            manager?.unregisterNetworkCallback(callback)
        }
    }
    return isOnline
}

private fun isNetworkOnline(context: Context): Boolean {
    val manager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

/**
 * Design Batch 8a (D3) — which bottom tab reads selected for a
 * route: the prototype navMap (P:1448-1449) verbatim, plus
 * WeeklyReview -> Today (the prototype has no Weekly screen).
 * Stats/Widget read Today per the prototype even though they are
 * entered from Settings. Plan is not in NudgyRoute.all, so
 * fromRoute already resolves it to Today. Pure, so the mapping is
 * unit-tested without Compose.
 */
internal fun navSelectedRoute(current: NudgyRoute): NudgyRoute = when (current) {
    NudgyRoute.Calendar -> NudgyRoute.Calendar
    NudgyRoute.Groups -> NudgyRoute.Groups
    NudgyRoute.Settings, NudgyRoute.PrivacyPolicy -> NudgyRoute.Settings
    else -> NudgyRoute.Today
}

/**
 * Design Batch 8a (D2) — custom bottom nav Row replacing the stock
 * M3 NavigationBar, which cannot be tuned to the prototype
 * geometry (P:191-209): 1dp top divider, padding 8/8/8/10,
 * bottom-aligned items, 52x30 teal-soft pill, 58dp centre FAB
 * sitting 6dp above the bar's bottom padding. Bar height is
 * 83dp + navigation-bar inset (divider 1 + top 8 + FAB column
 * 58+6 + bottom 10; the FAB column is the tallest). The M3
 * indicator animation is lost — accepted (brief §2.1). Tab taps
 * go through onTabClick (device findings 2026-12-13 item 2:
 * reselection pops to the tab root, prototype behaviour),
 * the centre opens Quick Chat and is a no-op in full Chat, and
 * the centre is never selected. TalkBack: tabs are Role.Tab with
 * the selected state, the centre is Role.Button.
 */
@Composable
fun NudgyBottomNav(
    navController: NavController,
    // Device findings 2026-12-13 (item 2): fired when the Groups
    // tab is tapped while Groups is already current, so the screen
    // can reset its internal detail to the list.
    onGroupsReselect: () -> Unit = {},
    // Sprint 3-1 — the centre + button opens the Quick Chat sheet; it
    // does not navigate (Q8(a)). The full chat is reached from the
    // sheet (first message / expand).
    onCentreChatClick: () -> Unit = {},
    // Coach-mark tour (spec §2 steps 2–4): real boundsInRoot of
    // the centre Chat button and the Groups/Settings tabs.
    onCoachAnchor: (CoachTourStep, androidx.compose.ui.geometry.Rect) -> Unit =
        { _, _ -> }
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = NudgyRoute.fromRoute(navBackStackEntry?.destination?.route)
    val selectedRoute = navSelectedRoute(currentRoute)
    // 2026-11-28 theme teal fix — prototype .bottomnav: white bg,
    // 1px line border on top, selected pill teal-soft, selected
    // icon+label teal, unselected sub. Dark: light teal on a dark
    // teal pill (dark is locked to light; branches carry over).
    val teal = colorResource(R.color.nudgy_teal)
    val tealSoft = colorResource(R.color.nudgy_teal_soft)
    val selectedColor = if (NudgyIsDarkTheme) NudgyTealBright else teal
    val indicatorColor = if (NudgyIsDarkTheme) NudgyTealContainerDark else tealSoft
    Column(modifier = Modifier.background(NudgyCard)) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .navigationBarsPadding()
                .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            bottomNavEntries.forEach { entry ->
                if (entry.isCentreChat) {
                    // Prototype .fab: 58dp teal circle, margin 0 4 6,
                    // white 26 plus, no label, never selected.
                    // Batch 9: .fab:active teal-dark while pressed.
                    val fabInteraction = remember { MutableInteractionSource() }
                    val fabPressed by fabInteraction.collectIsPressedAsState()
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .padding(bottom = 6.dp)
                            .size(58.dp)
                            .onGloballyPositioned {
                                onCoachAnchor(
                                    CoachTourStep.CHAT, it.boundsInRoot()
                                )
                            }
                            .shadow(
                                elevation = 8.dp,
                                shape = CircleShape,
                                spotColor = teal.copy(alpha = 0.35f)
                            )
                            .background(
                                color = if (fabPressed) NudgyTealDark else teal,
                                shape = CircleShape
                            )
                            .clickable(
                                interactionSource = fabInteraction,
                                indication = LocalIndication.current,
                                role = Role.Button
                            ) {
                                // Already in the full chat — nothing to open.
                                if (currentRoute != NudgyRoute.Chat) onCentreChatClick()
                            }
                    ) {
                        Icon(
                            imageVector = NudgyIcons.Add,
                            contentDescription = stringResource(R.string.quick_chat_title),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                } else {
                    val selected = selectedRoute == entry.route
                    val itemColor = if (selected) selectedColor else NudgyMuted
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned { coords ->
                                // Coach-mark tour steps 3–4 anchors.
                                when (entry.route) {
                                    NudgyRoute.Groups -> onCoachAnchor(
                                        CoachTourStep.GROUPS,
                                        coords.boundsInRoot()
                                    )
                                    NudgyRoute.Settings -> onCoachAnchor(
                                        CoachTourStep.SETTINGS,
                                        coords.boundsInRoot()
                                    )
                                    else -> Unit
                                }
                            }
                            // Batch 9 (01-19): prototype nav item
                            // radius 14 — clip so the selectable
                            // ripple follows it instead of a rectangle.
                            .clip(RoundedCornerShape(14.dp))
                            // Device findings 2026-12-13 (item 2):
                            // selectable() never fires onClick for the
                            // already-selected tab, and Plan/Tasks/
                            // Stats/... all read Today-selected — so
                            // Home tap was a no-op from those screens
                            // (Batch 8a regression). clickable always
                            // fires; the selected state moves to
                            // semantics so TalkBack still announces it.
                            .semantics { this.selected = selected }
                            .clickable(role = Role.Tab) {
                                onTabClick(
                                    navController, currentRoute, entry.route,
                                    onGroupsReselect
                                )
                            }
                            .padding(horizontal = 2.dp, vertical = 6.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 52.dp, height = 30.dp)
                                .background(
                                    color = if (selected) {
                                        indicatorColor
                                    } else {
                                        Color.Transparent
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                )
                        ) {
                            Icon(
                                entry.icon,
                                contentDescription = stringResource(entry.titleRes),
                                tint = itemColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Text(
                            text = stringResource(entry.titleRes),
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = itemColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun navigateTo(navController: NavController, route: NudgyRoute) {
    navController.navigate(route.route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Device findings 2026-12-13 (item 2) — bottom-tab tap handling.
 * The PO's ask (and the prototype's flat go(name)): tapping Home
 * from anywhere lands home. Routes that read a tab as selected
 * without being it (Plan/Tasks/Templates/Stats/Focus/
 * Search/Widget/Chat/WeeklyReview -> Today, Privacy -> Settings)
 * pop back to that tab's root; Groups reselection resets the
 * screen's internal detail via [onGroupsReselect]; tapping the
 * tab you are already rooted on is a no-op; every other tap is
 * the established navigateTo. Pure branching over the controller
 * so it is mock-testable (real controller poisons Robolectric —
 * NudgyNavHostTest KDoc).
 */
internal fun onTabClick(
    navController: NavController,
    current: NudgyRoute,
    entry: NudgyRoute,
    onGroupsReselect: () -> Unit = {}
) {
    when {
        entry == NudgyRoute.Groups && current == NudgyRoute.Groups ->
            onGroupsReselect()
        current == entry -> Unit // already at this tab's root
        navSelectedRoute(current) == entry -> {
            if (!navController.popBackStack(entry.route, false)) {
                navigateTo(navController, entry)
            }
        }
        else -> navigateTo(navController, entry)
    }
}

/**
 * Design fix 26 (NV-2) — Templates back always lands on Tasks
 * (prototype #scr-templates: back is always `data-goto="tasks"`).
 * Tasks is already below: pop back to that existing instance, so its
 * state/scroll survive and no duplicate Tasks is created. Tasks is
 * nowhere below (opened from Today): drop the current Templates
 * entry first, then navigate — the stack becomes Today -> Tasks, so
 * Back from Tasks returns to Today. A plain navigate() here would
 * leave Templates under Tasks and Back from Tasks would land on
 * Templates again. No BackHandler: no screen in the app has one.
 */
internal fun navigateBackToTasks(navController: NavController) {
    if (!navController.popBackStack(NudgyRoute.Tasks.route, inclusive = false)) {
        navController.popBackStack()
        navController.navigate(NudgyRoute.Tasks.route)
    }
}
