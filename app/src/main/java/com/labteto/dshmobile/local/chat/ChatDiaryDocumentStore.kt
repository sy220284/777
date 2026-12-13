package com.labteto.dshmobile.local.chat

import com.labteto.dshmobile.local.persistence.DurableFileCommit
import com.labteto.dshmobile.local.persistence.RecoveringDocumentFile
import com.labteto.dshmobile.local.persistence.DocumentFileStamp
import java.io.File
import kotlinx.serialization.json.Json

/** Diary owns its document; shared persistence owns durable replacement and fail-closed recovery. */
internal class ChatDiaryDocumentStore(private val root: File, private val json: Json) {
    private val file = File(root, "diary.json")
    private val durable = RecoveringDocumentFile(file)
    private var cached: ChatDiaryDocument? = null
    private var cachedStamp: DocumentFileStamp? = null

    @Synchronized
    fun read(): ChatDiaryDocument {
        cached?.takeIf { cachedStamp == stamp() }?.let { return it }
        val document = durable.read(::ChatDiaryDocument, ::decode)
        cached = document
        cachedStamp = stamp()
        return document
    }

    @Synchronized
    fun write(document: ChatDiaryDocument) {
        durable.write(json.encodeToString(ChatDiaryDocument.serializer(), document)) {
            runCatching { decode(it) }.isSuccess
        }
        cached = document
        cachedStamp = stamp()
    }

    // Normal edits retain the preceding generation. After a deletion it must not resurrect a
    // removed source. Retry also repairs the gap between the primary and recovery commits.
    @Synchronized
    fun confirmDetachment(document: ChatDiaryDocument) {
        val backup = File(root, "diary.json.bak")
        if (!file.isFile) {
            check(!file.exists() && !backup.exists() && document == ChatDiaryDocument()) {
                "日记主副本缺失，无法确认删除"
            }
            return
        }
        val bytes = file.readBytes()
        if (backup.isFile && backup.readBytes().contentEquals(bytes)) return
        check(decode(bytes.toString(Charsets.UTF_8)) == document) { "日记主副本已变化，无法确认删除" }
        DurableFileCommit.replace(backup, bytes)
        cachedStamp = stamp()
    }

    private fun decode(encoded: String) = json.decodeFromString(ChatDiaryDocument.serializer(), encoded)

    private fun stamp() = DocumentFileStamp.of(file, File(root, "diary.json.bak"),
        File(root, "diary.json.recovery-required"))
}
