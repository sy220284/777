package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.ArchivedPage
import com.labteto.dshmobile.local.session.ArchivedPageCursor
import com.labteto.dshmobile.local.session.archivedText
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRecordRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Archived text remains inert: no runtime binding, message controls, link dispatch or composer. */
@Composable
internal fun ArchivedSessionSheet(
    sessionId: String,
    title: String,
    read: suspend (String, ArchivedPageCursor?, String) -> ArchivedPage,
    onDismiss: () -> Unit,
    onNewSession: () -> Unit,
) {
    val colors = LocalTrailColors.current
    var query by rememberSaveable(sessionId) { mutableStateOf("") }
    val filter = query.trim()
    var history by remember(sessionId, filter) { mutableStateOf(emptyList<ArchivedPageCursor>()) }
    val cursor = history.lastOrNull()
    var attempt by remember(sessionId, filter, cursor) { mutableIntStateOf(0) }
    var page by remember(sessionId, filter, cursor, attempt) { mutableStateOf<ArchivedPage?>(null) }
    var failed by remember(sessionId, filter, cursor, attempt) { mutableStateOf(false) }
    val list = key(sessionId) { rememberLazyListState() }
    LaunchedEffect(sessionId, cursor) { list.scrollToItem(0) }
    LaunchedEffect(sessionId, filter, cursor, attempt) {
        if (filter.isNotEmpty() && cursor == null && attempt == 0) delay(200)
        try {
            page = read(sessionId, cursor, filter)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .63f }
    SyResponsiveSheet(
        title = title.ifBlank { stringResource(R.string.local_archived_session_title) },
        onDismiss = onDismiss,
        seamlessBackground = false,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight).testTag("trail_archive_reader"),
            state = list,
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            item("archive-controls") {
                Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12)) {
                    Text(
                        stringResource(R.string.local_archived_session_badge),
                        modifier = Modifier.semantics { heading() },
                        style = TrailType.title.withTrailReadingWeight(), color = colors.text,
                    )
                    Text(stringResource(R.string.local_archived_session_hint),
                        style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                    TrailButton(
                        label = stringResource(R.string.local_archived_session_new),
                        onClick = onNewSession,
                        kind = TrailButtonKind.SECONDARY,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SyTextField(
                        value = query, onValueChange = { query = it.take(256) },
                        modifier = Modifier.fillMaxWidth().testTag("trail_archive_search"),
                        label = { Text(stringResource(R.string.local_archived_session_search)) },
                        maxLines = 1,
                    )
                    if (history.isNotEmpty()) {
                        val opened = history
                        TrailButton(
                            label = stringResource(R.string.local_archived_session_back),
                            onClick = { if (history === opened) history = opened.dropLast(1) },
                            kind = TrailButtonKind.QUIET,
                        )
                    }
                    TrailRule()
                }
            }
            val result = page
            when {
                failed -> item("archive-failed") {
                    Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                        Text(
                            stringResource(R.string.local_archived_session_failure),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = TrailType.body.withTrailReadingWeight(), color = colors.danger,
                        )
                        SyButton(
                            text = stringResource(R.string.common_retry), onClick = { attempt++ },
                            variant = SyButtonVariant.Outline, modifier = Modifier.testTag("trail_archive_retry"),
                        )
                    }
                }
                result == null -> item("archive-reading") {
                    Text(stringResource(R.string.common_loading), style = TrailType.support.withTrailReadingWeight(),
                        color = colors.supporting, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                result.messages.isEmpty() -> item("archive-empty") {
                    Text(stringResource(R.string.local_archived_session_empty),
                        style = TrailType.body.withTrailReadingWeight(), color = colors.supporting)
                }
                else -> itemsIndexed(result.messages, key = { index, message -> "record:$index:${message.id}" }) { _, message ->
                    val speaker = message.speakerName?.takeIf(String::isNotBlank) ?: when (message.role) {
                        "user" -> stringResource(R.string.local_archived_session_user)
                        "assistant" -> stringResource(R.string.local_archived_session_assistant)
                        else -> message.toolName ?: message.role
                    }
                    TrailRecordRow {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                            Text(speaker, color = colors.supporting, style = TrailType.metadata.withTrailReadingWeight())
                            Text(message.archivedText(), color = colors.text, style = TrailType.body.withTrailReadingWeight())
                        }
                    }
                    TrailRule()
                }
            }
            result?.next?.let { next -> item("archive-older") {
                TrailButton(
                    label = stringResource(R.string.local_archived_session_earlier),
                    onClick = { if (history.lastOrNull() == cursor) history = history + next },
                    kind = TrailButtonKind.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                )
            } }
        }
    }
}
