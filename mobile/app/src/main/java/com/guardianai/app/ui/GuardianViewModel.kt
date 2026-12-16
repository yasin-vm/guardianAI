package com.guardianai.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import com.guardianai.app.GuardianApplication
import com.guardianai.app.data.AlertDto
import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.AuditEntryDto
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.ConsentPermissionDto
import com.guardianai.app.data.ConsentStatus
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.ConsentUpdateRequest
import com.guardianai.app.data.FamilyDetailsDto
import com.guardianai.app.data.FamilyRuleCache
import com.guardianai.app.data.AgeGroupUpdateRequest
import com.guardianai.app.data.FamilyMemberDto
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.LocalUsageEvent
import com.guardianai.app.data.LocationUpdateRequest
import com.guardianai.app.data.InstantLockUpdateRequest
import com.guardianai.app.data.LiveLocationDto
import com.guardianai.app.data.LoginRequest
import com.guardianai.app.data.PairDeviceRequest
import com.guardianai.app.data.PairingCodeDto
import com.guardianai.app.data.ParentInstalledAppDto
import com.guardianai.app.data.PolicyWriteRequest
import com.guardianai.app.data.AgeTierPolicyPresets
import com.guardianai.app.data.RegisterRequest
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.UsageSummaryDto
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.UserSession
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.sync.DeviceWatchdog
import com.guardianai.app.sync.FcmRegistration
import com.guardianai.app.sync.TelemetryWork
import com.guardianai.app.sync.UsageSyncRepository
import com.guardianai.app.sync.UsageCollectionService
import kotlinx.serialization.SerializationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import java.io.IOException
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private const val LOCATION_FIX_TIMEOUT_MILLIS = 8_000L
private const val MAX_LAST_KNOWN_AGE_MILLIS = 2 * 60 * 1_000L

enum class FeedbackTone { INFO, SUCCESS, ERROR }

data class GuardianUiState(
    val session: UserSession? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val messageTone: FeedbackTone = FeedbackTone.INFO,
    val consents: List<ConsentPermissionDto> = emptyList(),
    val auditEntries: List<AuditEntryDto> = emptyList(),
    val localUsage: List<LocalUsageEvent> = emptyList(),
    val family: FamilyDetailsDto? = null,
    val pairingCode: PairingCodeDto? = null,
    val selectedChild: FamilyMemberDto? = null,
    val childUsage: UsageSummaryDto? = null,
    val childLocation: LiveLocationDto? = null,
    val policies: List<AppPolicyDto> = emptyList(),
    val ageGroup: String = "PRETEEN_11_14",
    val instantLocked: Boolean = false,
    val schedules: List<com.guardianai.app.data.CachedScheduleRule> = emptyList(),
    val selectedChildAgeGroup: String = "PRETEEN_11_14",
    val selectedChildInstantLocked: Boolean = false,
    val childApps: List<ParentInstalledAppDto> = emptyList(),
    val alerts: List<AlertDto> = emptyList(),
    val childRequests: List<com.guardianai.app.data.ChildRequestDto> = emptyList(),
    val childSchedules: List<com.guardianai.app.data.ScheduleDto> = emptyList(),
    val watchdogMessage: String? = null,
    val usagePausedByConsent: Boolean = false,
    val locationPausedByConsent: Boolean = false,
)

class GuardianViewModel(application: Application) : AndroidViewModel(application) {
    private companion object { const val PARENT_DASHBOARD_REFRESH_INTERVAL_MS = 15_000L }
    private val container = (application as GuardianApplication).container
    private val _state = MutableStateFlow(
        GuardianUiState(session = container.tokenStore.currentSession()),
    )
    val state: StateFlow<GuardianUiState> = _state.asStateFlow()
    private var usageObservation: Job? = null
    private var policyObservation: Job? = null
    private var familyRulesObservation: Job? = null
    private var parentDashboardRefreshJob: Job? = null

    init {
        _state.value.session?.let { activateSession(it) }
    }

    fun signIn(email: String, password: String) = runAction {
        val response = container.api.login(LoginRequest(email = email.trim(), password = password))
        container.tokenStore.save(response)
        val session = requireNotNull(container.tokenStore.currentSession())
        _state.update { it.copy(session = session, message = null) }
        activateSession(session)
    }

