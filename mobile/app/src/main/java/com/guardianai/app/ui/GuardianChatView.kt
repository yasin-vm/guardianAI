package com.guardianai.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.guardianai.app.data.ParentProposedRuleDto

data class ChatUiMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val badge: String? = null,
    val rulePlanChildUserId: Int? = null,
    val proposedRules: List<ParentProposedRuleDto> = emptyList(),
    val rulePlanStatus: String? = null,
    val rulePlanError: String? = null,
)

internal fun cleanAssistantReplyMarkdown(text: String): String =
    text.lines()
        .joinToString("\n") { line ->
            line.replaceFirst(Regex("""^\s*>\s?"""), "")
                .replace("**", "")
        }
        .trim()

/**
 * Reusable ChatGPT/Gemini-style full-height chat component.
 * Must be placed in a direct full-height container (NOT inside a scrolling LazyColumn or Card).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuardianChatView(
    messages: List<ChatUiMessage>,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    loading: Boolean,
    placeholder: String,
    emptyTitle: String,
    emptySubtitle: String,
    quickPrompts: List<Pair<String, () -> Unit>> = emptyList(),
    errorText: String? = null,
    onVoiceInput: (() -> Unit)? = null,
    onPickImage: (() -> Unit)? = null,
    onTakePhoto: (() -> Unit)? = null,
    pendingPhotoPreview: ImageBitmap? = null,
    onRemovePendingPhoto: (() -> Unit)? = null,
    speakingMessageId: String? = null,
    onReadAloud: ((String, String) -> Unit)? = null,
    onStopReadAloud: (() -> Unit)? = null,
    onApproveRulePlan: ((String, Int, List<ParentProposedRuleDto>) -> Unit)? = null,
    onDismissRulePlan: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, loading) {
        val totalItems = messages.size + if (loading) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (messages.isEmpty() && !loading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = emptyTitle,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = emptySubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (quickPrompts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(18.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            quickPrompts.forEach { (label, onClick) ->
                                SuggestionChip(
                                    onClick = onClick,
                                    enabled = !loading,
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(messages, key = ChatUiMessage::id) { message ->
                        ChatMessageBubble(
                            message = message,
                            speakingMessageId = speakingMessageId,
                            onReadAloud = onReadAloud,
                            onStopReadAloud = onStopReadAloud,
                            onApproveRulePlan = onApproveRulePlan,
                            onDismissRulePlan = onDismissRulePlan,
                        )
                    }
                    if (loading) {
                        item(key = "guardian-chat-thinking") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Start,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(
                                        topStart = 4.dp,
                                        topEnd = 18.dp,
                                        bottomStart = 18.dp,
                                        bottomEnd = 18.dp,
                                    ),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Text(
                                            text = "Thinking...",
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

        if (!errorText.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    text = errorText,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (messages.isNotEmpty() && quickPrompts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        quickPrompts.forEach { (label, onClick) ->
                            SuggestionChip(
                                onClick = onClick,
                                enabled = !loading,
                                label = { Text(label) },
                            )
                        }
                    }
                }
                if (onPickImage != null || onTakePhoto != null || onVoiceInput != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onPickImage != null) {
                            TextButton(onClick = onPickImage, enabled = !loading) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(" Gallery")
                            }
                        }
                        if (onTakePhoto != null) {
                            TextButton(onClick = onTakePhoto, enabled = !loading) {
                                Icon(
                                    Icons.Default.PhotoCamera,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(" Camera")
                            }
                        }
                        if (onVoiceInput != null) {
                            TextButton(onClick = onVoiceInput, enabled = !loading) {
                                Icon(
                                    Icons.Default.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(" Voice")
                            }
                        }
                    }
                }
                pendingPhotoPreview?.let { preview ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Image(
                                bitmap = preview,
                                contentDescription = "Pending photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Text(
                                "Photo attached · Add a question or tap Send",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (onRemovePendingPhoto != null) {
                                IconButton(onClick = onRemovePendingPhoto) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove photo",
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(placeholder) },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4,
                        enabled = !loading,
                    )
                    IconButton(
                        onClick = onSend,
                        enabled = (draft.isNotBlank() || pendingPhotoPreview != null) && !loading,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .padding(bottom = 4.dp)
                            .size(48.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (draft.isNotBlank() && !loading) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send",
                                    tint = if (draft.isNotBlank() && !loading) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp),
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
private fun ChatMessageBubble(
    message: ChatUiMessage,
    speakingMessageId: String?,
    onReadAloud: ((String, String) -> Unit)?,
    onStopReadAloud: (() -> Unit)?,
    onApproveRulePlan: ((String, Int, List<ParentProposedRuleDto>) -> Unit)?,
    onDismissRulePlan: ((String) -> Unit)?,
) {
    val displayText = if (message.isUser) {
        message.text
    } else {
        cleanAssistantReplyMarkdown(message.text)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (message.isUser) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 18.dp,
                    topEnd = 4.dp,
                    bottomStart = 18.dp,
                    bottomEnd = 18.dp,
                ),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.widthIn(max = 280.dp),
            ) {
                Text(
                    text = displayText,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(
                        topStart = 4.dp,
                        topEnd = 18.dp,
                        bottomStart = 18.dp,
                        bottomEnd = 18.dp,
                    ),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.widthIn(max = 310.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = displayText,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            if (!message.badge.isNullOrBlank() || onReadAloud != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!message.badge.isNullOrBlank()) {
                        Text(
                            text = message.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    if (speakingMessageId == message.id && onStopReadAloud != null) {
                        TextButton(onClick = onStopReadAloud) {
                            Text("Stop")
                        }
                    } else if (onReadAloud != null) {
                        IconButton(onClick = { onReadAloud(message.id, displayText) }) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Read aloud",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            if (message.proposedRules.isNotEmpty() &&
                message.rulePlanChildUserId != null &&
                onApproveRulePlan != null &&
                onDismissRulePlan != null
            ) {
                ProposedRulePlanCard(
                    message = message,
                    onApprove = onApproveRulePlan,
                    onDismiss = onDismissRulePlan,
                )
            }
        }
    }
}

@Composable
private fun ProposedRulePlanCard(
    message: ChatUiMessage,
    onApprove: (String, Int, List<ParentProposedRuleDto>) -> Unit,
    onDismiss: (String) -> Unit,
) {
    val selected = remember(message.id) {
        mutableStateOf(message.proposedRules.indices.toSet())
    }
    val status = message.rulePlanStatus ?: "PENDING"
    val finished = status in setOf("APPLIED", "DISMISSED", "PARTIAL")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, top = 6.dp, end = 8.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "Proposed Rule Plan",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            message.proposedRules.forEachIndexed { index, rule ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (!finished && status != "APPLYING") {
                                Modifier.clickable {
                                    selected.value = if (index in selected.value) {
                                        selected.value - index
                                    } else {
                                        selected.value + index
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = index in selected.value,
                        onCheckedChange = null,
                        enabled = !finished && status != "APPLYING",
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rule.label, style = MaterialTheme.typography.bodySmall)
                        Text(
                            rule.reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (status == "APPLYING") {
                Text("Applying approved rules…", style = MaterialTheme.typography.labelMedium)
            } else if (status == "APPLIED") {
                Text("Applied", style = MaterialTheme.typography.labelMedium)
            } else if (status == "DISMISSED") {
                Text("Dismissed", style = MaterialTheme.typography.labelMedium)
            } else if (status == "PARTIAL") {
                Text("Partially applied. Review current rules before making further changes.")
            }
            message.rulePlanError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!finished) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            onApprove(
                                message.id,
                                requireNotNull(message.rulePlanChildUserId),
                                message.proposedRules.filterIndexed { index, _ ->
                                    index in selected.value
                                },
                            )
                        },
                        enabled = selected.value.isNotEmpty() && status != "APPLYING",
                    ) {
                        Text("Approve & Apply (${selected.value.size})")
                    }
                    OutlinedButton(
                        onClick = { onDismiss(message.id) },
                        enabled = status != "APPLYING",
                    ) {
                        Text("Dismiss")
                    }
                }
            }
        }
    }
}
