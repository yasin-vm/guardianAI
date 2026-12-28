package com.guardianai.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.guardianai.app.GuardianApplication
import com.guardianai.app.ui.theme.GuardianCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.TimeZone

@Composable
fun WeeklyReportCard(
    state: GuardianUiState,
    viewModel: GuardianViewModel,
) {
    val child = state.selectedChild ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloadingFormat by remember { mutableStateOf<String?>(null) }

    fun exportReport(format: String) {
        if (downloadingFormat != null) return
        downloadingFormat = format
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = context.applicationContext as GuardianApplication
                    val tzOffsetMins = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
                    val body = app.container.api.downloadWeeklyReport(
                        childUserId = child.id,
                        format = format,
                        tzOffsetMins = tzOffsetMins,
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
                "Export a consent-aware 7-day summary with AI highlights.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                    Text(if (downloadingFormat == "csv") "Saving..." else "Download CSV")
                }
            }
        }
    }
}
