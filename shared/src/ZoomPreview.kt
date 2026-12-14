package pixel

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.*

// Coordinates in the zoomed page's pixel grid. Only render the part on screen,
// even at 600% zoom. Both ends are rounded outwards to keep edge pixels.
internal data class ZoomWindow(val scale:Float,val x:Int,val y:Int,val width:Int,val height:Int)

internal fun zoomWindow(origin:Offset,viewport:Offset,pixelsPerUnit:Float):ZoomWindow? {
    if(viewport.x<=0 || viewport.y<=0) return null
    val ratio=min(1f,2560f/max(viewport.x,viewport.y))
    val x=floor(max(0f,-origin.x)*ratio).toInt()
    val y=floor(max(0f,-origin.y)*ratio).toInt()
    val endX=ceil(min(WIDTH*pixelsPerUnit,viewport.x-origin.x)*ratio).toInt()
    val endY=ceil(min(HEIGHT*pixelsPerUnit,viewport.y-origin.y)*ratio).toInt()
    if(endX<=x || endY<=y) return null
    return ZoomWindow(pixelsPerUnit*ratio,x,y,endX-x,endY-y)
}

internal class ZoomPreview(val page:Page,val window:ZoomWindow,val bitmap:ImageBitmap)

// The PDF is loaded independently. Leave the annotation layer transparent
// so it works before and after the background arrives.
internal suspend fun renderPreview(pg:Page,window:ZoomWindow,density:Density,
    measurer:TextMeasurer,image:(String)->ImageBitmap?):ImageBitmap {
    return renderLayer(pg.items,if(pg.pdf==null)pg.paper else null,window,density,measurer,image)
}

internal suspend fun renderLayer(items:List<Item>,background:Paper?,window:ZoomWindow,density:Density,
    measurer:TextMeasurer,image:(String)->ImageBitmap?):ImageBitmap {
    val bitmap=ImageBitmap(window.width,window.height)
    val job=currentCoroutineContext()
    CanvasDrawScope().draw(density,LayoutDirection.Ltr,Canvas(bitmap),
        Size(window.width.toFloat(),window.height.toFloat())) {
        withTransform({
            translate(-window.x.toFloat(),-window.y.toFloat())
            scale(window.scale,window.scale,Offset.Zero)
        }) {
            if(background!=null) paper(background)
            items.inkOrder.forEach {
                job.ensureActive()
                paint(it,measurer,image)
            }
        }
    }
    bitmap.prepareToDraw()
    return bitmap
}

@Composable
internal fun rememberZoomPreviews(editor:Editor,measurer:TextMeasurer,density:Density):State<List<ZoomPreview>> {
    val result=remember(editor) { mutableStateOf(emptyList<ZoomPreview>()) }
    LaunchedEffect(editor,density,measurer) {
        snapshotFlow {
            with(editor) {
                if(zoom<=1.05f) emptyList() else shown().mapNotNull { n ->
                    val pg=book.pages[n]
                    val factor=scale*zoom
                    val origin=Offset(startX,shift.y+top(n)*factor)
                    zoomWindow(origin,viewport,factor)?.let { pg to it }
                }
            }
        }.collectLatest { windows ->
            if(windows.isEmpty()) {
                result.value=emptyList()
                return@collectLatest
            }
            // While pinching or flinging, reuse the normal page textures.
            delay(120)
            result.value=withContext(Dispatchers.Default) {
                windows.mapNotNull { (pg,window) ->
                    if(!pg.canPreviewInk()) return@mapNotNull null
                    ZoomPreview(pg,window,renderPreview(pg,window,density,measurer,editor::image))
                }
            }
        }
    }
    return result
}
