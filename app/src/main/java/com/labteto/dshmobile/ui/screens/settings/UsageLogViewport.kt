package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.uicontract.UiUsageHistoryPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Settings entry memory only; preserve the visible page when opening a request or paging fails. */
internal class UsageLogViewport {
    var records by mutableStateOf(emptyList<TokenUsageRecord>())
        private set
    var cursor by mutableStateOf<String?>(null)
        private set
    var request by mutableIntStateOf(0)
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf(false)
        private set
    private var settledRequest = -1

    fun requestMore() {
        if (!loading && settledRequest == request && (error || cursor != null)) request++
    }

    suspend fun readCurrentPage(model: String?, loadPage: suspend (String?, String?) -> UiUsageHistoryPage) {
        val attempt = request
        if (settledRequest == attempt) return
        val from = cursor
        loading = true
        error = false
        try {
            val page = loadPage(model, from)
            currentCoroutineContext().ensureActive()
            records = if (from == null) page.records else records + page.records
            cursor = page.nextCursor
            settledRequest = attempt
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            error = true
            settledRequest = attempt
        } finally {
            loading = false
        }
    }
}
