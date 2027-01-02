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
import android.location.Geocoder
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
import com.guardianai.app.data.AiRecommendationDto
import com.guardianai.app.data.AppUsageHistoryDto
import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.AuditEntryDto
import com.guardianai.app.data.CachedPolicyEntity
import com.guardianai.app.data.ConsentPermissionDto
import com.guardianai.app.data.ConsentStatus
import com.guardianai.app.data.ConsentType
import com.guardianai.app.data.ConsentUpdateRequest
import com.guardianai.app.data.ChildHabitInsightDto
import com.guardianai.app.data.ParentHabitInsightDto
import com.guardianai.app.data.DigitalBiomarkersDto
import com.guardianai.app.data.FlaggedNotificationDto
import com.guardianai.app.data.GlassboxRequestDto
import com.guardianai.app.data.GeofenceDto
import com.guardianai.app.data.GeofenceLocation
import com.guardianai.app.data.GeofenceWrite
import com.guardianai.app.data.GeofenceUpdate
import com.guardianai.app.data.ParentLocationDto
import com.guardianai.app.data.ParentLocationReportRequest
import com.guardianai.app.data.ParentLocationSharingDto
import com.guardianai.app.data.FlaggedSearchesConsentStore
import com.guardianai.app.data.NotificationConsentStore
import com.guardianai.app.data.PaymentDecisionRequest
import com.guardianai.app.data.ParentAiAskRequest
import com.guardianai.app.data.ParentAiAskResponse
import com.guardianai.app.data.ParentAiHistoryItem
import com.guardianai.app.data.ParentProposedRuleDto
import com.guardianai.app.data.PolicyWriteRequest
import com.guardianai.app.data.ScheduleWriteRequest
import com.guardianai.app.data.HabitForecastDto
import com.guardianai.app.data.PaymentGuardStore
import com.guardianai.app.data.PaymentRuleUpdateRequest
import com.guardianai.app.data.PaymentSpendRequest
import com.guardianai.app.data.PaymentSummaryDto
import com.guardianai.app.data.SosEventDto
import com.guardianai.app.data.SosEventWrite
import com.guardianai.app.data.SosTriggerState
import com.guardianai.app.data.StudyPlanDto
import com.guardianai.app.data.StudyBuddyImageRequest
import com.guardianai.app.data.StudyChatRequest
import com.guardianai.app.data.StudyChatTurnDto
import com.guardianai.app.data.canSubmit
import com.guardianai.app.data.isValidGeofence
import com.guardianai.app.data.isLazyShortcutAttempt
import com.guardianai.app.data.nextStudyChatHintLevel
import com.guardianai.app.data.unnotifiedActiveSosIds
import com.guardianai.app.data.consentGatedAccessForHttpCode
import com.guardianai.app.data.ConsentGatedAccess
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
import com.guardianai.app.data.AgeTierPolicyPresets
import com.guardianai.app.data.RegisterRequest
import com.guardianai.app.data.UsageAccess
import com.guardianai.app.data.UsageCollector
import com.guardianai.app.data.UsageSummaryDto
import com.guardianai.app.data.LocationHistoryResponseDto
import com.guardianai.app.data.SosPinStatusDto
import com.guardianai.app.data.SosPinSetRequest
import com.guardianai.app.data.SosResolveRequest
import com.guardianai.app.data.LocationHelper
import com.guardianai.app.data.UserRole
import com.guardianai.app.data.FocusRewardsSummaryDto
import com.guardianai.app.data.FocusSessionStartRequest
import com.guardianai.app.data.FocusSessionStore
import com.guardianai.app.data.RewardCreateRequest
import com.guardianai.app.data.ContractRuleDto
import com.guardianai.app.data.ContractRuleCreateRequest
import com.guardianai.app.data.ContractRuleUpdateRequest
import com.guardianai.app.data.ContractAcknowledgeRequest
import com.guardianai.app.data.WeeklyGoalDto
import com.guardianai.app.data.WeeklyGoalCreateRequest
import com.guardianai.app.data.DeleteDataRequest
import com.guardianai.app.data.AutonomyScoreDto
import com.guardianai.app.data.GuidedSetupLockStore
import com.guardianai.app.data.SetupLockUpdateRequest
import com.guardianai.app.data.TamperAlertRequest
import com.guardianai.app.data.UserSession
import com.guardianai.app.data.hasGrantedConsent
import com.guardianai.app.sync.DeviceWatchdog
import com.guardianai.app.sync.FcmRegistration
import com.guardianai.app.sync.TelemetryWork
import com.guardianai.app.sync.GuardianNotificationListenerService
import com.guardianai.app.sync.GuardianMessagingService
import com.guardianai.app.sync.SosAlarmPlayer
import com.guardianai.app.sync.POLICY_SYNC_INTERVAL_MS
import com.guardianai.app.sync.UsageSyncRepository
import com.guardianai.app.sync.UsageCollectionService
import com.guardianai.app.sync.syncChildPoliciesToCache
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val LOCATION_FIX_TIMEOUT_MILLIS = 8_000L
private const val MAX_LAST_KNOWN_AGE_MILLIS = 2 * 60 * 1_000L
private const val PARENT_DASHBOARD_CACHE_NAME = "guardian_parent_dashboard_cache"
private val parentDashboardCacheJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class ParentDashboardSnapshot(
    val family: FamilyDetailsDto,
    val selectedChildId: Int?,
    val childUsage: UsageSummaryDto?,
    val alerts: List<AlertDto>,
)

private data class ParentChildCoreReads(
    val policies: List<AppPolicyDto>,
    val childApps: List<ParentInstalledAppDto>,
    val requests: List<com.guardianai.app.data.ChildRequestDto>,
    val schedules: List<com.guardianai.app.data.ScheduleDto>,
    val geofences: List<GeofenceDto>,
    val sosEvents: List<SosEventDto>,
)

private fun currentUtcOffsetMinutes(): Int =
    TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000

private fun aiUnavailableMessage(error: HttpException): String =
    if (error.code() == 503) {
        "AI is currently disabled."
    } else {
        "AI is unavailable right now."
    }

enum class FeedbackTone { INFO, SUCCESS, ERROR }

data class AppUsageDetailState(
    val packageName: String,
    val appName: String,
    val category: String,
    val isParentView: Boolean,
    val weekOffset: Int = 0,
    val loading: Boolean = true,
    val error: String? = null,
    val history: AppUsageHistoryDto? = null,
)

data class GuardianUiState(
    val session: UserSession? = null,
    val busy: Boolean = false,
    val message: String? = null,
    val messageTone: FeedbackTone = FeedbackTone.INFO,
    val consents: List<ConsentPermissionDto> = emptyList(),
    val auditEntries: List<AuditEntryDto> = emptyList(),
    val localUsage: List<LocalUsageEvent> = emptyList(),
    val localUnlockCount: Int? = null,
    val family: FamilyDetailsDto? = null,
    val pairingCode: PairingCodeDto? = null,
    val selectedChild: FamilyMemberDto? = null,
    val childUsage: UsageSummaryDto? = null,
    val parentUsageLoading: Boolean = false,
    val parentDashboardStale: Boolean = false,
    val appDetailState: AppUsageDetailState? = null,
    val childLocation: LiveLocationDto? = null,
    val childOwnMapLocation: LiveLocationDto? = null,
    val childOwnMapGeofences: List<GeofenceDto> = emptyList(),
    val childOwnParentLocation: ParentLocationDto? = null,
    val parentLocationSharing: Boolean = false,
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
    val locationHistory: LocationHistoryResponseDto? = null,
    val locationHistoryPausedByConsent: Boolean = false,
    val sosPinStatus: SosPinStatusDto = SosPinStatusDto(),
    val childHabitInsight: ChildHabitInsightDto? = null,
    val childHabitMessage: String? = null,
    val childDigitalBiomarkers: DigitalBiomarkersDto? = null,
    val childBiomarkersMessage: String? = null,
    val childStudyPlan: StudyPlanDto? = null,
    val childStudyPlanMessage: String? = null,
    val studyChatMessages: List<StudyChatMessage> = emptyList(),
    val studyChatLoading: Boolean = false,
    val studyChatHintLevel: Int = 1,
    val studyChatActiveTutorMode: String? = null,
    val studyChatError: String? = null,
    val studyChatNudge: String? = null,
    val childGlassboxRequests: List<GlassboxRequestDto> = emptyList(),
    val childGlassboxMessage: String? = null,
    val parentHabitInsight: ParentHabitInsightDto? = null,
    val parentDigitalBiomarkers: DigitalBiomarkersDto? = null,
    val parentAiRecommendations: List<AiRecommendationDto> = emptyList(),
    val parentAiDisabled: Boolean = false,
    val flaggedNotifications: List<FlaggedNotificationDto> = emptyList(),
    val parentHabitPausedByConsent: Boolean = false,
    val flaggedNotificationsPausedByConsent: Boolean = false,
    val selectedChildGeofences: List<GeofenceDto> = emptyList(),
    val selectedChildSosEvents: List<SosEventDto> = emptyList(),
    val selectedGeofenceLocation: GeofenceLocation? = null,
    val geofencePlaceResults: List<GeofenceLocation> = emptyList(),
    val geofenceSearchLoading: Boolean = false,
    val geofenceLocationError: String? = null,
    val sosTriggerState: SosTriggerState = SosTriggerState.READY,
    val sosLocationUnavailable: Boolean = false,
    val childFocusSummary: FocusRewardsSummaryDto? = null,
    val parentFocusSummary: FocusRewardsSummaryDto? = null,
    val contractRules: List<ContractRuleDto> = emptyList(),
    val weeklyGoals: List<WeeklyGoalDto> = emptyList(),
    val childAutonomyScore: AutonomyScoreDto? = null,
    val parentAutonomyScore: AutonomyScoreDto? = null,
    val parentAutonomyPausedByConsent: Boolean = false,
    val setupLockEnabled: Boolean = false,
    val parentChildConsents: List<ConsentPermissionDto> = emptyList(),
    val childPaymentSummary: PaymentSummaryDto? = null,
    val parentPaymentSummary: PaymentSummaryDto? = null,
    val parentAiAnswer: ParentAiAskResponse? = null,
    val parentAiLoading: Boolean = false,
    val parentAiError: String? = null,
    val parentAiHistory: List<ParentAiHistoryItem> = emptyList(),
    val parentHabitForecast: HabitForecastDto? = null,
    val instantSosAlertActive: Boolean = false,
)

class GuardianViewModel(application: Application) : AndroidViewModel(application) {
    private companion object { const val PARENT_DASHBOARD_REFRESH_INTERVAL_MS = 30_000L }
    private val container = (application as GuardianApplication).container
    private val _state = MutableStateFlow(
        GuardianUiState(session = container.tokenStore.currentSession()),
    )
    val state: StateFlow<GuardianUiState> = _state.asStateFlow()
    private var usageObservation: Job? = null
    private var appUsageHistoryJob: Job? = null
    private var policyObservation: Job? = null
    private var familyRulesObservation: Job? = null
    private var parentDashboardRefreshJob: Job? = null
    private var studyChatJob: Job? = null
    private var studyChatGeneration = 0L
    private var nextStudyChatMessageId = 0L
    private val notifiedActiveSosIds = mutableSetOf<Int>()
    private val consentMutexes = ConcurrentHashMap<ConsentType, Mutex>()
    private val consentToggleGenerations = ConcurrentHashMap<ConsentType, AtomicLong>()

    init {
        GuardianNotificationListenerService.ensureBound(getApplication())
        restoreParentDashboardSnapshot()
        _state.value.session?.let { activateSession(it) }
    }

    private fun restoreParentDashboardSnapshot() {
        val session = _state.value.session?.takeIf { it.role == UserRole.PARENT } ?: return
        val preferences = getApplication<Application>().getSharedPreferences(
            PARENT_DASHBOARD_CACHE_NAME,
            Context.MODE_PRIVATE,
        )
        val snapshotText = preferences.getString(session.userId.toString(), null) ?: return
        try {
            val snapshot = parentDashboardCacheJson.decodeFromString<ParentDashboardSnapshot>(
                snapshotText,
            )
            val children = snapshot.family.members.filter { it.role == UserRole.CHILD }
            val selectedChild = children.firstOrNull { it.id == snapshot.selectedChildId }
                ?: children.firstOrNull()
            _state.update { current ->
                if (current.session?.userId != session.userId) {
                    current
                } else {
                    current.copy(
                        family = snapshot.family,
                        selectedChild = selectedChild,
                        selectedChildAgeGroup = selectedChild?.age_group ?: current.selectedChildAgeGroup,
                        selectedChildInstantLocked =
                            selectedChild?.instant_locked ?: current.selectedChildInstantLocked,
                        childUsage = snapshot.childUsage?.takeIf {
                            it.child_user_id == selectedChild?.id
                        },
                        parentDashboardStale = snapshot.childUsage?.child_user_id == selectedChild?.id,
                        alerts = snapshot.alerts,
                    )
                }
            }
        } catch (error: SerializationException) {
            Log.w("GuardianViewModel", "Ignoring invalid cached parent dashboard snapshot", error)
            preferences.edit().remove(session.userId.toString()).apply()
        }
    }

