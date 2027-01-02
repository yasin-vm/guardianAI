package com.guardianai.app.network

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.guardianai.app.BuildConfig
import com.guardianai.app.data.AuditEntryDto
import com.guardianai.app.data.AlertDto
import com.guardianai.app.data.MarkAllReadResponse
import com.guardianai.app.data.AppPolicyDto
import com.guardianai.app.data.AuthResponse
import com.guardianai.app.data.ConsentPermissionDto
import com.guardianai.app.data.ConsentUpdateRequest
import com.guardianai.app.data.FamilyDetailsDto
import com.guardianai.app.data.ExtraTimeRequest
import com.guardianai.app.data.ExtraTimeRequestResponse
import com.guardianai.app.data.FcmTokenRequest
import com.guardianai.app.data.AgeGroupUpdateRequest
import com.guardianai.app.data.ChildAgeGroupRead
import com.guardianai.app.data.InstantLockRead
import com.guardianai.app.data.ChildRequestDto
import com.guardianai.app.data.RequestResolveWrite
import com.guardianai.app.data.ScheduleDto
import com.guardianai.app.data.ScheduleWriteRequest
import com.guardianai.app.data.ScheduleEnabledUpdate
import com.guardianai.app.data.InstantLockUpdateRequest
import com.guardianai.app.data.InstalledAppsSyncRequest
import com.guardianai.app.data.InstalledAppsSyncResponse
import com.guardianai.app.data.LocationUpdateRequest
import com.guardianai.app.data.LocationUpdateResponse
import com.guardianai.app.data.LocationHistoryResponseDto
import com.guardianai.app.data.SosPinStatusDto
import com.guardianai.app.data.SosPinSetRequest
import com.guardianai.app.data.SosResolveRequest
import com.guardianai.app.data.LiveLocationDto
import com.guardianai.app.data.ChildMapDto
import com.guardianai.app.data.ParentLocationDto
import com.guardianai.app.data.ParentLocationReportRequest
import com.guardianai.app.data.ParentLocationSharingDto
import com.guardianai.app.data.GeofenceDto
import com.guardianai.app.data.GeofenceWrite
import com.guardianai.app.data.GeofenceUpdate
import com.guardianai.app.data.SosEventDto
import com.guardianai.app.data.SosEventWrite
import com.guardianai.app.data.LoginRequest
import com.guardianai.app.data.PairDeviceRequest
import com.guardianai.app.data.PairDeviceResponse
import com.guardianai.app.data.PairingCodeDto
import com.guardianai.app.data.PoliciesMyResponse
import com.guardianai.app.data.PaymentAttemptRequest
import com.guardianai.app.data.PaymentAttemptResponseDto
import com.guardianai.app.data.PaymentDecisionRequest
import com.guardianai.app.data.PaymentEventDto
import com.guardianai.app.data.PaymentRuleUpdateRequest
import com.guardianai.app.data.PaymentSpendRequest
import com.guardianai.app.data.PaymentSpendResponseDto
import com.guardianai.app.data.PaymentSummaryDto
import com.guardianai.app.data.SearchScreenRequest
import com.guardianai.app.data.SearchScreenResponse
import com.guardianai.app.data.ParentAiAskRequest
import com.guardianai.app.data.ParentAiAskResponse
import com.guardianai.app.data.HabitForecastDto
import com.guardianai.app.data.ParentInstalledAppDto
import com.guardianai.app.data.RefreshRequest
import com.guardianai.app.data.RegisterRequest
import com.guardianai.app.data.TokenStore
import com.guardianai.app.data.PolicyWriteRequest
import com.guardianai.app.data.UsageSummaryDto
import com.guardianai.app.data.AppUsageHistoryDto
import com.guardianai.app.data.DailyStatsWeekDto
import com.guardianai.app.data.UsageSyncRequest
import com.guardianai.app.data.UsageSyncResponse
import com.guardianai.app.data.ChildHabitInsightDto
import com.guardianai.app.data.ParentHabitInsightDto
import com.guardianai.app.data.DigitalBiomarkersDto
import com.guardianai.app.data.GlassboxRequestDto
import com.guardianai.app.data.StudyPlanDto
import com.guardianai.app.data.StudyChatRequest
import com.guardianai.app.data.StudyChatResponse
import com.guardianai.app.data.StudyBuddyImageRequest
import com.guardianai.app.data.StudyBuddyImageResponse
import com.guardianai.app.data.AiRecommendationDto
import com.guardianai.app.data.NotificationScreenRequest
import com.guardianai.app.data.NotificationScreenResponse
import com.guardianai.app.data.FlaggedNotificationDto
import com.guardianai.app.data.WatchdogReportRequest
import com.guardianai.app.data.FocusRewardsSummaryDto
import com.guardianai.app.data.FocusSessionDto
import com.guardianai.app.data.FocusSessionStartRequest
import com.guardianai.app.data.RewardCreateRequest
import com.guardianai.app.data.RewardDto
import com.guardianai.app.data.ContractRuleDto
import com.guardianai.app.data.ContractRuleCreateRequest
import com.guardianai.app.data.ContractRuleUpdateRequest
import com.guardianai.app.data.ContractAcknowledgeRequest
import com.guardianai.app.data.WeeklyGoalDto
import com.guardianai.app.data.WeeklyGoalCreateRequest
import com.guardianai.app.data.DeleteDataRequest
import com.guardianai.app.data.DeleteDataResponseDto
import com.guardianai.app.data.AutonomyScoreDto
import com.guardianai.app.data.SetupLockDto
import com.guardianai.app.data.SetupLockUpdateRequest
import com.guardianai.app.data.TamperAlertRequest
import com.guardianai.app.data.TamperAlertResponseDto
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Route
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PATCH
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import okhttp3.ResponseBody

