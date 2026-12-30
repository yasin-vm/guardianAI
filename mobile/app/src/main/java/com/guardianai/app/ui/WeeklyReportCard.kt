package com.guardianai.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.guardianai.app.GuardianApplication
import com.guardianai.app.ui.theme.GuardianCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import retrofit2.HttpException

internal data class WeeklyReportPreviewRow(
    val section: String,
    val metric: String,
    val value: String,
)

internal fun parseWeeklyReportCsv(csv: String): List<WeeklyReportPreviewRow> {
    val records = mutableListOf<List<String>>()
    val record = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var index = 0
    while (index < csv.length) {
        val char = csv[index]
        if (quoted) {
            if (char == '"' && csv.getOrNull(index + 1) == '"') {
                field.append('"')
                index++
            } else if (char == '"') {
                quoted = false
            } else {
                field.append(char)
            }
        } else {
            when (char) {
                '"' -> quoted = true
                ',' -> {
                    record += field.toString()
                    field.clear()
                }
                '\n' -> {
                    record += field.toString().removeSuffix("\r")
                    if (record.any(String::isNotEmpty)) records += record.toList()
                    record.clear()
                    field.clear()
                }
                else -> field.append(char)
            }
        }
        index++
    }
    record += field.toString().removeSuffix("\r")
    if (record.any(String::isNotEmpty)) records += record.toList()
    return records.drop(1).mapNotNull { columns ->
        if (columns.size < 3) null else WeeklyReportPreviewRow(
            section = columns[0],
            metric = columns[1],
            value = columns[2],
        )
    }
}

@Composable
fun WeeklyReportCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloadingFormat by remember { mutableStateOf<String?>(null) }
    var previewRows by remember(child.id) {
        mutableStateOf<List<WeeklyReportPreviewRow>?>(null)
    }
    var previewLoading by remember(child.id) { mutableStateOf(true) }
    var previewError by remember(child.id) { mutableStateOf<String?>(null) }
    val reportTzOffsetMins =
        TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000

    LaunchedEffect(child.id) {
        previewLoading = true
        previewError = null
        try {
            val csv = withContext(Dispatchers.IO) {
                val app = context.applicationContext as GuardianApplication
                app.container.api.downloadWeeklyReport(
                    childUserId = child.id,
                    format = "csv",
                    tzOffsetMins = reportTzOffsetMins,
                ).use { it.string() }
            }
            previewRows = parseWeeklyReportCsv(csv)
        } catch (_: IOException) {
            previewError = "Report preview is unavailable. You can still try exporting it."
        } catch (_: HttpException) {
            previewError = "Report preview is unavailable. You can still try exporting it."
        } finally {
            previewLoading = false
        }
    }

    fun exportReport(format: String) {
        if (downloadingFormat != null) return
        downloadingFormat = format
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = context.applicationContext as GuardianApplication
                    val body = app.container.api.downloadWeeklyReport(
                        childUserId = child.id,
                        format = format,
                        tzOffsetMins = reportTzOffsetMins,
                    )
                    val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
                    val outFile = File(reportsDir, "guardianai-weekly-report.$format")
                    body.byteStream().use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        outFile,
                    )
                    val mime = if (format == "pdf") "application/pdf" else "text/csv"
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        Intent.createChooser(shareIntent, "Share weekly report")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            downloadingFormat = null
            result.onFailure {
                viewModel.showMessage("Could not download weekly report. Please try again.")
            }
        }
    }

    GuardianCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Weekly Wellbeing Report", style = MaterialTheme.typography.titleMedium)
            Text(
                "For ${weeklyReportPeriodLabel()} · ${child.name}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            when {
                previewLoading -> Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        "Preparing the 7-day report preview...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                previewError != null -> Text(
                    previewError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                previewRows != null -> WeeklyReportPreview(rows = previewRows.orEmpty())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { exportReport("pdf") },
                    enabled = downloadingFormat == null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (downloadingFormat == "pdf") "Saving..." else "Download PDF")
                }
                OutlinedButton(
                    onClick = { exportReport("csv") },
                    enabled = downloadingFormat == null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (downloadingFormat == "csv") "Saving..." else "Export CSV")
                }
            }
        }
    }
}

@Composable
private fun WeeklyReportPreview(rows: List<WeeklyReportPreviewRow>) {
    val total = rows.firstOrNull {
        it.section == "Usage" && it.metric == "Total screen time (7d)"
    }
    val focusScore = rows.firstOrNull {
        it.section == "Usage" && it.metric == "Focus score"
    }
    val balanceRows = rows.filter {
        it.section == "Usage" && it.metric in setOf("Study time", "Entertainment time", "Other time")
    }
    val topApps = rows.filter { it.section == "Top apps" }
    val highlights = rows.firstOrNull {
        it.section == "Summary" && it.metric == "AI Executive Summary"
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ReportMetric(
                title = "Screen time · 7 days",
                value = total?.value
                    ?: rows.firstOrNull { it.metric == "Screen time summary" }?.value
                    ?: "Not available",
                modifier = Modifier.weight(1f),
            )
            ReportMetric(
                title = "Focus / balance",
                value = focusScore?.value ?: "Not available",
                modifier = Modifier.weight(1f),
            )
        }
        if (balanceRows.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Screen-time balance",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                balanceRows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(row.metric.removeSuffix(" time"), style = MaterialTheme.typography.bodySmall)
                        Text(row.value, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (topApps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Top apps · 7 days", style = MaterialTheme.typography.labelLarge)
                topApps.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(row.metric, style = MaterialTheme.typography.bodySmall)
                        Text(row.value, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        highlights?.let {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Highlights & next steps",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(it.value, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ReportMetric(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
}

private fun weeklyReportPeriodLabel(): String {
    val end = LocalDate.now()
    val format = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
    return "${end.minusDays(6).format(format)} – ${end.format(format)}"
}
