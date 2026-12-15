package com.labteto.dshmobile.local.runtime

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import com.labteto.dshmobile.local.persistence.DurableFileCommit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

/** Small installation primitives; each runtime still owns ABI, payload and environment contracts. */
internal object BundledRuntimeInstallation {
    private val installMutex = Mutex()

    /**
     * Shared runtime blobs are installed by both the app and instrumentation processes.
     * A coroutine mutex is process-local; the ABI lock must cover validation, deletion, linking,
     * initialization and marker publication as one cross-process transaction.
     */
    suspend fun <T> prepareVersion(
        context: Context,
        runtime: String,
        versionRoot: File,
        version: String,
        abi: String,
        payloadAsset: String,
        payloadDir: File,
        requiredFiles: List<String>,
        requiredDirectories: List<String> = emptyList(),
        activate: () -> T,
    ): T = installMutex.withLock {
        val owner = currentCoroutineContext()
        val lockDir = File(context.noBackupFilesDir, "runtime/shared/$abi")
        Files.createDirectories(lockDir.toPath())
        val lockFile = File(lockDir, ".runtime-install.lock")
        FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                owner.ensureActive()
                val libraryDir = File(versionRoot, "lib")
                val marker = File(versionRoot, ".ready")
                val expected = "$version|" + BundledRuntimeLibraryStore.LAYOUT_VERSION
                // These small entry points and trust files are independent of the ELF manifest.
                // In particular a CA bundle can change without changing Git or Python's version.
                fun validPayload(): Boolean = requiredDirectories.all {
                    Files.isDirectory(File(payloadDir, it).toPath(), LinkOption.NOFOLLOW_LINKS)
                } && requiredFiles.all { path ->
                    val installed = File(payloadDir, path)
                    val asset = context.assets.open("$payloadAsset/$path").use { it.readBytes() }
                    runtimePayloadMatches(installed, asset)
                }

                val reusable = runCatching { marker.readText().trim() }.getOrNull() == expected &&
                    validPayload() && BundledRuntimeLibraryStore.isMaterializedValid(context, runtime, abi, libraryDir)
                owner.ensureActive()
                if (!reusable) {
                    deleteRuntimeTree(versionRoot)
                    BundledRuntimeLibraryStore.materialize(context, runtime, abi, libraryDir)
                    copyAssetDirectory(context, payloadAsset, payloadDir, owner)
                    check(validPayload()) { "内置 $runtime 运行环境不完整：$payloadAsset" }
                }
                // A fresh APK may relocate nativeLibraryDir even on a cache hit.
                owner.ensureActive()
                val result = activate()
                owner.ensureActive()
                if (!reusable) DurableFileCommit.replace(marker, expected.toByteArray())
                result
            }
        }
    }

    fun linkExecutable(target: File, link: File) {
        require(target.isFile && target.canExecute()) { "内置可执行文件不可用：${target.path}" }
        val parent = requireNotNull(link.parentFile)
        check(parent.isDirectory || parent.mkdirs())
        val path = link.toPath()
        if (Files.isSymbolicLink(path) && Files.readSymbolicLink(path) == target.toPath()) return
        val temporary = path.resolveSibling(".${link.name}.install")
        Files.deleteIfExists(temporary)
        Files.createSymbolicLink(temporary, target.toPath())
        try {
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    // Runtime directories contain executable aliases. Never descend through a symbolic link.
    @OptIn(ExperimentalPathApi::class)
    private fun deleteRuntimeTree(root: File) = root.toPath().deleteRecursively()

    fun removeOldVersions(home: File, version: String) {
        home.listFiles()?.filter { it.isDirectory && it.name != version }?.forEach(::deleteRuntimeTree)
    }

    private fun copyAssetDirectory(context: Context, assetPath: String, target: File, owner: CoroutineContext) {
        val children = context.assets.list(assetPath).orEmpty()
        require(children.isNotEmpty()) { "内置运行库目录为空：$assetPath" }
        children.forEach { name ->
            owner.ensureActive()
            val childAsset = "$assetPath/$name"
            val destination = File(target, name)
            if (context.assets.list(childAsset).orEmpty().isNotEmpty()) {
                check(destination.isDirectory || destination.mkdirs())
                copyAssetDirectory(context, childAsset, destination, owner)
            } else {
                destination.parentFile?.mkdirs()
                context.assets.open(childAsset).use { input -> destination.outputStream().use(input::copyTo) }
                check(destination.setReadable(true, true) && destination.setWritable(true, true))
                check(destination.setExecutable(false, false))
            }
        }
    }
}

internal fun runtimePayloadMatches(file: File, asset: ByteArray): Boolean {
    if (asset.isEmpty() || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) ||
        file.length() != asset.size.toLong()) return false
    return file.inputStream().use { input -> asset.contentEquals(input.readNBytes(asset.size)) }
}
