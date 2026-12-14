package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.ArchivedPage
import com.labteto.dshmobile.local.session.ArchivedPageCursor
import com.labteto.dshmobile.local.session.archivedText
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.foundation.LocalSyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** A separate reader: no runtime binding, message actions, link dispatch or composer. */
@Composable
internal fun ArchivedSessionSheet(
    sessionId: String,
    title: String,
    read: suspend (String, ArchivedPageCursor?, String) -> ArchivedPage,
    onDismiss: () -> Unit,
    onNewSession: () -> Unit,
    sourceMessageId: String? = null,
    onBrowseArchive: () -> Unit = {},
) {
    val colors = LocalSyColors.current
    var query by rememberSaveable(sessionId, sourceMessageId) { mutableStateOf("") }
    val filter = if (sourceMessageId == null) query.trim() else ""
    var history by remember(sessionId, sourceMessageId, filter) { mutableStateOf(emptyList<ArchivedPageCursor>()) }
    val cursor = history.lastOrNull()
    var page by remember(sessionId, sourceMessageId, filter, cursor) { mutableStateOf<ArchivedPage?>(null) }
    var failed by remember(sessionId, sourceMessageId, filter, cursor) { mutableStateOf(false) }
    LaunchedEffect(sessionId, sourceMessageId, filter, cursor) {
        if (filter.isNotEmpty() && cursor == null) delay(200)
        try {
            page = read(sessionId, cursor, filter)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    key(sessionId, sourceMessageId, cursor) {
        SyResponsiveSheet(
            title = title.ifBlank { stringResource(R.string.local_archived_session_title) },
            onDismiss = onDismiss,
            scrollable = true,
        ) {
            Text(stringResource(R.string.local_archived_session_hint),
                style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
            if (sourceMessageId != null) {
                val source = page?.messages?.singleOrNull()?.takeIf { it.id == sourceMessageId }
                when {
                    failed -> Text(stringResource(R.string.local_archived_session_failure), color = colors.dangerInk)
                    page == null -> Text("…", color = colors.textSecondary)
                    source == null -> Text(stringResource(R.string.chat_diary_source_unavailable), color = colors.dangerInk)
                    else -> {
                        Text(stringResource(R.string.local_archived_diary_source),
                            style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                        source.speakerName?.takeIf { it.isNotBlank() }?.let { Text(it, color = colors.textSecondary) }
                        Text(source.archivedText())
                    }
                }
                SyButton(
                    text = stringResource(R.string.local_archived_browse_all),
                    onClick = onBrowseArchive,
                    modifier = Modifier.fillMaxWidth(),
                )
                return@SyResponsiveSheet
            }
            SyButton(
                text = stringResource(R.string.local_archived_session_new),
                onClick = onNewSession,
                modifier = Modifier.fillMaxWidth(),
            )
            SyTextField(
                value = query,
                onValueChange = { query = it.take(256) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.local_archived_session_search)) },
                maxLines = 1,
            )
            if (history.isNotEmpty()) {
                SyButton(
                    text = stringResource(R.string.local_archived_session_back),
                    onClick = { history = history.dropLast(1) },
                )
            }
            val result = page
            when {
                failed -> Text(stringResource(R.string.local_archived_session_failure), color = colors.dangerInk)
                result == null -> Text("…", color = colors.textSecondary)
                result.messages.isEmpty() -> Text(stringResource(R.string.local_archived_session_empty))
                else -> result.messages.forEach { message ->
                    val speaker = message.speakerName?.takeIf { it.isNotBlank() } ?: when (message.role) {
                        "user" -> stringResource(R.string.local_archived_session_user)
                        "assistant" -> stringResource(R.string.local_archived_session_assistant)
                        else -> message.toolName ?: message.role
                    }
                    Text(speaker, color = colors.textSecondary, style = SyType.small13.withReadingWeight())
                    Text(message.archivedText())
                }
            }
            result?.next?.let { next ->
                SyButton(
                    text = stringResource(R.string.local_archived_session_earlier),
                    onClick = { if (history.lastOrNull() == cursor) history = history + next },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