    fun register(
        name: String,
        email: String,
        password: String,
        role: UserRole,
        familyName: String?,
    ) = runAction {
        val response = container.api.register(
            RegisterRequest(
                name = name.trim(),
                email = email.trim(),
                password = password,
                role = role,
                family_name = familyName?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
        container.tokenStore.save(response)
        val session = requireNotNull(container.tokenStore.currentSession())
        _state.update { it.copy(session = session, message = null) }
        activateSession(session)
    }

    fun pairChild(pairingCode: String, deviceName: String) = runAction {
        val response = container.api.pairDevice(
            PairDeviceRequest(
                pairing_code = pairingCode,
                device_name = deviceName.trim(),
            ),
        )
        container.tokenStore.savePairing(response.family_id, response.device_id)
        val session = requireNotNull(container.tokenStore.currentSession())
        _state.update { it.copy(session = session, message = "Device paired.") }
        activateChildTelemetry(session)
        fetchChildData()
    }

    fun updateConsent(permission: ConsentType, granted: Boolean) = runAction {
        val status = if (granted) ConsentStatus.GRANTED else ConsentStatus.REVOKED
        container.api.updateConsent(
            permission.apiValue(),
            ConsentUpdateRequest(status),
        )
        if (permission == ConsentType.USAGE_SUMMARY && granted) {
            TelemetryWork.syncNow(getApplication())
        }
        fetchChildData()
    }

    fun refreshChildData() = runAction {
        val syncResult = UsageSyncRepository.collectAndSync(getApplication())
        fetchChildData()
        refreshWatchdogStatus()
        _state.update {
            it.copy(
                message = if (syncResult.consentGranted) {
                    "Usage sync complete: synced ${syncResult.syncedApps} apps."
                } else {
                    "Usage saved on this device; usage sharing is off."
                },
            )
        }
    }

    fun refreshParentDashboard() = runAction {
        val family = container.api.getFamily()
        val children = family.members.filter { it.role == UserRole.CHILD }
        val selected = _state.value.selectedChild
            ?.let { current -> children.firstOrNull { it.id == current.id } }
            ?: children.firstOrNull()
        _state.update {
            it.copy(
                family = family,
                selectedChild = selected,
                selectedChildAgeGroup = selected?.age_group ?: "PRETEEN_11_14",
                selectedChildInstantLocked = selected?.instant_locked ?: false,
                message = if (selected == null) "No paired children yet." else null,
            )
        }
        selected?.let { loadParentChildData(it) }
        val alerts = container.api.getAlerts()
        _state.update { it.copy(alerts = alerts) }
    }

    fun setParentDashboardActive(active: Boolean) {
        if (!active || _state.value.session?.role != UserRole.PARENT) {
            parentDashboardRefreshJob?.cancel()
            parentDashboardRefreshJob = null
            return
        }
        if (parentDashboardRefreshJob?.isActive == true) return
        parentDashboardRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(PARENT_DASHBOARD_REFRESH_INTERVAL_MS)
                if (_state.value.session?.role == UserRole.PARENT && !_state.value.busy) {
                    refreshParentDashboard()
                }
            }
        }
    }

    fun generatePairingCode() = runAction {
        val pairingCode = container.api.generatePairingCode()
        _state.update { it.copy(pairingCode = pairingCode, message = null) }
    }

    fun selectChild(child: FamilyMemberDto) = runAction {
        _state.update {
            it.copy(
                selectedChild = child,
                selectedChildAgeGroup = child.age_group,
                selectedChildInstantLocked = child.instant_locked,
                message = null,
            )
        }
        loadParentChildData(child)
    }

