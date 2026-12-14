package pixel

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import kotlin.math.*

internal data class TransformLayers(val group:ImageBitmap,val window:ZoomWindow,
    val hull:List<Pt>,val background:ImageBitmap?=null)

// Only points on the convex hull can become extrema after rotation.
// Build both monotone chains once on the worker, including all box corners.
internal fun groupHull(items:List<Item>):List<Pt> {
    val points=items.flatMap { if(it.boxTool) it.corners() else it.pts }
        .sortedWith(compareBy<Pt> { it.x }.thenBy { it.y })
    if(points.size<=2) return points
    val hull=ArrayList<Pt>()
    fun chain(indices:IntProgression) {
        val start=hull.size
        for(i in indices) {
            val p=points[i]
            while(hull.size>=start+2) {
                val a=hull[hull.size-2]
                val b=hull.last()
                if((b.x-a.x)*(p.y-a.y)>(b.y-a.y)*(p.x-a.x)) break
                hull.removeAt(hull.lastIndex)
            }
            hull.add(p)
        }
        hull.removeAt(hull.lastIndex)
    }
    chain(points.indices)
    chain(points.indices.reversed())
    return hull
}

internal fun ObjectTransform.frame(bounds:SelectionFrame,hull:List<Pt>):SelectionFrame {
    if(degrees==0f) {
        val a=map(Pt(bounds.left,bounds.top))
        val b=map(Pt(bounds.right,bounds.bottom))
        return SelectionFrame(min(a.x,b.x),min(a.y,b.y),max(a.x,b.x),max(a.y,b.y))
    }
    val points=hull.map(::map)
    return SelectionFrame(points.minOf { it.x },points.minOf { it.y },points.maxOf { it.x },points.maxOf { it.y })
}

// Keep pixels outside the paper too. They may enter the page during a drag.
// Bound the texture even when the group extends far beyond the document.
internal fun groupWindow(bounds:SelectionFrame,width:Int,padding:Float=100f):ZoomWindow {
    val area=bounds.expand(padding)
    val scale=min(width/WIDTH,2046f/max(area.width,area.height))
    val x=floor(area.left*scale).toInt()
    val y=floor(area.top*scale).toInt()
    return ZoomWindow(scale,x,y,ceil(area.right*scale).toInt()-x,ceil(area.bottom*scale).toInt()-y)
}

@Composable
internal fun rememberTransformLayers(editor:Editor,width:Int,density:Density):State<TransformLayers?> {
    val page=editor.page
    val keys=editor.selected
    if(keys.isEmpty() || editor.multiPick) return remember { mutableStateOf(null) }
    val measurer=rememberTextMeasurer(100)
    // A changed selection or an edit gets a fresh state, so a late worker
    // can never put the previous gesture's pixels on the new page.
    val state=remember(page,keys,width,measurer) { mutableStateOf<TransformLayers?>(null) }
    val items=editor.selection
    LaunchedEffect(state) {
        if(!items.needsPreview()) return@LaunchedEffect
        val bounds=editor.selectionBounds ?: return@LaunchedEffect
        val layers=withContext(Dispatchers.Default) {
            val padding=items.maxOf { item ->
                when(item.tool) {
                    Tool.Pen -> item.penWidth(5f)+2f
                    Tool.Text,Tool.Axes,Tool.Arrow -> max(100f,item.width*2)
                    else -> item.width+2f
                }
            }
            val window=groupWindow(bounds,width,padding)
            val group=renderLayer(items,null,window,density,measurer,editor::image)
            ensureActive()
            TransformLayers(group,window,groupHull(items))
        }
        state.value=layers
        if(keys.size==page.items.size) return@LaunchedEffect
        val background=withContext(Dispatchers.Default) {
            val rest=page.items.filterNot { it.key in keys }
            if(!rest.needsPreview()) return@withContext null
            val factor=width/WIDTH
            val full=ZoomWindow(factor,0,0,width,ceil(HEIGHT*factor).toInt())
            renderLayer(rest,null,full,density,measurer,editor::image)
        }
        if(background!=null) state.value=layers.copy(background=background)
    }
    return state
}

internal fun DrawScope.drawGroup(layer:TransformLayers,t:ObjectTransform) {
    val w=layer.window
    withTransform({
        translate(t.dx,t.dy)
        rotate(t.degrees,t.pivot.offset())
        scale(t.sx,t.sy,t.pivot.offset())
        scale(1f/w.scale,1f/w.scale,Offset.Zero)
    }) {
        drawImage(layer.group,Offset(w.x.toFloat(),w.y.toFloat()))
    }
}
