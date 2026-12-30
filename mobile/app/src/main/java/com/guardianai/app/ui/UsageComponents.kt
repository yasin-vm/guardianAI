package com.guardianai.app.ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import com.guardianai.app.data.AppUsageDayDto
import com.guardianai.app.data.AppUsageHistoryDto
import com.guardianai.app.data.UsageEntryDto
import com.guardianai.app.ui.theme.GuardianCard
import com.guardianai.app.ui.theme.GuardianPalette
import com.guardianai.app.ui.theme.StatusPill
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.roundToInt

fun formatMinutes(minutes: Int): String {
    val safeMinutes = minutes.coerceAtLeast(0)
    val hours = safeMinutes / 60
    val remainder = safeMinutes % 60
    return if (hours > 0) "${hours}h ${remainder}m" else "${remainder}m"
}

fun formatAppDuration(minutes: Int, launchCount: Int?): String =
    if (minutes == 0 && (launchCount ?: 0) > 0) "<1m" else formatMinutes(minutes)

fun formatClockTime12h(hhmm: String): String =
    try {
        LocalTime.parse(hhmm, DateTimeFormatter.ofPattern("HH:mm"))
            .format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
    } catch (_: DateTimeParseException) {
        hhmm
    }

fun studyDayModeLabel(dayMode: String): String = when (dayMode) {
    "weekend_light" -> "Weekend light"
    "rest_tonight" -> "Rest tonight"
    else -> "After school"
}

fun formatOpens(opens: Int?): String = when (opens) {
    null -> "— opens"
    1 -> "1 open"
    else -> "$opens opens"
}

fun friendlyAppLabel(packageName: String, appName: String): String =
    when (packageName) {
        "com.android.incallui" -> "Phone Calls"
        "com.android.dialer", "com.google.android.dialer" -> "Phone"
        "com.android.settings" -> "Settings"
        "com.android.camera", "com.android.camera2" -> "Camera"
        else -> appName
    }

internal fun usageWeekHasActivity(days: List<AppUsageDayDto>): Boolean =
    days.any { it.duration_mins > 0 }

internal fun appUsageEntriesToShow(
    entries: List<UsageEntryDto>,
    showAll: Boolean,
): List<UsageEntryDto> =
    if (showAll) entries else entries.filter { it.duration_mins > 1 }

internal fun formatUsageWeekLabel(
    weekStart: String?,
    weekEnd: String?,
    weekOffset: Int,
): String {
    if (weekOffset <= 0) return "This week"
    if (weekOffset == 1) return "Last week"
    val start = weekStart?.toLocalDateOrNull()
        ?: LocalDate.now().with(DayOfWeek.MONDAY).minusWeeks(weekOffset.toLong())
    val end = weekEnd?.toLocalDateOrNull() ?: start.plusDays(6)
    val formatter = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
    return "${start.format(formatter)} – ${end.format(formatter)}"
}

private fun String.toLocalDateOrNull(): LocalDate? =
    try {
        LocalDate.parse(this)
    } catch (_: DateTimeParseException) {
        null
    }

@Composable
fun UsageHeroCard(
    eyebrow: String,
    totalMinutes: Int,
    statusLabel: String,
    sharingEnabled: Boolean,
    unlockCount: Int?,
    averageUnlocks14d: Double?,
    checkinSignal: String?,
) {
    val numericHeadline = MaterialTheme.typography.headlineLarge.copy(
        fontFeatureSettings = "tnum",
    )
    val numericSmall = MaterialTheme.typography.titleSmall.copy(
        fontFeatureSettings = "tnum",
    )
    GuardianCard(tonal = false, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                eyebrow,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        formatMinutes(totalMinutes),
                        style = numericHeadline,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Total app time",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(label = statusLabel, active = sharingEnabled)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Unlocks today",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        unlockCount?.toString() ?: "—",
                        style = numericSmall,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (averageUnlocks14d != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "14-day avg",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "avg ${averageUnlocks14d.roundToInt()}",
                            style = numericSmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            if (checkinSignal == "frequent") {
                StatusPill(
                    label = "Frequent check-ins",
                    active = false,
                    modifier = Modifier.align(Alignment.Start),
                )
            }
        }
    }
}