    fun setChildAgeGroup(childUserId: Int, ageGroup: String) = runAction {
        val response = container.api.updateChildAgeGroup(
            childUserId,
            AgeGroupUpdateRequest(ageGroup),
        )
        AgeTierPolicyPresets.policyRequests(ageGroup, _state.value.childApps)
            .forEach { policy -> container.api.upsertPolicy(childUserId, policy) }
        val schedulesToReplace = container.api.getSchedules(childUserId)
        schedulesToReplace.forEach { container.api.deleteSchedule(childUserId, it.id) }
        val weekdays = listOf(0, 1, 2, 3, 4)
        when (ageGroup) {
            "KIDS_6_10" -> container.api.createSchedule(
                childUserId,
                com.guardianai.app.data.ScheduleWriteRequest(
                    schedule_type = "BEDTIME", days_of_week = (0..6).toList(),
                    start_time = "20:30", end_time = "07:00",
                ),
            )
            "PRETEEN_11_14" -> {
                container.api.createSchedule(
                    childUserId,
                    com.guardianai.app.data.ScheduleWriteRequest(
                        schedule_type = "SCHOOL", days_of_week = weekdays,
                        start_time = "08:00", end_time = "15:00",
                    ),
                )
                container.api.createSchedule(
                    childUserId,
                    com.guardianai.app.data.ScheduleWriteRequest(
                        schedule_type = "BEDTIME", days_of_week = (0..6).toList(),
                        start_time = "22:00", end_time = "06:30",
                    ),
                )
            }
            else -> container.api.createSchedule(
                childUserId,
                com.guardianai.app.data.ScheduleWriteRequest(
                    schedule_type = "BEDTIME", days_of_week = (0..6).toList(),
                    start_time = "23:30", end_time = "06:00",
                ),
            )
        }
        val policies = container.api.getChildPolicies(childUserId)
        val childSchedules = container.api.getSchedules(childUserId)
        val childApps = container.api.getChildApps(childUserId)
        _state.update {
            it.copy(
                selectedChildAgeGroup = response.age_group,
                selectedChildInstantLocked = _state.value.selectedChild?.instant_locked ?: false,
                selectedChild = _state.value.selectedChild?.copy(age_group = response.age_group),
                policies = policies,
                childSchedules = childSchedules,
                childApps = childApps,
                message = "Age tier updated and its app and schedule presets were applied. Privacy sharing choices were not changed.",
            )
        }
    }

    fun clearAllChildRules(childUserId: Int) = runAction {
        container.api.clearChildRules(childUserId)
        val policies = container.api.getChildPolicies(childUserId)
        val childSchedules = container.api.getSchedules(childUserId)
        val childApps = container.api.getChildApps(childUserId)
        val selectedChild = _state.value.selectedChild?.copy(instant_locked = false)
        _state.update {
            it.copy(
                policies = policies,
                childSchedules = childSchedules,
                childApps = childApps,
                selectedChild = selectedChild,
                selectedChildInstantLocked = false,
                message = "All app rules and schedules cleared. Instant Lock is off.",
            )
        }
    }

    fun setChildInstantLock(childUserId: Int, instantLocked: Boolean) = runAction {
        val response = container.api.updateChildInstantLock(
            childUserId,
            InstantLockUpdateRequest(instantLocked),
        )
        _state.update {
            it.copy(
                selectedChildAgeGroup = _state.value.selectedChild?.age_group ?: "PRETEEN_11_14",
                selectedChildInstantLocked = response.instant_locked,
                selectedChild = _state.value.selectedChild?.copy(instant_locked = response.instant_locked),
                message = if (response.instant_locked) {
                    "Device paused. Emergency access remains available."
                } else {
                    "Device pause removed."
                },
            )
        }
    }

    fun savePolicy(
        childUserId: Int,
        packageName: String,
        appName: String,
        timeLimitMins: Int?,
        isBlocked: Boolean,
    ) = runAction {
        if (!isBlocked && timeLimitMins == null) {
            try {
                container.api.deletePolicy(childUserId, packageName)
            } catch (error: HttpException) {
                if (error.code() != 404) throw error
            }
        } else {
            container.api.upsertPolicy(
                childUserId,
                PolicyWriteRequest(
                    package_name = packageName,
                    app_name = appName,
                    time_limit_mins = timeLimitMins,
                    is_blocked = isBlocked,
                ),
            )
        }
        val policies = container.api.getChildPolicies(childUserId)
        val childApps = container.api.getChildApps(childUserId)
        _state.update {
            it.copy(
                policies = policies,
                childApps = childApps,
                message = "Family rule saved.",
            )
        }
    }

    fun removePolicy(childUserId: Int, packageName: String) = runAction {
        container.api.deletePolicy(childUserId, packageName)
        val policies = container.api.getChildPolicies(childUserId)
        val childApps = container.api.getChildApps(childUserId)
        _state.update {
            it.copy(
                policies = policies,
                childApps = childApps,
                message = "Family rule removed.",
            )
        }
    }

