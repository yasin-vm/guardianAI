package com.guardianai.app.ui
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import android.app.Activity
import android.Manifest
import android.content.ContentResolver
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.util.Log
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.guardianai.app.data.ConsentStatus
import com.guardianai.app.data.NotificationConsentStore
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.AccessibilityMonitor
import com.guardianai.app.data.FamilyRuleEnforcement
import com.guardianai.app.data.PhysicalWellbeingNudge
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.data.SosTriggerState
import com.guardianai.app.data.formatGlassboxPayload
import com.guardianai.app.data.formatLocalTimestamp
import com.guardianai.app.data.detectionMethodLabel
import com.guardianai.app.data.studyPlanSourceLabel
import com.guardianai.app.sync.POLICY_SYNC_INTERVAL_MS
import com.guardianai.app.sync.DeviceWatchdog
import com.guardianai.app.sync.PhysicalWellbeingMonitor
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.Locale
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

private data class ChildDestination(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

internal fun GuardianUiState.shouldShowFamilyRules(): Boolean =
    instantLocked || policies.any { it.is_blocked || it.time_limit_mins != null }

private val childDestinations = listOf(
    ChildDestination("Usage", Icons.Default.BarChart),
    ChildDestination("Study", Icons.AutoMirrored.Filled.MenuBook),
    ChildDestination("Map", Icons.Default.Map),
    ChildDestination("Settings", Icons.Default.Settings),
)

private enum class ChildSettingsSection {
    MENU,
    PRIVACY,
    SETUP,
    LOGS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChildHomeScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    openFocusNonce: Long = 0L,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val physicalWellbeingMonitor = remember(state.session?.userId, state.session?.role) {
        state.session?.takeIf { it.role == UserRole.CHILD }
            ?.let { PhysicalWellbeingMonitor(context.applicationContext, it.userId) }
    }
    DisposableEffect(physicalWellbeingMonitor) {
        physicalWellbeingMonitor?.start()
        onDispose { physicalWellbeingMonitor?.stop() }
    }
    var wellbeingCompanionNudge by remember { mutableStateOf<PhysicalWellbeingNudge?>(null) }
    LaunchedEffect(physicalWellbeingMonitor) {
        physicalWellbeingMonitor?.companionNudges?.collect { nudge ->
            wellbeingCompanionNudge = nudge
        }
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var isInStudyBuddy by rememberSaveable { mutableStateOf(false) }
    var childSettingsSection by rememberSaveable {
        mutableStateOf(ChildSettingsSection.MENU)
    }
    var usageAccessWasGranted by remember(context) { mutableStateOf(UsageAccess.isGranted(context)) }
    LaunchedEffect(openFocusNonce) {
        if (openFocusNonce > 0L) {
            selectedTab = 1
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var batteryExempt by remember { mutableStateOf(false) }
    var pullRefreshing by remember { mutableStateOf(false) }
    var pullRefreshStarted by remember { mutableStateOf(false) }
    var showSosConfirmation by rememberSaveable { mutableStateOf(false) }
    var showSosDetails by rememberSaveable { mutableStateOf(false) }
    var sosNote by rememberSaveable { mutableStateOf("") }
    var pendingSosNote by rememberSaveable { mutableStateOf<String?>(null) }
    var notificationListenerEnabled by remember(context) {
        mutableStateOf(NotificationConsentStore.isListenerEnabled(context))
    }
    val isKidsTier = state.ageGroup == "KIDS_6_10"
    val isTeenTier = state.ageGroup == "TEEN_15_17"
    val sharingEnabled = hasGrantedConsent(state.consents, ConsentType.USAGE_SUMMARY)
    val activeTab = selectedTab.coerceIn(0, childDestinations.lastIndex)
    LaunchedEffect(activeTab) {
        if (activeTab != 1) isInStudyBuddy = false
        if (activeTab != 3) childSettingsSection = ChildSettingsSection.MENU
    }
    val checkUsageAccessRevoked = {
        val usageAccessGranted = UsageAccess.isGranted(context)
        if (usageAccessWasGranted && !usageAccessGranted) DeviceWatchdog.checkNow(context)
        usageAccessWasGranted = usageAccessGranted
    }
    val sosLocationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val note = pendingSosNote
        pendingSosNote = null
        if (note != null) {
            viewModel.triggerSos(context, note)
        }
    }
    val requestSos: (String) -> Unit = { note ->
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (fineGranted || coarseGranted) {
            viewModel.triggerSos(context, note)
        } else {
            pendingSosNote = note
            sosLocationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }
    val onRefreshChild: () -> Unit = {
        if (!pullRefreshing && !state.busy) {
            pullRefreshing = true
            pullRefreshStarted = false
            viewModel.refreshChildData()
        }
    }
    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            checkUsageAccessRevoked()
            viewModel.refreshWatchdogStatus()
            while (true) {
                delay(15_000L)
                checkUsageAccessRevoked()
                viewModel.refreshWatchdogStatus()
            }
        }
    }
    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(30_000L)
                viewModel.refreshChildStateSilently()
            }
        }
    }
    LaunchedEffect(pullRefreshing, state.busy) {
        if (pullRefreshing && state.busy) {
            pullRefreshStarted = true
        } else if (pullRefreshing && pullRefreshStarted && !state.busy) {
            pullRefreshing = false
            pullRefreshStarted = false
        }
    }
    LaunchedEffect(lifecycleOwner, viewModel) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(POLICY_SYNC_INTERVAL_MS)
                viewModel.refreshChildPoliciesNow()
            }
        }
    }
    DisposableEffect(context, lifecycleOwner) {
        val refreshOnResume = {
            notificationListenerEnabled = NotificationConsentStore.isListenerEnabled(context)
            batteryExempt = try {
                context.getSystemService(PowerManager::class.java)
                    ?.isIgnoringBatteryOptimizations(context.packageName) == true
            } catch (_: SecurityException) {
                false
            }
        }
        refreshOnResume()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshOnResume()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    Scaffold(
        snackbarHost = {
            FloatingFeedbackBanner(
                message = state.message,
                tone = state.messageTone,
                onDismiss = viewModel::clearMessage,
            )
        },
        containerColor = when {
            isKidsTier -> Color(0xFFFFFAF0)
            isTeenTier -> Color(0xFFF1F5F9)
            else -> MaterialTheme.colorScheme.background
        },
        topBar = {
            TopAppBar(
                expandedHeight = 88.dp,
                title = {
                    Column {
                        Text(if (isKidsTier) "Kids Mode" else "Child wellbeing")
                        Text(
                            "Child mode · ${state.session?.name?.takeIf(String::isNotBlank) ?: "Family"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    Button(
                        onClick = { showSosConfirmation = true },
                        modifier = Modifier.padding(end = 4.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("SOS", fontWeight = FontWeight.Bold)
                    }
                    IconButton(
                        onClick = viewModel::refreshChildData,
                        enabled = !state.busy,
                    ) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.padding(4.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (!isInStudyBuddy) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                childDestinations.forEachIndexed { index, destination ->
                    NavigationBarItem(
                        selected = activeTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = {
                            Text(
                                destination.label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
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
            Crossfade(
                targetState = activeTab,
                animationSpec = tween(durationMillis = 220),
                label = "child_tab_content",
            ) { tab ->
                when {
                    tab == 0 -> PullToRefreshBox(
                        isRefreshing = pullRefreshing,
                        onRefresh = onRefreshChild,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (isKidsTier) {
                            KidsOverviewScreen(state, viewModel, sharingEnabled, batteryExempt)
                        } else {
                            MyUsageScreen(state, viewModel, isTeenTier, batteryExempt)
                        }
                    }
                    tab == 1 -> PullToRefreshBox(
                        isRefreshing = pullRefreshing,
                        onRefresh = onRefreshChild,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        StudyHubScreen(state, viewModel, physicalWellbeingMonitor) {
                            isInStudyBuddy = it
                        }
                    }
                    tab == 2 -> ChildMapScreen(state)
                    else -> ChildSettingsScreen(
                        state = state,
                        viewModel = viewModel,
                        batteryExempt = batteryExempt,
                        section = childSettingsSection,
                        onSectionChange = { childSettingsSection = it },
                    )
                }
            }
        }
    }
    wellbeingCompanionNudge?.let { nudge ->
        GuardianWellbeingCompanion(nudge = nudge) {
            if (wellbeingCompanionNudge == nudge) wellbeingCompanionNudge = null
        }
    }
    SosEmergencyDialogs(
        showConfirmation = showSosConfirmation,
        showDetails = showSosDetails,
        note = sosNote,
        triggerState = state.sosTriggerState,
        onDismissConfirmation = { showSosConfirmation = false },
        onContinue = {
            showSosConfirmation = false
            showSosDetails = true
        },
        onDismissDetails = { showSosDetails = false },
        onNoteChange = { sosNote = it.take(500) },
        onSend = {
            showSosDetails = false
            requestSos(sosNote)
            sosNote = ""
        },
    )
    state.appDetailState?.let { detail ->
        AppUsageDetailSheet(
            detail = detail,
            onDismiss = viewModel::dismissAppUsageDetail,
            onShiftWeek = viewModel::shiftAppDetailWeek,
            onRetry = viewModel::retryAppUsageDetail,
        )
    }
}

@Composable
private fun ChildSettingsScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    batteryExempt: Boolean,
    section: ChildSettingsSection,
    onSectionChange: (ChildSettingsSection) -> Unit,
) {
    when (section) {
        ChildSettingsSection.MENU -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            item {
                StudyHubRowCard(
                    icon = Icons.Default.PrivacyTip,
                    title = "Privacy & Consent",
                    subtitle = "Choose what is shared with your parent",
                    onClick = { onSectionChange(ChildSettingsSection.PRIVACY) },
                )
            }
            item {
                StudyHubRowCard(
                    icon = Icons.Default.Settings,
                    title = "Setup & Permissions",
                    subtitle = "Review device access and protection setup",
                    onClick = { onSectionChange(ChildSettingsSection.SETUP) },
                )
            }
            item {
                StudyHubRowCard(
                    icon = Icons.Default.History,
                    title = "Access Logs",
                    subtitle = "Review parent access activity",
                    onClick = { onSectionChange(ChildSettingsSection.LOGS) },
                )
            }
        }
        ChildSettingsSection.PRIVACY -> Column(modifier = Modifier.fillMaxSize()) {
            StudyHubBackHeader("Privacy & Consent") {
                onSectionChange(ChildSettingsSection.MENU)
            }
            Box(modifier = Modifier.weight(1f)) {
                PrivacyConsentScreen(state, viewModel, batteryExempt)
            }
        }
        ChildSettingsSection.SETUP -> Column(modifier = Modifier.fillMaxSize()) {
            StudyHubBackHeader("Setup & Permissions") {
                onSectionChange(ChildSettingsSection.MENU)
            }
            Box(modifier = Modifier.weight(1f)) {
                PermissionsOnboardingScreen(state, viewModel, batteryExempt)
            }
        }
        ChildSettingsSection.LOGS -> Column(modifier = Modifier.fillMaxSize()) {
            StudyHubBackHeader("Access Logs") {
                onSectionChange(ChildSettingsSection.MENU)
            }
            Box(modifier = Modifier.weight(1f)) {
                AuditHistoryScreen(state, batteryExempt)
            }
        }
    }
}

@Composable
private fun ChildMapScreen(state: GuardianUiState) {
    val childId = state.session
        ?.takeIf { it.role == UserRole.CHILD }
        ?.userId
    val ownLocation = if (state.locationPausedByConsent) {
        null
    } else {
        state.childLocation?.takeIf { it.child_user_id == childId }
    }
    val ownDeviceId = state.session?.deviceId
    val ownDevices = ownLocation?.devices.orEmpty().filter { device ->
        ownDeviceId == null || device.device_id == ownDeviceId
    }
    val ownZones = state.selectedChildGeofences.filter { zone ->
        zone.child_user_id == childId && zone.is_active
    }
    val hasMapData = ownDevices.any { it.latest_lat != null && it.latest_lng != null } ||
        ownZones.isNotEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Your Map",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        item {
            Text(
                "This map shows only your own location and saved zones. Parent live sharing isn't available yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (hasMapData) {
            item {
                GuardianMapCard(
                    liveDevices = ownDevices,
                    geofences = ownZones,
                    historyEntries = emptyList(),
                    historyPaused = false,
                    childName = state.session?.name ?: "Child",
                )
            }
        } else {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Your location or saved zones aren't available in this view yet.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private const val MAX_HOMEWORK_IMAGE_BYTES = 2 * 1024 * 1024
private const val MAX_HOMEWORK_IMAGE_EDGE = 1024

private data class PendingStudyPhoto(
    val base64: String,
    val thumbnail: ImageBitmap,
)

private fun compressHomeworkImage(
    contentResolver: ContentResolver,
    uri: Uri,
): String {
    val mimeType = contentResolver.getType(uri)
    require(mimeType == null || mimeType.startsWith("image/")) {
        "Choose an image file."
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val boundsStream = contentResolver.openInputStream(uri)
        ?: throw IOException("Couldn't open that image.")
    boundsStream.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        throw IOException("Couldn't decode that image.")
    }

    val sampleSize = generateSequence(1) { it * 2 }
        .takeWhile { bounds.outWidth / it > MAX_HOMEWORK_IMAGE_EDGE ||
            bounds.outHeight / it > MAX_HOMEWORK_IMAGE_EDGE }
        .lastOrNull() ?: 1
    val bitmapOptions = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    var bitmap = contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bitmapOptions)
    } ?: throw IOException("Couldn't decode that image.")

    try {
        val longestEdge = maxOf(bitmap.width, bitmap.height)
        if (longestEdge > MAX_HOMEWORK_IMAGE_EDGE) {
            val scale = MAX_HOMEWORK_IMAGE_EDGE.toFloat() / longestEdge
            val resized = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true,
            )
            if (resized !== bitmap) bitmap.recycle()
            bitmap = resized
        }

        var quality = 88
        while (true) {
            val output = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
            val jpeg = output.toByteArray()
            if (jpeg.size <= MAX_HOMEWORK_IMAGE_BYTES) {
                return Base64.encodeToString(jpeg, Base64.NO_WRAP)
            }
            if (quality > 48) {
                quality -= 10
                continue
            }
            if (maxOf(bitmap.width, bitmap.height) <= 256) {
                throw IOException("That image could not be compressed below 2 MB.")
            }

            val resized = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * 0.8f).toInt().coerceAtLeast(1),
                (bitmap.height * 0.8f).toInt().coerceAtLeast(1),
                true,
            )
            if (resized !== bitmap) bitmap.recycle()
            bitmap = resized
            quality = 88
        }
    } finally {
        bitmap.recycle()
    }
}

@Composable
private fun SosEmergencyDialogs(
    showConfirmation: Boolean,
    showDetails: Boolean,
    note: String,
    triggerState: SosTriggerState,
    onDismissConfirmation: () -> Unit,
    onContinue: () -> Unit,
    onDismissDetails: () -> Unit,
    onNoteChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    if (showConfirmation) {
        AlertDialog(
            onDismissRequest = onDismissConfirmation,
            title = { Text("Emergency SOS") },
            text = {
                Text("This will alert your parent immediately. SOS works even when location sharing is paused.")
            },
            confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
            dismissButton = { TextButton(onClick = onDismissConfirmation) { Text("Cancel") } },
        )
    }
    if (showDetails) {
        AlertDialog(
            onDismissRequest = onDismissDetails,
            title = { Text("Send emergency SOS?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your current location will be included when available.")
                    OutlinedTextField(
                        value = note,
                        onValueChange = onNoteChange,
                        label = { Text("Optional message") },
                        maxLines = 3,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onSend, enabled = triggerState != SosTriggerState.SENDING) {
                    Text("Send SOS now")
                }
            },
            dismissButton = { TextButton(onClick = onDismissDetails) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChildStatusCards(
    state: GuardianUiState,
    batteryExempt: Boolean,
) {
    val context = LocalContext.current
    val usagePermissionOff = !UsageAccess.isGranted(context)
    val accessibilityOff = !AccessibilityMonitor.isEnabled(context)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.session?.role == UserRole.CHILD && !batteryExempt) {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Allow background activity so family rules stay current when GuardianAI is closed.")
                    Button(onClick = {
                        val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                            .setData(Uri.fromParts("package", context.packageName, null))
                        try {
                            context.startActivity(request)
                        } catch (_: android.content.ActivityNotFoundException) {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }) { Text("Allow background activity") }
                }
            }
        }
        state.watchdogMessage?.let { message ->
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        if (state.session?.role == UserRole.CHILD && state.session.deviceId != null &&
            (usagePermissionOff || accessibilityOff)
        ) {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Protection needs attention: ${
                        listOfNotNull(
                            if (usagePermissionOff) "Usage Access" else null,
                            if (accessibilityOff) "Accessibility" else null,
                        ).joinToString(" and ")
                    } is off. Open Setup to restore it.",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun KidsOverviewScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    sharingEnabled: Boolean,
    batteryExempt: Boolean,
) {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(state.schedules) {
        while (true) {
            now = LocalDateTime.now()
            delay(60_000L)
        }
    }
    val activeSchedules = state.schedules.filter {
        FamilyRuleEnforcement.isActiveNow(it, now)
    }
    val allowedPackageCount = activeSchedules.flatMap { it.allowedPackages }.distinct().size
    val appUsage = state.localUsage.sortedByDescending { it.durationMins }
    val peakMinutes = appUsage.maxOfOrNull { it.durationMins }?.coerceAtLeast(1) ?: 1
    val screenTimeMinutes = state.localUsage.sumOf { it.durationMins }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ChildStatusCards(state, batteryExempt) }
        item { ChildDailyHeroCard(state, screenTimeMinutes, sharingEnabled) }
        if (state.shouldShowFamilyRules()) item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Family rules", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.policies.isEmpty()) {
                            "There are no app limits right now."
                        } else {
                            "${state.policies.count { it.is_blocked || it.time_limit_mins != null }} app rules are active."
                        },
                    )
                    if (state.instantLocked) {
                        Text(
                            "Your device is paused by your parent. Phone and emergency access stay available.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        if (activeSchedules.isEmpty()) {
                            "No bedtime or school schedule is active; regular app rules apply."
                        } else {
                            val names = activeSchedules.joinToString(" and ") {
                                it.scheduleType.lowercase().replaceFirstChar(Char::uppercase)
                            }
                            if (allowedPackageCount == 0) {
                                "$names schedule is active; only essential apps are available."
                            } else {
                                "$names schedule is active; $allowedPackageCount approved study app(s) are allowed."
                            }
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Rules are active on this device. Ask your parent if you need help.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { Text("App activity", style = MaterialTheme.typography.titleMedium) }
        if (appUsage.isEmpty()) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("No activity recorded today.")
                        Text(
                            "Enable Usage Access in Setup to start saving your usage privately on this device.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        } else {
            items(appUsage, key = { it.packageName }) { app ->
                AppActivityRowCard(
                    packageName = app.packageName,
                    appName = app.appName,
                    category = app.category,
                    minutes = app.durationMins,
                    launchCount = app.launchCount,
                    peakMinutes = peakMinutes,
                    onClick = {
                        viewModel.openAppUsageDetail(
                            packageName = app.packageName,
                            appName = app.appName,
                            category = app.category,
                            isParentView = false,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun MyUsageScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    isTeenTier: Boolean,
    batteryExempt: Boolean,
) {
    val totalMinutes = state.localUsage.sumOf { it.durationMins }
    val appUsage = state.localUsage.sortedByDescending { it.durationMins }
    val peakMinutes = appUsage.maxOfOrNull { it.durationMins }?.coerceAtLeast(1) ?: 1
    val sharingEnabled = hasGrantedConsent(state.consents, ConsentType.USAGE_SUMMARY)
    val enabledSchedules = state.schedules.filter { it.isActive }
    val pendingRequests = state.childRequests.count { it.status == "PENDING" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ChildStatusCards(state, batteryExempt) }
        item { ChildDailyHeroCard(state, totalMinutes, sharingEnabled) }
        if (!isTeenTier) {
            if (enabledSchedules.isNotEmpty()) item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Active schedules", style = MaterialTheme.typography.titleSmall)
                        enabledSchedules.forEach { schedule ->
                            Text("${schedule.scheduleType}: ${schedule.startTime.take(5)}-${schedule.endTime.take(5)}")
                        }
                    }
                }
            }
            if (pendingRequests > 0) item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Extra-time request status", style = MaterialTheme.typography.titleSmall)
                        Text("$pendingRequests request(s) waiting for your parent")
                    }
                }
            }
        }
        if (state.shouldShowFamilyRules()) item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Family rules", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Rules are set by your parent and stay active independently of data-sharing consent.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.instantLocked) {
                        Text(
                            "Your device is paused. Phone and emergency access stay available.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (state.policies.isEmpty()) {
                        Text("No app rules are currently active.")
                    } else {
                        state.policies.forEach { policy ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(policy.app_name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        when {
                                            policy.is_blocked -> "Blocked by your parent"
                                            policy.time_limit_mins != null ->
                                                "Daily limit: ${policy.time_limit_mins} minutes"
                                            else -> "No active restriction"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                StatusPill(
                                    label = if (policy.is_blocked) "Blocked" else "Rule active",
                                    active = !policy.is_blocked,
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Text("App activity", style = MaterialTheme.typography.titleMedium)
        }
        if (appUsage.isEmpty()) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("No activity recorded today.")
                        Text(
                            "Enable Usage Access in Setup to start saving your usage privately on this device.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        } else {
            items(appUsage, key = { it.packageName }) { app ->
                AppActivityRowCard(
                    packageName = app.packageName,
                    appName = app.appName,
                    category = app.category,
                    minutes = app.durationMins,
                    launchCount = app.launchCount,
                    peakMinutes = peakMinutes,
                    onClick = {
                        viewModel.openAppUsageDetail(
                            packageName = app.packageName,
                            appName = app.appName,
                            category = app.category,
                            isParentView = false,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun StudyHubScreen(
    state: GuardianUiState, viewModel: GuardianViewModel,
    physicalWellbeingMonitor: PhysicalWellbeingMonitor?,
    onStudyBuddyOpenChange: (Boolean) -> Unit,
) {
    var activeSection by rememberSaveable { mutableStateOf(StudyHubSection.MENU) }
    LaunchedEffect(activeSection) {
        onStudyBuddyOpenChange(activeSection == StudyHubSection.STUDY_BUDDY)
    }
    val activeFocus = state.childFocusSummary?.active_session
    val goalsCount = state.weeklyGoals.size
    val rulesCount = state.contractRules.size
    val trustScore = state.childAutonomyScore

    if (activeSection == StudyHubSection.STUDY_BUDDY) {
        var studyDraft by rememberSaveable { mutableStateOf("") }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var textToSpeech by remember { mutableStateOf<TextToSpeech?>(null) }
        var speakingMessageId by remember { mutableStateOf<String?>(null) }
        var requestedSpeechId by remember { mutableStateOf<String?>(null) }
        var pendingStudyPhoto by remember { mutableStateOf<PendingStudyPhoto?>(null) }
        var cameraTempPath by rememberSaveable { mutableStateOf<String?>(null) }
        var cameraTempUri by rememberSaveable { mutableStateOf<String?>(null) }
        val mainHandler = remember { Handler(Looper.getMainLooper()) }
        DisposableEffect(context) {
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    engine?.language = Locale.getDefault()
                    engine?.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                mainHandler.post {
                                    if (requestedSpeechId == utteranceId) {
                                        speakingMessageId = utteranceId
                                    }
                                }
                            }

                            override fun onDone(utteranceId: String?) {
                                mainHandler.post {
                                    if (requestedSpeechId == utteranceId) {
                                        requestedSpeechId = null
                                        speakingMessageId = null
                                    }
                                }
                            }

                            override fun onError(utteranceId: String?) {
                                mainHandler.post {
                                    if (requestedSpeechId == utteranceId) {
                                        requestedSpeechId = null
                                        speakingMessageId = null
                                    }
                                }
                            }
                        },
                    )
                }
                textToSpeech = engine
            }
            onDispose {
                textToSpeech?.stop()
                textToSpeech?.shutdown()
                textToSpeech = null
                requestedSpeechId = null
                speakingMessageId = null
            }
        }
        val voiceInputLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    ?.let { studyDraft = it.take(500) }
            }
        }
        fun uploadHomeworkPhoto(uri: Uri, temporaryFile: File? = null) {
            scope.launch {
                try {
                    val pendingPhoto = withContext(Dispatchers.IO) {
                        val encodedImage = compressHomeworkImage(context.contentResolver, uri)
                        val jpeg = Base64.decode(encodedImage, Base64.NO_WRAP)
                        val thumbnail = BitmapFactory.decodeByteArray(
                            jpeg,
                            0,
                            jpeg.size,
                            BitmapFactory.Options().apply { inSampleSize = 4 },
                        ) ?: throw IOException("Couldn't preview that image.")
                        PendingStudyPhoto(encodedImage, thumbnail.asImageBitmap())
                    }
                    pendingStudyPhoto = pendingPhoto
                } catch (error: IOException) {
                    viewModel.reportStudyChatError(
                        error.message ?: "Couldn't read that image.",
                    )
                } catch (error: IllegalArgumentException) {
                    viewModel.reportStudyChatError(
                        error.message ?: "Choose a supported image.",
                    )
                } catch (_: SecurityException) {
                    viewModel.reportStudyChatError(
                        "GuardianAI couldn't access that photo. Please try again.",
                    )
                } finally {
                    if (temporaryFile?.exists() == true && !temporaryFile.delete()) {
                        Log.w("StudyBuddyCamera", "Unable to delete temporary homework photo")
                    }
                }
            }
        }
        val homeworkPhotoPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia(),
        ) { uri ->
            if (uri != null) uploadHomeworkPhoto(uri)
        }
        val cameraCapture = rememberLauncherForActivityResult(
            ActivityResultContracts.TakePicture(),
        ) { captured ->
            val temporaryFile = cameraTempPath?.let(::File)
            val uri = cameraTempUri?.let { Uri.parse(it) }
            cameraTempPath = null
            cameraTempUri = null
            if (captured && uri != null && temporaryFile != null) {
                uploadHomeworkPhoto(uri, temporaryFile)
            } else {
                temporaryFile?.delete()
                viewModel.reportStudyChatError(
                    if (captured) "Couldn't open the captured photo."
                    else "Photo capture was cancelled.",
                )
            }
        }
        val chatMessages = state.studyChatMessages.map { msg ->
            ChatUiMessage(
                id = "s-${msg.id}",
                isUser = msg.role.equals("user", ignoreCase = true),
                text = msg.text,
                badge = if (msg.role.equals("assistant", ignoreCase = true)) {
                    if (msg.aiSource == "gemini") "AI Assistant" else "Study Buddy"
                } else {
                    null
                },
            )
        }
        val quickPrompts = listOf(
            "Explain a concept" to {
                viewModel.sendStudyChatMessage("Can you explain a concept step by step?")
            },
            "Give me a hint" to {
                viewModel.sendStudyChatMessage("Give me a hint for my homework.")
            },
            "Quiz me" to {
                viewModel.sendStudyChatMessage("Quiz me with a quick practice question.")
            },
        )
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    StudyHubBackHeader("AI Study Buddy") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                if (state.studyChatMessages.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            textToSpeech?.stop()
                            requestedSpeechId = null
                            speakingMessageId = null
                            viewModel.clearStudyChat()
                            studyDraft = ""
                            pendingStudyPhoto = null
                        },
                    ) {
                        Text("New topic")
                    }
                }
            }
            GuardianChatView(
                messages = chatMessages,
                draft = studyDraft,
                onDraftChange = { studyDraft = it.take(500) },
                onSend = {
                    val trimmed = studyDraft.trim()
                    val pendingPhoto = pendingStudyPhoto
                    if (pendingPhoto != null) {
                        viewModel.sendStudyBuddyImage(
                            pendingPhoto.base64,
                            trimmed.takeIf(String::isNotEmpty),
                        )
                        pendingStudyPhoto = null
                        studyDraft = ""
                    } else if (trimmed.isNotEmpty()) {
                        viewModel.sendStudyChatMessage(trimmed)
                        studyDraft = ""
                    }
                },
                pendingPhotoPreview = pendingStudyPhoto?.thumbnail,
                onRemovePendingPhoto = { pendingStudyPhoto = null },
                loading = state.studyChatLoading,
                placeholder = "Ask a question or write your try...",
                emptyTitle = "Private Study Buddy",
                emptySubtitle = "Private hints & step-by-step help. Never shown to parents.",
                quickPrompts = quickPrompts,
                errorText = state.studyChatError,
                onVoiceInput = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Study Buddy")
                    }
                    try {
                        voiceInputLauncher.launch(intent)
                    } catch (_: ActivityNotFoundException) {
                        viewModel.reportStudyChatError(
                            "Voice input isn't available on this device.",
                        )
                    }
                },
                onPickImage = {
                    homeworkPhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onTakePhoto = {
                    try {
                        val temporaryDirectory = File(context.cacheDir, "camera-tmp")
                        if (!temporaryDirectory.exists() && !temporaryDirectory.mkdirs()) {
                            throw IOException("Couldn't prepare temporary camera storage.")
                        }
                        val temporaryFile = File.createTempFile(
                            "photo-",
                            ".jpg",
                            temporaryDirectory,
                        )
                        cameraTempPath = temporaryFile.absolutePath
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            temporaryFile,
                        )
                        cameraTempUri = uri.toString()
                        cameraCapture.launch(uri)
                    } catch (_: ActivityNotFoundException) {
                        cameraTempPath?.let { File(it).delete() }
                        cameraTempPath = null
                        cameraTempUri = null
                        viewModel.reportStudyChatError(
                            "A camera app isn't available on this device. Choose Gallery instead.",
                        )
                    } catch (error: IOException) {
                        cameraTempPath?.let { File(it).delete() }
                        cameraTempPath = null
                        cameraTempUri = null
                        viewModel.reportStudyChatError(
                            error.message ?: "Couldn't prepare the camera.",
                        )
                    } catch (_: SecurityException) {
                        cameraTempPath?.let { File(it).delete() }
                        cameraTempPath = null
                        cameraTempUri = null
                        viewModel.reportStudyChatError(
                            "Camera access was denied. Choose Gallery or check camera permissions.",
                        )
                    } catch (error: IllegalArgumentException) {
                        cameraTempPath?.let { File(it).delete() }
                        cameraTempPath = null
                        cameraTempUri = null
                        viewModel.reportStudyChatError(
                            error.message ?: "Couldn't open the camera.",
                        )
                    }
                },
                speakingMessageId = speakingMessageId,
                onReadAloud = { messageId, text ->
                    requestedSpeechId = messageId
                    speakingMessageId = messageId
                    if (textToSpeech?.speak(
                            text,
                            TextToSpeech.QUEUE_FLUSH,
                            null,
                            messageId,
                        ) == TextToSpeech.ERROR
                    ) {
                        requestedSpeechId = null
                        speakingMessageId = null
                        viewModel.reportStudyChatError(
                            "Read Aloud couldn't start. Please try again.",
                        )
                    }
                },
                onStopReadAloud = {
                    textToSpeech?.stop()
                    requestedSpeechId = null
                    speakingMessageId = null
                },
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (activeSection) {
            StudyHubSection.MENU -> {
                item {
                    Text(
                        "Study Hub",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.session?.role == UserRole.CHILD) {
                    item {
                        StudyHubRowCard(
                            icon = Icons.Default.ChatBubbleOutline,
                            title = "AI Study Buddy",
                            subtitle = "Private hints & step-by-step homework help",
                            highlighted = true,
                            onClick = { activeSection = StudyHubSection.STUDY_BUDDY },
                        )
                    }
                    item {
                        StudyHubRowCard(
                            icon = Icons.Default.FavoriteBorder,
                            title = "Physical Wellbeing",
                            subtitle = "Charging, walking, light & eye/water breaks",
                            onClick = { activeSection = StudyHubSection.PHYSICAL_WELLBEING },
                        )
                    }
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.Timer,
                        title = "Focus Mode",
                        subtitle = if (activeFocus != null) {
                            "${activeFocus.duration_mins} min session in progress"
                        } else {
                            "${state.childFocusSummary?.completed_sessions_count ?: 0} completed sessions"
                        },
                        onClick = { activeSection = StudyHubSection.FOCUS_MODE },
                    )
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        title = "Study Plan",
                        subtitle = state.childStudyPlan?.let { "Daily blocks ready" }
                            ?: "Personalized daily study schedule",
                        onClick = { activeSection = StudyHubSection.STUDY_PLAN },
                    )
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.CheckCircleOutline,
                        title = "Weekly Goals & Family Rules",
                        subtitle = "$goalsCount goal${if (goalsCount == 1) "" else "s"} · $rulesCount rule${if (rulesCount == 1) "" else "s"}",
                        onClick = { activeSection = StudyHubSection.CONTRACT_AND_GOALS },
                    )
                }
                item {
                    StudyHubRowCard(
                        icon = Icons.Default.VerifiedUser,
                        title = "Trust & Autonomy",
                        subtitle = trustScore?.let {
                            "${it.score}/100 · ${autonomyTierLabel(it.tier)}"
                        } ?: "Steady habits unlock more flexibility",
                        onClick = { activeSection = StudyHubSection.TRUST_AND_AUTONOMY },
                    )
                }
            }
            StudyHubSection.STUDY_BUDDY -> {
                item {
                    StudyHubBackHeader("AI Study Buddy") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                item { PrivateStudyBuddyCard(state, viewModel) }
            }
            StudyHubSection.PHYSICAL_WELLBEING -> {
                item {
                    StudyHubBackHeader("Physical Wellbeing") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                item { PhysicalWellbeingCard(physicalWellbeingMonitor) }
            }
            StudyHubSection.FOCUS_MODE -> {
                item {
                    StudyHubBackHeader("Focus Mode") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                item { ChildFocusModeAndRewardsCard(state, viewModel) }
            }
            StudyHubSection.STUDY_PLAN -> {
                item {
                    StudyHubBackHeader("Study Plan") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                item { PrivateStudyPlanCard(state) }
                item { HabitCoachCard(state) }
            }
            StudyHubSection.CONTRACT_AND_GOALS -> {
                item {
                    StudyHubBackHeader("Goals & Family Rules") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                item { ChildContractAndGoalsCard(state, viewModel) }
            }
            StudyHubSection.TRUST_AND_AUTONOMY -> {
                item {
                    StudyHubBackHeader("Trust & Autonomy") {
                        activeSection = StudyHubSection.MENU
                    }
                }
                item {
                    AutonomyTrustScoreCard(
                        score = state.childAutonomyScore,
                        title = "Trust & Autonomy",
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivateStudyBuddyCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val activeProblem = state.studyChatHintLevel >= 2 ||
        state.studyChatActiveTutorMode == "hint_first" ||
        state.studyChatActiveTutorMode == "step_by_step"
    val inputHint = if (activeProblem) {
        "Write your try or first step..."
    } else {
        "Ask a question..."
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Private Study Buddy", style = MaterialTheme.typography.titleLarge)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            "Private · never shown to parents",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
                if (state.studyChatMessages.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            viewModel.clearStudyChat()
                            draft = ""
                        },
                    ) {
                        Text("New topic")
                    }
                }
            }

            if (state.studyChatMessages.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.studyChatMessages.forEach { message ->
                        StudyChatMessageBubble(message)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.take(500) },
                    label = { Text(inputHint) },
                    modifier = Modifier.weight(1f),
                    enabled = !state.studyChatLoading,
                    maxLines = 3,
                    supportingText = { Text("${draft.length}/500") },
                )
                IconButton(
                    onClick = {
                        viewModel.sendStudyChatMessage(draft)
                        draft = ""
                    },
                    enabled = draft.isNotBlank() && !state.studyChatLoading,
                ) {
                    if (state.studyChatLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send",
                        )
                    }
                }
            }

            state.studyChatNudge?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            } ?: state.studyChatError?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun StudyChatMessageBubble(message: StudyChatMessage) {
    val isAssistant = message.role == "assistant"
    val modeColor = if (
        message.tutorMode == "hint_first" || message.tutorMode == "step_by_step"
    ) {
        GuardianPalette.Teal
    } else {
        GuardianPalette.Indigo
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isAssistant) Alignment.Start else Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (message.safetyFlagged) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Please talk with a trusted adult. If you're in danger, use the red SOS button.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isAssistant) {
                    Color(0xFFF8FAFC)
                } else {
                    GuardianPalette.DarkSlate
                },
                contentColor = if (isAssistant) {
                    GuardianPalette.DarkSlate
                } else {
                    Color.White
                },
                border = if (isAssistant) {
                    BorderStroke(1.dp, GuardianPalette.Outline)
                } else {
                    null
                },
            ) {
                Text(
                    message.text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        val caption = studyChatCaption(
            mode = message.tutorMode,
            isAssistant = isAssistant,
            safetyFlagged = message.safetyFlagged,
        )
        if (caption != null) {
            val captionColor = if (message.safetyFlagged) {
                GuardianPalette.Amber
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (message.safetyFlagged) captionColor else modeColor),
                )
                Text(
                    caption,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = captionColor,
                )
            }
        }
    }
}

internal fun studyChatCaption(
    mode: String?,
    isAssistant: Boolean,
    safetyFlagged: Boolean,
): String? = when {
    safetyFlagged -> "Support"
    !isAssistant -> null
    mode == "hint_first" -> "Hint"
    mode == "step_by_step" -> "Step-by-step"
    mode == "answer_revealed" -> "Explanation"
    else -> null
}

@Composable
private fun HabitCoachCard(state: GuardianUiState) {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("AI Habit & Study Coach", style = MaterialTheme.typography.titleLarge)
                val todayDow = java.time.LocalDate.now().dayOfWeek
                val isWeekend = todayDow == java.time.DayOfWeek.SATURDAY ||
                    todayDow == java.time.DayOfWeek.SUNDAY
                StatusPill(
                    label = if (isWeekend) "Weekend Plan" else "School Day",
                    active = isWeekend,
                )
            }
            val insight = state.childHabitInsight
            if (insight == null) {
                Text(
                    state.childHabitMessage ?: "Today's habit summary is not available yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "Focus score: ${insight.focus_score}/100",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFeatureSettings = "tnum",
                    ),
                )
                val total = insight.study_mins +
                    insight.entertainment_mins +
                    insight.other_mins
                Text(
                    "Today's balance",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (total == 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            if (insight.study_mins > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(insight.study_mins.toFloat())
                                        .fillMaxHeight()
                                        .background(GuardianPalette.Teal),
                                )
                            }
                            if (insight.entertainment_mins > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(insight.entertainment_mins.toFloat())
                                        .fillMaxHeight()
                                        .background(GuardianPalette.Indigo),
                                )
                            }
                            if (insight.other_mins > 0) {
                                Box(
                                    modifier = Modifier
                                        .weight(insight.other_mins.toFloat())
                                        .fillMaxHeight()
                                        .background(GuardianPalette.Other),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HabitCategoryMetric(
                        modifier = Modifier.weight(1f),
                        label = "Study",
                        minutes = insight.study_mins,
                        color = GuardianPalette.Teal,
                    )
                    HabitCategoryMetric(
                        modifier = Modifier.weight(1f),
                        label = "Entertainment",
                        minutes = insight.entertainment_mins,
                        color = GuardianPalette.Indigo,
                    )
                    HabitCategoryMetric(
                        modifier = Modifier.weight(1f),
                        label = "Other",
                        minutes = insight.other_mins,
                        color = GuardianPalette.Other,
                    )
                }
                Text(insight.coaching_tip, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun HabitCategoryMetric(
    modifier: Modifier,
    label: String,
    minutes: Int,
    color: Color,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                "$minutes min",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = color,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ChildDailyHeroCard(
    state: GuardianUiState,
    totalMinutes: Int,
    sharingEnabled: Boolean,
) {
    var detailsExpanded by rememberSaveable { mutableStateOf(false) }
    val biomarkers = state.childDigitalBiomarkers
    val hasBaseline = biomarkers?.baseline_days_available?.let { it > 0 } == true
    val baselineAverage = biomarkers?.baseline_avg_mins?.takeIf { hasBaseline && it > 0 }
    val scoredBiomarkers = biomarkers?.takeIf { hasBaseline }
    GuardianCard(tonal = false, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "TODAY · ON THIS DEVICE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Today's screen time", style = MaterialTheme.typography.titleSmall)
                    Text(
                        formatMinutes(totalMinutes),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                StatusPill(
                    label = if (sharingEnabled) "Sync on" else "Local only",
                    active = sharingEnabled,
                )
            }
            if (baselineAverage != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "vs 14-day average",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${formatMinutes(baselineAverage)} / day",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                }
                LinearProgressIndicator(
                    progress = { (totalMinutes.toFloat() / baselineAverage).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                    color = GuardianPalette.Teal,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            } else {
                Text(
                    state.childBiomarkersMessage ?: "Your 14-day baseline is building from this device's usage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Unlocks today",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    state.localUnlockCount?.toString() ?: "—",
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DailyInsightPill(
                    modifier = Modifier.weight(1f),
                    text = "Risk · ${scoredBiomarkers?.risk_score?.toString() ?: "—"}",
                )
                DailyInsightPill(
                    modifier = Modifier.weight(1f),
                    text = "Fatigue · ${scoredBiomarkers?.digital_fatigue_index?.toString() ?: "—"}",
                )
                DailyInsightPill(
                    modifier = Modifier.weight(1f),
                    text = scoredBiomarkers?.let { "~${it.predicted_next_day_mins}m tmrw" } ?: "—",
                )
            }
            if (biomarkers != null) {
                TextButton(onClick = { detailsExpanded = !detailsExpanded }) {
                    Text(if (detailsExpanded) "Hide score details" else "Why this score?")
                }
            }
            if (detailsExpanded && biomarkers != null) {
                Text(
                    "${detectionMethodLabel(biomarkers.detection_method)} · " +
                        "${biomarkers.baseline_days_available}d baseline",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                biomarkers.anomaly_score?.let { score ->
                    Text(
                        "Anomaly score ${String.format(Locale.US, "%.2f", score)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(biomarkers.summary_text, style = MaterialTheme.typography.bodySmall)
                if (biomarkers.anomaly_detected) {
                    Text(
                        biomarkers.anomaly_explanation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                if (biomarkers.risk_breakdown.isEmpty()) {
                    Text("No notable contributing signals today.", style = MaterialTheme.typography.bodySmall)
                } else {
                    biomarkers.risk_breakdown.forEach { factor ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${factor.factor.replace('_', ' ')} · ${factor.contribution} points",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                factor.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(biomarkers.recommendation, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DailyInsightPill(
    modifier: Modifier,
    text: String,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PrivateStudyPlanCard(state: GuardianUiState) {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Private Study Planner", style = MaterialTheme.typography.titleMedium)
            Text(
                "Private — parents cannot see this",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
            )
            val plan = state.childStudyPlan
            if (plan == null) {
                Text(
                    state.childStudyPlanMessage ?: "Your focus plan is not available yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(plan.plan_label, style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        label = studyDayModeLabel(plan.day_mode),
                        active = plan.day_mode != "rest_tonight",
                    )
                    StatusPill(
                        label = studyPlanSourceLabel(plan.ai_source),
                        active = plan.ai_source == "gemini",
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(label = "${plan.focus_block_mins} min focus", active = true)
                    StatusPill(label = "${plan.break_mins} min break", active = false)
                }
                plan.coaching_note?.trim()?.takeIf(String::isNotBlank)?.let { note ->
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (plan.blocks.isNotEmpty()) {
                    Text(
                        "Tomorrow's suggested blocks:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                plan.blocks.forEach { block ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = block.block_number.toString(),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    "${formatClockTime12h(block.start_time)}–" +
                                        formatClockTime12h(block.end_time),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    block.focus,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            StatusPill(
                                label = "${plan.focus_block_mins} min",
                                active = true,
                            )
                        }
                    }
                }
                Text(
                    plan.encouraging_tip,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GlassboxCard(state: GuardianUiState) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(
                    if (expanded) {
                        "Hide AI Privacy Log"
                    } else {
                        "AI Privacy Log"
                    },
                )
            }
            Text(
                "Tap to verify no personal info was sent to AI",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (expanded) {
                when {
                    state.childGlassboxMessage != null -> Text(
                        state.childGlassboxMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    state.childGlassboxRequests.isEmpty() -> Text(
                        "No AI request has been logged yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> state.childGlassboxRequests.forEach { request ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                formatLocalTimestamp(request.created_at),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    formatGlassboxPayload(request.payload),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyConsentScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    batteryExempt: Boolean,
) {
    val context = LocalContext.current
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        if (permissions.values.any { it }) {
            viewModel.updateCurrentLocation(context)
        } else {
            viewModel.showMessage("Location permission was not granted.")
        }
    }
    val liveLocationGranted = hasGrantedConsent(state.consents, ConsentType.LIVE_LOCATION)
    val descriptions = mapOf(
        ConsentType.USAGE_SUMMARY to "Let your parent see app names and time spent.",
        ConsentType.FLAGGED_SEARCHES to "Let your parent see content you choose to share for safety.",
        ConsentType.LIVE_LOCATION to "Shows your pin on the parent safety map.",
        ConsentType.LOCATION_HISTORY to "Share saved location history when available.",
        ConsentType.NOTIFICATIONS to "Share general notification information when supported.",
        ConsentType.NOTIFICATION_CONTENT to
            "Allow short notification previews to be screened for safety. Any alert shown to your parent contains a scrubbed excerpt.",
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ChildStatusCards(state, batteryExempt) }
        item {
            Text(
                "You are in control. Sharing starts only when you choose it, and you can change your mind at any time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(ConsentType.values().toList(), key = { it.name }) { permission ->
            val status = state.consents.firstOrNull {
                it.permission_type == permission
            }?.status ?: ConsentStatus.REVOKED
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(permission.displayName(), style = MaterialTheme.typography.titleMedium)
                        Text(
                            descriptions.getValue(permission),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusPill(
                            label = if (status == ConsentStatus.GRANTED) "Sharing on" else "Not shared",
                            active = status == ConsentStatus.GRANTED,
                        )
                    }
                    Switch(
                        checked = status == ConsentStatus.GRANTED,
                        onCheckedChange = { granted ->
                            viewModel.updateConsent(permission, granted)
                            if (permission == ConsentType.NOTIFICATION_CONTENT &&
                                granted &&
                                !NotificationConsentStore.isListenerEnabled(context)
                            ) {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                                )
                            }
                        },
                    )
                }
            }
        }
        item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Live location", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        label = if (liveLocationGranted) "Sharing enabled" else "Not shared",
                        active = liveLocationGranted,
                    )
                    Text(
                        "Location is shared only while Live location consent is on. You can update it whenever you choose.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Emergency SOS still works when location sharing is paused.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            val fineGranted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.ACCESS_FINE_LOCATION,
                            ) == PackageManager.PERMISSION_GRANTED
                            val coarseGranted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (fineGranted || coarseGranted) {
                                viewModel.updateCurrentLocation(context)
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    ),
                                )
                            }
                        },
                        enabled = liveLocationGranted && !state.busy,
                    ) {
                        Text("Update location now")
                    }
                }
            }
        }
        item { WebFilterCard() }
        item { ChildPaymentAllowanceCard(state, viewModel) }
        item { ChildMyDataPrivacyCard(state, viewModel) }
        item { GlassboxCard(state) }
    }
}

@Composable
private fun AuditHistoryScreen(
    state: GuardianUiState,
    batteryExempt: Boolean,
) {
    val groupedEntries = groupAuditEntries(state.auditEntries)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { ChildStatusCards(state, batteryExempt) }
        if (state.auditEntries.isEmpty()) {
            item {
                GuardianCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Your access log", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Parent access attempts will appear here, including when consent pauses access.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        items(groupedEntries, key = { it.entry.id }) { group ->
            val entry = group.entry
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(entry.actor_name, style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            label = entry.result.name,
                            active = entry.result.name == "ALLOWED",
                        )
                    }
                    Text(
                        "${entry.actor_role.name.lowercase().replaceFirstChar(Char::uppercase)} " +
                            "accessed ${entry.resource}." +
                            if (group.count > 1) " ×${group.count}" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatAuditLogTimestamp(entry.created_at),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

internal data class AuditEntryGroup(
    val entry: com.guardianai.app.data.AuditEntryDto,
    val count: Int,
)

internal fun groupAuditEntries(
    entries: List<com.guardianai.app.data.AuditEntryDto>,
): List<AuditEntryGroup> {
    val groups = mutableListOf<AuditEntryGroup>()
    for (entry in entries) {
        val previousGroup = groups.lastOrNull()
        val previous = previousGroup?.entry
        val previousTime = previous?.let { parseAuditTimestamp(it.created_at) }
        val currentTime = parseAuditTimestamp(entry.created_at)
        if (
            previousGroup != null &&
            previous != null &&
            previous.actor_user_id == entry.actor_user_id &&
            previous.action == entry.action &&
            previous.resource == entry.resource &&
            previous.result == entry.result &&
            previousTime != null &&
            currentTime != null &&
            kotlin.math.abs(currentTime - previousTime) <= 60_000L
        ) {
            groups[groups.lastIndex] = previousGroup.copy(count = previousGroup.count + 1)
        } else {
            groups += AuditEntryGroup(entry, 1)
        }
    }
    return groups
}

internal fun formatAuditLogTimestamp(
    timestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String = formatLocalTimestamp(timestamp, zoneId, Locale.ENGLISH)
    .replace(" AM", " am")
    .replace(" PM", " pm")

private fun parseAuditTimestamp(timestamp: String): Long? =
    try {
        Instant.parse(timestamp).toEpochMilli()
    } catch (_: DateTimeParseException) {
        try {
            OffsetDateTime.parse(timestamp).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }
    }

@Composable
private fun PermissionsOnboardingScreen(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
    batteryExempt: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var usageAccessEnabled by remember {
        mutableStateOf(UsageAccess.isGranted(context))
    }
    var accessibilityEnabled by remember {
        mutableStateOf(AccessibilityMonitor.isEnabled(context))
    }
    var batteryUnrestricted by remember {
        mutableStateOf(false)
    }
    DisposableEffect(context, lifecycleOwner) {
        val refreshPermissions = {
            usageAccessEnabled = UsageAccess.isGranted(context)
            accessibilityEnabled = AccessibilityMonitor.isEnabled(context)
            batteryUnrestricted = try {
                context.getSystemService(PowerManager::class.java)
                    ?.isIgnoringBatteryOptimizations(context.packageName) == true
            } catch (_: SecurityException) {
                false
            }
        }
        refreshPermissions()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val usageSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        usageAccessEnabled = UsageAccess.isGranted(context)
        if (usageAccessEnabled) viewModel.startUsageCollection(context)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ChildStatusCards(state, batteryExempt) }
        item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("1. Usage Access", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        label = if (usageAccessEnabled) "Active" else "Turn On",
                        active = usageAccessEnabled,
                    )
                    Text(
                        "Usage is collected locally for your own dashboard. Sharing is a separate, optional consent.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            usageSettingsLauncher.launch(
                                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                            )
                        },
                    ) {
                        Text("Open Usage Access settings")
                    }
                }
            }
        }
        item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "2. Accessibility Service",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    StatusPill(
                        label = if (accessibilityEnabled) "Active" else "Turn On",
                        active = accessibilityEnabled,
                    )
                    Text(
                        "With your permission, GuardianAI checks which app is open to enforce family rules. Rules are stored on this device for offline use.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                    ) {
                        Text("Open Accessibility settings")
                    }
                    if (isXiaomiFamilyDevice()) {
                        OutlinedButton(
                            onClick = { openXiaomiBackgroundPopupSettings(context) },
                        ) {
                            Text("Allow Background Pop-ups (Xiaomi/POCO)")
                        }
                        Text(
                            "Tap Other permissions \u2192 Display pop-up windows in background \u2192 Allow.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            GuardianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("3. Unrestricted Battery", style = MaterialTheme.typography.titleMedium)
                    StatusPill(label = if (batteryUnrestricted) "Active" else "Turn On", active = batteryUnrestricted)
                    Text(
                        "If collection pauses, review your device's battery settings. You can use GuardianAI without disabling battery protection.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Samsung: check whether GuardianAI is in Sleeping apps.")
                    Text("Oppo / Vivo: review Auto-launch and background activity.")
                    Button(
                        onClick = { openAppDetailsSettings(context) },
                    ) {
                        Text("Open app info")
                    }
                    Button(
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            )
                        },
                    ) {
                        Text("Review battery settings")
                    }
                }
            }
        }
        item {
            XiaomiBackgroundProtectionChecklistItem(
                isXiaomiDevice = remember { isXiaomiFamilyDevice() },
                onOpenAppPermissions = { openAppDetailsSettings(context) },
                onOpenAutostart = { openXiaomiAutostartOrAppDetails(context) },
            )
        }
        item { DeviceAdminCard() }
        if (state.busy) {
            item {
                CircularProgressIndicator()
            }
        }
        if (state.ageGroup == "KIDS_6_10") {
            item { ChildPaymentAllowanceCard(state, viewModel) }
            item { ChildMyDataPrivacyCard(state, viewModel) }
            item { GlassboxCard(state) }
        }
    }
}

/**
 * Returns true when running on a Xiaomi, Redmi, or POCO handset based on device build metadata.
 */
internal fun isXiaomiFamilyDevice(
    manufacturer: String = Build.MANUFACTURER,
    brand: String = Build.BRAND,
): Boolean {
    return listOf(manufacturer, brand).any { field ->
        val normalized = field.trim().lowercase(Locale.ROOT)
        normalized.contains("xiaomi") || normalized.contains("redmi") || normalized.contains("poco")
    }
}

private fun openXiaomiBackgroundPopupSettings(context: Context) {
    val launched = runCatching {
        context.startActivity(
            Intent("miui.intent.action.APP_PERM_EDITOR")
                .putExtra("extra_pkgname", context.packageName),
        )
    }.isSuccess
    if (launched) return
    val detailsLaunched = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.fromParts("package", context.packageName, null)),
        )
    }.isSuccess
    if (detailsLaunched) return
    runCatching {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

private fun openAppDetailsSettings(context: Context) {
    val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.fromParts("package", context.packageName, null))
    try {
        context.startActivity(detailsIntent)
    } catch (_: ActivityNotFoundException) {
        // Best-effort settings navigation when no handler is available.
    }
}

private fun openXiaomiAutostartOrAppDetails(context: Context) {
    val autostartIntents = listOf(
        Intent().setComponent(
            ComponentName(
                "com.miui.securitycenter",
                "com.miui.permcenter.autostart.AutoStartManagementActivity",
            ),
        ),
        Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT),
    )
    for (intent in autostartIntents) {
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next MIUI/HyperOS Autostart entry point.
        } catch (_: SecurityException) {
            // Unexported on this ROM build; fall back to App Details safely.
        }
    }
    openAppDetailsSettings(context)
}

@Composable
private fun XiaomiBackgroundProtectionChecklistItem(
    isXiaomiDevice: Boolean,
    onOpenAppPermissions: () -> Unit,
    onOpenAutostart: () -> Unit,
) {
    var tipExpanded by rememberSaveable { mutableStateOf(false) }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isXiaomiDevice) {
                XiaomiBackgroundProtectionContent(
                    onOpenAppPermissions = onOpenAppPermissions,
                    onOpenAutostart = onOpenAutostart,
                )
            } else {
                TextButton(
                    onClick = { tipExpanded = !tipExpanded },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(
                        text = if (tipExpanded) {
                            "Hide Xiaomi / POCO / Oppo / Vivo tips"
                        } else {
                            "Using a Xiaomi / POCO / Oppo / Vivo phone?"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                if (tipExpanded) {
                    XiaomiBackgroundProtectionContent(
                        onOpenAppPermissions = onOpenAppPermissions,
                        onOpenAutostart = onOpenAutostart,
                    )
                    Text(
                        text = "On Oppo or Vivo phones, also enable Auto-launch and Allow background activity in App Info.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun XiaomiBackgroundProtectionContent(
    onOpenAppPermissions: () -> Unit,
    onOpenAutostart: () -> Unit,
) {
    Text(
        text = "Xiaomi / POCO Background Protection",
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        text = "Turn on these 3 MIUI / HyperOS settings so protection and lock screens work reliably:",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text("1. Autostart — Turn on so protection survives restarts.")
    Text("2. Display pop-up windows while running in the background — Turn on in Other permissions so the lock screen can appear over blocked apps.")
    Text("3. Battery saver \u2192 No restrictions — Select No restrictions so MIUI doesn't stop GuardianAI.")
    Button(onClick = onOpenAppPermissions) {
        Text("Open App Permissions")
    }
    OutlinedButton(onClick = onOpenAutostart) {
        Text("Open Autostart")
    }
}