@Composable
fun UsageLoadingCard(label: String) {
    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val appIconBitmapCache =
    object : LinkedHashMap<String, ImageBitmap>(100, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, ImageBitmap>?,
        ): Boolean = size > 100
    }

@Composable
fun AppIconAvatar(
    packageName: String,
    appName: String,
    category: String = "other",
    size: androidx.compose.ui.unit.Dp = 36.dp,
) {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val iconSizePx = with(density) { size.roundToPx() }
    val cachedIcon = remember(packageName) {
        synchronized(appIconBitmapCache) { appIconBitmapCache[packageName] }
    }
    val appIcon by produceState(
        initialValue = cachedIcon,
        packageName,
        iconSizePx,
        context,
    ) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                synchronized(appIconBitmapCache) { appIconBitmapCache[packageName] }
                    ?: try {
                        val icon = context.packageManager.getApplicationIcon(packageName)
                        val bitmap = icon.toBitmap(
                            width = iconSizePx,
                            height = iconSizePx,
                            config = Bitmap.Config.ARGB_8888,
                        ).asImageBitmap()
                        synchronized(appIconBitmapCache) {
                            appIconBitmapCache[packageName] = bitmap
                        }
                        bitmap
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    }
            }
        }
    }

    val fallbackTones = listOf(
        GuardianPalette.Teal,
        GuardianPalette.Indigo,
        GuardianPalette.Primary,
    )
    val fallbackTone = fallbackTones[Math.floorMod(packageName.hashCode(), fallbackTones.size)]
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(11.dp))
            .background(fallbackTone.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        appIcon?.let { icon ->
            Image(
                bitmap = icon,
                contentDescription = "$appName app icon",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } ?: run {
            Icon(
                imageVector = fallbackAppIcon(packageName, appName, category),
                contentDescription = "$appName app icon",
                tint = fallbackTone,
            )
        }
    }
}

private fun fallbackAppIcon(
    packageName: String,
    appName: String,
    category: String,
): ImageVector {
    val identity = "$packageName $appName".lowercase(Locale.ROOT)
    return when {
        category.equals("game", ignoreCase = true) ||
            "game" in identity -> Icons.Default.SportsEsports
        category.equals("browser", ignoreCase = true) ||
            listOf("chrome", "firefox", "edge", "brave", "browser", "opera")
                .any(identity::contains) -> Icons.Default.Language
        category.equals("social", ignoreCase = true) ||
            listOf("whatsapp", "instagram", "telegram", "facebook", "snapchat", "tiktok")
                .any(identity::contains) -> Icons.Default.People
        category.equals("productivity", ignoreCase = true) ||
            category.equals("study", ignoreCase = true) -> Icons.Default.School
        "phone" in identity || "dialer" in identity || "incallui" in identity ->
            Icons.Default.PhoneAndroid
        else -> Icons.Default.WorkOutline
    }
}