    fun refreshSelectedChildApps() = runAction {
        val child = _state.value.selectedChild
        if (child == null) {
            _state.update {
                it.copy(childApps = emptyList(), message = "Select a child to refresh apps.")
            }
            return@runAction
        }
        val childApps = container.api.getChildApps(child.id)
        val policies = container.api.getChildPolicies(child.id)
        _state.update {
            it.copy(
                childApps = childApps,
                policies = policies,
                message = "Installed apps refreshed.",
            )
        }
    }

    fun refreshAlerts() = runAction {
        _state.update { it.copy(alerts = container.api.getAlerts()) }
    }

    fun resolveChildRequest(request: com.guardianai.app.data.ChildRequestDto, resolution: Int?) = runAction {
        val payload = if (resolution == null) com.guardianai.app.data.RequestResolveWrite(status = "DENIED")
            else com.guardianai.app.data.RequestResolveWrite(granted_mins = resolution)
        container.api.resolveRequest(request.id, payload)
        _state.update { current -> current.copy(childRequests = current.childRequests.map {
            if (it.id == request.id) it.copy(status = if (resolution == null) "DENIED" else "APPROVED", granted_mins = resolution) else it
        }, message = if (resolution == null) "Extra-time request denied." else "Extra-time request approved for $resolution minutes.") }
    }

    fun createChildSchedule(request: com.guardianai.app.data.ScheduleWriteRequest) = runAction {
        val childId = _state.value.selectedChild?.id ?: return@runAction
        container.api.createSchedule(childId, request)
        val schedules = container.api.getSchedules(childId)
        _state.update { it.copy(childSchedules = schedules, message = "Schedule created.") }
    }

    fun toggleChildSchedule(schedule: com.guardianai.app.data.ScheduleDto, enabled: Boolean) = runAction {
        val childId = _state.value.selectedChild?.id ?: return@runAction
        container.api.toggleSchedule(childId, schedule.id, com.guardianai.app.data.ScheduleEnabledUpdate(enabled))
        val schedules = container.api.getSchedules(childId)
        _state.update { it.copy(childSchedules = schedules, message = "Schedule updated.") }
    }

    fun deleteChildSchedule(schedule: com.guardianai.app.data.ScheduleDto) = runAction {
        val childId = _state.value.selectedChild?.id ?: return@runAction
        container.api.deleteSchedule(childId, schedule.id)
        val schedules = container.api.getSchedules(childId)
        _state.update { it.copy(childSchedules = schedules, message = "Schedule removed.") }
    }

    fun markAlertRead(alertId: Int) = runAction {
        val updated = container.api.markAlertRead(alertId)
        _state.update { state ->
            state.copy(alerts = state.alerts.map { if (it.id == alertId) updated else it })
        }
    }

    fun markAllAlertsRead() = runAction {
        val updated = _state.value.alerts.map { alert ->
            if (alert.is_read) alert else container.api.markAlertRead(alert.id)
        }
        _state.update { it.copy(alerts = updated) }
    }

    fun refreshWatchdogStatus(context: Context = getApplication()) {
        DeviceWatchdog.inspect(context)
        _state.update { it.copy(watchdogMessage = DeviceWatchdog.message(context)) }
    }

    fun startUsageCollection(context: Context) {
        ContextCompat.startForegroundService(
            context,
            Intent(context, UsageCollectionService::class.java),
        )
        TelemetryWork.schedule(context)
        _state.update {
            it.copy(message = if (UsageAccess.isGranted(context)) "On-device protection is running." else "Protection paused. Open Setup to restore Usage Access.")
        }
    }

    fun updateCurrentLocation(context: Context) = runAction {
        shareCurrentLocation(context)
    }