interface ApiService {
    @POST("auth/login")
    suspend fun login(@Body request: LoginRequest): AuthResponse

    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequest): AuthResponse

    @POST("family/pair")
    suspend fun pairDevice(@Body request: PairDeviceRequest): PairDeviceResponse

    @POST("family/pairing-code")
    suspend fun generatePairingCode(): PairingCodeDto

    @GET("family")
    suspend fun getFamily(): FamilyDetailsDto

    @GET("consent")
    suspend fun getConsents(): List<ConsentPermissionDto>

    @GET("consent/children/{childUserId}")
    suspend fun getChildConsents(
        @Path("childUserId") childUserId: Int,
    ): List<ConsentPermissionDto>

    @PUT("consent/{permission}")
    suspend fun updateConsent(
        @Path("permission") permission: String,
        @Body request: ConsentUpdateRequest,
    ): ConsentPermissionDto

    @GET("consent/audit-log")
    suspend fun getAuditLog(): List<AuditEntryDto>

    @GET("usage/{childUserId}")
    suspend fun getUsage(
        @Path("childUserId") childUserId: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): UsageSummaryDto

    @GET("usage/my/apps/{packageName}/history")
    suspend fun getMyAppUsageHistory(
        @Path("packageName") packageName: String,
        @Query("week_offset") weekOffset: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): AppUsageHistoryDto

    @GET("usage/my/daily-stats")
    suspend fun getMyDailyStats(
        @Query("week_offset") weekOffset: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): DailyStatsWeekDto

    @GET("usage/{childUserId}/apps/{packageName}/history")
    suspend fun getChildAppUsageHistory(
        @Path("childUserId") childUserId: Int,
        @Path("packageName") packageName: String,
        @Query("week_offset") weekOffset: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): AppUsageHistoryDto

    @GET("usage/{childUserId}/daily-stats")
    suspend fun getChildDailyStats(
        @Path("childUserId") childUserId: Int,
        @Query("week_offset") weekOffset: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): DailyStatsWeekDto

    @GET("ai/habits/my")
    suspend fun getMyHabitInsight(
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): ChildHabitInsightDto

    @GET("ai/habits/{childUserId}")
    suspend fun getChildHabitInsight(
        @Path("childUserId") childUserId: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): ParentHabitInsightDto

    @GET("ai/biomarkers/my")
    suspend fun getMyDigitalBiomarkers(
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): DigitalBiomarkersDto

    @GET("ai/biomarkers/{childUserId}")
    suspend fun getChildDigitalBiomarkers(
        @Path("childUserId") childUserId: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): DigitalBiomarkersDto

    @GET("ai/glassbox/my")
    suspend fun getMyGlassboxRequests(): List<GlassboxRequestDto>

    @GET("ai/study-plan/my")
    suspend fun getMyStudyPlan(
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): StudyPlanDto

    @POST("ai/study-chat/my")
    suspend fun sendStudyChat(
        @Body request: StudyChatRequest,
    ): StudyChatResponse

    @POST("ai/study-buddy/image")
    suspend fun sendStudyBuddyImage(
        @Body request: StudyBuddyImageRequest,
    ): StudyBuddyImageResponse

    @GET("ai/recommendations/{childUserId}")
    suspend fun getChildAiRecommendations(
        @Path("childUserId") childUserId: Int,
    ): List<AiRecommendationDto>

    @POST("ai/notifications/screen")
    suspend fun screenNotification(
        @Body request: NotificationScreenRequest,
    ): NotificationScreenResponse

    @GET("ai/flagged/{childUserId}")
    suspend fun getFlaggedNotifications(
        @Path("childUserId") childUserId: Int,
    ): List<FlaggedNotificationDto>

    @GET("location/{childUserId}/live")
    suspend fun getLiveLocation(@Path("childUserId") childUserId: Int): LiveLocationDto

    @GET("location/{childUserId}/map")
    suspend fun getChildMap(@Path("childUserId") childUserId: Int): ChildMapDto

    @GET("location/parent/sharing")
    suspend fun getParentLocationSharing(): ParentLocationSharingDto

    @PUT("location/parent/sharing")
    suspend fun setParentLocationSharing(
        @Body request: ParentLocationSharingDto,
    ): ParentLocationSharingDto

    @POST("location/parent/report")
    suspend fun reportParentLocation(
        @Body request: ParentLocationReportRequest,
    ): ParentLocationDto

    @POST("usage/sync")
    suspend fun syncUsage(@Body request: UsageSyncRequest): UsageSyncResponse

    @POST("location/update")
    suspend fun updateLocation(@Body request: LocationUpdateRequest): LocationUpdateResponse

    @GET("location/{childUserId}/history")
    suspend fun getLocationHistory(
        @Path("childUserId") childUserId: Int,
    ): LocationHistoryResponseDto

    @POST("location/sos")
    suspend fun triggerSos(@Body request: SosEventWrite): SosEventDto

    @GET("location/sos/{childUserId}")
    suspend fun getChildSosEvents(
        @Path("childUserId") childUserId: Int,
    ): List<SosEventDto>

    @POST("location/sos/{sosId}/resolve")
    suspend fun resolveSos(
        @Path("sosId") sosId: Int,
        @Body request: SosResolveRequest = SosResolveRequest(pin = null),
    ): SosEventDto

    @GET("location/sos/pin/status")
    suspend fun getSosPinStatus(): SosPinStatusDto

    @PUT("location/sos/pin")
    suspend fun setSosPin(@Body request: SosPinSetRequest): SosPinStatusDto

    @POST("location/geofences/{childUserId}")
    suspend fun createGeofence(
        @Path("childUserId") childUserId: Int,
        @Body request: GeofenceWrite,
    ): GeofenceDto

    @PATCH("location/geofences/{geofenceId}")
    suspend fun updateGeofence(
        @Path("geofenceId") geofenceId: Int,
        @Body request: GeofenceUpdate,
    ): GeofenceDto

    @GET("location/geofences/{childUserId}")
    suspend fun getChildGeofences(
        @Path("childUserId") childUserId: Int,
    ): List<GeofenceDto>

    @DELETE("location/geofences/{geofenceId}")
    suspend fun deleteGeofence(@Path("geofenceId") geofenceId: Int)

    @POST("ai/flagged/{alertId}/ack")
    suspend fun acknowledgeFlaggedNotification(
        @Path("alertId") alertId: Int,
    ): FlaggedNotificationDto

    @GET("policies/my")
    suspend fun getMyPolicies(): PoliciesMyResponse

    @POST("requests/extra-time")
    suspend fun requestExtraTime(
        @Body request: ExtraTimeRequest,
    ): ExtraTimeRequestResponse

    @GET("requests/my")
    suspend fun getMyRequests(): List<ChildRequestDto>

    @POST("devices/fcm-token")
    suspend fun registerFcmToken(@Body request: FcmTokenRequest): Map<String, Boolean>

    @PATCH("family/child/{childUserId}/age-group")
    suspend fun updateChildAgeGroup(
        @Path("childUserId") childUserId: Int,
        @Body request: AgeGroupUpdateRequest,
    ): ChildAgeGroupRead

    @POST("policies/instant-lock/{childUserId}")
    suspend fun updateChildInstantLock(
        @Path("childUserId") childUserId: Int,
        @Body request: InstantLockUpdateRequest,
    ): InstantLockRead

    @GET("requests/{childUserId}")
    suspend fun getChildRequests(@Path("childUserId") childUserId: Int): List<ChildRequestDto>

    @POST("requests/{requestId}/resolve")
    suspend fun resolveRequest(@Path("requestId") requestId: Int, @Body request: RequestResolveWrite): ChildRequestDto

    @GET("policies/schedules/{childUserId}")
    suspend fun getSchedules(@Path("childUserId") childUserId: Int): List<ScheduleDto>

    @POST("policies/schedules/{childUserId}")
    suspend fun createSchedule(@Path("childUserId") childUserId: Int, @Body request: ScheduleWriteRequest): ScheduleDto

    @PUT("policies/schedules/{childUserId}/{scheduleId}")
    suspend fun updateSchedule(
        @Path("childUserId") childUserId: Int,
        @Path("scheduleId") scheduleId: Int,
        @Body request: ScheduleWriteRequest,
    ): ScheduleDto

    @DELETE("policies/schedules/{childUserId}/{scheduleId}")
    suspend fun deleteSchedule(@Path("childUserId") childUserId: Int, @Path("scheduleId") scheduleId: Int)

    @POST("policies/schedules/{childUserId}/{scheduleId}/toggle")
    suspend fun toggleSchedule(@Path("childUserId") childUserId: Int, @Path("scheduleId") scheduleId: Int, @Body request: ScheduleEnabledUpdate): ScheduleDto

    @PUT("policies/my/installed-apps")
    suspend fun syncInstalledApps(
        @Body request: InstalledAppsSyncRequest,
    ): InstalledAppsSyncResponse

    @GET("policies/{childUserId}/apps")
    suspend fun getChildApps(
        @Path("childUserId") childUserId: Int,
    ): List<ParentInstalledAppDto>

    @GET("policies/{childUserId}")
    suspend fun getChildPolicies(@Path("childUserId") childUserId: Int): List<AppPolicyDto>

    @DELETE("policies/{childUserId}/all")
    suspend fun clearChildRules(@Path("childUserId") childUserId: Int)

    @PUT("policies/{childUserId}")
    suspend fun upsertPolicy(
        @Path("childUserId") childUserId: Int,
        @Body request: PolicyWriteRequest,
    ): AppPolicyDto?

    @DELETE("policies/{childUserId}/{packageName}")
    suspend fun deletePolicy(
        @Path("childUserId") childUserId: Int,
        @Path("packageName") packageName: String,
    )

    @POST("alerts/watchdog")
    suspend fun reportWatchdog(@Body request: WatchdogReportRequest): AlertDto

    @GET("alerts")
    suspend fun getAlerts(): List<AlertDto>

    @POST("alerts/mark-all-read")
    suspend fun markAllAlertsRead(): MarkAllReadResponse

    @POST("alerts/{alertId}/read")
    suspend fun markAlertRead(@Path("alertId") alertId: Int): AlertDto

    @POST("wellbeing/focus/start")
    suspend fun startFocusSession(
        @Body request: FocusSessionStartRequest,
    ): FocusSessionDto

    @POST("wellbeing/focus/{sessionId}/complete")
    suspend fun completeFocusSession(
        @Path("sessionId") sessionId: Int,
    ): FocusSessionDto

    @POST("wellbeing/focus/{sessionId}/cancel")
    suspend fun cancelFocusSession(
        @Path("sessionId") sessionId: Int,
    ): FocusSessionDto

    @GET("wellbeing/focus/my")
    suspend fun getMyFocusSummary(): FocusRewardsSummaryDto

    @GET("wellbeing/children/{childUserId}")
    suspend fun getChildFocusSummary(
        @Path("childUserId") childUserId: Int,
    ): FocusRewardsSummaryDto

    @POST("wellbeing/children/{childUserId}/rewards")
    suspend fun createChildReward(
        @Path("childUserId") childUserId: Int,
        @Body request: RewardCreateRequest,
    ): RewardDto

    @POST("wellbeing/rewards/{rewardId}/approve")
    suspend fun approveReward(
        @Path("rewardId") rewardId: Int,
    ): RewardDto

    @GET("wellbeing/contract")
    suspend fun getContractRules(): List<ContractRuleDto>

    @POST("wellbeing/contract")
    suspend fun createContractRule(
        @Body request: ContractRuleCreateRequest,
    ): ContractRuleDto

    @PATCH("wellbeing/contract/{ruleId}")
    suspend fun updateContractRule(
        @Path("ruleId") ruleId: Int,
        @Body request: ContractRuleUpdateRequest,
    ): ContractRuleDto

    @DELETE("wellbeing/contract/{ruleId}")
    suspend fun deleteContractRule(@Path("ruleId") ruleId: Int)

    @GET("wellbeing/contract/my")
    suspend fun getMyContractRules(): List<ContractRuleDto>

    @POST("wellbeing/contract/{ruleId}/acknowledge")
    suspend fun acknowledgeContractRule(
        @Path("ruleId") ruleId: Int,
        @Body request: ContractAcknowledgeRequest,
    ): ContractRuleDto

    @GET("wellbeing/goals/my")
    suspend fun getMyWeeklyGoals(): List<WeeklyGoalDto>

    @GET("wellbeing/children/{childUserId}/goals")
    suspend fun getChildWeeklyGoals(
        @Path("childUserId") childUserId: Int,
    ): List<WeeklyGoalDto>

    @POST("wellbeing/children/{childUserId}/goals")
    suspend fun saveChildWeeklyGoal(
        @Path("childUserId") childUserId: Int,
        @Body request: WeeklyGoalCreateRequest,
    ): WeeklyGoalDto

    @DELETE("wellbeing/goals/{goalId}")
    suspend fun deleteWeeklyGoal(@Path("goalId") goalId: Int)

    @GET("wellbeing/my/export")
    suspend fun exportMyData(): JsonObject

    @POST("wellbeing/my/data/delete")
    suspend fun deleteMyData(
        @Body request: DeleteDataRequest,
    ): DeleteDataResponseDto

    @GET("wellbeing/autonomy/my")
    suspend fun getMyAutonomyScore(): AutonomyScoreDto

    @GET("wellbeing/children/{childUserId}/autonomy")
    suspend fun getChildAutonomyScore(
        @Path("childUserId") childUserId: Int,
    ): AutonomyScoreDto

    @GET("setup-lock/my")
    suspend fun getMySetupLock(): SetupLockDto

    @GET("setup-lock/{childUserId}")
    suspend fun getChildSetupLock(
        @Path("childUserId") childUserId: Int,
    ): SetupLockDto

    @PUT("setup-lock/{childUserId}")
    suspend fun updateChildSetupLock(
        @Path("childUserId") childUserId: Int,
        @Body request: SetupLockUpdateRequest,
    ): SetupLockDto

    @POST("setup-lock/tamper-alert")
    suspend fun reportTamperAlert(
        @Body request: TamperAlertRequest,
    ): TamperAlertResponseDto

    @GET("payments/my")
    suspend fun getMyPaymentLimits(): PaymentSummaryDto

    @GET("payments/children/{childUserId}")
    suspend fun getChildPaymentLimits(
        @Path("childUserId") childUserId: Int,
    ): PaymentSummaryDto

    @PUT("payments/children/{childUserId}")
    suspend fun updateChildPaymentLimits(
        @Path("childUserId") childUserId: Int,
        @Body request: PaymentRuleUpdateRequest,
    ): PaymentSummaryDto

    @POST("payments/attempt")
    suspend fun reportPaymentAttempt(
        @Body request: PaymentAttemptRequest,
    ): PaymentAttemptResponseDto

    @POST("payments/spend")
    suspend fun logPaymentSpend(
        @Body request: PaymentSpendRequest,
    ): PaymentSpendResponseDto

    @POST("payments/events/{eventId}/decision")
    suspend fun decidePaymentEvent(
        @Path("eventId") eventId: Int,
        @Body request: PaymentDecisionRequest,
    ): PaymentEventDto

    @POST("ai/searches/screen")
    suspend fun screenSearchQuery(
        @Body request: SearchScreenRequest,
    ): SearchScreenResponse

    @POST("ai/parent/ask")
    suspend fun askParentAi(
        @Body request: ParentAiAskRequest,
    ): ParentAiAskResponse

    @GET("reports/children/{childUserId}/weekly")
    suspend fun downloadWeeklyReport(
        @Path("childUserId") childUserId: Int,
        @Query("format") format: String,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): ResponseBody

    @GET("ai/forecast/{childUserId}")
    suspend fun getChildHabitForecast(
        @Path("childUserId") childUserId: Int,
        @Query("tz_offset_mins") tzOffsetMins: Int,
    ): HabitForecastDto
}

