package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.model.LOCAL_SESSION_SAMPLE_MAX_PROMPT_BYTES
import com.labteto.dshmobile.local.model.LocalConversationSampleResult
import com.labteto.dshmobile.ui.screens.settings.positiveEstimateText
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SyTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A single model sampling action, independent of the real conversation and of Work execution. */
@Composable
internal fun LocalSessionSampleSheet(
    sessionId: String,
    onSample: suspend (String, String) -> LocalConversationSampleResult,
    onDismiss: () -> Unit,
) {
    val palette = LocalTrailColors.current
    val scope = rememberCoroutineScope()
    var prompt by rememberSaveable(sessionId) { mutableStateOf("") }
    var result by remember(sessionId) { mutableStateOf<LocalConversationSampleResult?>(null) }
    var error by remember(sessionId) { mutableStateOf<String?>(null) }
    var running by remember(sessionId) { mutableStateOf(false) }
    var job by remember(sessionId) { mutableStateOf<Job?>(null) }
    val promptBytes = prompt.toByteArray(Charsets.UTF_8).size
    val promptTooLong = promptBytes > LOCAL_SESSION_SAMPLE_MAX_PROMPT_BYTES
    val valid = prompt.isNotBlank() && !promptTooLong

    fun sampleOrCancel(onValidSubmission: () -> Unit) {
        if (running) {
            job?.cancel()
            running = false
            error = "采样已取消"
        } else if (valid) {
            val submitted = prompt
            onValidSubmission()
            result = null
            error = null
            running = true
            job = scope.launch {
                try {
                    result = onSample(sessionId, submitted)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = failure.message ?: "采样失败，请检查模型及当前会话状态"
                } finally {
                    running = false
                }
            }
        }
    }

    SyResponsiveSheet(
        title = stringResource(R.string.local_session_sample_title),
        subtitle = "独立预览 · 不写入会话",
        onDismiss = {
            job?.cancel()
            onDismiss()
        },
        scrollable = true,
        scrollBodyHeightFraction = .77f,
        footer = {
            val focusManager = LocalFocusManager.current
            val keyboard = LocalSoftwareKeyboardController.current
            TrailRule()
            TrailButton(
                label = stringResource(if (running) R.string.local_session_sample_cancel else R.string.local_session_sample_start),
                onClick = { sampleOrCancel { focusManager.clearFocus(); keyboard?.hide() } },
                modifier = Modifier.fillMaxWidth().testTag("trail-sample-action"),
                enabled = running || valid,
                kind = if (running) TrailButtonKind.SECONDARY else TrailButtonKind.PRIMARY,
            )
        },
    ) {
        Text(
            stringResource(R.string.local_session_sample_hint),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(TrailSpace.radiusControl))
                .background(palette.attention).padding(TrailSpace.gap12),
            style = TrailType.support.withTrailReadingWeight(),
            color = palette.attentionInk,
        )
        SyTextField(
            value = prompt,
            onValueChange = { value ->
                prompt = value
                error = null
                result = null
            },
            modifier = Modifier.fillMaxWidth().testTag("trail-sample-prompt"),
            label = { Text(stringResource(R.string.local_session_sample_prompt)) },
            minLines = 3,
            maxLines = 6,
            enabled = !running,
            isError = promptTooLong,
            supportingText = {
                Text(
                    if (promptTooLong) "输入超出限制，请删减文字（$promptBytes/$LOCAL_SESSION_SAMPLE_MAX_PROMPT_BYTES 字节）"
                    else "$promptBytes/$LOCAL_SESSION_SAMPLE_MAX_PROMPT_BYTES 字节",
                    style = TrailType.metadata.withTrailReadingWeight(),
                )
            },
        )
        if (running) Text(
            "正在等待本次模型预览…", modifier = Modifier.composerPoliteFeedback(),
            style = TrailType.support.withTrailReadingWeight(), color = palette.accentStrong,
        )
        error?.let {
            Text(it, modifier = Modifier.composerPoliteFeedback(),
                style = TrailType.support.withTrailReadingWeight(), color = palette.danger)
        }
        result?.let { preview ->
            TrailRule()
            Column(
                modifier = Modifier.fillMaxWidth().testTag("trail-sample-result"),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            ) {
                Text(
                    stringResource(R.string.local_session_sample_result),
                    modifier = Modifier.semantics { heading() },
                    style = TrailType.title.withTrailReadingWeight(), color = palette.text,
                )
                SelectionContainer {
                    Text(preview.content, style = TrailType.body.withTrailReadingWeight(), color = palette.text)
                }
                LocalSessionSampleUsage(preview)
            }
        }
    }
}

@Composable
internal fun LocalSessionSampleUsage(preview: LocalConversationSampleResult) {
    val summary = if (preview.usageReported) {
        val price = positiveEstimateText(preview.estimatedCostCny, sample = true)
            ?.let { stringResource(R.string.usage_price_estimate, it) }
            ?: stringResource(R.string.usage_price_unknown)
        stringResource(R.string.usage_sample_summary, preview.model, preview.inputTokens, preview.outputTokens, price)
    } else stringResource(R.string.local_session_sample_usage_unreported)
    Text(summary, style = TrailType.metadata.withTrailReadingWeight(), color = LocalTrailColors.current.supporting)
}