    private suspend fun shareCurrentLocation(context: Context) {
        if (!hasGrantedConsent(_state.value.consents, ConsentType.LIVE_LOCATION)) {
            _state.update {
                it.copy(message = "Grant Live Location consent before sharing a location.")
            }
            return
        }
        val session = _state.value.session
        val deviceId = session?.deviceId
        if (deviceId == null) {
            _state.update { it.copy(message = "Pair this device before sharing a location.") }
            return
        }

        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(manager)) {
            _state.update {
                it.copy(message = "Turn on Location in your phone settings to share your location.")
            }
            return
        }
        if (!hasLocationPermission(context)) {
            _state.update {
                it.copy(message = "Location permission is required before this phone can update.")
            }
            return
        }
        val enabledProviders = manager.getProviders(true).filter { provider ->
            provider == LocationManager.GPS_PROVIDER ||
                provider == LocationManager.NETWORK_PROVIDER ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    provider == LocationManager.FUSED_PROVIDER)
        }
        if (enabledProviders.isEmpty()) {
            _state.update {
                it.copy(
                    message = "Location update failed: GPS, network, and fused providers are disabled. " +
                        "Battery and location were not uploaded.",
                )
            }
            return
        }
        val location = try {
            withContext(Dispatchers.IO) {
                val recentLastKnown = enabledProviders
                    .mapNotNull(manager::getLastKnownLocation)
                    .filter(::isRecentLocation)
                    .maxByOrNull { it.time }
                recentLastKnown ?: requestFreshLocation(manager, enabledProviders)
                ?.takeIf(::isRecentLocation)
            }
        } catch (_: SecurityException) {
            _state.update {
                it.copy(
                    message = "Location update failed: Android denied access to the enabled location providers.",
                )
            }
            return
        }
        if (location == null) {
            val providers = enabledProviders.joinToString { provider ->
                when (provider) {
                    LocationManager.GPS_PROVIDER -> "GPS"
                    LocationManager.NETWORK_PROVIDER -> "network"
                    else -> "fused"
                }
            }
            _state.update {
                it.copy(
                    message = "Location update failed: no fix returned by enabled provider(s) " +
                        "$providers within ${LOCATION_FIX_TIMEOUT_MILLIS / 1_000} seconds. " +
                        "Battery and location were not uploaded.",
                )
            }
            return
        }
        val batteryLevel = currentBatteryLevel(context)
        if (batteryLevel == null) {
            _state.update {
                it.copy(
                    message = "Location was found, but Android did not provide a valid battery percentage; " +
                        "no device update was uploaded.",
                )
            }
            return
        }
        val update = container.api.updateLocation(
            LocationUpdateRequest(
                device_id = deviceId,
                latitude = location.latitude,
                longitude = location.longitude,
                battery_level = batteryLevel,
            ),
        )
        if (update.device_id != deviceId) {
            _state.update {
                it.copy(message = "Location update did not match this phone's paired device.")
            }
            return
        }
        _state.update {
            it.copy(message = "Location and battery updated for this phone (${update.battery_level}%).")
        }
    }

    private fun currentBatteryLevel(context: Context): Int? {
        val batteryIntent = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val broadcastLevel = batteryIntent?.let { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        }
        if (broadcastLevel != null) return broadcastLevel

        return context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
    }

    private fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED

    private fun isRecentLocation(location: Location): Boolean =
        System.currentTimeMillis() - location.time in 0..MAX_LAST_KNOWN_AGE_MILLIS

    private suspend fun requestFreshLocation(
        manager: LocationManager,
        providers: List<String>,
    ): Location? =
        withTimeoutOrNull(LOCATION_FIX_TIMEOUT_MILLIS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                requestCurrentLocation(manager, providers)
            } else {
                requestLocationUpdates(manager, providers)
            }
        }

    private suspend fun requestCurrentLocation(
        manager: LocationManager,
        providers: List<String>,
    ): Location? = suspendCancellableCoroutine { continuation ->
        if (providers.isEmpty()) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }

        val completed = AtomicBoolean(false)
        val remaining = AtomicInteger(providers.size)
        val cancellationSignals = CopyOnWriteArrayList<CancellationSignal>()
        val executor = Executor { command -> command.run() }

        fun finish(location: Location?) {
            if (location != null) {
                if (completed.compareAndSet(false, true)) {
                    cancellationSignals.forEach(CancellationSignal::cancel)
                    continuation.resume(location)
                }
            } else if (remaining.decrementAndGet() == 0 &&
                completed.compareAndSet(false, true)
            ) {
                continuation.resume(null)
            }
        }

        continuation.invokeOnCancellation {
            completed.set(true)
            cancellationSignals.forEach(CancellationSignal::cancel)
        }
        providers.forEach { provider ->
            if (!completed.get()) {
                val cancellationSignal = CancellationSignal()
                cancellationSignals.add(cancellationSignal)
                try {
                    manager.getCurrentLocation(provider, cancellationSignal, executor, ::finish)
                } catch (_: IllegalArgumentException) {
                    finish(null)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun requestLocationUpdates(
        manager: LocationManager,
        providers: List<String>,
    ): Location? = suspendCancellableCoroutine { continuation ->
        if (providers.isEmpty()) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }

        val completed = AtomicBoolean(false)
        lateinit var listener: LocationListener
        fun finish(location: Location?) {
            if (completed.compareAndSet(false, true)) {
                manager.removeUpdates(listener)
                continuation.resume(location)
            }
        }
        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = finish(location)
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        continuation.invokeOnCancellation {
            if (completed.compareAndSet(false, true)) {
                manager.removeUpdates(listener)
            }
        }

        var registered = false
        providers.forEach { provider ->
            if (!completed.get()) {
                try {
                    manager.requestLocationUpdates(
                        provider,
                        0L,
                        0f,
                        listener,
                        Looper.getMainLooper(),
                    )
                    registered = true
                } catch (_: IllegalArgumentException) {
                    Unit
                }
            }
        }
        if (!registered) finish(null)
    }

    fun signOut() {
        usageObservation?.cancel()
        policyObservation?.cancel()
        familyRulesObservation?.cancel()
        container.tokenStore.clearSession()
        WorkManager.getInstance(getApplication()).cancelUniqueWork("guardian-usage-sync-now")
        WorkManager.getInstance(getApplication()).cancelUniqueWork("guardian-usage-sync")
        getApplication<Application>().stopService(
            Intent(getApplication(), UsageCollectionService::class.java),
        )
        _state.value = GuardianUiState()
    }

    fun showMessage(message: String) {
        _state.update { it.copy(message = message, messageTone = FeedbackTone.INFO) }
    }

    private fun activateSession(session: UserSession) {
        when (session.role) {
            UserRole.CHILD -> {
                observeLocalUsage()
                viewModelScope.launch { activateChildSession(session) }
            }
            UserRole.PARENT -> {
                FcmRegistration.registerIfConfigured(getApplication())
                viewModelScope.launch { refreshParentDashboard() }
            }
            UserRole.ADMIN -> _state.update {
                it.copy(message = "Admin access is not available in the mobile app.")
            }
        }
    }

    private suspend fun activateChildSession(session: UserSession) {
        try {
            val activeSession = if (session.deviceId != null) {
                session
            } else {
                val family = container.api.getFamily()
                val device = family.devices
                    .filter { it.child_user_id == session.userId }
                    .maxByOrNull { it.last_seen_at.orEmpty() }
                if (device == null) {
                    _state.update {
                        it.copy(message = "Pair this phone with a parent account to continue.")
                    }
                    return
                }
                container.tokenStore.savePairing(family.id, device.id)
                session.copy(familyId = family.id, deviceId = device.id).also { restored ->
                    _state.update { it.copy(session = restored) }
                }
            }
            activateChildTelemetry(activeSession)
            refreshChildData()
        } catch (error: HttpException) {
            _state.update {
                it.copy(
                    message = if (error.code() == 404) {
                        "Pair this phone with a parent account to continue."
                    } else {
                        "Could not restore the paired device (HTTP ${error.code()})."
                    },
                )
            }
        } catch (error: IOException) {
            _state.update {
                it.copy(message = "Could not reach GuardianAI to restore this phone's pairing.")
            }
        } catch (error: SerializationException) {
            _state.update {
                it.copy(message = "GuardianAI returned an unexpected pairing response.")
            }
        } catch (error: CancellationException) {
            throw error
        }
    }

    private fun activateChildTelemetry(session: UserSession) {
        if (session.role != UserRole.CHILD || session.deviceId == null) return
        FcmRegistration.registerIfConfigured(getApplication())
        TelemetryWork.schedule(getApplication())
        runAction {
            container.api.syncInstalledApps(
                InstalledAppsSyncRequest(
                    apps = withContext(Dispatchers.IO) { InstalledAppCatalog.collect(getApplication()) },
                ),
            )
        }
        ContextCompat.startForegroundService(
            getApplication(),
            Intent(getApplication(), UsageCollectionService::class.java),
        )
    }

    private fun observeLocalUsage() {
        if (usageObservation?.isActive != true) {
            usageObservation = viewModelScope.launch {
                val dao = container.database.telemetryDao()
                while (isActive) {
                    val zone = ZoneId.systemDefault()
                    val nowMillis = System.currentTimeMillis()
                    val now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), zone)
                    val dayKey = UsageCollector.localDayKey(nowMillis, zone)
                    val todayObserver = launch {
                        dao.observeDailyEvents(dayKey).collect { events ->
                            _state.update { it.copy(localUsage = events) }
                        }
                    }
                    val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
                    delay(Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1L))
                    todayObserver.cancelAndJoin()
                    _state.update { it.copy(localUsage = emptyList()) }
                }
            }
        }
        if (policyObservation?.isActive != true) {
            familyRulesObservation = viewModelScope.launch {
                val childUserId = _state.value.session?.userId ?: return@launch
                val dao = container.database.telemetryDao()
                dao.observeFamilyRules(childUserId).collect { cachedEntity ->
                    if (cachedEntity == null) return@collect
                    val cachedRules = FamilyRuleCache.decodeFailClosed(cachedEntity) {
                        Log.e(
                            "GuardianViewModel",
                            "Cached family rules are corrupted; applying emergency-only fallback.",
                        )
                    }
                    _state.update {
                        it.copy(
                            ageGroup = cachedRules.ageGroup,
                            instantLocked = cachedRules.instantLocked,
                            schedules = cachedRules.schedules,
                        )
                    }
                }
            }
            policyObservation = viewModelScope.launch {
                val childUserId = _state.value.session?.userId ?: return@launch
                val dao = container.database.telemetryDao()
                dao.observePolicies(childUserId)
                    .collect { cached ->
                    _state.update {
                        it.copy(
                            policies = cached.map {
                                AppPolicyDto(
                                    id = 0,
                                    family_id = _state.value.session?.familyId ?: 0,
                                    child_user_id = it.childUserId,
                                    app_name = it.appName,
                                    package_name = it.packageName,
                                    time_limit_mins = it.timeLimitMins,
                                    is_blocked = it.isBlocked,
                                    updated_at = it.updatedAt,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    private suspend fun fetchChildData() {
        val consents = container.api.getConsents()
        val auditEntries = container.api.getAuditLog()
        val policyResponse = container.api.getMyPolicies()
        val policies = policyResponse.effectivePolicies
        val cachedRules = saveCachedPolicies(policyResponse)
        val familyRules = FamilyRuleCache.decode(cachedRules)
        _state.update {
            it.copy(
                consents = consents,
                auditEntries = auditEntries,
                policies = policies,
                ageGroup = policyResponse.age_group,
                instantLocked = policyResponse.instant_locked,
                schedules = familyRules.schedules,
                message = null,
            )
        }
        if (hasGrantedConsent(consents, ConsentType.LIVE_LOCATION) &&
            hasLocationPermission(getApplication())
        ) {
            shareCurrentLocation(getApplication())
        }
    }

    private suspend fun saveCachedPolicies(
        policyResponse: com.guardianai.app.data.PoliciesMyResponse,
    ): com.guardianai.app.data.CachedFamilyRulesEntity? {
        val childUserId = _state.value.session?.userId ?: return null
        val dao = container.database.telemetryDao()
        dao.replacePolicies(
            childUserId,
            policyResponse.effectivePolicies.map {
                CachedPolicyEntity(
                    childUserId = childUserId,
                    packageName = it.package_name,
                    appName = it.app_name,
                    timeLimitMins = it.time_limit_mins,
                    isBlocked = it.is_blocked,
                    updatedAt = it.updated_at,
                )
            },
        )
        val familyRules = FamilyRuleCache.fromResponse(policyResponse, childUserId)
        dao.saveFamilyRules(familyRules)
        return familyRules
    }

    private suspend fun loadParentChildData(child: FamilyMemberDto) {
        val policies = container.api.getChildPolicies(child.id)
        val childApps = container.api.getChildApps(child.id)
        val requests = container.api.getChildRequests(child.id)
        val schedules = container.api.getSchedules(child.id)
        _state.update { it.copy(selectedChildAgeGroup = child.age_group, selectedChildInstantLocked = child.instant_locked,
            childRequests = requests, childSchedules = schedules) }
        var usage: UsageSummaryDto? = null
        var location: LiveLocationDto? = null
        var usageError: Throwable? = null
        var locationError: Throwable? = null

        try {
            usage = container.api.getUsage(
                child.id,
                ZonedDateTime.now(ZoneId.systemDefault()).offset.totalSeconds / 60,
            )
        } catch (error: HttpException) {
            if (error.code() != 403) usageError = error
        } catch (error: IOException) {
            usageError = error
        } catch (error: SerializationException) {
            usageError = error
        }

        try {
            location = container.api.getLiveLocation(child.id)
        } catch (error: HttpException) {
            if (error.code() != 403) locationError = error
        } catch (error: IOException) {
            locationError = error
        } catch (error: SerializationException) {
            locationError = error
        }

        _state.update {
            it.copy(
                childUsage = usage,
                childLocation = location,
                policies = policies,
                childApps = childApps,
                usagePausedByConsent = usage == null && usageError == null,
                locationPausedByConsent = location == null && locationError == null,
                message = null,
            )
        }
        usageError?.let { throw it }
        locationError?.let { throw it }
    }

    private fun runAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null, messageTone = FeedbackTone.INFO) }
            try {
                block()
                _state.update { current ->
                    val isInformational = current.message == "No paired children yet." ||
                        current.message == "Select a child to refresh apps."
                    current.copy(
                        messageTone = when {
                            current.message == null || isInformational -> FeedbackTone.INFO
                            current.session?.role == UserRole.PARENT -> FeedbackTone.SUCCESS
                            else -> current.messageTone
                        },
                    )
                }
            } catch (error: HttpException) {
                val message = if (error.code() == 403 &&
                    _state.value.session?.role == UserRole.PARENT
                ) {
                    "Access Paused by Child Consent"
                } else {
                    "Request failed (HTTP ${error.code()})."
                }
                _state.update { it.copy(message = message, messageTone = FeedbackTone.ERROR) }
            } catch (error: IOException) {
                _state.update {
                    it.copy(message = "Could not reach GuardianAI. Check the API address and network.", messageTone = FeedbackTone.ERROR)
                }
            } catch (error: SecurityException) {
                _state.update {
                    it.copy(message = "Android permission is required for this action.", messageTone = FeedbackTone.ERROR)
                }
            } catch (error: SerializationException) {
                _state.update {
                    it.copy(message = "GuardianAI returned an unexpected response.", messageTone = FeedbackTone.ERROR)
                }
            } catch (error: CancellationException) {
                throw error
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    class Factory(private val application: Application) :
        androidx.lifecycle.ViewModelProvider.Factory {
        override fun <T : androidx.lifecycle.ViewModel> create(
            modelClass: Class<T>,
        ): T {
            if (!modelClass.isAssignableFrom(GuardianViewModel::class.java)) {
                throw IllegalArgumentException("Unknown ViewModel class")
            }
            @Suppress("UNCHECKED_CAST")
            return GuardianViewModel(application) as T
        }
    }
}

fun ConsentType.apiValue(): String = when (this) {
    ConsentType.USAGE_SUMMARY -> "usage_summary"
    ConsentType.FLAGGED_SEARCHES -> "flagged_searches"
    ConsentType.LIVE_LOCATION -> "live_location"
    ConsentType.LOCATION_HISTORY -> "location_history"
    ConsentType.NOTIFICATIONS -> "notifications"
}

fun ConsentType.displayName(): String = when (this) {
    ConsentType.USAGE_SUMMARY -> "Usage details"
    ConsentType.FLAGGED_SEARCHES -> "Flagged content"
    ConsentType.LIVE_LOCATION -> "Live location"
    ConsentType.LOCATION_HISTORY -> "Location history"
    ConsentType.NOTIFICATIONS -> "Notification content"
}

fun ConsentPermissionDto?.isGranted(): Boolean = this?.status == ConsentStatus.GRANTED