class ApiClient(tokenStore: TokenStore) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = true
    }
    private val baseUrl = BuildConfig.API_BASE_URL.toHttpUrl()
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    private val refreshClient = OkHttpClient()
    private val authenticator = object : Authenticator {
        override fun authenticate(route: Route?, response: okhttp3.Response): Request? {
            if (responseCount(response) >= 2) return null
            synchronized(tokenStore) {
                val latestToken = tokenStore.accessToken()
                val failedToken = response.request.header("Authorization")
                    ?.removePrefix("Bearer ")
                if (latestToken != null && latestToken != failedToken) {
                    return response.request.newBuilder()
                        .header("Authorization", "Bearer $latestToken")
                        .build()
                }

                val refreshToken = tokenStore.refreshToken() ?: return null
                val refreshUrl = baseUrl.resolve("auth/refresh") ?: return null
                val refreshBody = json.encodeToString(
                    RefreshRequest.serializer(),
                    RefreshRequest(refreshToken),
                ).toRequestBody(mediaType)
                val refreshRequest = Request.Builder()
                    .url(refreshUrl)
                    .post(refreshBody)
                    .build()
                val refreshResponse = refreshClient.newCall(refreshRequest).execute()
                if (!refreshResponse.isSuccessful) {
                    if (refreshResponse.code == 401) tokenStore.clearSession()
                    refreshResponse.close()
                    return null
                }
                val responseBody = refreshResponse.body?.string()
                refreshResponse.close()
                if (responseBody.isNullOrBlank()) return null

                val authResponse = json.decodeFromString(
                    AuthResponse.serializer(),
                    responseBody,
                )
                tokenStore.saveRefreshedTokens(authResponse)
                return response.request.newBuilder()
                    .header("Authorization", "Bearer ${authResponse.access_token}")
                    .build()
            }
        }
    }

    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
            tokenStore.accessToken()?.let {
                request.header("Authorization", "Bearer $it")
            }
            chain.proceed(request.build())
        }
        .authenticator(authenticator)
        .build()

    val service: ApiService = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory(mediaType))
        .build()
        .create(ApiService::class.java)

    private fun responseCount(response: okhttp3.Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count += 1
            prior = prior.priorResponse
        }
        return count
    }
}

