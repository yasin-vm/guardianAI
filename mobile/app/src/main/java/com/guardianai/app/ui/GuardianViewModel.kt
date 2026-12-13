package com.guardianai.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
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
import com.guardianai.app.data.FamilyMemberDto
import com.guardianai.app.data.InstalledAppCatalog
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.LocalUsageEvent
import com.guardianai.app.data.LocationUpdateRequest
import com.guardianai.app.data.LiveLocationDto
import com.guardianai.app.data.LoginRequest
import com.guardianai.app.data.PairDeviceRequest
import com.guardianai.app.data.PairingCodeDto
import com.guardianai.app.data.ParentInstalledAppDto
import com.guardianai.app.data.PolicyWriteRequest
import com.guardianai.app.data.RegisterRequest
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageSummaryDto
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.UserSession
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.sync.DeviceWatchdog
import com.guardianai.app.sync.TelemetryWork
import com.guardianai.app.sync.UsageCollectionService
import kotlinx.serialization.SerializationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private const val LOCATION_FIX_TIMEOUT_MILLIS = 8_000L

data class GuardianUiState(
    val session: UserSession? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val consents: List<ConsentPermissionDto> = emptyList(),
    val auditEntries: List<AuditEntryDto> = emptyList(),
    val localUsage: List<LocalUsageEvent> = emptyList(),
    val family: FamilyDetailsDto? = null,
    val pairingCode: PairingCodeDto? = null,
    val selectedChild: FamilyMemberDto? = null,
    val childUsage: UsageSummaryDto? = null,
    val childLocation: LiveLocationDto? = null,
    val policies: List<AppPolicyDto> = emptyList(),
    val childApps: List<ParentInstalledAppDto> = emptyList(),
    val alerts: List<AlertDto> = emptyList(),
    val watchdogMessage: String? = null,
    val usagePausedByConsent: Boolean = false,
    val locationPausedByConsent: Boolean = false,
)

class GuardianViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as GuardianApplication).container
    private val _state = MutableStateFlow(
        GuardianUiState(session = container.tokenStore.currentSession()),
    )
    val state: StateFlow<GuardianUiState> = _state.asStateFlow()
    private var usageObservation: Job? = null
    private var policyObservation: Job? = null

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
        if (permission == ConsentType.LIVE_LOCATION && granted &&
            hasLocationPermission(getApplication())
        ) {
            shareCurrentLocation(getApplication())
        }
    }

    fun refreshChildData() = runAction {
        fetchChildData()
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
                message = if (selected == null) "No paired children yet." else null,
            )
        }
        selected?.let { loadParentChildData(it) }
        val alerts = container.api.getAlerts()
        _state.update { it.copy(alerts = alerts) }
    }

    fun generatePairingCode() = runAction {
        val pairingCode = container.api.generatePairingCode()
        _state.update { it.copy(pairingCode = pairingCode, message = null) }
    }

    fun selectChild(child: FamilyMemberDto) = runAction {
        _state.update { it.copy(selectedChild = child, message = null) }
        loadParentChildData(child)
    }

    fun syncUsageNow() {
        TelemetryWork.syncNow(getApplication())
        _state.update { it.copy(message = "Usage sync queued; local data is retained.") }
    }

    fun syncPoliciesNow() = runAction {
        val policies = container.api.getMyPolicies()
        saveCachedPolicies(policies)
        _state.update {
            it.copy(policies = policies, message = "Family rules are up to date.")
        }
    }

    fun savePolicy(
        childUserId: Int,
        packageName: String,
        appName: String,
        timeLimitMins: Int?,
        isBlocked: Boolean,
    ) = runAction {
        container.api.upsertPolicy(
            childUserId,
            PolicyWriteRequest(
                package_name = packageName,
                app_name = appName,
                time_limit_mins = timeLimitMins,
                is_blocked = isBlocked,
            ),
        )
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

    fun markAlertRead(alertId: Int) = runAction {
        val updated = container.api.markAlertRead(alertId)
        _state.update { state ->
            state.copy(alerts = state.alerts.map { if (it.id == alertId) updated else it })
        }
    }

    fun refreshWatchdogStatus(context: Context = getApplication()) {
        DeviceWatchdog.inspect(context)
        _state.update { it.copy(watchdogMessage = DeviceWatchdog.message(context)) }
    }

    fun startUsageCollection(context: Context) {
        if (!UsageAccess.isGranted(context)) {
            _state.update { it.copy(message = "Enable Usage Access before starting collection.") }
            return
        }
        ContextCompat.startForegroundService(
            context,
            Intent(context, UsageCollectionService::class.java),
        )
        TelemetryWork.schedule(context)
        _state.update {
            it.copy(message = "On-device usage collection is running.")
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
        val location = withContext(Dispatchers.IO) {
            manager.getProviders(true)
                .mapNotNull(manager::getLastKnownLocation)
                .maxByOrNull { it.time }
                ?: requestFreshLocation(manager)
        }
        if (location == null) {
            _state.update {
                it.copy(message = "Could not get a location fix. Check your signal and try again.")
            }
            return
        }
        val batteryManager = context.getSystemService(BatteryManager::class.java)
        val batteryLevel = batteryManager
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .coerceIn(0, 100)
        container.api.updateLocation(
            LocationUpdateRequest(
                device_id = deviceId,
                latitude = location.latitude,
                longitude = location.longitude,
                battery_level = batteryLevel,
            ),
        )
        _state.update { it.copy(message = "Latest available location shared with your family.") }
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

    private suspend fun requestFreshLocation(manager: LocationManager): Location? =
        withTimeoutOrNull(LOCATION_FIX_TIMEOUT_MILLIS) {
            val enabledProviders = manager.getProviders(true).toSet()
            val providers = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(LocationManager.FUSED_PROVIDER)
                }
                addAll(
                    listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                        .filter { it in enabledProviders },
                )
            }.distinct()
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
        container.tokenStore.clearSession()
        WorkManager.getInstance(getApplication()).cancelUniqueWork("guardian-usage-sync-now")
        WorkManager.getInstance(getApplication()).cancelUniqueWork("guardian-usage-sync")
        getApplication<Application>().stopService(
            Intent(getApplication(), UsageCollectionService::class.java),
        )
        _state.value = GuardianUiState()
    }

    fun showMessage(message: String) {
        _state.update { it.copy(message = message) }
    }

    private fun activateSession(session: UserSession) {
        when (session.role) {
            UserRole.CHILD -> {
                observeLocalUsage()
                if (session.deviceId != null) {
                    activateChildTelemetry(session)
                    viewModelScope.launch { refreshChildData() }
                }
            }
            UserRole.PARENT -> viewModelScope.launch { refreshParentDashboard() }
            UserRole.ADMIN -> _state.update {
                it.copy(message = "Admin access is not available in the mobile app.")
            }
        }
    }

    private fun activateChildTelemetry(session: UserSession) {
        if (session.role != UserRole.CHILD || session.deviceId == null) return
        TelemetryWork.schedule(getApplication())
        runAction {
            container.api.syncInstalledApps(
                InstalledAppsSyncRequest(
                    apps = InstalledAppCatalog.collect(getApplication()),
                ),
            )
        }
        if (UsageAccess.isGranted(getApplication())) {
            ContextCompat.startForegroundService(
                getApplication(),
                Intent(getApplication(), UsageCollectionService::class.java),
            )
        }
    }

    private fun observeLocalUsage() {
        if (usageObservation?.isActive != true) {
            usageObservation = viewModelScope.launch {
                container.database.telemetryDao().observeRecentEvents().collect { events ->
                    _state.update { it.copy(localUsage = events) }
                }
            }
        }
        if (policyObservation?.isActive != true) {
            policyObservation = viewModelScope.launch {
                val childUserId = _state.value.session?.userId ?: return@launch
                container.database.telemetryDao()
                    .observePolicies(childUserId)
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
        val policies = container.api.getMyPolicies()
        saveCachedPolicies(policies)
        _state.update {
            it.copy(
                consents = consents,
                auditEntries = auditEntries,
                policies = policies,
                message = null,
            )
        }
    }

    private suspend fun saveCachedPolicies(policies: List<AppPolicyDto>) {
        val childUserId = _state.value.session?.userId ?: return
        container.database.telemetryDao().replacePolicies(
            childUserId,
            policies.map {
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
    }

    private suspend fun loadParentChildData(child: FamilyMemberDto) {
        val policies = container.api.getChildPolicies(child.id)
        val childApps = container.api.getChildApps(child.id)
        var usage: UsageSummaryDto? = null
        var location: LiveLocationDto? = null
        var usageError: Throwable? = null
        var locationError: Throwable? = null

        try {
            usage = container.api.getUsage(child.id)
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
            _state.update { it.copy(busy = true, message = null) }
            try {
                block()
            } catch (error: HttpException) {
                val message = if (error.code() == 403 &&
                    _state.value.session?.role == UserRole.PARENT
                ) {
                    "Access Paused by Child Consent"
                } else {
                    "Request failed (HTTP ${error.code()})."
                }
                _state.update { it.copy(message = message) }
            } catch (error: IOException) {
                _state.update {
                    it.copy(message = "Could not reach GuardianAI. Check the API address and network.")
                }
            } catch (error: SecurityException) {
                _state.update {
                    it.copy(message = "Android permission is required for this action.")
                }
            } catch (error: SerializationException) {
                _state.update {
                    it.copy(message = "GuardianAI returned an unexpected response.")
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
