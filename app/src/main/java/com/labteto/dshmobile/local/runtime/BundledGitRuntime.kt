package com.labteto.dshmobile.local.runtime

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Prepares the verified Git runtime bundled in the APK. */
@Singleton
class BundledGitRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val runtimeHome = File(context.noBackupFilesDir, "runtime/git")
    val binDir: File = File(context.noBackupFilesDir, "runtime/bin")

    private data class Installation(
        val version: String, val libraryDir: File,
        val helperDir: File, val templateDir: File, val certFile: File,
    )

    @Volatile
    private var active: Installation? = null

    suspend fun prepare() = withContext(Dispatchers.IO) {
        // Multiple runtime instances may be created by startup, instrumentation and recovery.
        // Serialize the entire prepare/cleanup/link sequence, not only blob extraction.
        prepareMutex.withLock {
            val abi = Build.SUPPORTED_ABIS.firstOrNull(SUPPORTED_ABIS::contains)
                ?: return@withLock
            val version = context.assets.open(VERSION_ASSET).bufferedReader().use { it.readText().trim() }
            require(version.isNotBlank()) { "内置 Git 版本信息为空" }

            val versionRoot = File(runtimeHome, "$version/$abi")
            val libraryDir = File(versionRoot, "lib")
            val homeDir = File(versionRoot, "home")
            val helperDir = File(versionRoot, "libexec/git-core")
            val helpers = context.assets.open("$ASSET_ROOT/$abi/helpers.tsv")
                .bufferedReader()
                .useLines { lines ->
                    lines.map(String::trim)
                        .filter(String::isNotEmpty)
                        .map { line ->
                            val fields = line.split('\t')
                            require(fields.size == 2) { "Git helper 清单格式无效：$line" }
                            fields[0] to fields[1]
                        }
                        .toList()
                }
            require(helpers.any { it.first == "git-remote-http" }) { "缺少 git-remote-http helper" }
            require(helpers.any { it.first == "git-remote-https" }) { "缺少 git-remote-https helper" }
            val templateDir = File(homeDir, "share/git-core/templates")
            val certFile = File(homeDir, "etc/tls/cert.pem")
            active = BundledRuntimeInstallation.prepareVersion(
                context, "git", versionRoot, version, abi, "$ASSET_ROOT/$abi/home", homeDir,
                listOf("etc/tls/cert.pem"), listOf("share/git-core/templates"),
            ) {
                val nativeDir = context.applicationInfo.nativeLibraryDir
                // rg/curl/jq share Git's signed Termux dependency closure and TLS store.
                for (command in listOf("git", "rg", "curl", "jq")) {
                    val native = File(nativeDir, "libdsh_$command.so")
                    BundledRuntimeInstallation.linkExecutable(native, File(binDir, command))
                }
                helpers.forEach { (command, nativeName) ->
                    BundledRuntimeInstallation.linkExecutable(File(nativeDir, nativeName), File(helperDir, command))
                }
                val currentHelpers = helpers.mapTo(mutableSetOf()) { it.first }
                helperDir.listFiles()?.filterNot { it.name in currentHelpers }?.forEach { stale ->
                    check(stale.delete()) { "无法清理旧版 Git helper：${stale.name}" }
                }
                BundledRuntimeInstallation.removeOldVersions(runtimeHome, version)
                Installation(version, libraryDir, helperDir, templateDir, certFile)
            }
        }
    }

    fun searchPaths(): List<File> = if (active != null) listOf(binDir) else emptyList()

    fun environment(): Map<String, String> {
        val installed = active ?: return emptyMap()
        val libraryDir = installed.libraryDir
        val helperDir = installed.helperDir
        val templateDir = installed.templateDir
        val certFile = installed.certFile
        val nativeDir = context.applicationInfo.nativeLibraryDir
        return mapOf(
            "LD_LIBRARY_PATH" to listOf(libraryDir.path, nativeDir).joinToString(File.pathSeparator),
            "GIT_EXEC_PATH" to helperDir.path,
            "GIT_TEMPLATE_DIR" to templateDir.path,
            "GIT_CONFIG_NOSYSTEM" to "1",
            "GIT_ATTR_NOSYSTEM" to "1",
            "GIT_TERMINAL_PROMPT" to "0",
            "GIT_PAGER" to "cat",
            "PAGER" to "cat",
            "GIT_EDITOR" to "/system/bin/true",
            "EDITOR" to "/system/bin/true",
            "GIT_CONFIG_COUNT" to "1",
            "GIT_CONFIG_KEY_0" to "core.hooksPath",
            "GIT_CONFIG_VALUE_0" to "/dev/null",
            "GIT_SSL_CAINFO" to certFile.path,
            "CURL_CA_BUNDLE" to certFile.path,
            "SSL_CERT_FILE" to certFile.path,
            "HOME" to context.filesDir.path,
            "TMPDIR" to context.cacheDir.path,
            "LC_ALL" to "C",
        )
    }

    fun status(): String = active?.let { "Git ${it.version} 已就绪" } ?: when {
        Build.SUPPORTED_ABIS.none(SUPPORTED_ABIS::contains) ->
            "当前 ABI 不支持内置 Git：${Build.SUPPORTED_ABIS.joinToString()}"
        else -> "Git 尚未完成初始化"
    }

    private companion object {
        private val prepareMutex = Mutex()
        const val ASSET_ROOT = "runtime/git"
        const val VERSION_ASSET = "$ASSET_ROOT/git-version.txt"
        val SUPPORTED_ABIS = setOf("arm64-v8a", "x86_64")
    }
}
