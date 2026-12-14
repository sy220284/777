package com.labteto.dshmobile.local.chat

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/** No startup scan: only session deletion and memory invalidation still need the legacy journal. */
@Singleton
class LocalChatPersistence internal constructor(filesDir: File, json: Json) {
    @Inject constructor(@ApplicationContext context: Context, json: Json) : this(context.filesDir, json)

    internal val diaryStore by lazy { ChatDiaryStore(File(filesDir, "local-harness/chat-diary"), json) }
}