    private fun persistParentDashboardSnapshot() {
        val current = _state.value
        val session = current.session?.takeIf { it.role == UserRole.PARENT } ?: return
        val family = current.family ?: return
        val snapshot = ParentDashboardSnapshot(
            family = family,
            selectedChildId = current.selectedChild?.id,
            childUsage = current.childUsage?.takeIf {
                it.child_user_id == current.selectedChild?.id
            },
            alerts = current.alerts,
        )
        val preferences = getApplication<Application>().getSharedPreferences(
            PARENT_DASHBOARD_CACHE_NAME,
            Context.MODE_PRIVATE,
        )
        preferences.edit()
            .putString(session.userId.toString(), parentDashboardCacheJson.encodeToString(snapshot))
            .apply()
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

    fun updateConsent(permission: ConsentType, granted: Boolean) {
        val newStatus = if (granted) ConsentStatus.GRANTED else ConsentStatus.REVOKED
        val generation = consentToggleGenerations
            .computeIfAbsent(permission) { AtomicLong(0L) }
            .incrementAndGet()
        val previousStatus = _state.value.consents
            .firstOrNull { it.permission_type == permission }
            ?.status ?: ConsentStatus.REVOKED

        // Flip the switch immediately in UI without locking other toggles or reloading unrelated endpoints.
        _state.update { current ->
            current.copy(
                consents = replaceConsentStatus(current.consents, permission, newStatus),
                message = null,
            )
        }
        if (permission == ConsentType.NOTIFICATION_CONTENT) {
            NotificationConsentStore.cache(getApplication(), granted)
        } else if (permission == ConsentType.FLAGGED_SEARCHES) {
            FlaggedSearchesConsentStore.cache(getApplication(), granted)
        } else if (permission == ConsentType.LIVE_LOCATION) {
            LocationHelper.cacheLiveLocationConsent(getApplication(), granted)
        }

        val mutex = consentMutexes.computeIfAbsent(permission) { Mutex() }
        viewModelScope.launch {
            mutex.withLock {
                try {
                    val saved = withContext(Dispatchers.IO) {
                        container.api.updateConsent(
                            permission.apiValue(),
                            ConsentUpdateRequest(newStatus),
                        )
                    }
                    if (consentToggleGenerations[permission]?.get() == generation) {
                        _state.update { current ->
                            current.copy(consents = upsertConsentDto(current.consents, saved))
                        }
                        if (permission == ConsentType.NOTIFICATION_CONTENT && granted) {
                            GuardianNotificationListenerService.ensureBound(getApplication())
                        } else if (permission == ConsentType.USAGE_SUMMARY && granted) {
                            TelemetryWork.syncNow(getApplication())
                        } else if (permission == ConsentType.LIVE_LOCATION &&
                            granted &&
                            hasLocationPermission(getApplication())
                        ) {
                            withContext(Dispatchers.IO) {
                                shareCurrentLocation(getApplication())
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (consentToggleGenerations[permission]?.get() == generation) {
                        val revertGranted = previousStatus == ConsentStatus.GRANTED
                        if (permission == ConsentType.NOTIFICATION_CONTENT) {
                            NotificationConsentStore.cache(getApplication(), revertGranted)
                        } else if (permission == ConsentType.FLAGGED_SEARCHES) {
                            FlaggedSearchesConsentStore.cache(getApplication(), revertGranted)
                        } else if (permission == ConsentType.LIVE_LOCATION) {
                            LocationHelper.cacheLiveLocationConsent(getApplication(), revertGranted)
                        }
                        val errorMessage = when (error) {
                            is HttpException -> "Could not update ${permission.displayName()} (HTTP ${error.code()})."
                            is IOException -> "Could not reach GuardianAI. Reverted ${permission.displayName()}."
                            is SerializationException -> "GuardianAI returned an unexpected consent response."
                            else -> "Could not update ${permission.displayName()}."
                        }
                        _state.update { current ->
                            current.copy(
                                consents = replaceConsentStatus(current.consents, permission, previousStatus),
                                message = errorMessage,
                                messageTone = FeedbackTone.ERROR,
                            )
                        }
                    }
                }
            }
        }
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

    suspend fun refreshChildStateSilently() {
        val session = _state.value.session?.takeIf {
            it.role == UserRole.CHILD
        } ?: return

        val nowMillis = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val dayKey = UsageCollector.localDayKey(nowMillis, zone)
        val dao = container.database.telemetryDao()
        val (localUsage, localUnlockCount) = withContext(Dispatchers.IO) {
            dao.eventsForDay(dayKey) to dao.dailyDeviceStatForDay(dayKey)?.unlockCount
        }
        _state.update { current ->
            if (current.session?.userId != session.userId) {
                current
            } else {
                current.copy(
                    localUsage = localUsage,
                    localUnlockCount = localUnlockCount,
                )
            }
        }

        if (_state.value.busy) return

        val childRequests = fetchSilently {
            container.api.getMyRequests()
        }
        if (childRequests != null) {
            _state.update { current ->
                if (current.session?.userId != session.userId) {
                    current
                } else {
                    current.copy(childRequests = childRequests)
                }
            }
        }

        val consents = fetchSilently { container.api.getConsents() } ?: return
        val policyResponse = fetchSilently {
            withContext(Dispatchers.IO) { container.api.getMyPolicies() }
        } ?: return
        val cachedRules = saveCachedPolicies(policyResponse)
        val familyRules = withContext(Dispatchers.IO) {
            FamilyRuleCache.decode(cachedRules)
        }
        LocationHelper.cacheLiveLocationConsent(
            getApplication(),
            hasGrantedConsent(consents, ConsentType.LIVE_LOCATION),
        )
        NotificationConsentStore.cache(
            getApplication(),
            hasGrantedConsent(consents, ConsentType.NOTIFICATION_CONTENT),
        )
        FlaggedSearchesConsentStore.cache(
            getApplication(),
            hasGrantedConsent(consents, ConsentType.FLAGGED_SEARCHES),
        )

        val tzOffsetMins = currentUtcOffsetMinutes()
        val habitInsight = fetchSilently {
            container.api.getMyHabitInsight(tzOffsetMins)
        }
        val digitalBiomarkers = fetchSilently {
            container.api.getMyDigitalBiomarkers(tzOffsetMins)
        }
        val studyPlan = fetchSilently {
            container.api.getMyStudyPlan(tzOffsetMins)
        }
        val glassboxRequests = fetchSilently {
            container.api.getMyGlassboxRequests()
        }

        _state.update { current ->
            if (current.session?.userId != session.userId) {
                current
            } else {
                current.copy(
                    consents = consents,
                    policies = policyResponse.effectivePolicies,
                    ageGroup = policyResponse.age_group,
                    instantLocked = policyResponse.instant_locked,
                    schedules = familyRules.schedules,
                    childHabitInsight = habitInsight ?: current.childHabitInsight,
                    childDigitalBiomarkers =
                        digitalBiomarkers ?: current.childDigitalBiomarkers,
                    childStudyPlan = studyPlan ?: current.childStudyPlan,
                    childGlassboxRequests =
                        glassboxRequests ?: current.childGlassboxRequests,
                )
            }
        }
    }

    fun refreshParentDashboard() = runAction {
        refreshParentDashboardData(skipConsentPausedReads = false, preserveMessage = false)
    }

    private suspend fun refreshParentDashboardData(
        skipConsentPausedReads: Boolean,
        preserveMessage: Boolean,
    ) {
        _state.update { it.copy(parentDashboardStale = it.childUsage != null) }
        val family = container.api.getFamily()
        val parentLocationSharing = container.api.getParentLocationSharing().enabled
        val children = family.members.filter { it.role == UserRole.CHILD }
        val selected = _state.value.selectedChild
            ?.let { current -> children.firstOrNull { it.id == current.id } }
            ?: children.firstOrNull()
        val selectedChildChanged = selected?.id != _state.value.selectedChild?.id
        if (selectedChildChanged) {
            appUsageHistoryJob?.cancel()
            appUsageHistoryJob = null
        }
        _state.update {
            it.copy(
                family = family,
                parentLocationSharing = parentLocationSharing,
                selectedChild = selected,
                parentDashboardStale = it.parentDashboardStale && !selectedChildChanged,
                selectedChildAgeGroup = selected?.age_group ?: "PRETEEN_11_14",
                selectedChildInstantLocked = selected?.instant_locked ?: false,
                childUsage = if (selectedChildChanged) null else it.childUsage,
                parentUsageLoading = if (selectedChildChanged) selected != null else it.parentUsageLoading,
                appDetailState = if (selectedChildChanged) null else it.appDetailState,
                childLocation = if (selectedChildChanged) null else it.childLocation,
                policies = if (selectedChildChanged) emptyList() else it.policies,
                childApps = if (selectedChildChanged) emptyList() else it.childApps,
                childRequests = if (selectedChildChanged) emptyList() else it.childRequests,
                childSchedules = if (selectedChildChanged) emptyList() else it.childSchedules,
                usagePausedByConsent = if (selectedChildChanged) false else it.usagePausedByConsent,
                locationPausedByConsent = if (selectedChildChanged) false else it.locationPausedByConsent,
                locationHistory = if (selectedChildChanged) null else it.locationHistory,
                locationHistoryPausedByConsent = if (selectedChildChanged) false else it.locationHistoryPausedByConsent,
                parentHabitInsight = if (selectedChildChanged) null else it.parentHabitInsight,
                parentDigitalBiomarkers = if (selectedChildChanged) null else it.parentDigitalBiomarkers,
                parentAiRecommendations = if (selectedChildChanged) emptyList() else it.parentAiRecommendations,
                parentAiDisabled = if (selectedChildChanged) false else it.parentAiDisabled,
                flaggedNotifications = if (selectedChildChanged) emptyList() else it.flaggedNotifications,
                parentHabitPausedByConsent = if (selectedChildChanged) false else it.parentHabitPausedByConsent,
                flaggedNotificationsPausedByConsent = if (selectedChildChanged) false else it.flaggedNotificationsPausedByConsent,
                selectedChildGeofences = if (selectedChildChanged) emptyList() else it.selectedChildGeofences,
                selectedChildSosEvents = if (selectedChildChanged) emptyList() else it.selectedChildSosEvents,
                selectedGeofenceLocation = if (selectedChildChanged) null else it.selectedGeofenceLocation,
                message = when {
                    preserveMessage -> it.message
                    selected == null -> "No paired children yet."
                    else -> null
                },
            )
        }
        persistParentDashboardSnapshot()
        coroutineScope {
            val alertsRequest = async { container.api.getAlerts() }
            selected?.let {
                loadParentChildData(
                    it,
                    skipConsentPausedReads = skipConsentPausedReads,
                    preserveMessage = preserveMessage,
                )
            }
            val alerts = alertsRequest.await()
            _state.update { it.copy(alerts = alerts) }
            persistParentDashboardSnapshot()
        }
    }

    fun setParentDashboardActive(active: Boolean) {
        if (!active || _state.value.session?.role != UserRole.PARENT) {
            parentDashboardRefreshJob?.cancel()
            parentDashboardRefreshJob = null
            return
        }
        if (parentDashboardRefreshJob?.isActive == true) return
        parentDashboardRefreshJob = viewModelScope.launch {
            while (isActive && _state.value.busy) {
                delay(250L)
            }
            if (isActive && _state.value.session?.role == UserRole.PARENT) {
                refreshParentDashboardSilently(skipConsentPausedReads = false)
            }
            while (isActive) {
                delay(PARENT_DASHBOARD_REFRESH_INTERVAL_MS)
                if (_state.value.session?.role == UserRole.PARENT && !_state.value.busy) {
                    refreshParentDashboardSilently(skipConsentPausedReads = true)
                }
            }
        }
    }

    fun generatePairingCode() = runAction {
        val pairingCode = container.api.generatePairingCode()
        _state.update { it.copy(pairingCode = pairingCode, message = null) }
    }

    fun startFocusSession(durationMins: Int, blockedPackages: List<String> = emptyList()) = runAction {
        val started = withContext(Dispatchers.IO) {
            container.api.startFocusSession(
                FocusSessionStartRequest(
                    duration_mins = durationMins,
                    blocked_packages = blockedPackages,
                ),
            )
        }
        val childUserId = _state.value.session?.userId ?: started.child_user_id
        FocusSessionStore.saveActiveSession(
            context = getApplication(),
            childUserId = childUserId,
            sessionId = started.id,
            startedAtIso = started.started_at,
            durationMins = started.duration_mins,
        )
        val summary = withContext(Dispatchers.IO) { container.api.getMyFocusSummary() }
        _state.update {
            it.copy(
                childFocusSummary = summary,
                message = "Focus session started ($durationMins min).",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun completeFocusSession(sessionId: Int) = runAction {
        val completed = withContext(Dispatchers.IO) {
            container.api.completeFocusSession(sessionId)
        }
        FocusSessionStore.clear(getApplication())
        val summary = withContext(Dispatchers.IO) { container.api.getMyFocusSummary() }
        _state.update {
            it.copy(
                childFocusSummary = summary,
                message = "Great focus! Earned +${completed.points_earned} points.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun cancelFocusSession(sessionId: Int) = runAction {
        withContext(Dispatchers.IO) {
            container.api.cancelFocusSession(sessionId)
        }
        FocusSessionStore.clear(getApplication())
        val summary = withContext(Dispatchers.IO) { container.api.getMyFocusSummary() }
        _state.update {
            it.copy(
                childFocusSummary = summary,
                message = "Focus session cancelled.",
                messageTone = FeedbackTone.INFO,
            )
        }
    }

    fun createReward(
        title: String,
        bonusMins: Int,
        pointsCost: Int,
        autoApprove: Boolean = true,
        reason: String? = null,
    ) = runAction {
        val child = _state.value.selectedChild ?: return@runAction
        withContext(Dispatchers.IO) {
            container.api.createChildReward(
                child.id,
                RewardCreateRequest(
                    title = title.trim(),
                    reason = reason?.trim()?.takeIf(String::isNotEmpty),
                    bonus_mins = bonusMins.coerceIn(0, 240),
                    points_cost = pointsCost.coerceIn(0, 10_000),
                    auto_approve = autoApprove,
                ),
            )
        }
        val summary = withContext(Dispatchers.IO) { container.api.getChildFocusSummary(child.id) }
        _state.update {
            it.copy(
                parentFocusSummary = summary,
                message = "Reward saved for ${child.name}.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun approveReward(rewardId: Int) = runAction {
        val child = _state.value.selectedChild ?: return@runAction
        withContext(Dispatchers.IO) {
            container.api.approveReward(rewardId)
        }
        val summary = withContext(Dispatchers.IO) { container.api.getChildFocusSummary(child.id) }
        _state.update {
            it.copy(
                parentFocusSummary = summary,
                message = "Reward approved.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun createContractRule(
        title: String,
        category: String = "GENERAL",
        description: String? = null,
    ) = runAction {
        val created = withContext(Dispatchers.IO) {
            container.api.createContractRule(
                ContractRuleCreateRequest(
                    title = title.trim(),
                    category = category,
                    description = description?.trim()?.takeIf(String::isNotEmpty),
                ),
            )
        }
        _state.update {
            it.copy(
                contractRules = listOf(created) + it.contractRules,
                message = "Contract rule added.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun toggleContractRuleActive(ruleId: Int, isActive: Boolean) = runAction {
        val updated = withContext(Dispatchers.IO) {
            container.api.updateContractRule(ruleId, ContractRuleUpdateRequest(is_active = isActive))
        }
        _state.update {
            it.copy(
                contractRules = it.contractRules.map { rule ->
                    if (rule.id == ruleId) updated else rule
                },
            )
        }
    }

    fun deleteContractRule(ruleId: Int) = runAction {
        withContext(Dispatchers.IO) { container.api.deleteContractRule(ruleId) }
        _state.update {
            it.copy(
                contractRules = it.contractRules.filterNot { rule -> rule.id == ruleId },
                message = "Contract rule removed.",
                messageTone = FeedbackTone.INFO,
            )
        }
    }

    fun acknowledgeContractRule(ruleId: Int, agreed: Boolean) = runAction {
        val updated = withContext(Dispatchers.IO) {
            container.api.acknowledgeContractRule(ruleId, ContractAcknowledgeRequest(agreed = agreed))
        }
        _state.update {
            it.copy(
                contractRules = it.contractRules.map { rule ->
                    if (rule.id == ruleId) updated else rule
                },
                message = if (agreed) "Agreement recorded." else "Agreement withdrawn.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun saveWeeklyGoal(goalType: String, targetValue: Int) = runAction {
        val child = _state.value.selectedChild ?: return@runAction
        val saved = withContext(Dispatchers.IO) {
            container.api.saveChildWeeklyGoal(
                child.id,
                WeeklyGoalCreateRequest(goal_type = goalType, target_value = targetValue),
            )
        }
        _state.update {
            val rest = it.weeklyGoals.filterNot { g -> g.id == saved.id || g.goal_type == saved.goal_type }
            it.copy(
                weeklyGoals = (rest + saved).sortedBy { g -> g.goal_type },
                message = "Weekly goal saved for ${child.name}.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun deleteWeeklyGoal(goalId: Int) = runAction {
        withContext(Dispatchers.IO) { container.api.deleteWeeklyGoal(goalId) }
        _state.update {
            it.copy(
                weeklyGoals = it.weeklyGoals.filterNot { g -> g.id == goalId },
                message = "Weekly goal removed.",
                messageTone = FeedbackTone.INFO,
            )
        }
    }

    fun exportMyData(onReady: (String) -> Unit) = runAction {
        val jsonObject = withContext(Dispatchers.IO) { container.api.exportMyData() }
        val payload = jsonObject.toString()
        _state.update {
            it.copy(
                message = "Data export ready to share.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
        onReady(payload)
    }

    fun updateChildPaymentLimits(
        childUserId: Int,
        mode: String,
        dailyLimitInr: Int,
        monthlyLimitInr: Int,
        blockGamePacks: Boolean,
    ) = runAction {
        if (dailyLimitInr > 0 && monthlyLimitInr > 0 && dailyLimitInr > monthlyLimitInr) {
            throw IllegalArgumentException("Daily limit cannot exceed monthly limit.")
        }
        val updated = withContext(Dispatchers.IO) {
            container.api.updateChildPaymentLimits(
                childUserId,
                PaymentRuleUpdateRequest(
                    mode = mode,
                    daily_limit_inr = dailyLimitInr,
                    monthly_limit_inr = monthlyLimitInr,
                    block_game_packs = blockGamePacks,
                ),
            )
        }
        _state.update {
            it.copy(
                parentPaymentSummary = updated,
                message = "Payment limits saved.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun decidePaymentEvent(eventId: Int, decision: String) = runAction {
        val child = _state.value.selectedChild ?: return@runAction
        withContext(Dispatchers.IO) {
            container.api.decidePaymentEvent(eventId, PaymentDecisionRequest(decision))
        }
        val refreshed = withContext(Dispatchers.IO) {
            container.api.getChildPaymentLimits(child.id)
        }
        _state.update {
            it.copy(
                parentPaymentSummary = refreshed,
                message = "Purchase ${decision.lowercase()}.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun logChildSpend(amountInr: Int, note: String?) = runAction {
        withContext(Dispatchers.IO) {
            container.api.logPaymentSpend(
                PaymentSpendRequest(
                    amount_inr = amountInr,
                    source_app = "manual",
                    note = note,
                ),
            )
        }
        val refreshed = withContext(Dispatchers.IO) {
            container.api.getMyPaymentLimits()
        }
        PaymentGuardStore.saveSummary(getApplication(), refreshed)
        _state.update {
            it.copy(
                childPaymentSummary = refreshed,
                message = if (refreshed.limit_reached) {
                    "Spend logged. Allowance limit reached."
                } else {
                    "Spend logged."
                },
                messageTone = if (refreshed.limit_reached) {
                    FeedbackTone.INFO
                } else {
                    FeedbackTone.SUCCESS
                },
            )
        }
    }

    fun askParentAi(childUserId: Int, question: String, mode: String) {
        if (_state.value.parentAiLoading) return
        val displayQuestion = when {
            question.isNotBlank() -> question.trim()
            mode == "HABIT_INSIGHT" -> "AI Habit Insight"
            mode == "BIOMARKERS" -> "Digital Biomarkers"
            mode == "SUGGESTIONS" -> "Suggestions"
            else -> "Quick check-in"
        }
        _state.update { it.copy(parentAiLoading = true, parentAiError = null) }
        viewModelScope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    container.api.askParentAi(
                        ParentAiAskRequest(
                            child_user_id = childUserId,
                            question = question.trim(),
                            mode = mode,
                        ),
                    )
                }
                val entry = ParentAiHistoryItem(
                    childUserId = childUserId,
                    mode = response.mode,
                    question = displayQuestion,
                    answer = response.answer,
                    source = response.source,
                    generatedAt = response.generated_at,
                    proposedRules = response.proposed_rules,
                )
                _state.update {
                    it.copy(
                        parentAiLoading = false,
                        parentAiAnswer = response,
                        parentAiError = null,
                        parentAiHistory = (listOf(entry) + it.parentAiHistory).take(20),
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        parentAiLoading = false,
                        parentAiError = "Could not reach AI right now. Please try again.",
                    )
                }
            }
        }
    }

    fun applyParentAiRulePlan(
        messageId: String,
        childUserId: Int,
        selectedRules: List<ParentProposedRuleDto>,
    ) {
        if (selectedRules.isEmpty()) return
        val historyItem = _state.value.parentAiHistory.firstOrNull {
            it.childUserId == childUserId && "p-a-${it.generatedAt}" == messageId
        } ?: return
        if (historyItem.rulePlanStatus in setOf("APPLYING", "APPLIED", "DISMISSED", "PARTIAL")) {
            return
        }
        updateParentAiRulePlan(messageId, childUserId, "APPLYING", null)
        viewModelScope.launch {
            var appliedCount = 0
            try {
                val installedApps = container.api.getChildApps(childUserId)
                val appsByPackage = installedApps.associateBy { it.package_name }
                selectedRules.filter { it.action != "ADD_SCHEDULE" }.forEach { rule ->
                    val packageName = rule.package_name
                        ?: throw IllegalArgumentException("A proposed app rule is missing its package.")
                    if (appsByPackage[packageName] == null) {
                        throw IllegalStateException(
                            "${rule.app_name ?: "An app"} is no longer in the child's installed app list.",
                        )
                    }
                }

                selectedRules.forEach { rule ->
                    when (rule.action) {
                        "BLOCK_APP", "ALLOW_APP", "SET_DAILY_LIMIT" -> {
                            val packageName = rule.package_name
                                ?: throw IllegalArgumentException("A proposed app rule is missing its package.")
                            val app = appsByPackage[packageName]
                                ?: throw IllegalStateException("A proposed app is no longer installed.")
                            val blocked = when (rule.action) {
                                "BLOCK_APP" -> true
                                "ALLOW_APP" -> false
                                else -> app.is_blocked
                            }
                            val limit = when (rule.action) {
                                "BLOCK_APP", "ALLOW_APP" -> null
                                else -> rule.time_limit_mins
                                    ?: throw IllegalArgumentException("A daily limit value is missing.")
                            }
                            container.api.upsertPolicy(
                                childUserId,
                                PolicyWriteRequest(
                                    package_name = packageName,
                                    app_name = app.app_name,
                                    time_limit_mins = limit,
                                    is_blocked = blocked,
                                ),
                            )
                        }
                        "ADD_SCHEDULE" -> {
                            container.api.createSchedule(
                                childUserId,
                                ScheduleWriteRequest(
                                    schedule_type = rule.schedule_type
                                        ?: throw IllegalArgumentException("A schedule type is missing."),
                                    days_of_week = rule.days_of_week
                                        ?: throw IllegalArgumentException("Schedule days are missing."),
                                    start_time = rule.start_time
                                        ?.take(5)
                                        ?: throw IllegalArgumentException("Schedule start time is missing."),
                                    end_time = rule.end_time
                                        ?.take(5)
                                        ?: throw IllegalArgumentException("Schedule end time is missing."),
                                ),
                            )
                        }
                        else -> throw IllegalArgumentException(
                            "Unsupported proposed rule action: ${rule.action}",
                        )
                    }
                    appliedCount += 1
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val failureStatus = if (appliedCount > 0) "PARTIAL" else "ERROR"
                val detail = error.message?.take(180) ?: "The request failed."
                updateParentAiRulePlan(
                    messageId,
                    childUserId,
                    failureStatus,
                    if (appliedCount > 0) {
                        "$appliedCount of ${selectedRules.size} approved rules applied before failure: $detail"
                    } else {
                        "Nothing was applied. $detail"
                    },
                )
                if (appliedCount > 0) {
                    refreshRulesAfterAiProposal(childUserId, messageId, "PARTIAL")
                }
                return@launch
            }

            updateParentAiRulePlan(messageId, childUserId, "APPLIED", null)
            refreshRulesAfterAiProposal(childUserId, messageId, "APPLIED")
        }
    }

    fun dismissParentAiRulePlan(messageId: String) {
        val item = _state.value.parentAiHistory.firstOrNull {
            "p-a-${it.generatedAt}" == messageId
        } ?: return
        if (item.rulePlanStatus == "APPLYING" || item.rulePlanStatus == "APPLIED") return
        updateParentAiRulePlan(messageId, item.childUserId, "DISMISSED", null)
    }

    private fun updateParentAiRulePlan(
        messageId: String,
        childUserId: Int,
        status: String,
        error: String?,
    ) {
        _state.update { current ->
            current.copy(
                parentAiHistory = current.parentAiHistory.map { item ->
                    if (item.childUserId == childUserId && "p-a-${item.generatedAt}" == messageId) {
                        item.copy(rulePlanStatus = status, rulePlanError = error)
                    } else {
                        item
                    }
                },
            )
        }
    }

    private suspend fun refreshRulesAfterAiProposal(
        childUserId: Int,
        messageId: String,
        currentStatus: String,
    ) {
        try {
            val policies = container.api.getChildPolicies(childUserId)
            val schedules = container.api.getSchedules(childUserId)
            val apps = container.api.getChildApps(childUserId)
            _state.update { current ->
                if (current.selectedChild?.id == childUserId) {
                    current.copy(policies = policies, childSchedules = schedules, childApps = apps)
                } else {
                    current
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val detail = error.message?.take(160) ?: "refresh failed."
            val prefix = if (currentStatus == "PARTIAL") {
                "Some rules were applied."
            } else {
                "Rules were applied."
            }
            updateParentAiRulePlan(
                messageId,
                childUserId,
                currentStatus,
                "$prefix The latest rule list could not be refreshed: $detail",
            )
        }
    }

    fun setSetupLockEnabled(enabled: Boolean) = runAction {
        val child = _state.value.selectedChild ?: return@runAction
        val updated = withContext(Dispatchers.IO) {
            container.api.updateChildSetupLock(
                child.id,
                SetupLockUpdateRequest(setup_lock_enabled = enabled),
            )
        }
        _state.update {
            it.copy(
                setupLockEnabled = updated.setup_lock_enabled,
                message = if (updated.setup_lock_enabled) {
                    "Guided Setup Lock enabled for ${child.name}."
                } else {
                    "Guided Setup Lock disabled for ${child.name}."
                },
                messageTone = FeedbackTone.SUCCESS,
            )
        }
    }

    fun deleteMyHistory() = runAction {
        val deleted = withContext(Dispatchers.IO) {
            container.api.deleteMyData(DeleteDataRequest(confirm = true))
        }
        val totalDeleted = deleted.deleted_usage_logs +
            deleted.deleted_daily_stats +
            deleted.deleted_location_history +
            deleted.deleted_flagged_notifications
        _state.update {
            it.copy(
                message = "Deleted $totalDeleted history record${if (totalDeleted == 1) "" else "s"}.",
                messageTone = FeedbackTone.SUCCESS,
            )
        }
        fetchChildData()
    }

    fun selectChild(child: FamilyMemberDto) = runAction {
        appUsageHistoryJob?.cancel()
        appUsageHistoryJob = null
        _state.update {
            it.copy(
                selectedChild = child,
                selectedChildAgeGroup = child.age_group,
                selectedChildInstantLocked = child.instant_locked,
                childUsage = null,
                parentUsageLoading = true,
                appDetailState = null,
                childLocation = null,
                policies = emptyList(),
                childApps = emptyList(),
                childRequests = emptyList(),
                childSchedules = emptyList(),
                usagePausedByConsent = false,
                locationPausedByConsent = false,
                locationHistory = null,
                locationHistoryPausedByConsent = false,
                parentHabitInsight = null,
                parentDigitalBiomarkers = null,
                parentAiRecommendations = emptyList(),
                parentAiDisabled = false,
                flaggedNotifications = emptyList(),
                parentHabitPausedByConsent = false,
                flaggedNotificationsPausedByConsent = false,
                selectedChildGeofences = emptyList(),
                parentFocusSummary = null,
                weeklyGoals = emptyList(),
                parentAutonomyScore = null,
                parentAutonomyPausedByConsent = false,
                setupLockEnabled = false,
                parentChildConsents = emptyList(),
                parentPaymentSummary = null,
                parentAiAnswer = null,
                parentAiError = null,
                parentHabitForecast = null,
                selectedChildSosEvents = emptyList(),
                selectedGeofenceLocation = null,
                geofencePlaceResults = emptyList(),
                geofenceLocationError = null,
                message = null,
            )
        }
        loadParentChildData(child)
    }

    fun openAppUsageDetail(
        packageName: String,
        appName: String,
        category: String,
        isParentView: Boolean,
    ) {
        appUsageHistoryJob?.cancel()
        val current = _state.value
        val role = current.session?.role
        val selectedChildId = if (isParentView) current.selectedChild?.id else null
        val detail = AppUsageDetailState(
            packageName = packageName,
            appName = appName,
            category = category,
            isParentView = isParentView,
        )
        _state.update { it.copy(appDetailState = detail) }

        when {
            isParentView && role != UserRole.PARENT -> {
                updateAppUsageDetail(detail, loading = false, error = "Parent access is unavailable.")
            }
            !isParentView && role != UserRole.CHILD -> {
                updateAppUsageDetail(detail, loading = false, error = "Child access is unavailable.")
            }
            isParentView && current.usagePausedByConsent -> {
                updateAppUsageDetail(
                    detail,
                    loading = false,
                    error = "Hidden by child's privacy setting.",
                )
            }
            isParentView && selectedChildId == null -> {
                updateAppUsageDetail(detail, loading = false, error = "Select a child first.")
            }
            else -> loadAppUsageHistory(detail, selectedChildId)
        }
    }

    fun shiftAppDetailWeek(delta: Int) {
        val detail = _state.value.appDetailState ?: return
        val nextOffset = clampUsageWeekOffset(detail.weekOffset, delta)
        if (nextOffset == detail.weekOffset) return
        appUsageHistoryJob?.cancel()
        val nextDetail = detail.copy(
            weekOffset = nextOffset,
            loading = true,
            error = null,
            history = null,
        )
        _state.update { it.copy(appDetailState = nextDetail) }
        val childId = if (detail.isParentView) _state.value.selectedChild?.id else null
        loadAppUsageHistory(nextDetail, childId)
    }

    fun retryAppUsageDetail() {
        val detail = _state.value.appDetailState ?: return
        appUsageHistoryJob?.cancel()
        val retryDetail = detail.copy(loading = true, error = null, history = null)
        _state.update { it.copy(appDetailState = retryDetail) }
        val childId = if (detail.isParentView) _state.value.selectedChild?.id else null
        loadAppUsageHistory(retryDetail, childId)
    }

    fun dismissAppUsageDetail() {
        appUsageHistoryJob?.cancel()
        appUsageHistoryJob = null
        _state.update { it.copy(appDetailState = null) }
    }

    private fun loadAppUsageHistory(detail: AppUsageDetailState, childUserId: Int?) {
        if (detail.isParentView && childUserId == null) {
            updateAppUsageDetail(detail, loading = false, error = "Select a child first.")
            return
        }
        appUsageHistoryJob = viewModelScope.launch {
            try {
                val history = withContext(Dispatchers.IO) {
                    if (detail.isParentView) {
                        container.api.getChildAppUsageHistory(
                            childUserId = requireNotNull(childUserId),
                            packageName = detail.packageName,
                            weekOffset = detail.weekOffset,
                            tzOffsetMins = currentUtcOffsetMinutes(),
                        )
                    } else {
                        container.api.getMyAppUsageHistory(
                            packageName = detail.packageName,
                            weekOffset = detail.weekOffset,
                            tzOffsetMins = currentUtcOffsetMinutes(),
                        )
                    }
                }
                updateAppUsageDetail(detail, loading = false, history = history)
            } catch (error: HttpException) {
                val message = if (error.code() == 403 && detail.isParentView) {
                    _state.update { it.copy(usagePausedByConsent = true) }
                    "Hidden by child's privacy setting."
                } else {
                    "Could not load app history (HTTP ${error.code()})."
                }
                updateAppUsageDetail(detail, loading = false, error = message)
            } catch (error: IOException) {
                updateAppUsageDetail(
                    detail,
                    loading = false,
                    error = "Could not reach GuardianAI. Check the connection and retry.",
                )
            } catch (error: SerializationException) {
                updateAppUsageDetail(
                    detail,
                    loading = false,
                    error = "GuardianAI returned an unexpected history response.",
                )
            } catch (error: CancellationException) {
                throw error
            }
        }
    }

    private fun updateAppUsageDetail(
        request: AppUsageDetailState,
        loading: Boolean,
        error: String? = null,
        history: AppUsageHistoryDto? = null,
    ) {
        _state.update { current ->
            val active = current.appDetailState
            if (
                active == null ||
                active.packageName != request.packageName ||
                active.isParentView != request.isParentView ||
                active.weekOffset != request.weekOffset
            ) {
                current
            } else {
                current.copy(
                    appDetailState = active.copy(
                        loading = loading,
                        error = error,
                        history = history,
                    ),
                )
            }
        }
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

    fun resolveChildRequest(request: com.guardianai.app.data.ChildRequestDto, resolution: Int?) {
        val previousRequest = _state.value.childRequests
            .firstOrNull { it.id == request.id } ?: request
        val optimisticRequest = previousRequest.copy(
            status = if (resolution == null) "DENIED" else "APPROVED",
            granted_mins = resolution,
        )
        _state.update { current ->
            current.copy(
                childRequests = current.childRequests.map {
                    if (it.id == request.id) optimisticRequest else it
                },
            )
        }
        runAction {
            val payload = if (resolution == null) {
                com.guardianai.app.data.RequestResolveWrite(status = "DENIED")
            } else {
                com.guardianai.app.data.RequestResolveWrite(granted_mins = resolution)
            }
            val resolvedRequest = try {
                container.api.resolveRequest(request.id, payload)
            } catch (error: HttpException) {
                restoreChildRequest(previousRequest)
                throw error
            } catch (error: IOException) {
                restoreChildRequest(previousRequest)
                throw error
            } catch (error: SerializationException) {
                restoreChildRequest(previousRequest)
                throw error
            } catch (error: SecurityException) {
                restoreChildRequest(previousRequest)
                throw error
            } catch (error: CancellationException) {
                restoreChildRequest(previousRequest)
                throw error
            }
            _state.update { current ->
                current.copy(
                    childRequests = current.childRequests.map {
                        if (it.id == request.id) resolvedRequest else it
                    },
                )
            }
            val refreshedRequests = container.api.getChildRequests(request.child_user_id)
            val message = if (resolution == null) {
                "Extra-time request denied."
            } else {
                "Extra-time request approved for $resolution minutes."
            }
            _state.update { current ->
                if (current.selectedChild?.id == request.child_user_id) {
                    current.copy(childRequests = refreshedRequests, message = message)
                } else {
                    current.copy(message = message)
                }
            }
        }
    }

    private fun restoreChildRequest(request: com.guardianai.app.data.ChildRequestDto) {
        _state.update { current ->
            current.copy(
                childRequests = current.childRequests.map {
                    if (it.id == request.id) request else it
                },
            )
        }
    }

    fun createChildSchedule(request: com.guardianai.app.data.ScheduleWriteRequest) = runAction {
        val childId = _state.value.selectedChild?.id ?: return@runAction
        container.api.createSchedule(childId, request)
        val schedules = container.api.getSchedules(childId)
        _state.update { it.copy(childSchedules = schedules, message = "Schedule created.") }
    }

    fun updateChildSchedule(
        scheduleId: Int,
        request: com.guardianai.app.data.ScheduleWriteRequest,
    ) = runAction {
        val childId = _state.value.selectedChild?.id ?: return@runAction
        container.api.updateSchedule(childId, scheduleId, request)
        val schedules = container.api.getSchedules(childId)
        _state.update { it.copy(childSchedules = schedules, message = "Schedule updated.") }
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
        val result = container.api.markAllAlertsRead()
        _state.update { current ->
            current.copy(
                alerts = current.alerts.map {
                    if (it.alert_type == "SOS") it else it.copy(is_read = true)
                },
                flaggedNotifications = current.flaggedNotifications.map {
                    if (it.parent_ack) it else it.copy(parent_ack = true)
                },
                message = "Marked ${result.alerts_updated} alerts and " +
                    "${result.flagged_notifications_updated} flagged notifications read.",
            )
        }
        val refreshedAlerts = container.api.getAlerts()
        _state.update { it.copy(alerts = refreshedAlerts) }
    }

    fun acknowledgeFlaggedNotification(alert: FlaggedNotificationDto) = runAction {
        val updated = container.api.acknowledgeFlaggedNotification(alert.id)
        _state.update { current ->
            current.copy(
                flaggedNotifications = current.flaggedNotifications.map {
                    if (it.id == updated.id) updated else it
                },
                message = "Safety alert acknowledged.",
            )
        }
    }

    fun createGeofence(request: GeofenceWrite) = runAction {
        if (!isValidGeofence(request)) {
            _state.update {
                it.copy(message = "Enter a name, valid coordinates, and a radius from 100 to 1,000 metres.")
            }
            return@runAction
        }
        val childId = _state.value.selectedChild?.id ?: return@runAction
        val geofence = container.api.createGeofence(childId, request.copy(name = request.name.trim()))
        _state.update {
            it.copy(
                selectedChildGeofences = it.selectedChildGeofences + geofence,
                message = "Safe zone created.",
            )
        }
    }

    fun updateGeofence(geofenceId: Int, request: GeofenceWrite) = runAction {
        if (!isValidGeofence(request)) {
            _state.update {
                it.copy(message = "Enter a name, valid coordinates, and a radius from 100 to 1,000 metres.")
            }
            return@runAction
        }
        val updated = container.api.updateGeofence(
            geofenceId,
            GeofenceUpdate(
                name = request.name.trim(),
                latitude = request.latitude,
                longitude = request.longitude,
                radius_meters = request.radius_meters,
                notify_on_entry = request.notify_on_entry,
                notify_on_exit = request.notify_on_exit,
                zone_type = request.zone_type,
                polygon_points = request.polygon_points,
            ),
        )
        _state.update { current ->
            current.copy(
                selectedChildGeofences = current.selectedChildGeofences.map {
                    if (it.id == geofenceId) updated else it
                },
                message = "Zone updated.",
            )
        }
    }

    fun refreshChildOwnMap() = runAction {
        val session = _state.value.session
            ?.takeIf { it.role == UserRole.CHILD }
            ?: return@runAction
        val map = container.api.getChildMap(session.userId)
        _state.update {
            it.copy(
                childOwnMapLocation = LiveLocationDto(map.child_user_id, map.devices),
                childOwnMapGeofences = map.geofences,
                childOwnParentLocation = map.parent_location,
            )
        }
    }

    fun setParentLocationSharing(enabled: Boolean) = runAction {
        val response = container.api.setParentLocationSharing(
            ParentLocationSharingDto(enabled = enabled),
        )
        _state.update {
            it.copy(
                parentLocationSharing = response.enabled,
                message = if (response.enabled) {
                    "Parent location sharing enabled."
                } else {
                    "Parent location sharing turned off."
                },
            )
        }
    }

    fun reportParentLocationIfEnabled() {
        if (!_state.value.parentLocationSharing ||
            _state.value.session?.role != UserRole.PARENT
        ) {
            return
        }
        captureParentLocation { location ->
            viewModelScope.launch {
                runAction {
                    if (!_state.value.parentLocationSharing) return@runAction
                    container.api.reportParentLocation(
                        ParentLocationReportRequest(
                            lat = location.latitude,
                            lng = location.longitude,
                        ),
                    )
                    _state.update {
                        it.copy(message = "Your location was shared with your paired child.")
                    }
                }
            }
        }
    }

    fun searchGeofencePlaces(
        query: String,
        onResults: ((List<GeofenceLocation>) -> Unit)? = null,
    ) {
        val search = query.trim()
        if (search.isEmpty()) {
            _state.update {
                it.copy(
                    geofencePlaceResults = emptyList(),
                    geofenceLocationError = "Enter a place or address to search.",
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    geofenceSearchLoading = true,
                    geofencePlaceResults = emptyList(),
                    geofenceLocationError = null,
                )
            }
            try {
                val results = withContext(Dispatchers.IO) {
                    if (!Geocoder.isPresent()) {
                        emptyList()
                    } else {
                        Geocoder(getApplication(), Locale.getDefault())
                            .getFromLocationName(search, 5)
                            .orEmpty()
                            .mapNotNull { address ->
                                val label = address.getAddressLine(0)
                                    ?: address.featureName
                                    ?: search
                                GeofenceLocation(label, address.latitude, address.longitude)
                                    .takeIf { it.latitude.isFinite() && it.longitude.isFinite() }
                            }
                    }
                }
                _state.update {
                    it.copy(
                        geofenceSearchLoading = false,
                        geofencePlaceResults = results,
                        geofenceLocationError = if (results.isEmpty()) {
                            "No matching places found. Try a more specific address."
                        } else {
                            null
                        },
                    )
                }
                onResults?.invoke(results)
            } catch (error: IOException) {
                _state.update {
                    it.copy(
                        geofenceSearchLoading = false,
                        geofenceLocationError = "Place search is unavailable. Check your connection and try again.",
                    )
                }
            } catch (error: IllegalArgumentException) {
                _state.update {
                    it.copy(
                        geofenceSearchLoading = false,
                        geofenceLocationError = "Enter a valid place or address.",
                    )
                }
            }
        }
    }

    fun selectGeofenceLocation(location: GeofenceLocation) {
        _state.update {
            it.copy(selectedGeofenceLocation = location, geofenceLocationError = null)
        }
    }

    fun clearGeofenceLocation() {
        _state.update {
            it.copy(selectedGeofenceLocation = null, geofenceLocationError = null)
        }
    }

    fun setGeofenceLocationError(message: String) {
        _state.update { it.copy(geofenceLocationError = message) }
    }

    fun captureParentLocation(onLocationFound: ((GeofenceLocation) -> Unit)? = null) {
        viewModelScope.launch {
            val context = getApplication<Application>()
            if (!hasLocationPermission(context)) {
                _state.update {
                    it.copy(geofenceLocationError = "Allow location access to use your current location.")
                }
                return@launch
            }
            try {
                val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                if (!LocationManagerCompat.isLocationEnabled(manager)) {
                    _state.update {
                        it.copy(geofenceLocationError = "Turn on Location in phone settings and try again.")
                    }
                    return@launch
                }
                val providers = manager.getProviders(true).filter { provider ->
                    provider == LocationManager.GPS_PROVIDER ||
                        provider == LocationManager.NETWORK_PROVIDER ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            provider == LocationManager.FUSED_PROVIDER)
                }
                val location = withContext(Dispatchers.IO) {
                    providers.mapNotNull(manager::getLastKnownLocation)
                        .filter(::isRecentLocation)
                        .maxByOrNull { it.time }
                        ?: requestFreshLocation(manager, providers)?.takeIf(::isRecentLocation)
                }
                if (location == null) {
                    _state.update {
                        it.copy(geofenceLocationError = "Could not get a location fix. Try again outdoors.")
                    }
                } else {
                    val selected = GeofenceLocation(
                        "Your current location",
                        location.latitude,
                        location.longitude,
                    )
                    if (onLocationFound == null) {
                        selectGeofenceLocation(selected)
                    } else {
                        onLocationFound(selected)
                    }
                }
            } catch (error: SecurityException) {
                _state.update {
                    it.copy(geofenceLocationError = "Android denied access to your current location.")
                }
            }
        }
    }

    suspend fun refreshChildPoliciesNow() {
        val session = _state.value.session?.takeIf { it.role == UserRole.CHILD } ?: return
        try {
            val response = syncChildPoliciesToCache(
                container.api,
                container.database.telemetryDao(),
                session.userId,
                minIntervalMs = POLICY_SYNC_INTERVAL_MS,
            ) ?: return
            val familyRules = withContext(Dispatchers.IO) {
                FamilyRuleCache.decode(
                    container.database.telemetryDao().getFamilyRules(session.userId),
                )
            }
            _state.update { current ->
                if (current.policies == response.effectivePolicies &&
                    current.ageGroup == response.age_group &&
                    current.instantLocked == response.instant_locked &&
                    current.schedules == familyRules.schedules
                ) {
                    current
                } else {
                    current.copy(
                        policies = response.effectivePolicies,
                        ageGroup = response.age_group,
                        instantLocked = response.instant_locked,
                        schedules = familyRules.schedules,
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            _state.update {
                it.copy(
                    message = "Policy refresh failed (HTTP ${error.code()}).",
                    messageTone = FeedbackTone.ERROR,
                )
            }
        } catch (error: IOException) {
            _state.update {
                it.copy(
                    message = "Could not refresh family policies. Check the network connection.",
                    messageTone = FeedbackTone.ERROR,
                )
            }
        } catch (error: SerializationException) {
            _state.update {
                it.copy(
                    message = "GuardianAI returned an invalid policy response.",
                    messageTone = FeedbackTone.ERROR,
                )
            }
        }
    }

    fun deleteGeofence(geofenceId: Int) = runAction {
        container.api.deleteGeofence(geofenceId)
        _state.update {
            it.copy(
                selectedChildGeofences = it.selectedChildGeofences.filterNot { zone ->
                    zone.id == geofenceId
                },
                message = "Safe zone removed.",
            )
        }
    }

    fun triggerInstantSosAlert() {
        _state.update { it.copy(instantSosAlertActive = true) }
        if (_state.value.session?.role == UserRole.PARENT) {
            refreshParentDashboard()
        }
    }

    fun clearInstantSosAlert() {
        _state.update { it.copy(instantSosAlertActive = false) }
    }

    fun resolveSos(
        sosId: Int,
        onError: ((String) -> Unit)? = null,
        onSuccess: (() -> Unit)? = null,
    ) = viewModelScope.launch {
        _state.update { it.copy(busy = true, message = null) }
        try {
            val resolved = withContext(Dispatchers.IO) {
                container.api.resolveSos(sosId, SosResolveRequest(pin = null))
            }
            SosAlarmPlayer.stop()
            GuardianMessagingService.cancelLocalSosNotification(getApplication(), sosId)
            _state.update { current ->
                current.copy(
                    busy = false,
                    instantSosAlertActive = false,
                    selectedChildSosEvents = current.selectedChildSosEvents.map {
                        if (it.id == sosId) resolved else it
                    },
                    message = "SOS acknowledged and resolved.",
                    messageTone = FeedbackTone.SUCCESS,
                )
            }
            onSuccess?.invoke()
        } catch (error: HttpException) {
            val message = when (error.code()) {
                403 -> "SOS PIN required to resolve this alert."
                404 -> "SOS alert not found or already resolved."
                429 -> "SOS PIN is locked. Try again after the lockout expires."
                else -> "Could not resolve the SOS (HTTP ${error.code()})."
            }
            _state.update {
                it.copy(busy = false, message = message, messageTone = FeedbackTone.ERROR)
            }
            onError?.invoke(message)
        } catch (_: IOException) {
            val message = "Network error. Check your connection and try again."
            _state.update {
                it.copy(busy = false, message = message, messageTone = FeedbackTone.ERROR)
            }
            onError?.invoke(message)
        } catch (_: SerializationException) {
            val message = "Unexpected server response while resolving SOS."
            _state.update {
                it.copy(busy = false, message = message, messageTone = FeedbackTone.ERROR)
            }
            onError?.invoke(message)
        }
    }

    fun resolveSosWithPin(
        sosId: Int,
        pin: String?,
        onError: ((String) -> Unit)? = null,
        onSuccess: (() -> Unit)? = null,
    ) = viewModelScope.launch {
        _state.update { it.copy(busy = true, message = null) }
        try {
            val resolved = withContext(Dispatchers.IO) {
                container.api.resolveSos(
                    sosId,
                    SosResolveRequest(pin = pin),
                )
            }
            SosAlarmPlayer.stop()
            GuardianMessagingService.cancelLocalSosNotification(getApplication(), sosId)
            _state.update { current ->
                current.copy(
                    busy = false,
                    instantSosAlertActive = false,
                    selectedChildSosEvents = current.selectedChildSosEvents.map {
                        if (it.id == sosId) resolved else it
                    },
                    message = "SOS acknowledged and resolved.",
                    messageTone = FeedbackTone.SUCCESS,
                )
            }
            refreshSosPinStatus()
            onSuccess?.invoke()
        } catch (error: HttpException) {
            val message = when (error.code()) {
                403 -> "Wrong SOS PIN. Check remaining attempts."
                404 -> "SOS alert not found or already resolved."
                429 -> "SOS PIN is locked. Try again after the lockout expires."
                else -> "Could not resolve the SOS (HTTP ${error.code()})."
            }
            _state.update {
                it.copy(busy = false, message = message, messageTone = FeedbackTone.ERROR)
            }
            onError?.invoke(message)
        } catch (_: IOException) {
            val message = "Network error. Check your connection and try again."
            _state.update {
                it.copy(busy = false, message = message, messageTone = FeedbackTone.ERROR)
            }
            onError?.invoke(message)
        } catch (_: SerializationException) {
            val message = "Unexpected server response while resolving SOS."
            _state.update {
                it.copy(busy = false, message = message, messageTone = FeedbackTone.ERROR)
            }
            onError?.invoke(message)
        }
    }

    fun setSosPin(pin: String, currentPin: String? = null) = runAction {
        val status = container.api.setSosPin(
            SosPinSetRequest(pin = pin, current_pin = currentPin),
        )
        _state.update {
            it.copy(
                sosPinStatus = status,
                message = "Family SOS PIN updated.",
            )
        }
    }

    fun refreshSosPinStatus() {
        viewModelScope.launch {
            try {
                val status = container.api.getSosPinStatus()
                _state.update { it.copy(sosPinStatus = status) }
            } catch (_: Exception) {
                // PIN status is secondary; keep the existing UI usable.
            }
        }
    }

    fun triggerSos(context: Context, note: String) = runAction {
        val current = _state.value
        if (!current.sosTriggerState.canSubmit()) return@runAction
        _state.update { it.copy(sosTriggerState = SosTriggerState.SENDING) }
        val location = getEmergencyLocation(context)
        container.api.triggerSos(
            SosEventWrite(
                latitude = location?.latitude,
                longitude = location?.longitude,
                accuracy_meters = location?.accuracy?.takeIf { it.isFinite() && it >= 0f },
                note = note.trim().takeIf(String::isNotEmpty),
            ),
        )
        _state.update {
            it.copy(
                sosTriggerState = SosTriggerState.SENT,
                sosLocationUnavailable = location == null,
                message = if (location == null) {
                    "Emergency SOS sent. Location was unavailable."
                } else {
                    "Emergency SOS sent with your current location."
                },
            )
        }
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
                is_mock = LocationHelper.isMockLocation(location),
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

    private suspend fun getEmergencyLocation(context: Context): Location? {
        return try {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (!LocationManagerCompat.isLocationEnabled(manager) || !hasLocationPermission(context)) {
                return null
            }
            val providers = manager.getProviders(true).filter { provider ->
                provider == LocationManager.GPS_PROVIDER ||
                    provider == LocationManager.NETWORK_PROVIDER ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        provider == LocationManager.FUSED_PROVIDER)
            }
            if (providers.isEmpty()) return null
            withContext(Dispatchers.IO) {
                providers.mapNotNull(manager::getLastKnownLocation)
                    .filter(::isRecentLocation)
                    .maxByOrNull { it.time }
                    ?: requestFreshLocation(manager, providers)?.takeIf(::isRecentLocation)
            }
        } catch (_: SecurityException) {
            null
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
        studyChatGeneration += 1
        studyChatJob?.cancel()
        studyChatJob = null
        container.tokenStore.clearSession()
        FocusSessionStore.clear(getApplication())
        GuidedSetupLockStore.clear(getApplication())
        PaymentGuardStore.clear(getApplication())
        SosAlarmPlayer.stop()
        NotificationConsentStore.cache(getApplication(), false)
        FlaggedSearchesConsentStore.clear(getApplication())
        WorkManager.getInstance(getApplication()).cancelUniqueWork("guardian-usage-sync-now")
        WorkManager.getInstance(getApplication()).cancelUniqueWork("guardian-usage-sync")
        getApplication<Application>().stopService(
            Intent(getApplication(), UsageCollectionService::class.java),
        )
        _state.value = GuardianUiState()
    }

    fun sendStudyChatMessage(rawText: String) {
        val current = _state.value
        val session = current.session?.takeIf { it.role == UserRole.CHILD } ?: return
        if (current.studyChatLoading) return

        val text = rawText.trim()
        if (text.isEmpty()) {
            _state.update { it.copy(studyChatError = "Write a question or try first.") }
            return
        }
        if (text.length > 500) {
            _state.update {
                it.copy(studyChatError = "Keep your message under 500 characters.")
            }
            return
        }

        val activeTutorMode = current.studyChatActiveTutorMode
        val activeProblem = current.studyChatHintLevel >= 2 ||
            activeTutorMode == "hint_first" ||
            activeTutorMode == "step_by_step"
        if (activeProblem && isLazyShortcutAttempt(text)) {
            val shortcutUpdate = lazyShortcutStudyChatUpdate(
                userMessage = text,
                currentHintLevel = current.studyChatHintLevel,
                activeTutorMode = activeTutorMode,
                firstMessageId = nextStudyChatMessageId,
            )
            nextStudyChatMessageId += shortcutUpdate.messages.size
            _state.update {
                it.copy(
                    studyChatMessages =
                        (it.studyChatMessages + shortcutUpdate.messages).takeLast(20),
                    studyChatHintLevel = shortcutUpdate.hintLevel,
                    studyChatError = null,
                    studyChatNudge = null,
                )
            }
            return
        }

        val sessionUserId = session.userId
        val generation = studyChatGeneration
        val previousMessages = current.studyChatMessages
        val history = previousMessages.takeLast(6).mapNotNull { message ->
            if (message.role == "user" || message.role == "assistant") {
                StudyChatTurnDto(role = message.role, text = message.text.take(500))
            } else {
                null
            }
        }
        val userMessage = StudyChatMessage(
            id = nextStudyChatMessageId++,
            role = "user",
            text = text,
            tutorMode = activeTutorMode,
        )
        _state.update {
            it.copy(
                studyChatMessages = (previousMessages + userMessage).takeLast(20),
                studyChatLoading = true,
                studyChatError = null,
                studyChatNudge = null,
            )
        }

        studyChatJob = viewModelScope.launch {
            try {
                val response = container.api.sendStudyChat(
                    StudyChatRequest(
                        message = text,
                        history = history,
                        hint_level = current.studyChatHintLevel,
                    ),
                )
                val assistantMessage = StudyChatMessage(
                    id = nextStudyChatMessageId++,
                    role = "assistant",
                    text = response.reply,
                    aiSource = response.ai_source,
                    tutorMode = response.tutor_mode,
                    safetyFlagged = response.safety_flagged,
                )
                _state.update { state ->
                    if (
                        state.session?.userId != sessionUserId ||
                        generation != studyChatGeneration
                    ) {
                        state
                    } else {
                        state.copy(
                            studyChatMessages =
                                (state.studyChatMessages + assistantMessage).takeLast(20),
                            studyChatHintLevel = nextStudyChatHintLevel(
                                userMessage = text,
                                currentTutorMode = activeTutorMode.orEmpty(),
                                currentHintLevel = current.studyChatHintLevel,
                                responseTutorMode = response.tutor_mode,
                                responseNextHintLevel = response.next_hint_level,
                            ),
                            studyChatActiveTutorMode = response.tutor_mode.takeIf {
                                it == "hint_first" || it == "step_by_step"
                            },
                            studyChatError = null,
                            studyChatNudge = null,
                        )
                    }
                }
            } catch (error: HttpException) {
                _state.update { state ->
                    if (
                        state.session?.userId != sessionUserId ||
                        generation != studyChatGeneration
                    ) {
                        state
                    } else {
                        state.copy(
                            studyChatError =
                                "Study Buddy couldn't reply (HTTP ${error.code()}). Try again.",
                        )
                    }
                }
            } catch (_: IOException) {
                _state.update { state ->
                    if (
                        state.session?.userId != sessionUserId ||
                        generation != studyChatGeneration
                    ) {
                        state
                    } else {
                        state.copy(
                            studyChatError =
                                "Couldn't reach Study Buddy. Check your connection and try again.",
                        )
                    }
                }
            } catch (_: SerializationException) {
                _state.update { state ->
                    if (
                        state.session?.userId != sessionUserId ||
                        generation != studyChatGeneration
                    ) {
                        state
                    } else {
                        state.copy(
                            studyChatError =
                                "Study Buddy returned an unexpected response. Try again.",
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } finally {
                _state.update { state ->
                    if (generation == studyChatGeneration) {
                        state.copy(studyChatLoading = false)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun clearStudyChat() {
        studyChatGeneration += 1
        studyChatJob?.cancel()
        studyChatJob = null
        _state.update {
            it.copy(
                studyChatMessages = emptyList(),
                studyChatLoading = false,
                studyChatHintLevel = 1,
                studyChatActiveTutorMode = null,
                studyChatError = null,
                studyChatNudge = null,
            )
        }
    }

    fun sendStudyBuddyImage(imageBase64: String, prompt: String? = null) {
            val current = _state.value
            val session = current.session?.takeIf { it.role == UserRole.CHILD } ?: return
            if (current.studyChatLoading) return
            if (imageBase64.isBlank() || imageBase64.length > 2_800_000) {
                _state.update { it.copy(studyChatError = "Choose a JPEG image smaller than 2 MB.") }
                return
            }

            val sessionUserId = session.userId
            val generation = studyChatGeneration
            val userMessage = StudyChatMessage(
                id = nextStudyChatMessageId++,
                role = "user",
                text = prompt?.trim()?.takeIf(String::isNotEmpty)?.let { "Photo: $it" } ?: "Photo",
            )
            _state.update {
                it.copy(
                    studyChatMessages = (it.studyChatMessages + userMessage).takeLast(20),
                    studyChatLoading = true,
                    studyChatError = null,
                    studyChatNudge = null,
                )
            }

            studyChatJob = viewModelScope.launch {
                try {
                    val response = container.api.sendStudyBuddyImage(
                        StudyBuddyImageRequest(
                            mime_type = "image/jpeg",
                            image_base64 = imageBase64,
                            prompt = prompt?.trim()?.takeIf(String::isNotEmpty),
                        ),
                    )
                    val assistantMessage = StudyChatMessage(
                        id = nextStudyChatMessageId++,
                        role = "assistant",
                        text = response.reply,
                        aiSource = response.ai_source,
                    )
                    _state.update { state ->
                        if (
                            state.session?.userId != sessionUserId ||
                            generation != studyChatGeneration
                        ) {
                            state
                        } else {
                            state.copy(
                                studyChatMessages =
                                    (state.studyChatMessages + assistantMessage).takeLast(20),
                                studyChatError = null,
                            )
                        }
                    }
                } catch (error: HttpException) {
                    _state.update { state ->
                        if (
                            state.session?.userId != sessionUserId ||
                            generation != studyChatGeneration
                        ) {
                            state
                        } else {
                            state.copy(
                                studyChatError =
                                    "Study Buddy couldn't review the photo (HTTP ${error.code()}). Try again.",
                            )
                        }
                    }
                } catch (_: IOException) {
                    _state.update { state ->
                        if (
                            state.session?.userId != sessionUserId ||
                            generation != studyChatGeneration
                        ) {
                            state
                        } else {
                            state.copy(
                                studyChatError =
                                    "Couldn't reach Study Buddy. Check your connection and try again.",
                            )
                        }
                    }
                } catch (_: SerializationException) {
                    _state.update { state ->
                        if (
                            state.session?.userId != sessionUserId ||
                            generation != studyChatGeneration
                        ) {
                            state
                        } else {
                            state.copy(
                                studyChatError =
                                    "Study Buddy returned an unexpected response. Try again.",
                            )
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } finally {
                    _state.update { state ->
                        if (generation == studyChatGeneration) {
                            state.copy(studyChatLoading = false)
                        } else {
                            state
                        }
                    }
                }
            }
        }

    fun reportStudyChatError(message: String) {
        _state.update { it.copy(studyChatError = message) }
    }

    fun showMessage(message: String) {
        _state.update { it.copy(message = message, messageTone = FeedbackTone.INFO) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun activateSession(session: UserSession) {
        when (session.role) {
            UserRole.CHILD -> {
                observeLocalUsage()
                viewModelScope.launch { activateChildSession(session) }
            }
            UserRole.PARENT -> {
                NotificationConsentStore.cache(getApplication(), false)
                FcmRegistration.registerIfConfigured(getApplication())
                viewModelScope.launch { refreshParentDashboard() }
            }
            UserRole.ADMIN -> {
                NotificationConsentStore.cache(getApplication(), false)
                _state.update {
                    it.copy(message = "Admin access is not available in the mobile app.")
                }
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
                    val deviceStatsObserver = launch {
                        dao.observeDailyDeviceStat(dayKey).collect { stat ->
                            _state.update { it.copy(localUnlockCount = stat?.unlockCount) }
                        }
                    }
                    val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
                    delay(Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1L))
                    todayObserver.cancelAndJoin()
                    deviceStatsObserver.cancelAndJoin()
                    _state.update {
                        it.copy(localUsage = emptyList(), localUnlockCount = null)
                    }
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
        LocationHelper.cacheLiveLocationConsent(
            getApplication(),
            hasGrantedConsent(consents, ConsentType.LIVE_LOCATION),
        )
        NotificationConsentStore.cache(
            getApplication(),
            hasGrantedConsent(consents, ConsentType.NOTIFICATION_CONTENT),
        )
        FlaggedSearchesConsentStore.cache(
            getApplication(),
            hasGrantedConsent(consents, ConsentType.FLAGGED_SEARCHES),
        )
        val auditEntries = container.api.getAuditLog()
        val policyResponse = withContext(Dispatchers.IO) {
            container.api.getMyPolicies()
        }
        val tzOffsetMins = currentUtcOffsetMinutes()
        var childHabitInsight: ChildHabitInsightDto? = null
        var childHabitMessage: String? = null
        try {
            childHabitInsight = container.api.getMyHabitInsight(tzOffsetMins)
        } catch (error: HttpException) {
            childHabitMessage = aiUnavailableMessage(error)
        } catch (_: IOException) {
            childHabitMessage = "AI Habit Coach is unavailable right now."
        } catch (_: SerializationException) {
            childHabitMessage = "AI Habit Coach is unavailable right now."
        }
        var childDigitalBiomarkers: DigitalBiomarkersDto? = null
        var childBiomarkersMessage: String? = null
        try {
            childDigitalBiomarkers = container.api.getMyDigitalBiomarkers(tzOffsetMins)
        } catch (error: HttpException) {
            childBiomarkersMessage = aiUnavailableMessage(error)
        } catch (_: IOException) {
            childBiomarkersMessage = "AI biomarkers are unavailable right now."
        } catch (_: SerializationException) {
            childBiomarkersMessage = "AI biomarkers are unavailable right now."
        }
        var childStudyPlan: StudyPlanDto? = null
        var childStudyPlanMessage: String? = null
        try {
            childStudyPlan = container.api.getMyStudyPlan(tzOffsetMins)
        } catch (error: HttpException) {
            childStudyPlanMessage = aiUnavailableMessage(error)
        } catch (_: IOException) {
            childStudyPlanMessage = "The study plan is unavailable right now."
        } catch (_: SerializationException) {
            childStudyPlanMessage = "The study plan is unavailable right now."
        }
        var childGlassboxRequests: List<GlassboxRequestDto> = emptyList()
        var childGlassboxMessage: String? = null
        try {
            childGlassboxRequests = container.api.getMyGlassboxRequests()
        } catch (error: HttpException) {
            childGlassboxMessage = aiUnavailableMessage(error)
        } catch (_: IOException) {
            childGlassboxMessage = "AI request history is unavailable right now."
        } catch (_: SerializationException) {
            childGlassboxMessage = "AI request history is unavailable right now."
        }
        var childFocusSummary: FocusRewardsSummaryDto? = null
        try {
            childFocusSummary = withContext(Dispatchers.IO) {
                container.api.getMyFocusSummary()
            }
            val activeFocus = childFocusSummary.active_session
            val childUserId = _state.value.session?.userId
            if (activeFocus != null && childUserId != null) {
                FocusSessionStore.saveActiveSession(
                    context = getApplication(),
                    childUserId = childUserId,
                    sessionId = activeFocus.id,
                    startedAtIso = activeFocus.started_at,
                    durationMins = activeFocus.duration_mins,
                )
            } else {
                FocusSessionStore.clear(getApplication())
            }
        } catch (_: HttpException) {
            childFocusSummary = _state.value.childFocusSummary
        } catch (_: IOException) {
            childFocusSummary = _state.value.childFocusSummary
        } catch (_: SerializationException) {
            childFocusSummary = _state.value.childFocusSummary
        }
        var childContractRules: List<ContractRuleDto> = _state.value.contractRules
        try {
            childContractRules = withContext(Dispatchers.IO) {
                container.api.getMyContractRules()
            }
        } catch (_: HttpException) {
            // Keep last known rules on transient failure.
        } catch (_: IOException) {
            // Keep last known rules when offline.
        } catch (_: SerializationException) {
            // Keep last known rules if response differs.
        }
        var childWeeklyGoals: List<WeeklyGoalDto> = _state.value.weeklyGoals
        try {
            childWeeklyGoals = withContext(Dispatchers.IO) {
                container.api.getMyWeeklyGoals()
            }
        } catch (_: HttpException) {
            // Keep last known goals on transient failure.
        } catch (_: IOException) {
            // Keep last known goals when offline.
        } catch (_: SerializationException) {
            // Keep last known goals if response differs.
        }
        var childAutonomyScore: AutonomyScoreDto? = _state.value.childAutonomyScore
        try {
            childAutonomyScore = withContext(Dispatchers.IO) {
                container.api.getMyAutonomyScore()
            }
        } catch (_: HttpException) {
            // Keep last known score on transient failure.
        } catch (_: IOException) {
            // Keep last known score when offline.
        } catch (_: SerializationException) {
            // Keep last known score if response differs.
        }
        var childPaymentSummary = _state.value.childPaymentSummary
        try {
            val summary = withContext(Dispatchers.IO) { container.api.getMyPaymentLimits() }
            childPaymentSummary = summary
            PaymentGuardStore.saveSummary(getApplication(), summary)
        } catch (_: Exception) {
            // Keep last cached summary on transient failure.
        }
        var childSetupLockEnabled = _state.value.setupLockEnabled
        try {
            val lockDto = withContext(Dispatchers.IO) { container.api.getMySetupLock() }
            childSetupLockEnabled = lockDto.setup_lock_enabled
            GuidedSetupLockStore.setEnabled(
                getApplication(),
                lockDto.child_user_id,
                lockDto.setup_lock_enabled,
            )
            if (lockDto.setup_lock_enabled) {
                val missing = GuidedSetupLockStore.missingOsPermissions(getApplication())
                if (GuidedSetupLockStore.shouldSendTamperAlert(getApplication(), missing)) {
                    try {
                        withContext(Dispatchers.IO) {
                            container.api.reportTamperAlert(TamperAlertRequest(missing))
                        }
                        GuidedSetupLockStore.markTamperAlertSent(getApplication(), missing)
                    } catch (_: Exception) {
                        // Best-effort tamper alert; local Guided Setup Lock still works.
                    }
                }
            }
        } catch (_: HttpException) {
            // Keep cached flag on transient failure.
        } catch (_: IOException) {
            // Keep cached flag when offline.
        } catch (_: SerializationException) {
            // Keep cached flag if response differs.
        }
        val policies = policyResponse.effectivePolicies
        val cachedRules = saveCachedPolicies(policyResponse)
        val familyRules = withContext(Dispatchers.IO) {
            FamilyRuleCache.decode(cachedRules)
        }
        _state.update {
            it.copy(
                consents = consents,
                auditEntries = auditEntries,
                policies = policies,
                ageGroup = policyResponse.age_group,
                instantLocked = policyResponse.instant_locked,
                schedules = familyRules.schedules,
                childHabitInsight = childHabitInsight,
                childHabitMessage = childHabitMessage,
                childDigitalBiomarkers = childDigitalBiomarkers,
                childBiomarkersMessage = childBiomarkersMessage,
                childStudyPlan = childStudyPlan,
                childStudyPlanMessage = childStudyPlanMessage,
                childGlassboxRequests = childGlassboxRequests,
                childGlassboxMessage = childGlassboxMessage,
                childFocusSummary = childFocusSummary,
                contractRules = childContractRules,
                weeklyGoals = childWeeklyGoals,
                childAutonomyScore = childAutonomyScore,
                childPaymentSummary = childPaymentSummary,
                setupLockEnabled = childSetupLockEnabled,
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
    ): com.guardianai.app.data.CachedFamilyRulesEntity? = withContext(Dispatchers.IO) {
        val childUserId = _state.value.session?.userId ?: return@withContext null
        val dao = container.database.telemetryDao()
        val replacement = policyResponse.effectivePolicies.map {
                CachedPolicyEntity(
                    childUserId = childUserId,
                    packageName = it.package_name,
                    appName = it.app_name,
                    timeLimitMins = it.time_limit_mins,
                    isBlocked = it.is_blocked,
                    updatedAt = it.updated_at,
                )
            }.sortedBy { it.packageName }
        if (dao.policiesForChild(childUserId) != replacement) {
            dao.replacePolicies(childUserId, replacement)
        }
        val familyRules = FamilyRuleCache.fromResponse(policyResponse, childUserId)
        val cachedFamilyRules = dao.getFamilyRules(childUserId)
        if (cachedFamilyRules == null ||
            familyRules.copy(updatedAt = cachedFamilyRules.updatedAt) != cachedFamilyRules
        ) {
            dao.saveFamilyRules(familyRules)
        }
        familyRules
    }

    private suspend fun refreshParentDashboardSilently(skipConsentPausedReads: Boolean) {
        try {
            refreshParentDashboardData(
                skipConsentPausedReads = skipConsentPausedReads,
                preserveMessage = true,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            Log.w("GuardianViewModel", "Background parent refresh failed", error)
        } catch (error: IOException) {
            Log.w("GuardianViewModel", "Background parent refresh failed", error)
        } catch (error: SerializationException) {
            Log.w("GuardianViewModel", "Background parent refresh failed", error)
        }
    }

    private suspend fun <T> fetchSilently(request: suspend () -> T): T? {
        return try {
            request()
        } catch (error: CancellationException) {
            throw error
        } catch (_: HttpException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    private suspend fun <T> captureDashboardRead(request: suspend () -> T): Result<T> =
        try {
            Result.success(request())
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            Result.failure(error)
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: SerializationException) {
            Result.failure(error)
        }

    private fun notifyForActiveSos(sosEvents: List<SosEventDto>) {
        unnotifiedActiveSosIds(sosEvents, notifiedActiveSosIds).forEach { sosId ->
            if (GuardianMessagingService.showLocalSosNotification(getApplication(), sosId)) {
                notifiedActiveSosIds += sosId
            }
        }
        sosEvents.asSequence()
            .filter { it.resolved && it.id in notifiedActiveSosIds }
            .forEach { GuardianMessagingService.cancelLocalSosNotification(getApplication(), it.id) }
    }

    private suspend fun loadParentChildData(
        child: FamilyMemberDto,
        skipConsentPausedReads: Boolean = false,
        preserveMessage: Boolean = false,
    ) {
        val currentState = _state.value
        var coreReads = ParentChildCoreReads(
            policies = currentState.policies,
            childApps = currentState.childApps,
            requests = currentState.childRequests,
            schedules = currentState.childSchedules,
            geofences = currentState.selectedChildGeofences,
            sosEvents = currentState.selectedChildSosEvents,
        )
        val skipPausedReads = skipConsentPausedReads &&
            currentState.selectedChild?.id == child.id
        val fetchUsage = !skipPausedReads || !currentState.usagePausedByConsent
        val fetchLocation = !skipPausedReads || !currentState.locationPausedByConsent
        val fetchLocationHistory =
            !skipPausedReads || !currentState.locationHistoryPausedByConsent
        val fetchHabitInsight = !skipPausedReads || !currentState.parentHabitPausedByConsent
        val fetchFlaggedNotifications =
            !skipPausedReads || !currentState.flaggedNotificationsPausedByConsent
        var usage: UsageSummaryDto? = currentState.childUsage
        var location: LiveLocationDto? = currentState.childLocation
        var usageError: Throwable? = null
        var locationError: Throwable? = null
        var usagePausedByConsent = !fetchUsage && currentState.usagePausedByConsent
        var locationPausedByConsent = !fetchLocation && currentState.locationPausedByConsent
        var locationHistory: LocationHistoryResponseDto? = currentState.locationHistory
        var locationHistoryPausedByConsent =
            !fetchLocationHistory && currentState.locationHistoryPausedByConsent
        var sosPinStatus = currentState.sosPinStatus
        var parentHabitInsight: ParentHabitInsightDto? = currentState.parentHabitInsight
        var parentDigitalBiomarkers: DigitalBiomarkersDto? = currentState.parentDigitalBiomarkers
        var parentAiRecommendations = currentState.parentAiRecommendations
        var parentAiDisabled = currentState.parentAiDisabled
        var flaggedNotifications = currentState.flaggedNotifications
        var parentHabitPausedByConsent =
            !fetchHabitInsight && currentState.parentHabitPausedByConsent
        var flaggedNotificationsPausedByConsent =
            !fetchFlaggedNotifications && currentState.flaggedNotificationsPausedByConsent
        var parentFocusSummary = currentState.parentFocusSummary
        var parentContractRules = currentState.contractRules
        var parentWeeklyGoals = currentState.weeklyGoals
        var parentAutonomyScore = currentState.parentAutonomyScore
        var parentAutonomyPausedByConsent = false
        var parentPaymentSummary = currentState.parentPaymentSummary
        var parentHabitForecast = currentState.parentHabitForecast
        var parentSetupLockEnabled = currentState.setupLockEnabled
        var parentChildConsents = currentState.parentChildConsents
        var aiDataError: Throwable? = null

        val showUsageLoading = fetchUsage && currentState.childUsage == null &&
            !currentState.usagePausedByConsent && !preserveMessage
        if (showUsageLoading) {
            _state.update { state ->
                if (state.selectedChild?.id == child.id) {
                    state.copy(parentUsageLoading = true)
                } else {
                    state
                }
            }
        }

        coroutineScope {
            val tzOffsetMins = currentUtcOffsetMinutes()
            val policiesRequest = async { container.api.getChildPolicies(child.id) }
            val childAppsRequest = async { container.api.getChildApps(child.id) }
            val requestsRequest = async { container.api.getChildRequests(child.id) }
            val schedulesRequest = async { container.api.getSchedules(child.id) }
            val geofencesRequest = async { container.api.getChildGeofences(child.id) }
            val sosEventsRequest = async { container.api.getChildSosEvents(child.id) }
            val usageRequest = if (fetchUsage) async {
                captureDashboardRead {
                    container.api.getUsage(child.id, tzOffsetMins)
                }
            } else {
                null
            }
            val locationRequest = if (fetchLocation) async {
                captureDashboardRead { container.api.getLiveLocation(child.id) }
            } else {
                null
            }
            val locationHistoryRequest = if (fetchLocationHistory) async {
                captureDashboardRead { container.api.getLocationHistory(child.id) }
            } else {
                null
            }
            val sosPinRequest = async {
                captureDashboardRead { container.api.getSosPinStatus() }
            }
            val focusSummaryRequest = async {
                captureDashboardRead { container.api.getChildFocusSummary(child.id) }
            }
            val contractRulesRequest = async {
                captureDashboardRead { container.api.getContractRules() }
            }
            val weeklyGoalsRequest = async {
                captureDashboardRead { container.api.getChildWeeklyGoals(child.id) }
            }
            val autonomyRequest = async {
                captureDashboardRead { container.api.getChildAutonomyScore(child.id) }
            }
            val paymentSummaryRequest = async {
                captureDashboardRead { container.api.getChildPaymentLimits(child.id) }
            }
            val forecastTzOffsetMins =
                java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
            val habitForecastRequest = async {
                captureDashboardRead {
                    container.api.getChildHabitForecast(child.id, forecastTzOffsetMins)
                }
            }
            val setupLockRequest = async {
                captureDashboardRead { container.api.getChildSetupLock(child.id) }
            }
            val childConsentsRequest = async {
                captureDashboardRead { container.api.getChildConsents(child.id) }
            }
            val habitInsightRequest = if (fetchHabitInsight) async {
                captureDashboardRead {
                    container.api.getChildHabitInsight(child.id, tzOffsetMins)
                }
            } else {
                null
            }
            val biomarkersRequest = if (fetchHabitInsight) async {
                captureDashboardRead {
                    container.api.getChildDigitalBiomarkers(child.id, tzOffsetMins)
                }
            } else {
                null
            }
            val recommendationsRequest = if (fetchHabitInsight) async {
                captureDashboardRead { container.api.getChildAiRecommendations(child.id) }
            } else {
                null
            }
            val flaggedNotificationsRequest = if (fetchFlaggedNotifications) async {
                captureDashboardRead { container.api.getFlaggedNotifications(child.id) }
            } else {
                null
            }

            coreReads = ParentChildCoreReads(
                policies = policiesRequest.await(),
                childApps = childAppsRequest.await(),
                requests = requestsRequest.await(),
                schedules = schedulesRequest.await(),
                geofences = geofencesRequest.await(),
                sosEvents = sosEventsRequest.await(),
            )
            usageRequest?.await()?.fold(
                onSuccess = { usage = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        usagePausedByConsent = true
                        usage = null
                    } else {
                        usageError = error
                    }
                },
            )
            locationRequest?.await()?.fold(
                onSuccess = { location = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        locationPausedByConsent = true
                        location = null
                    } else {
                        locationError = error
                    }
                },
            )
            locationHistoryRequest?.await()?.fold(
                onSuccess = { locationHistory = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        locationHistoryPausedByConsent = true
                        locationHistory = null
                    }
                },
            )
            sosPinRequest.await().onSuccess { sosPinStatus = it }
            focusSummaryRequest.await().onSuccess { parentFocusSummary = it }
            contractRulesRequest.await().onSuccess { parentContractRules = it }
            weeklyGoalsRequest.await().onSuccess { parentWeeklyGoals = it }
            autonomyRequest.await().fold(
                onSuccess = { parentAutonomyScore = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        parentAutonomyPausedByConsent = true
                        parentAutonomyScore = null
                    }
                },
            )
            paymentSummaryRequest.await().onSuccess { parentPaymentSummary = it }
            habitForecastRequest.await().fold(
                onSuccess = { parentHabitForecast = it },
                onFailure = { error ->
                    if (error is HttpException) parentHabitForecast = null
                },
            )
            setupLockRequest.await().onSuccess {
                parentSetupLockEnabled = it.setup_lock_enabled
            }
            childConsentsRequest.await().onSuccess { parentChildConsents = it }

            habitInsightRequest?.await()?.fold(
                onSuccess = { parentHabitInsight = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        parentHabitPausedByConsent = true
                        parentHabitInsight = null
                        parentDigitalBiomarkers = null
                        parentAiRecommendations = emptyList()
                    } else if (error is HttpException && error.code() == 503) {
                        parentAiDisabled = true
                    } else {
                        aiDataError = error
                    }
                },
            )
            biomarkersRequest?.await()?.fold(
                onSuccess = { parentDigitalBiomarkers = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        parentHabitPausedByConsent = true
                        parentHabitInsight = null
                        parentDigitalBiomarkers = null
                        parentAiRecommendations = emptyList()
                    } else if (error is HttpException && error.code() == 503) {
                        parentAiDisabled = true
                    } else if (aiDataError == null) {
                        aiDataError = error
                    }
                },
            )
            recommendationsRequest?.await()?.fold(
                onSuccess = { parentAiRecommendations = it },
                onFailure = { error ->
                    if (error is HttpException && error.code() == 403) {
                        parentHabitPausedByConsent = true
                        parentHabitInsight = null
                        parentDigitalBiomarkers = null
                        parentAiRecommendations = emptyList()
                    } else if (error is HttpException && error.code() == 503) {
                        parentAiDisabled = true
                    } else if (aiDataError == null) {
                        aiDataError = error
                    }
                },
            )
            flaggedNotificationsRequest?.await()?.fold(
                onSuccess = { flaggedNotifications = it },
                onFailure = { error ->
                    if (
                        error is HttpException &&
                        consentGatedAccessForHttpCode(error.code()) ==
                        ConsentGatedAccess.HIDDEN_BY_PRIVACY
                    ) {
                        flaggedNotificationsPausedByConsent = true
                        flaggedNotifications = emptyList()
                    } else if (aiDataError == null) {
                        aiDataError = error
                    }
                },
            )
        }

        notifyForActiveSos(coreReads.sosEvents)
        _state.update {
            if (it.selectedChild?.id != child.id) {
                it
            } else {
                it.copy(
                    selectedChildAgeGroup = child.age_group,
                    selectedChildInstantLocked = child.instant_locked,
                    childRequests = coreReads.requests,
                    childSchedules = coreReads.schedules,
                    selectedChildGeofences = coreReads.geofences,
                    selectedChildSosEvents = coreReads.sosEvents,
                )
            }
        }

        if (showUsageLoading) {
            _state.update { state ->
                if (state.selectedChild?.id == child.id) {
                    state.copy(parentUsageLoading = false)
                } else {
                    state
                }
            }
        }

        _state.update {
            if (it.selectedChild?.id != child.id) {
                it
            } else {
                it.copy(
                    childUsage = usage,
                    parentDashboardStale = usageError != null || locationError != null || aiDataError != null,
                    parentUsageLoading = false,
                    childLocation = location,
                    locationHistory = locationHistory,
                    locationHistoryPausedByConsent = locationHistoryPausedByConsent,
                    sosPinStatus = sosPinStatus,
                    policies = coreReads.policies,
                    childApps = coreReads.childApps,
                    usagePausedByConsent = usagePausedByConsent,
                    locationPausedByConsent = locationPausedByConsent,
                    parentHabitInsight = parentHabitInsight,
                    parentDigitalBiomarkers = parentDigitalBiomarkers,
                    parentAiRecommendations = parentAiRecommendations,
                    parentAiDisabled = parentAiDisabled,
                    flaggedNotifications = flaggedNotifications,
                    parentHabitPausedByConsent = parentHabitPausedByConsent,
                    flaggedNotificationsPausedByConsent = flaggedNotificationsPausedByConsent,
                    selectedChildGeofences = coreReads.geofences,
                    selectedChildSosEvents = coreReads.sosEvents,
                    parentFocusSummary = parentFocusSummary,
                    contractRules = parentContractRules,
                    weeklyGoals = parentWeeklyGoals,
                    parentAutonomyScore = parentAutonomyScore,
                    parentAutonomyPausedByConsent = parentAutonomyPausedByConsent,
                    parentPaymentSummary = parentPaymentSummary,
                    parentHabitForecast = parentHabitForecast,
                    setupLockEnabled = parentSetupLockEnabled,
                    parentChildConsents = parentChildConsents,
                    message = if (preserveMessage) it.message else null,
                )
            }
        }
        persistParentDashboardSnapshot()

        usageError?.let { throw it }
        locationError?.let { throw it }
        aiDataError?.let { throw it }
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
                _state.update {
                    it.copy(
                        busy = false,
                        sosTriggerState = if (it.sosTriggerState == SosTriggerState.SENDING) {
                            SosTriggerState.FAILED
                        } else {
                            it.sosTriggerState
                        },
                    )
                }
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

internal fun clampUsageWeekOffset(currentOffset: Int, delta: Int): Int =
    (currentOffset + delta).coerceIn(0, 12)

fun ConsentType.apiValue(): String = when (this) {
    ConsentType.USAGE_SUMMARY -> "usage_summary"
    ConsentType.FLAGGED_SEARCHES -> "flagged_searches"
    ConsentType.LIVE_LOCATION -> "live_location"
    ConsentType.LOCATION_HISTORY -> "location_history"
    ConsentType.NOTIFICATIONS -> "notifications"
    ConsentType.NOTIFICATION_CONTENT -> "notification_content"
}

fun ConsentType.displayName(): String = when (this) {
    ConsentType.USAGE_SUMMARY -> "Usage details"
    ConsentType.FLAGGED_SEARCHES -> "Flagged content"
    ConsentType.LIVE_LOCATION -> "Live location"
    ConsentType.LOCATION_HISTORY -> "Location history"
    ConsentType.NOTIFICATIONS -> "Notification content"
    ConsentType.NOTIFICATION_CONTENT -> "Notification preview safety checks"
}

fun ConsentPermissionDto?.isGranted(): Boolean = this?.status == ConsentStatus.GRANTED

internal fun replaceConsentStatus(
    consents: List<ConsentPermissionDto>,
    permission: ConsentType,
    status: ConsentStatus,
): List<ConsentPermissionDto> {
    var replaced = false
    val next = consents.map { dto ->
        if (dto.permission_type == permission) {
            replaced = true
            dto.copy(status = status)
        } else {
            dto
        }
    }
    return if (replaced) {
        next
    } else {
        next + ConsentPermissionDto(
            permission_type = permission,
            status = status,
            updated_at = "",
        )
    }
}

internal fun upsertConsentDto(
    consents: List<ConsentPermissionDto>,
    saved: ConsentPermissionDto,
): List<ConsentPermissionDto> {
    var replaced = false
    val next = consents.map { dto ->
        if (dto.permission_type == saved.permission_type) {
            replaced = true
            saved
        } else {
            dto
        }
    }
    return if (replaced) next else next + saved
}
