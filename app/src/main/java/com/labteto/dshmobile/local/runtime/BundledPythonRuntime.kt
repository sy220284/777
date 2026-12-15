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

/** Prepares the verified Python runtime bundled in the APK. */
@Singleton
class BundledPythonRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val runtimeHome = File(context.noBackupFilesDir, "runtime/python")
    val binDir: File = File(context.noBackupFilesDir, "runtime/bin")

    private data class Installation(
        val version: String, val libraryDir: File,
        val homeDir: File,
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
            require(version.isNotBlank()) { "内置 Python 版本信息为空" }
            val pipVersion = context.assets.open(PIP_VERSION_ASSET).bufferedReader().use { it.readText().trim() }
            require(pipVersion.isNotBlank()) { "内置 pip 版本信息为空" }

            val versionRoot = File(runtimeHome, "$version/$abi")
            val libraryDir = File(versionRoot, "lib")
            val homeDir = File(versionRoot, "home")
            val nativePython = File(context.applicationInfo.nativeLibraryDir, NATIVE_PYTHON_NAME)
            val stdlib = "lib/python$PYTHON_MAJOR_MINOR"
            active = BundledRuntimeInstallation.prepareVersion(
                context, "python", versionRoot, "$version+pip-$pipVersion", abi,
                "$ASSET_ROOT/$abi/home", homeDir,
                listOf("$stdlib/os.py", "$stdlib/site-packages/pip/__main__.py", "etc/tls/cert.pem", "etc/tls/openssl.cnf"),
            ) {
                val packages = File(context.filesDir, "python-packages")
                check(packages.isDirectory || packages.mkdirs()) { "无法创建 Python 包目录" }
                PYTHON_COMMANDS.forEach { name ->
                    BundledRuntimeInstallation.linkExecutable(nativePython, File(binDir, name))
                }
                BundledRuntimeInstallation.removeOldVersions(runtimeHome, version)
                Installation(version, libraryDir, homeDir)
            }
        }
    }

    fun searchPaths(): List<File> = if (active != null) listOf(binDir) else emptyList()

    fun pipCommand(): List<String> = if (active != null) {
        listOf(File(binDir, "python3").absolutePath, "-m", "pip")
    } else emptyList()

    fun environment(): Map<String, String> {
        val installed = active ?: return emptyMap()
        val libraryDir = installed.libraryDir
        val homeDir = installed.homeDir
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val stdlib = File(homeDir, "lib/python$PYTHON_MAJOR_MINOR")
        val userPackages = File(context.filesDir, "python-packages")
        val certFile = File(homeDir, "etc/tls/cert.pem")
        val opensslConfig = File(homeDir, "etc/tls/openssl.cnf")
        return mapOf(
            "LD_LIBRARY_PATH" to listOf(libraryDir.path, nativeDir).joinToString(File.pathSeparator),
            "PYTHONHOME" to homeDir.path,
            "PYTHONPATH" to listOf(stdlib.path, File(stdlib, "lib-dynload").path,
                File(stdlib, "site-packages").path, userPackages.path)
                .joinToString(File.pathSeparator),
            "PYTHONDONTWRITEBYTECODE" to "1",
            "PYTHONNOUSERSITE" to "1",
            "PIP_TARGET" to userPackages.path,
            "PIP_CACHE_DIR" to File(context.cacheDir, "pip-cache").absolutePath,
            "PIP_DISABLE_PIP_VERSION_CHECK" to "1",
            "SSL_CERT_FILE" to certFile.path,
            "OPENSSL_CONF" to opensslConfig.path,
            "HOME" to context.filesDir.path,
            "TMPDIR" to context.cacheDir.path,
        )
    }

    fun status(): String = active?.let { "Python ${it.version} 已就绪" } ?: when {
        Build.SUPPORTED_ABIS.none(SUPPORTED_ABIS::contains) ->
            "当前 ABI 不支持内置 Python：${Build.SUPPORTED_ABIS.joinToString()}"
        else -> "Python 尚未完成初始化"
    }

    private companion object {
        private val prepareMutex = Mutex()
        const val ASSET_ROOT = "runtime/python"
        const val VERSION_ASSET = "$ASSET_ROOT/python-version.txt"
        const val PIP_VERSION_ASSET = "$ASSET_ROOT/pip-version.txt"
        const val NATIVE_PYTHON_NAME = "libdsh_python.so"
        const val PYTHON_MAJOR_MINOR = "3.14"
        val PYTHON_COMMANDS = listOf("python", "python3", "python3.14")
        val SUPPORTED_ABIS = setOf("arm64-v8a", "x86_64")
    }
}