@Composable
fun AppActivityRowCard(
    packageName: String,
    appName: String,
    category: String,
    minutes: Int,
    launchCount: Int?,
    peakMinutes: Int,
    onClick: () -> Unit,
) {
    val displayAppName = friendlyAppLabel(packageName, appName)
    val categoryColor = when (category.lowercase(Locale.ROOT)) {
        "study" -> GuardianPalette.Teal
        "entertainment", "video" -> GuardianPalette.Indigo
        "social" -> Color(0xFF0284C7)
        "game" -> Color(0xFFD97706)
        else -> Color(0xFF64748B)
    }
    val targetProgress = (minutes.toFloat() / peakMinutes.coerceAtLeast(1))
        .coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "app_usage_progress",
    )
    GuardianCard(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconAvatar(
                    packageName = packageName,
                    appName = displayAppName,
                    category = category,
                    size = 40.dp,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            displayAppName,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            formatAppDuration(minutes, launchCount),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                        Icon(
                            Icons.Default.ChevronRight,
                            contentDescription = "View app usage history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        "${category.replaceFirstChar { it.uppercase() }} · ${formatOpens(launchCount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = categoryColor,
                        trackColor = Color(0xFFE2E8F0),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AppUsageDetailSheet(
    detail: AppUsageDetailState,
    onDismiss: () -> Unit,
    onShiftWeek: (Int) -> Unit,
    onRetry: () -> Unit,
    onSetRuleClick: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        detail.appName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        detail.category.replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close app history")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { onShiftWeek(1) },
                    enabled = !detail.loading &&
                        (detail.history?.has_older_data == true || detail.weekOffset < 12),
                ) {
                    Text("‹ Previous week")
                }
                Text(
                    formatUsageWeekLabel(
                        detail.history?.week_start,
                        detail.history?.week_end,
                        detail.weekOffset,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                TextButton(
                    onClick = { onShiftWeek(-1) },
                    enabled = !detail.loading && detail.weekOffset > 0,
                ) {
                    Text("Next week ›")
                }
            }

            when {
                detail.loading -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("Loading app history…")
                    }
                }
                detail.error != null -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            detail.error,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onRetry) { Text("Retry") }
                    }
                }
                detail.history != null -> {
                    AppUsageHistoryContent(detail.history)
                }
            }

            if (onSetRuleClick != null) {
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onSetRuleClick,
                ) {
                    Text("Set rule for this app")
                }
            }
        }
    }
}

@Composable
private fun AppUsageHistoryContent(history: AppUsageHistoryDto) {
    val activeDays = usageWeekHasActivity(history.days)
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!activeDays) {
            Text(
                "No activity recorded this week",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        WeeklyUsageChart(history.days)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UsageHistoryStat(
                modifier = Modifier.weight(1f),
                label = "Today",
                value = formatMinutes(history.today_mins),
            )
            UsageHistoryStat(
                modifier = Modifier.weight(1f),
                label = "Opens today",
                value = history.today_launch_count?.let(::formatOpens) ?: "—",
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            UsageHistoryStat(
                modifier = Modifier.weight(1f),
                label = "Avg session",
                value = history.avg_session_mins?.roundToInt()?.let(::formatMinutes) ?: "—",
            )
            UsageHistoryStat(
                modifier = Modifier.weight(1f),
                label = "14-day avg",
                value = formatMinutes(history.avg_daily_mins_14d.roundToInt()),
                supporting = history.peak_day_date?.let {
                    "Peak ${it.toLocalDateOrNull()?.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())) ?: it}: " +
                        formatMinutes(history.peak_day_mins)
                },
            )
        }
    }
}

@Composable
private fun UsageHistoryStat(
    modifier: Modifier,
    label: String,
    value: String,
    supporting: String? = null,
) {
    GuardianCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            supporting?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WeeklyUsageChart(days: List<AppUsageDayDto>) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val maxMinutes = days.maxOfOrNull { it.duration_mins }?.coerceAtLeast(1) ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            days.forEach { day ->
                Text(
                    if (day.duration_mins > 0) formatMinutes(day.duration_mins) else "",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp),
        ) {
            if (days.isNotEmpty()) {
                val slotWidth = size.width / days.size
                val barWidth = slotWidth * 0.48f
                val maxHeight = size.height - 4.dp.toPx()
                days.forEachIndexed { index, day ->
                    val barHeight = if (day.duration_mins > 0) {
                        (day.duration_mins.toFloat() / maxMinutes * maxHeight)
                            .coerceAtLeast(4.dp.toPx())
                    } else {
                        2.dp.toPx()
                    }
                    drawRoundRect(
                        color = if (day.is_today) primary else secondary,
                        topLeft = Offset(
                            x = index * slotWidth + (slotWidth - barWidth) / 2f,
                            y = size.height - barHeight,
                        ),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f),
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            days.forEach { day ->
                Text(
                    day.label,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (day.is_today) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (day.is_today) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}
