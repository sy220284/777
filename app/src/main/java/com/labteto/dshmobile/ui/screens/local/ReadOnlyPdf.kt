package com.labteto.dshmobile.ui.screens.local

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Binds a native reader to an already admitted version. This is not a directory browser. */
internal data class ReadOnlyResource(val workspace: String, val expected: LocalWorkspaceFile) {
    fun verifiedFile(): File {
        require(workspace.isNotBlank())
        return resolveLocalWorkspaceShareFiles(File(workspace), listOf(expected.path)).single().also {
            require(it.length() == expected.bytes && it.lastModified() == expected.modifiedAt)
        }
    }

    private fun <T> readPdf(read: (PdfRenderer) -> T): T {
        val descriptor = ParcelFileDescriptor.open(verifiedFile(), ParcelFileDescriptor.MODE_READ_ONLY)
        val result = descriptor.use { PdfRenderer(it).use(read) }
        verifiedFile()
        return result
    }

    fun openPdf(): ReadOnlyPdf = readPdf { ReadOnlyPdf(this, it.pageCount.also { n -> require(n > 0) }) }

    /** One bounded display bitmap; never encode or materialize the model's attachment pages. */
    fun displayPage(number: Int, count: Int, edge: Int): ImageBitmap = readPdf { renderer ->
        require(renderer.pageCount == count && number in 1..count)
        renderer.openPage(number - 1).use { page ->
            val scale = edge.coerceIn(512, 2048).toFloat() / maxOf(page.width, page.height).coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(
                (page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap.asImageBitmap()
        }
    }
}

internal data class ReadOnlyPdf(val resource: ReadOnlyResource, val count: Int)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReadOnlyPdfReader(document: ReadOnlyPdf, compact: Boolean = false, startPage: Int = 1) {
    var page by rememberSaveable(document) { mutableStateOf(startPage.coerceIn(1, document.count)) }
    val height = if (compact) 150.dp else (LocalConfiguration.current.screenHeightDp * .54f).dp
    val palette = LocalTrailColors.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        Text("$page / ${document.count}", color = palette.supporting,
            style = TrailType.metadata.withTrailReadingWeight())
        key(document, page) {
            var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
            var failed by remember { mutableStateOf(false) }
            var viewport by remember { mutableStateOf(IntSize.Zero) }
            var zoom by remember { mutableStateOf(1f) }
            var x by remember { mutableStateOf(0f) }
            var y by remember { mutableStateOf(0f) }
            val number = page
            LaunchedEffect(number) {
                try {
                    bitmap = withContext(Dispatchers.IO) {
                        document.resource.displayPage(number, document.count, if (compact) 768 else 2048)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
            }
            Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(TrailSpace.radiusMedia))
                .background(palette.surface).clipToBounds().onSizeChanged { viewport = it },
                contentAlignment = Alignment.Center) {
                val image = bitmap
                if (image == null) {
                    Text(if (failed) "无法显示此页，请重新打开 PDF" else "正在读取第 $number 页…",
                        color = if (failed) palette.danger else palette.supporting,
                        style = TrailType.support.withTrailReadingWeight(),
                        modifier = Modifier.composerPoliteFeedback())
                } else {
                    val scale = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
                    val gesture = rememberTransformableState { amount, pan, _ ->
                        zoom = (zoom * amount).coerceIn(1f, 5f)
                        val dx = imagePanBound((scale * image.width).toInt(), viewport.width, zoom)
                        val dy = imagePanBound((scale * image.height).toInt(), viewport.height, zoom)
                        x = (x + pan.x).coerceIn(-dx, dx)
                        y = (y + pan.y).coerceIn(-dy, dy)
                    }
                    Image(image, "第 $number 页，共 ${document.count} 页",
                        modifier = Modifier.fillMaxSize().testTag("pdf-displayed-page")
                            .transformable(gesture, canPan = { zoom > 1f })
                            .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = x; translationY = y })
                }
            }
        }

        if (document.count > 1) FlowRow(
            modifier = Modifier.fillMaxWidth().testTag("trail-pdf-page-navigation"),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, Alignment.End),
        ) {
            TrailButton("上一页", enabled = page > 1, kind = TrailButtonKind.QUIET,
                onClick = { if (page > 1) page-- })
            TrailButton("下一页", enabled = page < document.count, kind = TrailButtonKind.SECONDARY,
                onClick = { if (page < document.count) page++ })
        }
    }
}
