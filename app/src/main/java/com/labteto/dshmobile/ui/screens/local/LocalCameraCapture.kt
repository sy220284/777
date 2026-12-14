package com.labteto.dshmobile.ui.screens.local

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Never accept a path from an activity result or from a restored Bundle. */
internal fun localCameraTarget(cache: File, requestId: String): File {
    require(UUID.fromString(requestId).toString() == requestId)
    val directory = File(cache, "camera")
    require(directory.canonicalFile == File(cache.canonicalFile, "camera"))
    val target = File(directory, "capture-$requestId.jpg")
    require(target.canonicalFile == File(directory.canonicalFile, target.name))
    return target
}

internal class LocalCameraTemp(private val cache: File, private val requestId: String, restored: Boolean = false) {
    var owned = restored
        private set

    fun create(): File {
        val target = localCameraTarget(cache, requestId)
        target.parentFile?.mkdirs()
        check(target.createNewFile())
        owned = true
        return target
    }

    fun discard() {
        if (owned) transfer().invoke()
    }

    fun transfer(): () -> Unit {
        check(owned)
        owned = false
        var released = false
        return {
            if (!released) {
                released = true
                runCatching { localCameraTarget(cache, requestId).delete() }
            }
        }
    }
}

private tailrec fun Context.cameraActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.cameraActivity()
    else -> null
}

/** Keep ownership through permission and capture. Transfer only this launch's file to the import. */
@Composable
internal fun LocalCameraCapture(
    request: LocalAttachmentRequest,
    isCurrent: () -> Boolean,
    onCaptured: (String, () -> Unit) -> Unit,
    onClosed: (failed: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val activity = context.cameraActivity()
    val current by rememberUpdatedState(isCurrent)
    var permissionIssued by rememberSaveable { mutableStateOf(false) }
    val capture = rememberSaveable(
        request.id, saver = Saver<LocalCameraTemp, Boolean>(
            save = { it.owned },
            restore = { LocalCameraTemp(context.cacheDir, request.id, it) },
        ),
    ) { LocalCameraTemp(context.cacheDir, request.id) }
    fun close(failed: Boolean) {
        capture.discard()
        onClosed(failed)
    }
    DisposableEffect(request.id) {
        onDispose { if (activity?.isChangingConfigurations != true) capture.discard() }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (!success || !capture.owned || !current()) {
            close(false)
        } else {
            try {
                val target = localCameraTarget(context.cacheDir, request.id)
                check(target.isFile && target.length() > 0L)
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", target)
                // Import now owns cleanup, even if it is cancelled before the first byte is read.
                val release = capture.transfer()
                try {
                    onCaptured(uri.toString(), release)
                } catch (failure: Exception) {
                    release()
                    throw failure
                }
            } catch (_: Exception) {
                close(true)
            }
        }
    }
    fun launch() {
        if (!current()) return close(false)
        try {
            val target = capture.create()
            camera.launch(FileProvider.getUriForFile(context, context.packageName + ".files", target))
        } catch (_: Exception) {
            close(true)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!permissionIssued || capture.owned) return@rememberLauncherForActivityResult
        if (granted && current()) launch() else close(!granted)
    }
    LaunchedEffect(request.id) {
        if (permissionIssued || capture.owned) return@LaunchedEffect
        if (!current()) return@LaunchedEffect close(false)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launch()
        } else {
            try {
                permissionIssued = true
                permission.launch(Manifest.permission.CAMERA)
            } catch (_: Exception) {
                close(true)
            }
        }
    }
}
