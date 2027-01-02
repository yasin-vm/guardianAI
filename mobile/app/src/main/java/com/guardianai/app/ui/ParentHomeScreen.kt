package com.guardianai.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.location.Location
import android.net.Uri
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import java.io.IOException
import kotlin.math.roundToInt
import com.guardianai.app.data.AlertRefreshSignal
import com.guardianai.app.sync.GuardianMessagingService
import com.guardianai.app.sync.SosAlarmPlayer
import com.guardianai.app.data.FamilyMemberDto
import com.guardianai.app.data.AiRecommendationAction
import com.guardianai.app.data.AiRecommendationDto
import com.guardianai.app.data.parseAiRecommendationAction
import com.guardianai.app.data.isDuplicateSchedule
import com.guardianai.app.data.scheduleDaysLabel
import com.guardianai.app.data.GeofenceWrite
import com.guardianai.app.data.GeofenceLocation
import com.guardianai.app.data.GeofenceDto
import com.guardianai.app.data.SosEventDto
import com.guardianai.app.data.formatLocalTimestamp
import com.guardianai.app.data.ParentInstalledAppDto
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.MAX_ZONE_DIAMETER_METERS
import com.guardianai.app.data.MIN_ZONE_DIAMETER_METERS
import com.guardianai.app.data.diameterToRadiusMeters
import com.guardianai.app.data.geofenceDiameterDraftError
import com.guardianai.app.data.isValidGeofence
import com.guardianai.app.data.detectionMethodLabel
import com.guardianai.app.data.isValidSosPin
import com.guardianai.app.data.PolygonGeofenceHelper
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ParentHomeScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    openSosNonce: Long = 0L,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showAlertsOverlay by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        GuardianMessagingService.liveAlertBannerFlow.collect { (title, body) ->
            viewModel.showMessage("$title: $body")
            viewModel.refreshParentDashboard()
        }
    }
    LaunchedEffect(Unit) {
        AlertRefreshSignal.events.collect {
            viewModel.refreshParentDashboard()
        }
    }
    LaunchedEffect(openSosNonce) {
        if (openSosNonce > 0L) {
            viewModel.triggerInstantSosAlert()
        }
    }
    var pendingRuleEditorApp by remember { mutableStateOf<ParentInstalledAppDto?>(null) }
    var sosResolvePinEventId by remember { mutableStateOf<Int?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val destinations = listOf(
        "Home" to Icons.Default.Home,
        "Safety" to Icons.Default.LocationOn,
        "Rules" to Icons.Default.Tune,
        "Family" to Icons.Default.People,
    )
    val selectedTabIndex = selectedTab.coerceIn(0, destinations.lastIndex)
    val detailedFlaggedEpochs = if (
        state.flaggedNotificationsPausedByConsent || state.selectedChild == null
    ) {
        emptyList()
    } else {
        state.flaggedNotifications.map { alertTimestampEpoch(it.created_at) }
    }
    val unreadAlertsCount = state.alerts.count {
        !it.is_read &&
            !(it.alert_type == "FLAGGED_NOTIFICATION" &&
                (it.severity.equals("INFO", ignoreCase = true) ||
                    detailedFlaggedEpochs.any { flaggedTs ->
                        kotlin.math.abs(alertTimestampEpoch(it.created_at) - flaggedTs) <=
                            90_000L
                    }))
    }
    val pendingRequestsCount = state.childRequests.count {
        it.status.equals("PENDING", ignoreCase = true)
    }
    val unreviewedFlaggedCount = if (
        state.flaggedNotificationsPausedByConsent || state.selectedChild == null
    ) {
        0
    } else {
        state.flaggedNotifications.count {
            !it.parent_ack && it.severity.name != "LOW"
        }
    }
    val alertsBadgeCount = unreadAlertsCount + pendingRequestsCount + unreviewedFlaggedCount
    LaunchedEffect(selectedTabIndex, showAlertsOverlay, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                viewModel.setParentDashboardActive(selectedTabIndex == 0 && !showAlertsOverlay)
                awaitCancellation()
            } finally {
                viewModel.setParentDashboardActive(false)
            }
        }
    }
    val activeSosEvents = state.selectedChildSosEvents.filterNot { it.resolved }
    val children = state.family?.members.orEmpty().filter { it.role == UserRole.CHILD }
    val context = LocalContext.current
    var silencedSosIds by rememberSaveable { mutableStateOf(emptyList<Int>()) }
    var dismissedRecKeys by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf(emptyList<String>())
    }
    var snoozedRecKeys by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf(emptyList<String>())
    }
    val activeAlarmSos = activeSosEvents.firstOrNull { it.id !in silencedSosIds }
    val alarmPlaying by SosAlarmPlayer.alarmActive.collectAsStateWithLifecycle()
    val showSosAlarmDialog = activeAlarmSos != null || state.instantSosAlertActive || alarmPlaying
    LaunchedEffect(activeAlarmSos?.id) {
        if (activeAlarmSos != null) {
            SosAlarmPlayer.start(context)
        }
    }
    val promptRec = if (
        !showSosAlarmDialog &&
        selectedTabIndex == 0 &&
        state.selectedChild != null &&
        !state.parentHabitPausedByConsent &&
        !state.parentAiDisabled
    ) {
        state.parentAiRecommendations.firstOrNull { rec ->
            val key = "${state.selectedChild.id}:${rec.label}:${rec.reason}"
            key !in dismissedRecKeys && key !in snoozedRecKeys
        }
    } else {
        null
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 88.dp,
                title = {
                    Column {
                        Text(state.family?.family_name ?: "Family wellbeing")
                        Text(
                            "Parent mode",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showAlertsOverlay = true }) {
                        BadgedBox(
                            badge = {
                                if (alertsBadgeCount > 0) {
                                    Badge(
                                        containerColor = GuardianPalette.Error,
                                        contentColor = Color.White,
                                    ) {
                                        Text(
                                            if (alertsBadgeCount > 99) "99+" else alertsBadgeCount.toString(),
                                        )
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Default.Notifications, contentDescription = "Alerts")
                        }
                    }
                    IconButton(onClick = viewModel::refreshParentDashboard, enabled = !state.busy) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = viewModel::signOut) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        snackbarHost = {
            FloatingFeedbackBanner(
                message = state.message,
                tone = state.messageTone,
                onDismiss = viewModel::clearMessage,
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                destinations.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = !showAlertsOverlay && selectedTabIndex == index,
                        onClick = {
                            showAlertsOverlay = false
                            selectedTab = index
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .consumeWindowInsets(contentPadding),
        ) {
            if (activeSosEvents.isNotEmpty()) {
                PinnedEmergencySosBanner(
                    events = activeSosEvents,
                    busy = state.busy,
                    onResolve = { sosId ->
                        if (state.sosPinStatus.has_pin) {
                            sosResolvePinEventId = sosId
                        } else {
                            viewModel.resolveSos(sosId)
                        }
                    },
                )
            }
            if (children.isEmpty() && state.busy) {
                ParentFamilySyncingCard(modifier = Modifier.weight(1f))
            } else if (showAlertsOverlay) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showAlertsOverlay = false }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                        Text(
                            text = "Back",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        ParentAlertsScreen(state, viewModel)
                    }
                }
            } else {
                Crossfade(targetState = selectedTabIndex, label = "parent_tab_content") { tab ->
                    when (tab) {
                        0 -> ParentDashboard(
                            state = state,
                            viewModel = viewModel,
                            onViewAlerts = { showAlertsOverlay = true },
                        )
                        1 -> ParentSafetyTab(state, viewModel)
                        2 -> ParentRulesScreen(
                            state = state,
                            viewModel = viewModel,
                            initialEditorApp = pendingRuleEditorApp,
                            onInitialEditorConsumed = { pendingRuleEditorApp = null },
                        )
                        else -> ParentFamilyScreen(state, viewModel)
                    }
                }
            }
        }
    }
    state.appDetailState?.let { detail ->
        AppUsageDetailSheet(
            detail = detail,
            onDismiss = viewModel::dismissAppUsageDetail,
            onShiftWeek = viewModel::shiftAppDetailWeek,
            onRetry = viewModel::retryAppUsageDetail,
            onSetRuleClick = if (detail.isParentView) {
                {
                    val app = state.childApps.firstOrNull {
                        it.package_name == detail.packageName
                    } ?: ParentInstalledAppDto(
                        package_name = detail.packageName,
                        app_name = detail.appName,
                        category = detail.category,
                        is_blocked = false,
                    )
                    viewModel.dismissAppUsageDetail()
                    pendingRuleEditorApp = app
                    selectedTab = 2
                }
            } else {
                null
            },
        )
    }
    sosResolvePinEventId?.let { sosId ->
        var pin by rememberSaveable(sosId) { mutableStateOf("") }
        var pinError by rememberSaveable(sosId) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!state.busy) sosResolvePinEventId = null },
            title = { Text("Enter SOS PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = {
                            pin = it.filter(Char::isDigit).take(6)
                            pinError = null
                        },
                        label = { Text("4–6 digit PIN") },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                        ),
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        singleLine = true,
                        isError = pinError != null,
                    )
                    pinError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (isValidSosPin(pin)) {
                            pinError = null
                            viewModel.resolveSosWithPin(
                                sosId = sosId,
                                pin = pin,
                                onError = { msg -> pinError = msg },
                                onSuccess = {
                                    silencedSosIds = silencedSosIds + sosId
                                    sosResolvePinEventId = null
                                },
                            )
                        }
                    },
                    enabled = !state.busy && isValidSosPin(pin),
                ) { Text("Resolve") }
            },
            dismissButton = {
                TextButton(
                    onClick = { sosResolvePinEventId = null },
                    enabled = !state.busy,
                ) { Text("Cancel") }
            },
        )
    }
    if (showSosAlarmDialog) {
        val event = activeAlarmSos
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = GuardianPalette.Error,
                contentColor = Color.White,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Emergency SOS",
                        tint = Color.White,
                        modifier = Modifier.size(64.dp),
                    )
                    Text(
                        text = "EMERGENCY SOS",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    Text(
                        text = if (event != null) {
                            "${state.selectedChild?.name ?: "Your child"} triggered an emergency alert."
                        } else {
                            "Emergency SOS received — loading live details..."
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    if (event != null) {
                        val coords = if (event.latitude != null && event.longitude != null) {
                            String.format(Locale.US, "%.4f, %.4f", event.latitude, event.longitude)
                        } else {
                            "Location unavailable"
                        }
                        Text(
                            text = "$coords · ${formatLocalTimestamp(event.created_at)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        event.note?.takeIf(String::isNotBlank)?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                    Button(
                        onClick = {
                            SosAlarmPlayer.stop()
                            viewModel.clearInstantSosAlert()
                            if (event != null) {
                                GuardianMessagingService.cancelLocalSosNotification(context, event.id)
                                silencedSosIds = silencedSosIds + event.id
                            }
                            showAlertsOverlay = false
                            selectedTab = 1
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 32.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = GuardianPalette.Error,
                        ),
                    ) {
                        Text(
                            text = "Stop Alarm & View Map",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
    promptRec?.let { recommendation ->
        val childId = state.selectedChild?.id
        val recKey = "${childId}:${recommendation.label}:${recommendation.reason}"
        val parsedAction = childId?.let { parseAiRecommendationAction(recommendation, it) }
        AlertDialog(
            onDismissRequest = { snoozedRecKeys = snoozedRecKeys + recKey },
            title = { Text("Suggested Action") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = recommendation.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = recommendation.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (parsedAction == null) {
                        Text(
                            text = "Open the dashboard suggestion card to review details.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (val action = parsedAction) {
                            is AiRecommendationAction.SetTimeLimit -> viewModel.savePolicy(
                                childUserId = action.childUserId,
                                packageName = action.request.package_name,
                                appName = action.request.app_name,
                                timeLimitMins = action.request.time_limit_mins,
                                isBlocked = action.request.is_blocked,
                            )
                            is AiRecommendationAction.CreateBedtime -> {
                                if (childId == action.childUserId) {
                                    viewModel.createChildSchedule(action.request)
                                }
                            }
                            null -> Unit
                        }
                        dismissedRecKeys = dismissedRecKeys + recKey
                    },
                    enabled = !state.busy && parsedAction != null,
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { snoozedRecKeys = snoozedRecKeys + recKey }) {
                        Text("Not Now")
                    }
                    TextButton(onClick = { dismissedRecKeys = dismissedRecKeys + recKey }) {
                        Text("Dismiss")
                    }
                }
            },
        )
    }
}

@Composable
private fun ParentFamilySyncingCard(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        GuardianCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text("Syncing family data...", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun PinnedEmergencySosBanner(
    events: List<SosEventDto>,
    busy: Boolean,
    onResolve: (Int) -> Unit,
) {
    val latestEvent = events.maxByOrNull { it.created_at } ?: return
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    if (events.size == 1) "Emergency SOS" else "${events.size} active Emergency SOS alerts",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "Latest · ${formatLocalTimestamp(latestEvent.created_at)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            TextButton(
                onClick = { onResolve(latestEvent.id) },
                enabled = !busy,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(
                    if (events.size == 1) "Resolve" else "Resolve latest",
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

private enum class RuleEditorChoice {
    ALLOWED,
    DAILY_LIMIT,
    BLOCKED,
}

@Composable
private fun ScheduleManagerCard(state: GuardianUiState, viewModel: GuardianViewModel) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var editingScheduleId by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf<Int?>(null)
    }
    var scheduleType by rememberSaveable { mutableStateOf("BEDTIME") }
    var start by rememberSaveable { mutableStateOf("21:00") }
    var end by rememberSaveable { mutableStateOf("07:00") }
    var selectedDays by rememberSaveable { mutableStateOf(setOf(0, 1, 2, 3, 4)) }
    var allowed by rememberSaveable { mutableStateOf(setOf<String>()) }
    var scheduleEnabled by rememberSaveable { mutableStateOf(true) }
    val days = listOf("M", "T", "W", "T", "F", "S", "S")
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Schedules (Bedtime & School)", style = MaterialTheme.typography.titleMedium)
                    Text("${state.childSchedules.count { it.enabled }} active schedule(s)", style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { showInfo = true }) { Icon(Icons.Default.HelpOutline, contentDescription = "Schedule information") }
                IconButton(onClick = {
                    if (expanded) {
                        expanded = false
                        editingScheduleId = null
                    } else {
                        expanded = true
                        editingScheduleId = null
                        scheduleEnabled = true
                    }
                }) {
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (expanded) "Collapse schedules" else "Expand schedules")
                }
            }
            if (showInfo) AlertDialog(
                onDismissRequest = { showInfo = false },
                confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Got it") } },
                title = { Text("Bedtime and school schedules") },
                text = { Text("These schedules block non-essential apps while active. Phone, emergency access, and apps you explicitly allow for study stay available.") },
            )
            Text("Saved schedules", style = MaterialTheme.typography.titleSmall)
            if (state.childSchedules.isEmpty()) {
                Text(
                    "No schedules saved yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.childSchedules.forEach { schedule ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            "${schedule.schedule_type}: ${schedule.start_time.take(5)}–${schedule.end_time.take(5)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            scheduleDaysLabel(schedule.days_of_week),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilterChip(
                        selected = schedule.enabled,
                        onClick = { viewModel.toggleChildSchedule(schedule, !schedule.enabled) },
                        label = { Text(if (schedule.enabled) "ON" else "OFF") },
                    )
                    TextButton(
                        onClick = {
                            editingScheduleId = schedule.id
                            scheduleType = schedule.schedule_type
                            start = schedule.start_time.take(5)
                            end = schedule.end_time.take(5)
                            selectedDays = schedule.days_of_week.toSet()
                            allowed = schedule.allowed_packages.toSet()
                            scheduleEnabled = schedule.enabled
                            expanded = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("Edit") }
                    TextButton(
                        onClick = { viewModel.deleteChildSchedule(schedule) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text("Delete") }
                }
            }
        }
        if (expanded) {
            val normalizedStart = if (start.length == 5) "$start:00" else start
            val normalizedEnd = if (end.length == 5) "$end:00" else end
            val isDuplicate = isDuplicateSchedule(
                schedules = state.childSchedules.filterNot {
                    it.id == editingScheduleId
                },
                scheduleType = scheduleType,
                daysOfWeek = selectedDays.toList(),
                startTime = normalizedStart,
                endTime = normalizedEnd,
            )
            AlertDialog(
                onDismissRequest = { expanded = false },
                shape = RoundedCornerShape(24.dp),
                icon = {
                    Surface(
                        shape = CircleShape,
                        color = GuardianPalette.Teal.copy(alpha = 0.12f),
                    ) {
                        Icon(
                            Icons.Default.Schedule,
                            contentDescription = null,
                            tint = Color(0xFF0F766E),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                },
                title = {
                    Text(if (editingScheduleId == null) "Create a schedule" else "Edit schedule")
                },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 480.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Choose when non-essential apps pause. Phone, emergency access, and allowed study apps remain available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                scheduleType == "BEDTIME",
                                { scheduleType = "BEDTIME" },
                                label = { Text("Bedtime") },
                            )
                            FilterChip(
                                scheduleType == "SCHOOL",
                                { scheduleType = "SCHOOL" },
                                label = { Text("School") },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                start,
                                { start = it },
                                label = { Text("Start HH:mm") },
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                end,
                                { end = it },
                                label = { Text("End HH:mm") },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            days.forEachIndexed { index, day ->
                                FilterChip(
                                    index in selectedDays,
                                    {
                                        selectedDays = if (index in selectedDays) {
                                            selectedDays - index
                                        } else {
                                            selectedDays + index
                                        }
                                    },
                                    label = { Text(day) },
                                )
                            }
                        }
                        if (isDuplicate) {
                            Text(
                                "This exact schedule already exists.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Text("Allowed apps", style = MaterialTheme.typography.labelLarge)
                        state.childApps.forEach { app ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    app.package_name in allowed,
                                    {
                                        allowed = if (app.package_name in allowed) {
                                            allowed - app.package_name
                                        } else {
                                            allowed + app.package_name
                                        }
                                    },
                                )
                                Text(app.app_name)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Schedule enabled", style = MaterialTheme.typography.labelMedium)
                            Switch(
                                checked = scheduleEnabled,
                                onCheckedChange = { scheduleEnabled = it },
                                colors = androidx.compose.material3.SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Color(0xFF0F766E),
                                    checkedBorderColor = Color(0xFF0F766E),
                                ),
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val request = com.guardianai.app.data.ScheduleWriteRequest(
                                schedule_type = scheduleType,
                                days_of_week = selectedDays.sorted(),
                                start_time = normalizedStart,
                                end_time = normalizedEnd,
                                enabled = scheduleEnabled,
                                allowed_packages = allowed.toList(),
                            )
                            editingScheduleId?.let { scheduleId ->
                                viewModel.updateChildSchedule(scheduleId, request)
                            } ?: viewModel.createChildSchedule(request)
                            expanded = false
                            editingScheduleId = null
                        },
                        enabled = state.selectedChild != null &&
                            selectedDays.isNotEmpty() &&
                            start.matches(Regex("\\d{2}:\\d{2}")) &&
                            end.matches(Regex("\\d{2}:\\d{2}")) &&
                            !isDuplicate,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF0F766E),
                        ),
                    ) {
                        Text(if (editingScheduleId == null) "Create schedule" else "Save schedule")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { expanded = false }) { Text("Cancel") }
                },
            )
        }
    }
}

private enum class ParentRulesSection {
    MENU,
    PAYMENTS,
    SCHEDULES,
    APPS,
    AGE_TIER,
}

@Composable
private fun ParentRulesScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    initialEditorApp: ParentInstalledAppDto?,
    onInitialEditorConsumed: () -> Unit,
) {
    val children = state.family?.members.orEmpty().filter { it.role == UserRole.CHILD }
    val selectedChild = state.selectedChild
    var activeSection by rememberSaveable(selectedChild?.id) {
        mutableStateOf(ParentRulesSection.MENU)
    }
    var searchText by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf("All") }
    var showAllApps by rememberSaveable(selectedChild?.id) { mutableStateOf(false) }
    var editorApp by remember { mutableStateOf<ParentInstalledAppDto?>(null) }
    var editorChoice by rememberSaveable { mutableStateOf(RuleEditorChoice.ALLOWED) }
    var timeLimitText by rememberSaveable { mutableStateOf("") }
    var showManualEntry by rememberSaveable { mutableStateOf(false) }
    var manualAppName by rememberSaveable { mutableStateOf("") }
    var manualPackageName by rememberSaveable { mutableStateOf("") }
    var confirmClearAll by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialEditorApp) {
        initialEditorApp?.let { requestedApp ->
            val app = state.childApps.firstOrNull {
                it.package_name == requestedApp.package_name
            } ?: requestedApp
            activeSection = ParentRulesSection.APPS
            editorChoice = when {
                app.is_blocked -> RuleEditorChoice.BLOCKED
                app.time_limit_mins != null -> RuleEditorChoice.DAILY_LIMIT
                else -> RuleEditorChoice.ALLOWED
            }
            timeLimitText = app.time_limit_mins?.toString().orEmpty()
            editorApp = app
            onInitialEditorConsumed()
        }
    }
    val filteredApps = state.childApps.filter { app ->
        val matchesSearch = searchText.isBlank() ||
            app.app_name.contains(searchText, ignoreCase = true) ||
            app.category.contains(searchText, ignoreCase = true)
        val matchesFilter = when (selectedFilter) {
            "With rules" -> app.is_blocked || app.time_limit_mins != null
            "Games" -> app.category == "game"
            "Social" -> app.category == "social"
            "Entertainment" -> app.category == "entertainment"
            else -> true
        }
        matchesSearch && matchesFilter
    }
    val visibleApps = if (showAllApps || searchText.isNotBlank() || selectedFilter != "All") {
        filteredApps
    } else {
        filteredApps.take(8)
    }
    val paymentSummarySubtitle = when (state.parentPaymentSummary?.rule?.mode) {
        "BLOCKED" -> "Payments paused"
        "ALLOWANCE_LIMITED" -> "Allowance limit active"
        "APPROVAL_REQUIRED" -> "Ask parent before purchases"
        else -> "Manage UPI & Play Store limits"
    }
    val activeScheduleCount = state.childSchedules.count { it.enabled }
    val scheduleSubtitle = if (activeScheduleCount == 0) {
        "No active schedules"
    } else {
        "$activeScheduleCount active schedule${if (activeScheduleCount == 1) "" else "s"}"
    }
    val appsWithRulesCount = state.childApps.count { it.is_blocked || it.time_limit_mins != null }
    val appsSubtitle = if (state.childApps.isEmpty()) {
        "Sync child device to view apps"
    } else {
        "${state.childApps.size} apps · $appsWithRulesCount with rules"
    }
    val ageTierSubtitle = when (state.selectedChildAgeGroup) {
        "KIDS_6_10" -> "Kids (6–10)"
        "PRETEEN_11_14" -> "Preteen (11–14)"
        "TEEN_15_17" -> "Teen (15–17)"
        else -> "Set age-appropriate defaults"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (activeSection) {
            ParentRulesSection.MENU -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Rules", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Set clear limits for ${selectedChild?.name ?: "your child"}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { confirmClearAll = true },
                                enabled = selectedChild != null && !state.busy,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) {
                                Text("Clear all")
                            }
                            IconButton(
                                onClick = viewModel::refreshSelectedChildApps,
                                enabled = selectedChild != null && !state.busy,
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh installed apps")
                            }
                        }
                    }
                }
                item {
                    ChildSelector(
                        children = children,
                        selectedChild = selectedChild,
                        onSelect = viewModel::selectChild,
                    )
                }
                item {
                    GuardianCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text("Instant Lock", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (state.selectedChildInstantLocked) {
                                        "On · restricted apps paused"
                                    } else {
                                        "Off · family rules apply"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.selectedChildInstantLocked,
                                onCheckedChange = { locked ->
                                    selectedChild?.let {
                                        viewModel.setChildInstantLock(it.id, locked)
                                    }
                                },
                                enabled = selectedChild != null && !state.busy,
                            )
                        }
                    }
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.Lock,
                        title = "Payment & Purchase Limits",
                        subtitle = paymentSummarySubtitle,
                        onClick = { activeSection = ParentRulesSection.PAYMENTS },
                    )
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.Schedule,
                        title = "Schedules & Bedtime",
                        subtitle = scheduleSubtitle,
                        onClick = { activeSection = ParentRulesSection.SCHEDULES },
                    )
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.Apps,
                        title = "App Limits & Installed Apps",
                        subtitle = appsSubtitle,
                        onClick = { activeSection = ParentRulesSection.APPS },
                    )
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.Tune,
                        title = "Child Age Tier",
                        subtitle = ageTierSubtitle,
                        onClick = { activeSection = ParentRulesSection.AGE_TIER },
                    )
                }
            }

            ParentRulesSection.PAYMENTS -> {
                item {
                    StudyHubBackHeader("Payment & Purchase Limits") {
                        activeSection = ParentRulesSection.MENU
                    }
                }
                item { ParentPaymentLimitsCard(state, viewModel) }
            }

            ParentRulesSection.SCHEDULES -> {
                item {
                    StudyHubBackHeader("Schedules & Bedtime") {
                        activeSection = ParentRulesSection.MENU
                    }
                }
                item { ScheduleManagerCard(state, viewModel) }
            }

            ParentRulesSection.AGE_TIER -> {
                item {
                    StudyHubBackHeader("Child Age Tier") {
                        activeSection = ParentRulesSection.MENU
                    }
                }
                item {
                    GuardianCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Child experience", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Changing the age tier applies its app-limit and schedule defaults. Existing schedules are replaced; privacy sharing choices stay unchanged.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    "KIDS_6_10" to "6–10",
                                    "PRETEEN_11_14" to "11–14",
                                    "TEEN_15_17" to "15–17",
                                ).forEach { (tier, label) ->
                                    FilterChip(
                                        selected = state.selectedChildAgeGroup == tier,
                                        onClick = {
                                            selectedChild?.let { viewModel.setChildAgeGroup(it.id, tier) }
                                        },
                                        enabled = selectedChild != null && !state.busy,
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            ParentRulesSection.APPS -> {
                item {
                    StudyHubBackHeader("App Limits & Installed Apps") {
                        activeSection = ParentRulesSection.MENU
                    }
                }
                item {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Search apps or categories") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchText.isNotEmpty()) {
                                IconButton(onClick = { searchText = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                    )
                }
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("All", "With rules", "Games", "Social", "Entertainment").forEach { filter ->
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(filter) },
                            )
                        }
                    }
                }

                if (selectedChild == null) {
                    item {
                        GuardianCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "Pair a child device to manage installed apps.",
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                } else if (state.childApps.isEmpty()) {
                    item {
                        GuardianCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("No installed apps synced yet.")
                                Text(
                                    "Refresh after the child’s device has connected to GuardianAI.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    item {
                        Text(
                            "${filteredApps.size} apps",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(visibleApps, key = ParentInstalledAppDto::package_name) { app ->
                        val openEditor: () -> Unit = {
                            editorChoice = when {
                                app.is_blocked -> RuleEditorChoice.BLOCKED
                                app.time_limit_mins != null -> RuleEditorChoice.DAILY_LIMIT
                                else -> RuleEditorChoice.ALLOWED
                            }
                            timeLimitText = app.time_limit_mins?.toString().orEmpty()
                            editorApp = app
                        }
                        val status = when {
                            app.is_blocked -> "Blocked"
                            app.time_limit_mins != null -> "${app.time_limit_mins} min/day"
                            else -> "Allowed"
                        }
                        GuardianCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = openEditor),
                            tonal = false,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        app.app_name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${app.category.replaceFirstChar(Char::uppercase)} · $status",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                TextButton(
                                    onClick = openEditor,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text("Edit")
                                }
                            }
                        }
                    }
                    if (searchText.isBlank() && selectedFilter == "All" && filteredApps.size > 8) {
                        item {
                            TextButton(
                                onClick = { showAllApps = !showAllApps },
                            ) {
                                Text(
                                    if (showAllApps) {
                                        "Show less"
                                    } else {
                                        "Show all (${filteredApps.size})"
                                    },
                                )
                            }
                        }
                    }
                    if (filteredApps.isEmpty()) {
                        item {
                            Text(
                                "No apps match this search or filter.",
                                modifier = Modifier.padding(vertical = 12.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    TextButton(
                        onClick = { showManualEntry = true },
                        enabled = selectedChild != null,
                    ) {
                        Text("App not listed? Add package manually")
                    }
                }
            }
        }
    }

    editorApp?.let { app ->
        val parsedTimeLimit = timeLimitText.toIntOrNull()
        AlertDialog(
            onDismissRequest = { editorApp = null },
            shape = RoundedCornerShape(24.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = GuardianPalette.Teal.copy(alpha = 0.12f),
                    ) {
                        Icon(
                            Icons.Default.Apps,
                            contentDescription = null,
                            tint = Color(0xFF0F766E),
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Text("Rule for ${app.app_name}")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Choose a clear boundary that fits your family's agreement.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RuleEditorChoice.entries.forEach { choice ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editorChoice = choice },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = editorChoice == choice,
                                onClick = { editorChoice = choice },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = when (choice) {
                                        RuleEditorChoice.ALLOWED -> MaterialTheme.colorScheme.secondary
                                        RuleEditorChoice.BLOCKED -> MaterialTheme.colorScheme.error
                                        RuleEditorChoice.DAILY_LIMIT -> MaterialTheme.colorScheme.tertiary
                                    },
                                ),
                            )
                            Text(
                                when (choice) {
                                    RuleEditorChoice.ALLOWED -> "Allowed (no limit)"
                                    RuleEditorChoice.DAILY_LIMIT -> "Daily time limit"
                                    RuleEditorChoice.BLOCKED -> "Block app completely"
                                },
                            )
                        }
                    }
                    if (editorChoice == RuleEditorChoice.DAILY_LIMIT) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(15, 30, 60, 120).forEach { minutes ->
                                FilterChip(
                                    selected = timeLimitText == minutes.toString(),
                                    onClick = { timeLimitText = minutes.toString() },
                                    label = { Text("${minutes}m") },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = timeLimitText,
                            onValueChange = { timeLimitText = it.filter(Char::isDigit).take(10) },
                            label = { Text("Custom minutes per day") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedChild?.let { child ->
                            viewModel.savePolicy(
                                childUserId = child.id,
                                packageName = app.package_name,
                                appName = app.app_name,
                                timeLimitMins = if (
                                    editorChoice == RuleEditorChoice.DAILY_LIMIT
                                ) {
                                    parsedTimeLimit
                                } else {
                                    null
                                },
                                isBlocked = editorChoice == RuleEditorChoice.BLOCKED,
                            )
                        }
                        editorApp = null
                    },
                    enabled = selectedChild != null &&
                        (editorChoice != RuleEditorChoice.DAILY_LIMIT || parsedTimeLimit != null),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF0F766E),
                    ),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editorApp = null }) { Text("Cancel") }
            },
        )
    }

    if (showManualEntry) {
        AlertDialog(
            onDismissRequest = { showManualEntry = false },
            title = { Text("Add an app manually") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Use this only if the installed app is missing from the list.")
                    OutlinedTextField(
                        value = manualAppName,
                        onValueChange = { manualAppName = it },
                        label = { Text("App name") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = manualPackageName,
                        onValueChange = { manualPackageName = it },
                        label = { Text("Android package name") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = manualAppName.trim()
                        val packageName = manualPackageName.trim()
                        if (name.isNotEmpty() && packageName.isNotEmpty()) {
                            editorChoice = RuleEditorChoice.ALLOWED
                            timeLimitText = ""
                            editorApp = ParentInstalledAppDto(
                                package_name = packageName,
                                app_name = name,
                                category = "other",
                                is_blocked = false,
                            )
                            showManualEntry = false
                            manualAppName = ""
                            manualPackageName = ""
                        }
                    },
                    enabled = manualAppName.isNotBlank() && manualPackageName.isNotBlank(),
                ) {
                    Text("Choose rule")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualEntry = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmClearAll && selectedChild != null) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("Clear all rules?") },
            text = {
                Text("This removes every app limit and schedule for ${selectedChild.name} and turns off Instant Lock.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearAll = false
                        viewModel.clearAllChildRules(selectedChild.id)
                    },
                ) { Text("Clear all") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearAll = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ParentAlertsScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    var reviewedExpanded by rememberSaveable { mutableStateOf(false) }
    var grayZoneExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedAlertFilter by rememberSaveable { mutableStateOf("All") }
    val showFlaggedNotifications =
        !state.flaggedNotificationsPausedByConsent && state.selectedChild != null
    val safetyTypes = setOf(
        "FLAGGED_SEARCH",
        "FLAGGED_NOTIFICATION",
        "PERMISSION_TAMPER",
        "MOCK_GPS_DETECTED",
    )
    val paymentTypes = setOf("PURCHASE_ATTEMPT", "PAYMENT_LIMIT_REACHED")
    val zoneTypes = setOf("GEOFENCE_ENTRY", "GEOFENCE_EXIT", "RESTRICTED_ZONE_ENTRY")
    fun matchesSelectedAlertFilter(alertType: String): Boolean = when (selectedAlertFilter) {
        "Safety" -> alertType in safetyTypes
        "Payments" -> alertType in paymentTypes
        "Zones" -> alertType in zoneTypes
        "Requests" -> false
        else -> true
    }

    val showDetailedSafety = showFlaggedNotifications &&
        selectedAlertFilter in setOf("All", "Safety")
    val allUnreviewedNotifications = state.flaggedNotifications.filterNot { it.parent_ack }
    val unreviewedNotifications = if (showDetailedSafety) {
        allUnreviewedNotifications
    } else {
        emptyList()
    }
    val lowUnreviewedNotifications = unreviewedNotifications.filter { it.severity.name == "LOW" }
    val prominentUnreviewedNotifications = unreviewedNotifications.filter { it.severity.name != "LOW" }
    val reviewedNotifications = if (showDetailedSafety) {
        state.flaggedNotifications.filter { it.parent_ack }
    } else {
        emptyList()
    }
    val parseEpoch: (String) -> Long = ::alertTimestampEpoch
    val detailedFlaggedEpochs = if (showFlaggedNotifications) {
        state.flaggedNotifications.map { parseEpoch(it.created_at) }
    } else {
        emptyList()
    }
    val reviewedAlerts = state.alerts.filter { alert ->
        alert.is_read &&
            alert.alert_type != "SOS" &&
            matchesSelectedAlertFilter(alert.alert_type) &&
            !(alert.alert_type == "FLAGGED_NOTIFICATION" &&
                detailedFlaggedEpochs.any { flaggedTs ->
                    kotlin.math.abs(parseEpoch(alert.created_at) - flaggedTs) <= 90_000L
                })
    }
    val hasMarkableUnread =
        state.alerts.any { !it.is_read && it.alert_type != "SOS" } ||
            (showFlaggedNotifications && allUnreviewedNotifications.isNotEmpty())
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Safety & device alerts", style = MaterialTheme.typography.titleLarge)
                if (hasMarkableUnread) {
                    OutlinedButton(
                        onClick = {
                            reviewedExpanded = true
                            viewModel.markAllAlertsRead()
                        },
                        enabled = !state.busy,
                    ) {
                        Text("Mark all read")
                    }
                }
            }
        }
        item {
            ChildSelector(
                children = state.family?.members.orEmpty().filter { it.role == UserRole.CHILD },
                selectedChild = state.selectedChild,
                onSelect = viewModel::selectChild,
            )
        }
        val pendingRequests = state.childRequests.filter {
            it.status.equals("PENDING", ignoreCase = true)
        }
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("All", "Safety", "Payments", "Zones", "Requests").forEach { filter ->
                    FilterChip(
                        selected = selectedAlertFilter == filter,
                        onClick = { selectedAlertFilter = filter },
                        label = { Text(filter) },
                    )
                }
            }
        }
        if ((selectedAlertFilter == "All" || selectedAlertFilter == "Requests") &&
            pendingRequests.isNotEmpty()
        ) {
            item {
                Text("Extra-time requests", style = MaterialTheme.typography.titleMedium)
            }
            items(pendingRequests, key = { "request-${it.id}" }) { request ->
                ExtraTimeRequestCard(request, state.busy, viewModel::resolveChildRequest)
            }
        }
        if (selectedAlertFilter == "Requests" && pendingRequests.isEmpty()) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No pending requests right now",
                        modifier = Modifier.padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val unifiedAlerts = buildList<Pair<Long, @Composable () -> Unit>> {
            if (showDetailedSafety) {
                prominentUnreviewedNotifications.forEach { flagged ->
                    add(
                        parseEpoch(flagged.created_at) to {
                            FlaggedNotificationCard(
                                alert = flagged,
                                busy = state.busy,
                                onAcknowledge = {
                                    reviewedExpanded = true
                                    viewModel.acknowledgeFlaggedNotification(it)
                                },
                            )
                        },
                    )
                }
            }
            if (selectedAlertFilter != "Requests") {
                state.alerts.filter { alert ->
                    val isDuplicateGenericFlagged =
                        alert.alert_type == "FLAGGED_NOTIFICATION" &&
                            detailedFlaggedEpochs.any { flaggedTs ->
                                kotlin.math.abs(parseEpoch(alert.created_at) - flaggedTs) <= 90_000L
                            }
                    if (isDuplicateGenericFlagged) return@filter false
                    if (alert.is_read && alert.alert_type != "SOS") return@filter false
                    matchesSelectedAlertFilter(alert.alert_type)
                }.forEach { alert ->
                    add(
                        parseEpoch(alert.created_at) to {
                        val urgentTypes = setOf(
                            "PURCHASE_ATTEMPT",
                            "PAYMENT_LIMIT_REACHED",
                            "FLAGGED_SEARCH",
                            "PERMISSION_TAMPER",
                        )
                        val isUrgentType = alert.alert_type in urgentTypes
                        val isHighRiskFlag = alert.severity.equals("CRITICAL", ignoreCase = true) &&
                            alert.alert_type in setOf("FLAGGED_NOTIFICATION", "FLAGGED_SEARCH")
                        val alertTitle = when (alert.alert_type) {
                            "PURCHASE_ATTEMPT" -> "Purchase Attempt"
                            "PAYMENT_LIMIT_REACHED" -> "Allowance Limit Reached"
                            "FLAGGED_SEARCH" -> "Search Safety Alert"
                            "PERMISSION_TAMPER" -> "Safety Permission Off"
                            else -> alert.alert_type.replace('_', ' ')
                        }
                        GuardianCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isHighRiskFlag) {
                                        Modifier.border(
                                            BorderStroke(1.dp, Color(0xFFDC2626)),
                                            RoundedCornerShape(16.dp),
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        alertTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                        color = if ((isUrgentType || isHighRiskFlag) && !alert.is_read) {
                                            Color(0xFFDC2626)
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    StatusPill(
                                        label = if (alert.is_read) "Read" else "New",
                                        active = alert.is_read,
                                    )
                                }
                                Text(
                                    alert.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        formatLocalTimestamp(alert.created_at),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!alert.is_read) {
                                        FilledTonalButton(
                                            modifier = Modifier.heightIn(min = 32.dp),
                                            onClick = {
                                                reviewedExpanded = true
                                                viewModel.markAlertRead(alert.id)
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            colors = ButtonDefaults.filledTonalButtonColors(
                                                containerColor = Color(0xFFE6F7F2),
                                                contentColor = Color(0xFF065F46),
                                            ),
                                        ) {
                                            Text("Mark read", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                        },
                    )
                }
            }
        }.sortedByDescending { it.first }

        if (state.flaggedNotificationsPausedByConsent) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Notification content alerts hidden by child's privacy setting.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (selectedAlertFilter != "Requests" &&
            unifiedAlerts.isEmpty() &&
            (!showFlaggedNotifications || lowUnreviewedNotifications.isEmpty()) &&
            reviewedNotifications.isEmpty() &&
            reviewedAlerts.isEmpty()
        ) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "No alerts right now",
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        }
        if (selectedAlertFilter != "Requests") {
            items(unifiedAlerts.size, key = { index -> "unified-alert-$selectedAlertFilter-$index" }) { index ->
                unifiedAlerts[index].second()
            }
        }
        if ((selectedAlertFilter == "All" || selectedAlertFilter == "Safety") &&
            showFlaggedNotifications &&
            lowUnreviewedNotifications.isNotEmpty()
        ) {
            item {
                TextButton(onClick = { grayZoneExpanded = !grayZoneExpanded }) {
                    Text(
                        if (grayZoneExpanded) {
                            "Hide Possible / gray-zone (${lowUnreviewedNotifications.size})"
                        } else {
                            "Possible / gray-zone (${lowUnreviewedNotifications.size})"
                        },
                    )
                }
            }
            if (grayZoneExpanded) {
                items(lowUnreviewedNotifications, key = { "flagged-low-${it.id}" }) { alert ->
                    FlaggedNotificationCard(
                        alert = alert,
                        busy = state.busy,
                        onAcknowledge = {
                            reviewedExpanded = true
                            viewModel.acknowledgeFlaggedNotification(it)
                        },
                    )
                }
            }
        }
        val reviewedItems = buildList<Pair<Long, @Composable () -> Unit>> {
            reviewedNotifications.forEach { alert ->
                add(
                    parseEpoch(alert.created_at) to {
                        FlaggedNotificationCard(
                            alert = alert,
                            busy = true,
                            onAcknowledge = {},
                        )
                    },
                )
            }
            reviewedAlerts.forEach { alert ->
                add(
                    parseEpoch(alert.created_at) to {
                        ReviewedParentAlertCard(alert)
                    },
                )
            }
        }.sortedByDescending { it.first }
        if (selectedAlertFilter != "Requests" && reviewedItems.isNotEmpty()) {
            item {
                TextButton(onClick = { reviewedExpanded = !reviewedExpanded }) {
                    Text(
                        if (reviewedExpanded) {
                            "Hide reviewed (${reviewedItems.size})"
                        } else {
                            "Reviewed (${reviewedItems.size})"
                        },
                    )
                }
            }
            if (reviewedExpanded) {
                items(
                    reviewedItems.size,
                    key = { index -> "reviewed-alert-$selectedAlertFilter-$index" },
                ) { index ->
                    reviewedItems[index].second()
                }
            }
        }
    }
}

@Composable
private fun ReviewedParentAlertCard(alert: com.guardianai.app.data.AlertDto) {
    val title = when (alert.alert_type) {
        "PURCHASE_ATTEMPT" -> "Purchase Attempt"
        "PAYMENT_LIMIT_REACHED" -> "Allowance Limit Reached"
        "FLAGGED_SEARCH" -> "Search Safety Alert"
        "PERMISSION_TAMPER" -> "Safety Permission Off"
        else -> alert.alert_type.replace('_', ' ').replaceFirstChar(Char::uppercase)
    }
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(label = "Read", active = true)
            }
            Text(
                alert.message,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatLocalTimestamp(alert.created_at),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FlaggedNotificationCard(
    alert: com.guardianai.app.data.FlaggedNotificationDto,
    busy: Boolean,
    onAcknowledge: (com.guardianai.app.data.FlaggedNotificationDto) -> Unit,
) {
    var expanded by rememberSaveable(alert.id) { mutableStateOf(false) }
    val severity = alert.severity.name
    val highRisk = severity == "HIGH" ||
        (severity == "MEDIUM" &&
            (alert.category.contains("harass", ignoreCase = true) ||
                alert.category.contains("bully", ignoreCase = true)))
    val severityColor = when {
        highRisk -> Color(0xFFDC2626)
        severity == "MEDIUM" -> Color(0xFFB45309)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val severitySurface = when {
        highRisk -> Color(0xFFFFF1F2)
        severity == "MEDIUM" -> Color(0xFFFFF7ED)
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(16.dp),
        color = severitySurface,
        border = BorderStroke(
            1.dp,
            when {
                highRisk -> Color(0xFFFECACA)
                severity == "MEDIUM" -> Color(0xFFFED7AA)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        tonalElevation = 0.5.dp,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (highRisk) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "High-risk notification",
                        tint = Color(0xFFDC2626),
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
                Text(
                    if (alert.category.equals("on_device_ml_high_risk", ignoreCase = true)) {
                        "Possible harmful message"
                    } else {
                        alert.category.replace('_', ' ').replaceFirstChar(Char::uppercase)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = when {
                        highRisk -> Color(0xFFFEE2E2)
                        severity == "MEDIUM" -> Color(0xFFFFEDD5)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = severityColor,
                ) {
                    Text(
                        severity,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(
                alert.scrubbed_excerpt,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${friendlyNotificationAppName(alert.source_app)} · ${formatLocalTimestamp(alert.created_at)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!alert.parent_ack) {
                    FilledTonalButton(
                        modifier = Modifier.heightIn(min = 32.dp),
                        onClick = { onAcknowledge(alert) },
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFFE6F7F2),
                            contentColor = Color(0xFF065F46),
                        ),
                    ) { Text("Mark read", style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
}

internal fun friendlyNotificationAppName(sourceApp: String): String {
    return when (sourceApp.trim().lowercase(Locale.ROOT)) {
        "com.whatsapp", "com.whatsapp.w4b", "whatsapp", "whatsapp messenger" -> "WhatsApp"
        "com.instagram.android", "instagram" -> "Instagram"
        "org.telegram.messenger", "telegram" -> "Telegram"
        "com.snapchat.android", "snapchat" -> "Snapchat"
        "com.google.android.chrome", "chrome" -> "Chrome"
        "com.google.android.youtube", "youtube" -> "YouTube"
        "com.google.android.googlequicksearchbox", "google" -> "Google"
        "com.google.android.apps.messaging", "messages" -> "Messages"
        "com.facebook.orca", "messenger" -> "Messenger"
        "com.discord", "discord" -> "Discord"
        else -> sourceApp
    }
}

private fun alertTimestampEpoch(timestamp: String): Long =
    runCatching { java.time.Instant.parse(timestamp).toEpochMilli() }
        .getOrElse {
            runCatching {
                java.time.OffsetDateTime.parse(timestamp).toInstant().toEpochMilli()
            }.getOrDefault(0L)
        }

@Composable
private fun ExtraTimeRequestCard(
    request: com.guardianai.app.data.ChildRequestDto,
    busy: Boolean,
    onResolve: (com.guardianai.app.data.ChildRequestDto, Int?) -> Unit,
) {
    var customMinutesText by rememberSaveable(request.id) { mutableStateOf("") }
    val customMinutes = customMinutesText.toIntOrNull()?.takeIf { it in 1..1_440 }
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${request.app_name}: ${request.requested_mins} min requested",
                style = MaterialTheme.typography.titleMedium,
            )
            request.reason?.let { Text(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onResolve(request, 15) }, enabled = !busy) {
                    Text("Approve 15 min")
                }
                OutlinedButton(onClick = { onResolve(request, 30) }, enabled = !busy) {
                    Text("Approve 30 min")
                }
                TextButton(onClick = { onResolve(request, null) }, enabled = !busy) {
                    Text("Deny")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = customMinutesText,
                    onValueChange = { customMinutesText = it.filter(Char::isDigit).take(4) },
                    modifier = Modifier.weight(1f),
                    label = { Text("Custom mins") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                OutlinedButton(
                    onClick = { customMinutes?.let { onResolve(request, it) } },
                    enabled = customMinutes != null && !busy,
                ) {
                    Text("Custom Approve")
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ParentSafetyTab(state: GuardianUiState, viewModel: GuardianViewModel) {
    var pullRefreshing by remember { mutableStateOf(false) }
    var pullRefreshStarted by remember { mutableStateOf(false) }
    val selectedChildId = state.selectedChild?.id
    var addingZone by rememberSaveable(selectedChildId) { mutableStateOf(false) }
    var zoneType by rememberSaveable(selectedChildId) { mutableStateOf("SAFE") }
    var diameterText by rememberSaveable(selectedChildId) { mutableStateOf("400") }
    var validationError by rememberSaveable(selectedChildId) { mutableStateOf<String?>(null) }
    var sosResolvePinEventId by remember { mutableStateOf<Int?>(null) }
    var resolveSosPinText by rememberSaveable { mutableStateOf("") }
    val children = state.family?.members.orEmpty().filter {
        it.role == UserRole.CHILD
    }
    val activeSosEvents = state.selectedChildSosEvents.filterNot { it.resolved }
    val parsedDiameter = diameterText.toIntOrNull()
    val previewRadiusMeters = parsedDiameter
        ?.takeIf { it in MIN_ZONE_DIAMETER_METERS..MAX_ZONE_DIAMETER_METERS }
        ?.let(::diameterToRadiusMeters)

    LaunchedEffect(selectedChildId) {
        viewModel.clearGeofenceLocation()
    }
    LaunchedEffect(pullRefreshing, state.busy) {
        if (pullRefreshing && state.busy) {
            pullRefreshStarted = true
        } else if (pullRefreshing && pullRefreshStarted && !state.busy) {
            pullRefreshing = false
            pullRefreshStarted = false
        }
    }

    PullToRefreshBox(
        isRefreshing = pullRefreshing && state.busy,
        onRefresh = {
            if (!pullRefreshing && !state.busy) {
                pullRefreshing = true
                pullRefreshStarted = false
                viewModel.refreshParentDashboard()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { Text("Safety & location", style = MaterialTheme.typography.titleLarge) }
            if (children.size > 1) {
                item {
                    ChildSelector(
                        children = children,
                        selectedChild = state.selectedChild,
                        onSelect = viewModel::selectChild,
                    )
                }
            }
            if (activeSosEvents.isNotEmpty()) {
                item {
                    SosEmergencyBannerCard(
                        activeSosEvents = activeSosEvents,
                        childName = state.selectedChild?.name ?: "child",
                        busy = state.busy,
                        hasPin = state.sosPinStatus.has_pin,
                        onResolveDirect = { id -> viewModel.resolveSos(id) },
                        onRequestPinResolve = { sosResolvePinEventId = it },
                    )
                }
            }
            item {
                LocationDashboardCard(state = state, viewModel = viewModel)
            }
            item {
                SafetyNetDashboardCard(
                    state = state,
                    viewModel = viewModel,
                    addingZone = addingZone,
                    onAddingZoneChange = { addingZone = it },
                    zoneType = zoneType,
                    onZoneTypeChange = { zoneType = it },
                    diameterText = diameterText,
                    onDiameterTextChange = { diameterText = it },
                    previewRadiusMeters = previewRadiusMeters,
                    validationError = validationError,
                    onValidationErrorChange = { validationError = it },
                )
            }
        }
    }
    sosResolvePinEventId?.let { sosId ->
        var pinError by rememberSaveable(sosId) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { if (!state.busy) sosResolvePinEventId = null },
            title = { Text("Enter SOS PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = resolveSosPinText,
                        onValueChange = {
                            resolveSosPinText = it.filter(Char::isDigit).take(6)
                            pinError = null
                        },
                        label = { Text("4–6 digit PIN") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        singleLine = true,
                        isError = pinError != null,
                    )
                    pinError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (isValidSosPin(resolveSosPinText)) {
                            pinError = null
                            viewModel.resolveSosWithPin(
                                sosId = sosId,
                                pin = resolveSosPinText,
                                onError = { msg -> pinError = msg },
                                onSuccess = {
                                    sosResolvePinEventId = null
                                    resolveSosPinText = ""
                                },
                            )
                        }
                    },
                    enabled = !state.busy && isValidSosPin(resolveSosPinText),
                ) { Text("Resolve") }
            },
            dismissButton = {
                TextButton(
                    onClick = { sosResolvePinEventId = null },
                    enabled = !state.busy,
                ) { Text("Cancel") }
            },
        )
    }
}

private enum class ParentHomeSection {
    OVERVIEW,
    APP_ACTIVITY,
    FORECAST,
    WEEKLY_REPORT,
    ASK_AI,
    FOCUS_SESSIONS,
    WEEKLY_GOALS,
}

internal const val FORECAST_AND_AI_TILE_LABEL = "Forecast & AI"

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ParentDashboard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    onViewAlerts: () -> Unit,
) {
    var pullRefreshing by remember { mutableStateOf(false) }
    var pullRefreshStarted by remember { mutableStateOf(false) }
    var activeSection by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf(ParentHomeSection.OVERVIEW)
    }
    val children = state.family?.members.orEmpty().filter {
        it.role == UserRole.CHILD
    }
    LaunchedEffect(pullRefreshing, state.busy) {
        if (pullRefreshing && state.busy) {
            pullRefreshStarted = true
        } else if (pullRefreshing && pullRefreshStarted && !state.busy) {
            pullRefreshing = false
            pullRefreshStarted = false
        }
    }

    var parentAiDraft by rememberSaveable(state.selectedChild?.id) { mutableStateOf("") }
    var hiddenParentAiHistoryIds by remember(state.selectedChild?.id) {
        mutableStateOf(emptySet<String>())
    }

    val standaloneAskAi = activeSection == ParentHomeSection.ASK_AI
    if (standaloneAskAi) {
        val selectedChild = state.selectedChild
        val childHistory = if (selectedChild != null) {
            state.parentAiHistory.filter { it.childUserId == selectedChild.id }
        } else {
            emptyList()
        }
        val chatMessages = childHistory
            .filterNot { it.generatedAt in hiddenParentAiHistoryIds }
            .reversed()
            .flatMap { item ->
                listOf(
                    ChatUiMessage(
                        id = "p-u-${item.generatedAt}",
                        isUser = true,
                        text = item.question,
                    ),
                    ChatUiMessage(
                        id = "p-a-${item.generatedAt}",
                        isUser = false,
                        text = item.answer,
                        badge = if (item.source == "gemini") "AI Assistant" else "Fallback",
                        rulePlanChildUserId = item.childUserId,
                        proposedRules = item.proposedRules,
                        rulePlanStatus = item.rulePlanStatus,
                        rulePlanError = item.rulePlanError,
                    ),
                )
            }
        val quickPrompts = if (selectedChild != null) {
            listOf(
                "AI Habit Insight" to {
                    viewModel.askParentAi(selectedChild.id, "", "HABIT_INSIGHT")
                },
                "Digital Biomarkers" to {
                    viewModel.askParentAi(selectedChild.id, "", "BIOMARKERS")
                },
                "Suggestions" to {
                    viewModel.askParentAi(selectedChild.id, "", "SUGGESTIONS")
                },
            )
        } else {
            emptyList()
        }
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        StudyHubBackHeader(
                            if (standaloneAskAi) "Ask AI" else "AI Habits & Insights",
                        ) {
                            activeSection = ParentHomeSection.OVERVIEW
                        }
                    }
                    if (chatMessages.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                hiddenParentAiHistoryIds =
                                    hiddenParentAiHistoryIds + childHistory.map { it.generatedAt }
                                parentAiDraft = ""
                            },
                        ) {
                            Text("New chat")
                        }
                    }
                }
            }
            GuardianChatView(
                messages = chatMessages,
                draft = parentAiDraft,
                onDraftChange = { parentAiDraft = it.take(400) },
                onSend = {
                    val trimmed = parentAiDraft.trim()
                    if (selectedChild != null && trimmed.isNotEmpty()) {
                        viewModel.askParentAi(selectedChild.id, trimmed, "CUSTOM")
                        parentAiDraft = ""
                    }
                },
                loading = state.parentAiLoading,
                placeholder = "Ask about habits, sleep, or focus...",
                emptyTitle = "Ask GuardianAI",
                emptySubtitle = if (selectedChild != null) {
                    "Consent-aware coaching tips for ${selectedChild.name}."
                } else {
                    "Select a child to ask about wellbeing insights."
                },
                quickPrompts = quickPrompts,
                errorText = state.parentAiError,
                onApproveRulePlan = viewModel::applyParentAiRulePlan,
                onDismissRulePlan = viewModel::dismissParentAiRulePlan,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    PullToRefreshBox(
        isRefreshing = pullRefreshing && state.busy,
        onRefresh = {
            if (!pullRefreshing && !state.busy) {
                pullRefreshing = true
                pullRefreshStarted = false
                viewModel.refreshParentDashboard()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (activeSection) {
                ParentHomeSection.OVERVIEW -> {
                    item {
                        Text("Wellbeing dashboard", style = MaterialTheme.typography.titleLarge)
                    }
                    item {
                        ChildSelector(
                            children = children,
                            selectedChild = state.selectedChild,
                            onSelect = viewModel::selectChild,
                        )
                    }
                    item {
                        ParentAppUsageHeroCard(
                            state = state,
                            onOpenAppActivity = {
                                activeSection = ParentHomeSection.APP_ACTIVITY
                            },
                            onViewAlerts = onViewAlerts,
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ParentQuickAccessCard(
                                label = "App Activity",
                                icon = Icons.Default.Apps,
                                modifier = Modifier.weight(1f),
                            ) { activeSection = ParentHomeSection.APP_ACTIVITY }
                            ParentQuickAccessCard(
                                label = FORECAST_AND_AI_TILE_LABEL,
                                icon = Icons.Default.Schedule,
                                modifier = Modifier.weight(1f),
                            ) { activeSection = ParentHomeSection.FORECAST }
                            ParentQuickAccessCard(
                                label = "Weekly Report",
                                icon = Icons.Default.Flag,
                                modifier = Modifier.weight(1f),
                            ) { activeSection = ParentHomeSection.WEEKLY_REPORT }
                        }
                    }
                    val pendingCount = state.childRequests.count {
                        it.status.equals("PENDING", ignoreCase = true)
                    }
                    if (pendingCount > 0) {
                        item {
                            PendingRequestsSummaryCard(
                                requests = state.childRequests,
                                onViewAlerts = onViewAlerts,
                            )
                        }
                    }
                    item {
                        StudyHubRowCard(
                            icon = Icons.Default.AutoAwesome,
                            title = "Ask AI",
                            subtitle = "Chat about habits, focus, sleep, and family rules",
                            highlighted = true,
                            onClick = { activeSection = ParentHomeSection.ASK_AI },
                        )
                    }
                    val focusSummary = state.parentFocusSummary
                    val focusSubtitle = when {
                        focusSummary?.active_session != null -> "Active ${focusSummary.active_session.duration_mins} min focus session"
                        (focusSummary?.completed_sessions_count ?: 0) > 0 ->
                            "${focusSummary!!.completed_sessions_count} completed session${if (focusSummary.completed_sessions_count == 1) "" else "s"}"
                        else -> "View recent focus sessions"
                    }
                    val goalsCount = state.weeklyGoals.size
                    val rulesCount = state.contractRules.size
                    val goalsSubtitle = "$goalsCount goal${if (goalsCount == 1) "" else "s"} · $rulesCount rule${if (rulesCount == 1) "" else "s"}"
                    item {
                        StudyHubRowCard(
                            icon = Icons.Default.Timer,
                            title = "Focus Sessions",
                            subtitle = focusSubtitle,
                            onClick = { activeSection = ParentHomeSection.FOCUS_SESSIONS },
                        )
                    }
                    item {
                        StudyHubRowCard(
                            icon = Icons.Default.Flag,
                            title = "Weekly Goals & Family Rules",
                            subtitle = goalsSubtitle,
                            onClick = { activeSection = ParentHomeSection.WEEKLY_GOALS },
                        )
                    }
                }
                ParentHomeSection.APP_ACTIVITY -> {
                    item {
                        StudyHubBackHeader("App Activity") {
                            activeSection = ParentHomeSection.OVERVIEW
                        }
                    }
                    item { UsageDashboardCard(state, viewModel) }
                }
                ParentHomeSection.FORECAST -> {
                    item {
                        StudyHubBackHeader(FORECAST_AND_AI_TILE_LABEL) {
                            activeSection = ParentHomeSection.OVERVIEW
                        }
                    }
                    item { ParentForecastContent(state, viewModel) }
                }
                ParentHomeSection.WEEKLY_REPORT -> {
                    item {
                        StudyHubBackHeader("Weekly Report") {
                            activeSection = ParentHomeSection.OVERVIEW
                        }
                    }
                    item { WeeklyReportCard(state, viewModel) }
                }
                ParentHomeSection.ASK_AI -> Unit
                ParentHomeSection.FOCUS_SESSIONS -> {
                    item {
                        StudyHubBackHeader("Focus Sessions") {
                            activeSection = ParentHomeSection.OVERVIEW
                        }
                    }
                    item { ParentFocusRewardsCard(state, viewModel) }
                }
                ParentHomeSection.WEEKLY_GOALS -> {
                    item {
                        StudyHubBackHeader("Weekly Goals & Family Rules") {
                            activeSection = ParentHomeSection.OVERVIEW
                        }
                    }
                    item { ParentContractAndGoalsCard(state, viewModel) }
                }
            }
        }
    }
}

internal fun formatActiveAppUsageDetail(
    activePackage: String,
    entries: List<com.guardianai.app.data.UsageEntryDto>,
): String {
    val match = entries.firstOrNull {
        it.package_name.equals(activePackage, ignoreCase = true)
    } ?: return "Just opened"
    val duration = formatMinutes(match.duration_mins)
    val opens = match.launch_count
    return if (opens != null) {
        "$duration today · $opens ${if (opens == 1) "open" else "opens"}"
    } else {
        "$duration today"
    }
}

internal fun formatActiveAppRecency(
    startedAtIso: String,
    nowEpochMillis: Long = System.currentTimeMillis(),
): String {
    val startMs = try {
        java.time.OffsetDateTime.parse(startedAtIso).toInstant().toEpochMilli()
    } catch (_: RuntimeException) {
        return "Active now"
    }
    val elapsedMins = ((nowEpochMillis - startMs) / 60_000L).coerceAtLeast(0L)
    return when {
        elapsedMins < 2L -> "Active now"
        elapsedMins < 60L -> "Last seen $elapsedMins min ago"
        else -> {
            val hours = elapsedMins / 60L
            if (hours == 1L) "Last seen 1 hr ago" else "Last seen $hours hrs ago"
        }
    }
}

@Composable
private fun ParentAppUsageHeroCard(
    state: GuardianUiState,
    onOpenAppActivity: () -> Unit,
    onViewAlerts: () -> Unit,
) {
    val context = LocalContext.current
    val usage = state.childUsage.takeUnless { state.usagePausedByConsent }
    val activeApp = usage?.active_app
    val usageSlices = usage?.let { parentUsageDonutSlices(it.entries) }.orEmpty()
    val totalMinutes = usage?.let { summary ->
        summary.total_mins.takeIf { it > 0 }
            ?: summary.entries.sumOf { it.duration_mins.coerceAtLeast(0) }
    }
    val locationDevice = if (state.locationPausedByConsent) {
        null
    } else {
        state.childLocation?.devices?.firstOrNull()
    }
    val locationLatitude = locationDevice?.latest_lat
    val locationLongitude = locationDevice?.latest_lng
    val currentZone = if (locationLatitude != null && locationLongitude != null) {
        state.selectedChildGeofences.firstOrNull {
            PolygonGeofenceHelper.containsPoint(locationLatitude, locationLongitude, it)
        }?.name
    } else {
        null
    }
    var outsideZonePlaceName by remember(state.selectedChild?.id) {
        mutableStateOf<String?>(null)
    }
    var lastGeocodedLocation by remember(state.selectedChild?.id) {
        mutableStateOf<Pair<Double, Double>?>(null)
    }
    LaunchedEffect(
        state.selectedChild?.id,
        locationLatitude,
        locationLongitude,
        currentZone,
        state.selectedChildGeofences.isEmpty(),
    ) {
        val latitude = locationLatitude
        val longitude = locationLongitude
        if (
            latitude == null ||
            longitude == null ||
            currentZone != null ||
            state.selectedChildGeofences.isEmpty() ||
            !latitude.isFinite() ||
            !longitude.isFinite() ||
            latitude !in -90.0..90.0 ||
            longitude !in -180.0..180.0
        ) {
            return@LaunchedEffect
        }
        val previous = lastGeocodedLocation
        if (previous != null) {
            val distance = FloatArray(1)
            Location.distanceBetween(
                previous.first,
                previous.second,
                latitude,
                longitude,
                distance,
            )
            if (distance[0] < 200f) return@LaunchedEffect
        }
        outsideZonePlaceName = withContext(Dispatchers.IO) {
            resolveShortPlaceName(context.applicationContext, latitude, longitude)
        }
        lastGeocodedLocation = latitude to longitude
    }
    val locationStatus = when {
        locationLatitude == null || locationLongitude == null -> ""
        currentZone != null -> " · In $currentZone"
        state.selectedChildGeofences.isEmpty() -> " · No zones set"
        else -> " · ${outsideZonePlaceName ?: "Outside zones"}"
    }
    val unreviewedCount = if (
        state.flaggedNotificationsPausedByConsent || state.selectedChild == null
    ) {
        0
    } else {
        state.flaggedNotifications.count { !it.parent_ack }
    }

    GuardianCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenAppActivity),
        tonal = false,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Today's App Usage", style = MaterialTheme.typography.titleMedium)
            ParentUsageDonutChart(
                totalMinutes = totalMinutes,
                slices = usageSlices,
            )
            if (usageSlices.isNotEmpty()) {
                ParentUsageDonutLegend(usageSlices)
            } else {
                Text(
                    when {
                        state.usagePausedByConsent ->
                            "Usage hidden by child's privacy setting"
                        state.parentUsageLoading -> "Loading app activity..."
                        state.selectedChild == null ->
                            "Select a child to view consented app usage."
                        else -> "No app activity recorded today."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (usage != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Unlocks today",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            usage.unlock_count_today?.toString() ?: "—",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    usage.unlock_count_avg_14d?.let { average ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "14-day avg",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "avg ${average.roundToInt()}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
            val activeAppLabel = activeApp?.app_name?.ifBlank { activeApp.package_name }
            val currentAppStatus = when {
                state.usagePausedByConsent ->
                    "Current app hidden by child's privacy setting"
                state.parentDashboardStale ->
                    "Last synced · ${activeAppLabel ?: "Idle / on Home"}"
                activeAppLabel != null -> "Using $activeAppLabel"
                else -> "Idle / on Home"
            }
            Text(
                currentAppStatus,
                style = MaterialTheme.typography.titleSmall,
                color = if (activeAppLabel != null && !state.parentDashboardStale) {
                    GuardianPalette.Teal
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (activeApp != null && !state.parentDashboardStale) {
                Text(
                    "${formatActiveAppRecency(activeApp.started_at)} · " +
                        formatActiveAppUsageDetail(
                            activePackage = activeApp.package_name,
                            entries = usage?.entries.orEmpty(),
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            locationDevice?.let { device ->
                val battery = device.battery_level?.let { "Battery $it%" } ?: "Battery unavailable"
                val lastSeen = device.last_seen_at?.let(::formatLocalTimestamp)
                    ?: "not available"
                Text(
                    "$battery · Last seen $lastSeen$locationStatus",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (unreviewedCount > 0) {
                TextButton(
                    onClick = onViewAlerts,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                ) {
                    Text("View alerts · $unreviewedCount")
                }
            }
        }
    }
}

internal data class ParentUsageDonutSlice(
    val label: String,
    val minutes: Int,
    val color: Color,
)

private val parentUsageDonutColors = listOf(
    Color(0xFF0F766E),
    Color(0xFF2563EB),
    Color(0xFFD97706),
    Color(0xFF7C3AED),
)
private val parentUsageDonutOtherColor = Color(0xFF94A3B8)

internal fun parentUsageDonutSlices(
    entries: List<com.guardianai.app.data.UsageEntryDto>,
): List<ParentUsageDonutSlice> {
    val ordered = entries
        .filter { it.duration_mins > 0 }
        .sortedByDescending { it.duration_mins }
    val topApps = ordered.take(4)
    return buildList {
        topApps.forEachIndexed { index, entry ->
            add(
                ParentUsageDonutSlice(
                    label = entry.app_name.ifBlank { entry.package_name },
                    minutes = entry.duration_mins,
                    color = parentUsageDonutColors[index],
                ),
            )
        }
        val otherMinutes = ordered.drop(4).sumOf { it.duration_mins }
        if (otherMinutes > 0) {
            add(ParentUsageDonutSlice("Other", otherMinutes, parentUsageDonutOtherColor))
        }
    }
}

@Composable
private fun ParentUsageDonutChart(
    totalMinutes: Int?,
    slices: List<ParentUsageDonutSlice>,
) {
    val chartTotal = slices.sumOf { it.minutes }
    Box(
        modifier = Modifier.size(152.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 16.dp.toPx()
            val arcSize = androidx.compose.ui.geometry.Size(
                width = size.width - strokeWidth,
                height = size.height - strokeWidth,
            )
            val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
            drawArc(
                color = Color(0xFFE2E8F0),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth),
            )
            if (chartTotal > 0) {
                var startAngle = -90f
                slices.forEach { slice ->
                    val sweepAngle = 360f * slice.minutes / chartTotal
                    val gap = minOf(2.5f, sweepAngle * 0.2f)
                    drawArc(
                        color = slice.color,
                        startAngle = startAngle + gap / 2f,
                        sweepAngle = (sweepAngle - gap).coerceAtLeast(0.1f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    startAngle += sweepAngle
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                totalMinutes?.let(::formatMinutes) ?: "—",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                "today",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ParentUsageDonutLegend(slices: List<ParentUsageDonutSlice>) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        slices.chunked(2).forEach { rowSlices ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowSlices.forEach { slice ->
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(8.dp),
                            shape = CircleShape,
                            color = slice.color,
                        ) {}
                        Text(
                            "${slice.label} ${formatMinutes(slice.minutes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (rowSlices.size == 1) {
                    Box(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ParentQuickAccessCard(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, GuardianPalette.Teal.copy(alpha = 0.18f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 11.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = GuardianPalette.Teal.copy(alpha = 0.12f),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = GuardianPalette.Teal,
                    modifier = Modifier
                        .padding(7.dp)
                        .size(18.dp),
                )
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ParentFocusScoreCard(state: GuardianUiState) {
    val focusScore = if (state.parentHabitPausedByConsent) {
        null
    } else {
        state.parentHabitInsight?.focus_score
    }
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FocusScoreRing(focusScore, state.selectedChild?.id)
            Text(
                when {
                    state.parentHabitPausedByConsent ->
                        "Focus score hidden by child's privacy setting"
                    focusScore != null -> "Focus score $focusScore/100"
                    else -> "Focus score unavailable"
                },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Suppress("DEPRECATION")
internal fun resolveShortPlaceName(
    context: android.content.Context,
    latitude: Double,
    longitude: Double,
): String? {
    if (!Geocoder.isPresent()) return null
    return try {
        Geocoder(context, Locale.getDefault())
            .getFromLocation(latitude, longitude, 1)
            ?.firstOrNull()
            ?.let { address ->
                address.subLocality?.takeIf(String::isNotBlank)
                    ?: address.locality?.takeIf(String::isNotBlank)
            }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

@Composable
private fun FocusScoreRing(score: Int?, selectedChildId: Int?) {
    val targetScore = score?.coerceIn(0, 100)
    val targetFraction = targetScore?.div(100f) ?: 0f
    var ringStarted by remember(selectedChildId) { mutableStateOf(false) }
    LaunchedEffect(selectedChildId, targetScore) {
        ringStarted = true
    }
    val progress by animateFloatAsState(
        targetValue = if (ringStarted) targetFraction else 0f,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "focus_score_progress",
    )
    val animatedScore by animateIntAsState(
        targetValue = if (ringStarted) targetScore ?: 0 else 0,
        animationSpec = tween(durationMillis = 800, easing = FastOutSlowInEasing),
        label = "focus_score_value",
    )
    val scoreColor = when {
        score == null -> GuardianPalette.Outline
        score >= 70 -> GuardianPalette.Teal
        score >= 40 -> GuardianPalette.Amber
        else -> GuardianPalette.Error
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier.size(84.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 8.dp.toPx()
                val arcSize = androidx.compose.ui.geometry.Size(
                    width = size.width - strokeWidth,
                    height = size.height - strokeWidth,
                )
                val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
                drawArc(
                    color = Color(0xFFE2E8F0),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth),
                )
                if (score != null) {
                    drawArc(
                        color = scoreColor,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                if (targetScore == null) "—" else animatedScore.toString(),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text("Study Balance", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PendingRequestsSummaryCard(
    requests: List<com.guardianai.app.data.ChildRequestDto>,
    onViewAlerts: () -> Unit,
) {
    val pending = requests.filter { it.status.equals("PENDING", ignoreCase = true) }
    GuardianCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onViewAlerts),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    "${pending.size} pending extra-time request(s)",
                    style = MaterialTheme.typography.titleSmall,
                )
                pending.firstOrNull()?.let {
                    Text(
                        "${it.app_name}: ${it.requested_mins} min requested",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onViewAlerts) { Text("Review") }
        }
    }
}

private fun launchMapDirections(
    context: Context,
    latitude: Double,
    longitude: Double,
    label: String,
): Boolean {
    val coordinates = "$latitude,$longitude"
    val mapUri = Uri.parse("geo:$coordinates?q=$coordinates(${Uri.encode(label)})")
    val googleMapsIntent = Intent(Intent.ACTION_VIEW, mapUri)
        .setPackage("com.google.android.apps.maps")
    try {
        context.startActivity(googleMapsIntent)
        return true
    } catch (_: ActivityNotFoundException) {
        val fallbackIntent = Intent(Intent.ACTION_VIEW, mapUri)
        return try {
            context.startActivity(fallbackIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

@Composable
private fun ParentAiInsightsTabs(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    selectedAiTab: String,
    onSelectTab: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "ASK" to "Ask AI",
                "FORECAST" to "7-Day Forecast",
                "REPORT" to "Weekly Report",
            ).forEach { (key, label) ->
                FilterChip(
                    selected = selectedAiTab == key,
                    onClick = { onSelectTab(key) },
                    label = { Text(label) },
                )
            }
        }
        when (selectedAiTab) {
            "FORECAST" -> ParentForecastContent(state, viewModel)
            "REPORT" -> WeeklyReportCard(state, viewModel)
            else -> ParentAiAssistantCard(state, viewModel)
        }
    }
}

@Composable
private fun ParentForecastContent(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val childId = state.selectedChild?.id
    var selectedTab by rememberSaveable(childId) { mutableStateOf("FORECAST") }
    var dismissedRecommendationIds by rememberSaveable(childId) { mutableStateOf("") }
    val dismissedIds = remember(dismissedRecommendationIds) {
        dismissedRecommendationIds
            .split('\u001E')
            .filter(String::isNotEmpty)
            .toSet()
    }
    val visibleRecommendations = state.parentAiRecommendations.filterNot {
        recommendationDismissalKey(it) in dismissedIds
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                "FORECAST" to "Forecast",
                "HABITS" to "Habits",
                "SUGGESTIONS" to "Suggestions",
            ).forEach { (key, label) ->
                FilterChip(
                    modifier = Modifier.weight(1f),
                    selected = selectedTab == key,
                    onClick = { selectedTab = key },
                    label = {
                        Text(
                            label,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                )
            }
        }
        when (selectedTab) {
            "SUGGESTIONS" -> ParentAiRecommendationsCard(
                state = state,
                viewModel = viewModel,
                recommendations = visibleRecommendations,
                showAllRecommendations = true,
                onClearAll = {
                    val cleared = (dismissedIds + visibleRecommendations.map(::recommendationDismissalKey))
                    dismissedRecommendationIds = cleared.joinToString("\u001E")
                },
            )
            "HABITS" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ParentFocusScoreCard(state)
                ParentAiInsightsCard(state)
                ParentDigitalBiomarkersCard(state)
            }
            else -> if (state.parentHabitForecast != null) {
                HabitForecastCard(state)
            } else {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Forecast is available when usage sharing is enabled for your child.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun recommendationDismissalKey(recommendation: AiRecommendationDto): String =
    listOf(
        recommendation.action_type,
        recommendation.label,
        recommendation.reason,
        recommendation.parameters.toString(),
    ).joinToString("\u001F")

@Composable
private fun ParentAiAssistantCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val selectedChild = state.selectedChild ?: return
    var questionText by rememberSaveable(selectedChild.id) { mutableStateOf("") }
    val historyForChild = state.parentAiHistory.filter { it.childUserId == selectedChild.id }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Ask GuardianAI",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = "Get quick, consent-aware coaching tips for ${selectedChild.name}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "HABIT_INSIGHT" to "AI Habit Insight",
                    "BIOMARKERS" to "Digital Biomarkers",
                    "SUGGESTIONS" to "Suggestions",
                ).forEach { (mode, label) ->
                    FilterChip(
                        selected = state.parentAiAnswer?.mode == mode && !state.parentAiLoading,
                        onClick = {
                            viewModel.askParentAi(
                                childUserId = selectedChild.id,
                                question = "",
                                mode = mode,
                            )
                        },
                        enabled = !state.parentAiLoading,
                        label = { Text(label) },
                    )
                }
            }
            OutlinedTextField(
                value = questionText,
                onValueChange = { questionText = it.take(400) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Ask about habits, sleep, or focus...") },
                singleLine = true,
                enabled = !state.parentAiLoading,
            )
            Button(
                onClick = {
                    val trimmed = questionText.trim()
                    if (trimmed.isNotEmpty()) {
                        viewModel.askParentAi(
                            childUserId = selectedChild.id,
                            question = trimmed,
                            mode = "CUSTOM",
                        )
                        questionText = ""
                    }
                },
                enabled = !state.parentAiLoading && questionText.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Send")
            }

            if (state.parentAiLoading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        "Thinking...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.parentAiError?.let { errorMsg ->
                Text(
                    text = errorMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            state.parentAiAnswer?.let { response ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = response.mode.replace('_', ' '),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            StatusPill(
                                label = if (response.source == "gemini") "AI Assistant" else "Fallback",
                                active = response.source == "gemini",
                            )
                        }
                        Text(
                            text = response.answer.replace("**", ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            if (historyForChild.size > 1) {
                Text(
                    text = "Recent Q&A",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                historyForChild.drop(1).take(5).forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = entry.question,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = entry.answer.replace("**", ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentAiDetailedSummarySection(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    var expanded by rememberSaveable(state.selectedChild?.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (expanded) "Hide Detailed Summary" else "Detailed Summary")
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
            )
        }
        if (expanded) {
            ParentAiInsightsCard(state)
            ParentDigitalBiomarkersCard(state)
            ParentAiRecommendationsCard(state, viewModel)
        }
    }
}

@Composable
private fun ParentAiInsightsCard(state: GuardianUiState) {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("AI Habit Insight", style = MaterialTheme.typography.titleMedium)
            when {
                state.parentHabitPausedByConsent -> Text(
                    "Hidden by child's privacy setting",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.parentHabitInsight != null -> {
                    val insight = state.parentHabitInsight
                    Text("Study ${insight.study_mins} min · Entertainment ${insight.entertainment_mins} min")
                    Text(insight.parent_insight, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.selectedChild == null -> Text("Select a child to see available insights.")
                else -> Text("Habit insight is not available yet.")
            }
        }
    }
}

@Composable
private fun ParentDigitalBiomarkersCard(state: GuardianUiState) {
    var detailsExpanded by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf(false)
    }
    GuardianCard(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Digital Biomarkers", style = MaterialTheme.typography.titleMedium)
            when {
                state.selectedChild == null -> Text(
                    "Select a child to view their personal-baseline summary.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.parentHabitPausedByConsent -> Text(
                    "Hidden by child's privacy setting",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.parentAiDisabled -> Text(
                    "AI is currently disabled",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.parentDigitalBiomarkers == null -> Text(
                    "Digital biomarkers are not available right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val biomarkers = state.parentDigitalBiomarkers
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            label = detectionMethodLabel(biomarkers.detection_method),
                            active = biomarkers.detection_method == "isolation_forest",
                        )
                        if (biomarkers.training_days_used > 0) {
                            Text(
                                "· ${biomarkers.training_days_used}d history",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    biomarkers.anomaly_score?.let { score ->
                        Text(
                            "Anomaly score ${String.format(Locale.US, "%.2f", score)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Risk score ${biomarkers.risk_score}/100")
                        Text("Fatigue ${biomarkers.digital_fatigue_index}/100")
                    }
                    Text(
                        "Predicted next day: ${biomarkers.predicted_next_day_mins} min",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Today ${biomarkers.study_mins + biomarkers.entertainment_mins + biomarkers.other_mins} min · " +
                            "14-day average ${biomarkers.baseline_avg_mins} min/day " +
                            "(${biomarkers.baseline_days_available} days)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { detailsExpanded = !detailsExpanded }) {
                        Text(if (detailsExpanded) "Hide details" else "View score details")
                    }
                    if (detailsExpanded) {
                        if (biomarkers.risk_breakdown.isEmpty()) {
                            Text(
                                "No notable contributing signals.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            biomarkers.risk_breakdown.forEach { factor ->
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "${factor.factor.replace('_', ' ')} · ${factor.contribution} points",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Text(
                                        factor.explanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class PendingAiRecommendation(
    val recommendation: AiRecommendationDto,
    val action: AiRecommendationAction,
)

@Composable
private fun ParentAiRecommendationsCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    recommendations: List<AiRecommendationDto> = state.parentAiRecommendations,
    showAllRecommendations: Boolean = false,
    onClearAll: (() -> Unit)? = null,
) {
    var pending by remember { mutableStateOf<PendingAiRecommendation?>(null) }
    var showUnsupported by remember { mutableStateOf(false) }
    var recommendationsExpanded by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf(false)
    }
    GuardianCard(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "One-Tap AI Suggestions",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                onClearAll?.let { clear ->
                    TextButton(
                        onClick = clear,
                        enabled = recommendations.isNotEmpty(),
                    ) {
                        Text("Clear all")
                    }
                }
            }
            when {
                state.selectedChild == null -> Text(
                    "Select a child to view suggestions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.parentHabitPausedByConsent -> Text(
                    "Hidden by child's privacy setting",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.parentAiDisabled -> Text(
                    "AI is currently disabled",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                recommendations.isEmpty() -> Text(
                    "No suggestions are available right now.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> (if (recommendationsExpanded || showAllRecommendations) {
                    recommendations
                } else {
                    recommendations.take(1)
                }).forEach { recommendation ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            recommendation.label,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            recommendation.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                val childId = state.selectedChild?.id
                                val action = childId?.let {
                                    parseAiRecommendationAction(recommendation, it)
                                }
                                if (action == null) {
                                    showUnsupported = true
                                } else {
                                    pending = PendingAiRecommendation(recommendation, action)
                                }
                            },
                            enabled = !state.busy,
                        ) {
                            Text("Review & Apply")
                        }
                    }
                }
            }
            if (
                !showAllRecommendations &&
                recommendations.size > 1 &&
                state.selectedChild != null &&
                !state.parentHabitPausedByConsent &&
                !state.parentAiDisabled
            ) {
                TextButton(onClick = {
                    recommendationsExpanded = !recommendationsExpanded
                }) {
                    Text(
                        if (recommendationsExpanded) {
                            "Show fewer suggestions"
                        } else {
                            "Show all suggestions (${recommendations.size})"
                        },
                    )
                }
            }
        }
    }

    pending?.let { confirmation ->
        val childId = state.selectedChild?.id
        val actionChildId = when (val action = confirmation.action) {
            is AiRecommendationAction.SetTimeLimit -> action.childUserId
            is AiRecommendationAction.CreateBedtime -> action.childUserId
        }
        val actionDescription = when (val action = confirmation.action) {
            is AiRecommendationAction.SetTimeLimit ->
                "Set ${action.request.app_name} to ${action.request.time_limit_mins} minutes per day."
            is AiRecommendationAction.CreateBedtime ->
                "Create a bedtime schedule for ${scheduleDaysLabel(action.request.days_of_week)}, " +
                    "${action.request.start_time.take(5)}–${action.request.end_time.take(5)}."
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Review this suggestion") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(confirmation.recommendation.reason)
                    Text(actionDescription)
                    Text(
                        "Nothing changes unless you confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (val action = confirmation.action) {
                            is AiRecommendationAction.SetTimeLimit -> viewModel.savePolicy(
                                childUserId = action.childUserId,
                                packageName = action.request.package_name,
                                appName = action.request.app_name,
                                timeLimitMins = action.request.time_limit_mins,
                                isBlocked = action.request.is_blocked,
                            )
                            is AiRecommendationAction.CreateBedtime -> {
                                if (childId == action.childUserId) {
                                    viewModel.createChildSchedule(action.request)
                                } else {
                                    showUnsupported = true
                                }
                            }
                        }
                        pending = null
                    },
                    enabled = !state.busy && childId == actionChildId,
                ) {
                    Text("Apply suggestion")
                }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Cancel") }
            },
        )
    }
    if (showUnsupported) {
        AlertDialog(
            onDismissRequest = { showUnsupported = false },
            title = { Text("Suggestion unavailable") },
            text = {
                Text("This suggestion does not match a supported rule or schedule action. Refresh and try again.")
            },
            confirmButton = {
                TextButton(onClick = { showUnsupported = false }) { Text("OK") }
            },
        )
    }
}

@Composable
private fun SosEmergencyBannerCard(
    activeSosEvents: List<SosEventDto>,
    childName: String,
    busy: Boolean,
    hasPin: Boolean,
    onResolveDirect: (Int) -> Unit,
    onRequestPinResolve: (Int) -> Unit,
) {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "SOS Emergency",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
            activeSosEvents.forEach { event ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Emergency SOS from $childName",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    val coords = if (event.latitude != null && event.longitude != null) {
                        "${event.latitude}, ${event.longitude}"
                    } else {
                        "Location unavailable"
                    }
                    Text(coords)
                    event.note?.takeIf(String::isNotBlank)?.let { Text(it) }
                    Text(
                        "Sent ${formatLocalTimestamp(event.created_at)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = {
                            if (hasPin) {
                                onRequestPinResolve(event.id)
                            } else {
                                onResolveDirect(event.id)
                            }
                        },
                        enabled = !busy,
                    ) { Text("Resolve") }
                }
            }
        }
    }
}

@Composable
private fun SafetyNetDashboardCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    addingZone: Boolean,
    onAddingZoneChange: (Boolean) -> Unit,
    zoneType: String,
    onZoneTypeChange: (String) -> Unit,
    diameterText: String,
    onDiameterTextChange: (String) -> Unit,
    previewRadiusMeters: Int?,
    validationError: String?,
    onValidationErrorChange: (String?) -> Unit,
) {
    var name by rememberSaveable(state.selectedChild?.id) { mutableStateOf("") }
    var editingZone by remember(state.selectedChild?.id) { mutableStateOf<GeofenceDto?>(null) }
    var latitude by rememberSaveable(state.selectedChild?.id) { mutableStateOf("") }
    var longitude by rememberSaveable(state.selectedChild?.id) { mutableStateOf("") }
    var advancedCoordinates by rememberSaveable(state.selectedChild?.id) { mutableStateOf(false) }
    var notifyOnExit by rememberSaveable(state.selectedChild?.id) { mutableStateOf(true) }
    var notifyOnEntry by rememberSaveable(state.selectedChild?.id) { mutableStateOf(true) }
    var draftPolygonPoints by remember(state.selectedChild?.id) { mutableStateOf<List<List<Double>>?>(null) }
    var showZoneMapPicker by rememberSaveable(state.selectedChild?.id) { mutableStateOf(false) }
    val childLastLocation = if (state.locationPausedByConsent) {
        null
    } else {
        state.childLocation?.devices
        ?.firstNotNullOfOrNull { device ->
            val lat = device.latest_lat
            val lng = device.latest_lng
            if (lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
                lat in -90.0..90.0 && lng in -180.0..180.0
            ) {
                GeofenceLocation("Child's last known location", lat, lng)
            } else {
                null
            }
        }
    }
    LaunchedEffect(state.selectedGeofenceLocation) {
        state.selectedGeofenceLocation?.let { location ->
            latitude = String.format(Locale.US, "%.6f", location.latitude)
            longitude = String.format(Locale.US, "%.6f", location.longitude)
        }
    }
    val resetDraftAndClose = {
        name = ""
        latitude = ""
        longitude = ""
        advancedCoordinates = false
        notifyOnExit = true
        notifyOnEntry = true
        editingZone = null
        draftPolygonPoints = null
        onZoneTypeChange("SAFE")
        onDiameterTextChange("400")
        onValidationErrorChange(null)
        viewModel.clearGeofenceLocation()
        onAddingZoneChange(false)
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Safe & Restricted Zones", style = MaterialTheme.typography.titleMedium)
            if (state.selectedChild == null) {
                Text("Select a child to manage safe and restricted zones.")
            } else {
                if (state.locationPausedByConsent) {
                    Text(
                        "Child live location sharing is paused; choose a zone location on the map.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Location sharing is enabled; zone entry and exit alerts are active.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.selectedChildGeofences.forEach { zone ->
                    val isRestricted = zone.zone_type.uppercase() == "RESTRICTED"
                    val zoneAccent = if (isRestricted) GuardianPalette.Error else GuardianPalette.Teal
                    val shapeLabel = com.guardianai.app.data.PolygonGeofenceHelper.shapeSummary(
                        zone.radius_meters,
                        zone.polygon_points,
                    )
                    val subtitle = if (isRestricted) {
                        "$shapeLabel · Immediate alert on entry"
                    } else {
                        "$shapeLabel · Arrival alert · Stay-in alert ${
                            if (zone.notify_on_exit) "on" else "off"
                        }"
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (isRestricted) Icons.Default.Warning else Icons.Default.LocationOn,
                                contentDescription = if (isRestricted) "Restricted zone" else "Safe zone",
                                tint = zoneAccent,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        zone.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (isRestricted) {
                                        Surface(
                                            shape = CircleShape,
                                            color = GuardianPalette.Error.copy(alpha = 0.12f),
                                            contentColor = GuardianPalette.Error,
                                            border = BorderStroke(
                                                1.dp,
                                                GuardianPalette.Error.copy(alpha = 0.25f),
                                            ),
                                        ) {
                                            Text(
                                                text = "RESTRICTED",
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    String.format(
                                        Locale.US,
                                        "%.4f, %.4f",
                                        zone.latitude,
                                        zone.longitude,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                TextButton(
                                    onClick = {
                                        editingZone = zone
                                        name = zone.name
                                        latitude = String.format(Locale.US, "%.6f", zone.latitude)
                                        longitude = String.format(Locale.US, "%.6f", zone.longitude)
                                        onZoneTypeChange(zone.zone_type.uppercase())
                                        notifyOnExit = zone.notify_on_exit
                                        notifyOnEntry = zone.notify_on_entry
                                        onDiameterTextChange((zone.radius_meters * 2).toString())
                                        draftPolygonPoints = zone.polygon_points
                                        viewModel.selectGeofenceLocation(
                                            GeofenceLocation(
                                                zone.name,
                                                zone.latitude,
                                                zone.longitude,
                                            ),
                                        )
                                        onValidationErrorChange(null)
                                        onAddingZoneChange(true)
                                    },
                                    enabled = !state.busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) { Text("Edit") }
                                TextButton(
                                    onClick = { viewModel.deleteGeofence(zone.id) },
                                    enabled = !state.busy,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) { Text("Remove") }
                            }
                        }
                    }
                }
                if (!addingZone) {
                    Button(
                        onClick = {
                            editingZone = null
                            name = ""
                            notifyOnExit = true
                            notifyOnEntry = true
                            draftPolygonPoints = null
                            onValidationErrorChange(null)
                            onAddingZoneChange(true)
                        },
                        enabled = !state.busy,
                    ) {
                        Text("+ Add Zone")
                    }
                } else {
                    Dialog(
                        onDismissRequest = resetDraftAndClose,
                        properties = DialogProperties(usePlatformDefaultWidth = false),
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(0.95f)
                                .heightIn(max = 680.dp),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 6.dp,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 720.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = GuardianPalette.Teal.copy(alpha = 0.12f),
                                    ) {
                                        Icon(
                                            Icons.Default.LocationOn,
                                            contentDescription = null,
                                            tint = Color(0xFF0F766E),
                                            modifier = Modifier.padding(10.dp),
                                        )
                                    }
                                    Text(
                                        if (editingZone == null) {
                                            "Create a Safe or Restricted Zone"
                                        } else {
                                            "Edit ${editingZone?.name ?: "Zone"}"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                    Text(
                        "Choose a place and shape. Zone alerts are sent to both the Parent and Child.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = zoneType == "SAFE",
                            onClick = { onZoneTypeChange("SAFE") },
                            label = { Text("Green · Safe Zone") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GuardianPalette.Teal.copy(alpha = 0.16f),
                                selectedLabelColor = GuardianPalette.Teal,
                            ),
                        )
                        FilterChip(
                            selected = zoneType == "RESTRICTED",
                            onClick = { onZoneTypeChange("RESTRICTED") },
                            label = { Text("Red · Restricted Zone") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = GuardianPalette.Error.copy(alpha = 0.16f),
                                selectedLabelColor = GuardianPalette.Error,
                            ),
                        )
                    }
                    Text(
                        if (zoneType == "SAFE") {
                            "Home, College — stay-in alert warns both phones if child leaves."
                        } else {
                            "No-go area — warns both phones if child enters."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (zoneType == "SAFE") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Stay-in alert (warn if child leaves)",
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Switch(
                                checked = notifyOnExit,
                                onCheckedChange = { notifyOnExit = it },
                                colors = androidx.compose.material3.SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Color(0xFF0F766E),
                                    checkedBorderColor = Color(0xFF0F766E),
                                ),
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onValidationErrorChange(null)
                            showZoneMapPicker = true
                        },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.LocationOn, contentDescription = null)
                        Text("Choose on Map")
                    }
                    val selectedLocation = state.selectedGeofenceLocation
                    Text(
                        selectedLocation?.let {
                            String.format(
                                Locale.US,
                                "%s · %.6f, %.6f",
                                it.label,
                                it.latitude,
                                it.longitude,
                            )
                        } ?: "No location selected yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selectedLocation == null) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else if (zoneType == "RESTRICTED") {
                            GuardianPalette.Error
                        } else {
                            GuardianPalette.Teal
                        },
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it.take(120)
                            onValidationErrorChange(null)
                        },
                        label = { Text("Zone name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.geofenceLocationError?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(
                        onClick = { advancedCoordinates = !advancedCoordinates },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            if (advancedCoordinates) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                        )
                        Text("Coordinates")
                    }
                    if (advancedCoordinates) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = latitude,
                                onValueChange = { value ->
                                    latitude = value.take(16)
                                    onValidationErrorChange(null)
                                    val lat = latitude.toDoubleOrNull()
                                    val lng = longitude.toDoubleOrNull()
                                    if (lat != null && lng != null) {
                                        viewModel.selectGeofenceLocation(GeofenceLocation("Coordinates", lat, lng))
                                    } else {
                                        viewModel.clearGeofenceLocation()
                                    }
                                },
                                label = { Text("Latitude") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = longitude,
                                onValueChange = { value ->
                                    longitude = value.take(16)
                                    onValidationErrorChange(null)
                                    val lat = latitude.toDoubleOrNull()
                                    val lng = longitude.toDoubleOrNull()
                                    if (lat != null && lng != null) {
                                        viewModel.selectGeofenceLocation(GeofenceLocation("Coordinates", lat, lng))
                                    } else {
                                        viewModel.clearGeofenceLocation()
                                    }
                                },
                                label = { Text("Longitude") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    val parsedDiameter = diameterText.toIntOrNull()
                    val sliderValue = (parsedDiameter ?: 400)
                        .coerceIn(MIN_ZONE_DIAMETER_METERS, MAX_ZONE_DIAMETER_METERS)
                        .toFloat()
                    Text(
                        "Diameter: ${parsedDiameter ?: "—"} m" +
                            (previewRadiusMeters?.let { " (radius $it m)" } ?: ""),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Slider(
                        value = sliderValue,
                        onValueChange = { value ->
                            val snapped = ((value / 50f).toInt() * 50)
                                .coerceIn(MIN_ZONE_DIAMETER_METERS, MAX_ZONE_DIAMETER_METERS)
                            onDiameterTextChange(snapped.toString())
                            onValidationErrorChange(null)
                        },
                        valueRange = MIN_ZONE_DIAMETER_METERS.toFloat()..MAX_ZONE_DIAMETER_METERS.toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = diameterText,
                        onValueChange = {
                            onDiameterTextChange(it.filter(Char::isDigit).take(4))
                            onValidationErrorChange(null)
                        },
                        label = { Text("Diameter in meters (200–2,000 m)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val radiusMeters = previewRadiusMeters ?: 0
                    val request = GeofenceWrite(
                        name = name,
                        latitude = state.selectedGeofenceLocation?.latitude ?: Double.NaN,
                        longitude = state.selectedGeofenceLocation?.longitude ?: Double.NaN,
                        radius_meters = radiusMeters,
                        notify_on_entry = notifyOnEntry,
                        notify_on_exit = notifyOnExit,
                        zone_type = zoneType,
                        polygon_points = draftPolygonPoints,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val error = geofenceDiameterDraftError(
                                    name,
                                    state.selectedGeofenceLocation,
                                    diameterText,
                                )
                                if (error == null && isValidGeofence(request)) {
                                    editingZone?.let { zone ->
                                        viewModel.updateGeofence(zone.id, request)
                                    } ?: viewModel.createGeofence(request)
                                    resetDraftAndClose()
                                } else {
                                    onValidationErrorChange(error)
                                }
                            },
                            enabled = !state.busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0F766E),
                            ),
                        ) {
                            Text(if (editingZone == null) "Save Zone" else "Update Zone")
                        }
                        OutlinedButton(
                            onClick = resetDraftAndClose,
                            enabled = !state.busy,
                        ) {
                            Text("Cancel")
                        }
                    }
                    validationError?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                            }
                        }
                    }
                }
            }
            if (showZoneMapPicker && state.selectedChild != null) {
                ZoneLocationPickerDialog(
                    initialLocation = state.selectedGeofenceLocation,
                    childLastKnownLocation = childLastLocation,
                    zoneType = zoneType,
                    diameterMeters = (diameterText.toIntOrNull() ?: 400)
                        .coerceIn(MIN_ZONE_DIAMETER_METERS, MAX_ZONE_DIAMETER_METERS),
                    state = state,
                    viewModel = viewModel,
                    onDismiss = { showZoneMapPicker = false },
                    onConfirm = { location ->
                        draftPolygonPoints = null
                        viewModel.selectGeofenceLocation(location)
                        onValidationErrorChange(null)
                        showZoneMapPicker = false
                    },
                    onConfirmPolygon = { centroid, pts ->
                        draftPolygonPoints = pts
                        viewModel.selectGeofenceLocation(centroid)
                        onValidationErrorChange(null)
                        showZoneMapPicker = false
                    },
                )
            }
        }
    }
}

@Composable
private fun ChildSelector(
    children: List<FamilyMemberDto>,
    selectedChild: FamilyMemberDto?,
    onSelect: (FamilyMemberDto) -> Unit,
) {
    if (children.isEmpty()) {
        GuardianCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Pair a child device from the Family screen to see the consent-based dashboard.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Choose a child", style = MaterialTheme.typography.titleMedium)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            children.forEach { child ->
                FilterChip(
                    selected = selectedChild?.id == child.id,
                    onClick = { onSelect(child) },
                    label = { Text(child.name) },
                )
            }
        }
    }
}

@Composable
private fun UsageDashboardCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    var showAllApps by rememberSaveable(state.selectedChild?.id) {
        mutableStateOf(false)
    }
    Column(
        modifier = Modifier.animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Usage", style = MaterialTheme.typography.titleMedium)
        when {
            state.usagePausedByConsent -> ConsentPausedBanner()
            state.childUsage == null && state.parentUsageLoading ->
                UsageLoadingCard("Loading app usage...")
            state.childUsage == null -> Text(
                "Select a child to view consented usage.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> {
                val usage = state.childUsage
                UsageHeroCard(
                    eyebrow = "TODAY · REPORTED USAGE",
                    totalMinutes = usage.total_mins,
                    statusLabel = "Consent checked",
                    sharingEnabled = true,
                    unlockCount = usage.unlock_count_today,
                    averageUnlocks14d = usage.unlock_count_avg_14d,
                    checkinSignal = usage.checkin_signal,
                )
                Text("App activity", style = MaterialTheme.typography.titleLarge)
                if (usage.entries.isEmpty()) {
                    Text(
                        "No shared usage has been uploaded yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val peakMinutes = usage.entries.maxOfOrNull {
                        it.duration_mins
                    }?.coerceAtLeast(1) ?: 1
                    val eligibleEntries = appUsageEntriesToShow(
                        entries = usage.entries.sortedByDescending { it.duration_mins },
                        showAll = true,
                    )
                    val visibleEntries = if (showAllApps) {
                        eligibleEntries
                    } else {
                        eligibleEntries.take(5)
                    }
                    val hasHiddenEntries = visibleEntries.size < usage.entries.size
                    if (visibleEntries.isEmpty()) {
                        Text(
                            "No apps over 1 minute today.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    visibleEntries.forEach { entry ->
                        AppActivityRowCard(
                            packageName = entry.package_name,
                            appName = entry.app_name,
                            category = entry.category,
                            minutes = entry.duration_mins,
                            launchCount = entry.launch_count,
                            peakMinutes = peakMinutes,
                            onClick = {
                                viewModel.openAppUsageDetail(
                                    packageName = entry.package_name,
                                    appName = entry.app_name,
                                    category = entry.category,
                                    isParentView = true,
                                )
                            },
                        )
                    }
                    if (hasHiddenEntries || showAllApps) {
                        TextButton(
                            modifier = Modifier.align(Alignment.CenterHorizontally),
                            onClick = { showAllApps = !showAllApps },
                        ) {
                            Text(
                                if (showAllApps) "Show less" else
                                    "Show all (${usage.entries.size})",
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationDashboardCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.values.any { it }) {
            viewModel.setParentLocationSharing(true)
        } else {
            viewModel.showMessage("Location permission is needed to share your location.")
        }
    }
    LaunchedEffect(lifecycleOwner, state.parentLocationSharing) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (state.parentLocationSharing) {
                viewModel.reportParentLocationIfEnabled()
                while (true) {
                    delay(15 * 60 * 1000L)
                    viewModel.reportParentLocationIfEnabled()
                }
            }
        }
    }
    var showHistory by rememberSaveable(state.selectedChild?.id) { mutableStateOf(false) }
    var directionsError by rememberSaveable(state.selectedChild?.id) { mutableStateOf(false) }
    val devices = if (state.locationPausedByConsent) {
        emptyList()
    } else {
        state.childLocation?.devices.orEmpty()
    }
    val directionsDevice = devices.firstOrNull { device ->
        val latitude = device.latest_lat
        val longitude = device.latest_lng
        latitude != null && longitude != null &&
            latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
    }
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Live location", style = MaterialTheme.typography.titleMedium)
                if (state.locationPausedByConsent) {
                    StatusPill(label = "Paused", active = false)
                } else {
                    StatusPill(label = "Consent checked", active = true)
                }
            }
            if (state.locationPausedByConsent) {
                Text(
                    "Hidden by child's privacy setting",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (devices.isEmpty()) {
                Text(
                    "Select a child to view consented location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                devices.forEach { device ->
                    Text(
                        "${device.device_name} · Battery " +
                            "${device.battery_level?.let { "$it%" } ?: "not available"} · Last seen " +
                            "${device.last_seen_at?.let(::formatLocalTimestamp) ?: "not available"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Share my location with child",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        if (state.parentLocationSharing) {
                            "Your paired child can see your latest shared location."
                        } else {
                            "Off by default. Turn on only when you want to share."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.parentLocationSharing,
                    onCheckedChange = { enabled ->
                        if (!enabled) {
                            viewModel.setParentLocationSharing(false)
                        } else {
                            val hasLocationPermission =
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                ) == PackageManager.PERMISSION_GRANTED ||
                                    ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ) == PackageManager.PERMISSION_GRANTED
                            if (hasLocationPermission) {
                                viewModel.setParentLocationSharing(true)
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            }
                        }
                    },
                )
            }
            if (state.parentLocationSharing) {
                TextButton(
                    onClick = viewModel::reportParentLocationIfEnabled,
                ) {
                    Text("Refresh shared location")
                }
            }
            state.geofenceLocationError?.let { error ->
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            GuardianMapCard(
                liveDevices = devices,
                geofences = state.selectedChildGeofences,
                childName = state.selectedChild?.name ?: "Child",
                historyEntries = if (!state.locationPausedByConsent && showHistory) {
                    state.locationHistory?.entries.orEmpty()
                } else {
                    emptyList()
                },
                historyPaused = !state.locationPausedByConsent && state.locationHistoryPausedByConsent,
            )
            if (!state.locationPausedByConsent) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!state.locationHistoryPausedByConsent) {
                        TextButton(onClick = { showHistory = !showHistory }) {
                            Text(if (showHistory) "Hide 24h route" else "Show 24h route")
                        }
                    }
                    directionsDevice?.let { device ->
                        val latitude = requireNotNull(device.latest_lat)
                        val longitude = requireNotNull(device.latest_lng)
                        TextButton(
                            onClick = {
                                val label = state.selectedChild?.name
                                    ?.takeIf(String::isNotBlank)
                                    ?: device.device_name
                                directionsError = !launchMapDirections(
                                    context = context,
                                    latitude = latitude,
                                    longitude = longitude,
                                    label = label,
                                )
                            },
                        ) {
                            Text("Directions")
                        }
                    }
                }
                if (directionsError) {
                    Text(
                        "No maps app available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (!state.locationHistoryPausedByConsent) {
                    if (showHistory) {
                        val mockCount = state.locationHistory?.entries.orEmpty().count { it.is_mock }
                        if (mockCount > 0) {
                            StatusPill(
                                label = "$mockCount mock-GPS point${if (mockCount == 1) "" else "s"}",
                                active = false,
                            )
                        }
                        state.locationHistory?.entries.orEmpty().forEach { entry ->
                            if (entry.is_mock) {
                                Text(
                                    "Mock-GPS at ${formatLocalTimestamp(entry.recorded_at)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        "24h history paused by child",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsentPausedBanner() {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusPill(label = "Consent paused", active = false)
            Text(
                "Access Paused by Child Consent",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ParentFamilyScreen(state: GuardianUiState, viewModel: GuardianViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Your family", style = MaterialTheme.typography.titleLarge)
        }
        item {
            GuardianCard(
                tonal = false,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Add a child device", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Generate a short-lived, single-use code for your child to pair their device.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = viewModel::generatePairingCode,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Generate pairing code")
                    }
                }
            }
        }
        state.pairingCode?.let { code ->
            item {
                GuardianCard(
                    tonal = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "PAIRING CODE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            code.pairing_code,
                            style = MaterialTheme.typography.displaySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatusPill(label = "Single use · expires ${code.expires_at}", active = false)
                    }
                }
            }
        }
        item {
            Text("Security", style = MaterialTheme.typography.titleMedium)
        }
        item {
            SosPinSecurityCard(state, viewModel)
        }
        item {
            GuidedSetupLockCard(state, viewModel)
        }
        item {
            Text("Family members", style = MaterialTheme.typography.titleMedium)
        }
        items(state.family?.members.orEmpty(), key = { it.id }) { member ->
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(member.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            member.role.name.lowercase().replaceFirstChar(Char::uppercase),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (member.role == UserRole.CHILD) {
                        StatusPill(label = "Child mode", active = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun SosPinSecurityCard(state: GuardianUiState, viewModel: GuardianViewModel) {
    var sosPinText by rememberSaveable { mutableStateOf("") }
    var currentSosPinText by rememberSaveable { mutableStateOf("") }

    GuardianCard(modifier = Modifier.fillMaxWidth(), tonal = false) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("SOS PIN", style = MaterialTheme.typography.titleMedium)
            val locked = state.sosPinStatus.locked_until
            Text(
                if (locked != null) {
                    "Lockout status: $locked"
                } else if (state.sosPinStatus.has_pin) {
                    "A PIN is configured for resolving SOS alerts."
                } else {
                    "No PIN configured yet. Set a 4–6 digit PIN to protect SOS resolution."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.sosPinStatus.has_pin) {
                OutlinedTextField(
                    value = currentSosPinText,
                    onValueChange = { currentSosPinText = it.filter(Char::isDigit).take(6) },
                    label = { Text("Current PIN (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = sosPinText,
                onValueChange = { sosPinText = it.filter(Char::isDigit).take(6) },
                label = { Text("New 4–6 digit PIN") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    viewModel.setSosPin(
                        sosPinText,
                        currentSosPinText.takeIf(String::isNotBlank),
                    )
                    sosPinText = ""
                    currentSosPinText = ""
                },
                enabled = isValidSosPin(sosPinText) && !state.busy,
            ) {
                Text(if (state.sosPinStatus.has_pin) "Change PIN" else "Set PIN")
            }
        }
    }
}
