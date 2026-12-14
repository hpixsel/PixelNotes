package pixel

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.Modifier
import java.util.Base64
import kotlin.math.*

interface Platform {
    val version:String
    val ext:String
    fun openUrl(url:String)
    fun pickPdfs(store:Store,callback:(List<Book>)->Unit)
    fun readLibrary(store:Store,callback:(Library)->Unit)
    fun saveLibrary(store:Store,db:Library)
    fun pdfPage(file:java.io.File,index:Int):ImageBitmap
    fun save(name:String,data:ByteArray)
    fun pick(accept:String,callback:(String,ByteArray)->Unit)
    fun bitmap(data:ByteArray):ImageBitmap
    fun pages(data:ByteArray,pdf:Boolean):List<Item>
    fun png(bitmap:ImageBitmap):ByteArray
    /** The part of an encoded image between fractions l,t,r,b, in the source format where possible. */
    fun crop(data:ByteArray,l:Float,t:Float,r:Float,b:Float):ByteArray
    fun pointer(editor:Editor):Modifier
}

fun imageItem(data:ByteArray,ratio:Float):Item {
    val width=min(WIDTH,HEIGHT*ratio)
    return Item(Tool.Image,listOf(Pt(0f,0f),Pt(width,width/ratio)),text=Base64.getEncoder().encodeToString(data))
}
const val GAP=24f
class Editor(val platform:Platform, initial:Book, start:String?=null, val onPage:(String)->Unit={},
             val store:Store?=null, val saveBook:(Book)->Unit) {
    var book by mutableStateOf(initial)
    var index by mutableIntStateOf(initial.pages.indexOfFirst { it.key==start }.coerceAtLeast(0))
    val page get()=book.pages[index]
    var tool by mutableStateOf(Tool.Pen)
    private var inkState by mutableLongStateOf(if(page.pdf==null) WHITE else 0xff202634L)
    /** The current tool's color, remembered per tool on this device. */
    var ink:Long
        get()=inkState
        set(v) { inkState=v; if(tool.colored) store?.setting("color."+tool.name,v.toString(16)) }
    private fun loadInk() {
        val saved=store?.setting("color."+tool.name)?.toLongOrNull(16)?.takeIf { tool.colored } ?: return
        inkState=if(page.pdf!=null && saved==WHITE) 0xff202634L else saved
    }
    init { loadInk() }
    var weight by mutableFloatStateOf(4f)
    var markerWidth by mutableFloatStateOf(24f)
    var shapeWidth by mutableFloatStateOf(3f)
    var textSize by mutableFloatStateOf(28f)
    var straightMarker by mutableStateOf(false)
    var smoothing by mutableStateOf(Smoothing.Off)
    private var previousSample=Pt(0f,0f)
    var eraserRadius by mutableFloatStateOf(12f)
    var eraseFilter by mutableStateOf(EraseFilter.All)
    var eraseArea by mutableStateOf(false)
    /** Area eraser: what is left of each cut stroke, keyed by the original stroke. */
    var pieces by mutableStateOf(emptyMap<String,List<Item>>())
    private var lastErase:Pt?=null
    /** Where the eraser reaches: shown while erasing and while the pen hovers. */
    var eraserAt by mutableStateOf<Pt?>(null)
    var cropKey by mutableStateOf<String?>(null)
    var crop by mutableStateOf(FULL_CROP)
    private var cropGrab:Set<Grip>?=null
    private var cropFrom=Pt(0f,0f)
    val cropping get()=page.items.firstOrNull { it.key==cropKey }
    fun startCrop() { cropKey=selection.singleOrNull { it.tool==Tool.Image }?.key; crop=FULL_CROP }
    private fun cropPoint(o:Offset):Pt? {
        val box=cropping?.let { it.copy(pts=it.corners()).localBox() } ?: return null
        val l=box.local(position(o))
        return Pt(l.x/box.w,l.y/box.h)
    }
    fun applyCrop() {
        val item=cropping
        val c=crop
        cropKey=null
        if(item==null || c==FULL_CROP) return
        val data=runCatching { platform.crop(Base64.getDecoder().decode(item.text),c.left,c.top,c.right,c.bottom) }.getOrNull() ?: return
        change(page.copy(items=page.items.map { if(it.key==item.key) it.cropped(c,Base64.getEncoder().encodeToString(data)) else it }))
    }
    fun hover(o:Offset?,button:Boolean=false) {
        eraserAt=o?.takeIf { draft==null && gesture==null && (tool==Tool.Erase || button) }?.let { position(it) }
    }
    var polygon by mutableStateOf(PolygonKind.Free)
    var equalSides by mutableStateOf(false)
    var rectCorners by mutableIntStateOf(0)
    var angleLock by mutableStateOf(false)
    var strokeAlpha by mutableFloatStateOf(1f)
    var markerAlpha by mutableFloatStateOf(1f)
    val penColor get()=withOpacity(ink,strokeAlpha)
    val markerColor get()=withOpacity(ink,markerAlpha)
    var nib by mutableStateOf(Nib.Pressure)
    var pull by mutableFloatStateOf(0f)
    var addedPage by mutableStateOf<String?>(null)
    // Pages of the current tab are stacked vertically and scroll continuously.
    fun top(i:Int)=inSection.indexOf(i).coerceAtLeast(0)*(HEIGHT+GAP)
    val stack get()=inSection.size*(HEIGHT+GAP)-GAP
    val atBottom get()=shift.y+stack*scale*zoom<=viewport.y+1f
    fun shown():List<Int> {
        val own=inSection
        val slot=(HEIGHT+GAP)*scale*zoom
        val first=floor(-shift.y/slot).toInt().coerceIn(0,own.lastIndex)
        val last=floor((viewport.y-shift.y)/slot).toInt().coerceIn(first,own.lastIndex)
        return own.subList(first,last+1)
    }
    private fun at(y:Float)=inSection.let { it[floor((y-shift.y)/(scale*zoom)/(HEIGHT+GAP)).toInt().coerceIn(0,it.lastIndex)] }
    private fun clampY(y:Float)=y.coerceIn(min(0f,viewport.y-stack*scale*zoom-40),0f)
    private fun select(i:Int) {
        if(i==index) return
        cancel(); selected=emptySet(); cropKey=null
        val wasPdf=page.pdf!=null
        index=i
        if(wasPdf && page.pdf==null && ink==0xff202634L) inkState=WHITE
        if(page.pdf!=null && ink==WHITE) inkState=0xff202634L
        onPage(page.key)
    }
    fun resize(w:Float,h:Float) {
        val next=min(w/WIDTH,h/HEIGHT).coerceAtLeast(.01f)
        val first=viewport==Offset.Zero
        viewport=Offset(w,h)
        if(first || next!=scale) { scale=next; shift=Offset(0f,clampY(-top(index)*scale*zoom)) }
    }
    // Tabs are page labels: each tab pages and numbers only its own pages.
    val sections get()=book.pages.map { it.section }.distinct()
    val inSection get()=book.pages.indices.filter { book.pages[it].section==page.section }
    fun step(by:Int) { inSection.let { s -> s.getOrNull(s.indexOf(index)+by)?.let(::go) } }
    fun openSection(name:String) { book.pages.indexOfFirst { it.section==name }.takeIf { it>=0 }?.let(::go) }
    fun addSection(name:String) {
        update(book.copy(pages=book.pages+Page(paper=page.paper,section=name)))
        go(book.pages.lastIndex)
    }
    fun deletePage() {
        val own=inSection
        if(own.size<2) return
        val gone=index
        val target=own.getOrNull(own.indexOf(gone)-1) ?: own[1]
        go(target)
        update(book.copy(pages=book.pages.filterIndexed { i,_ -> i!=gone }))
        if(target>gone) index=target-1
        shift=Offset(shift.x,clampY(-top(index)*scale*zoom))
    }
    fun renameSection(name:String) {
        val old=page.section
        update(book.copy(pages=book.pages.map { if(it.section==old) it.copy(section=name) else it }))
    }
    fun finishPull() {
        val add=pull>=1f && atBottom && draft==null
        pull=0f
        if(add) {
            select(inSection.last())
            insert(listOf(Page(paper=page.paper)))
            addedPage=page.key
        }
    }
    fun undoAdd() {
        val before=inSection.dropLast(1).lastOrNull()
        if(addedPage==page.key && before!=null && page.items.isEmpty() && index==inSection.last()) {
            val current=book
            val gone=index
            go(before)
            update(current.copy(pages=current.pages.filterIndexed { i,_ -> i!=gone }))
        }
    }
    var fill by mutableStateOf(false)
    var snap by mutableStateOf(false)
    var axes by mutableStateOf(Config())
    var table by mutableStateOf(Config(0,3,0,4))
    var dialog by mutableStateOf("")
    var textStart=Pt(0f,0f)
    var scale by mutableFloatStateOf(1f)
    var zoom by mutableFloatStateOf(1f)
    var shift by mutableStateOf(Offset.Zero)
    var viewport by mutableStateOf(Offset.Zero)
    var draft by mutableStateOf<Item?>(null)
    var selected by mutableStateOf(emptySet<String>())
    var multiPick by mutableStateOf(false)
    var removed by mutableStateOf(emptySet<String>())
    private var gesture:ObjectGesture?=null
    var preview by mutableStateOf<ObjectTransform?>(null)
        private set
    val handleUnit get()=1f/zoom
    val canStretch get()=selection.singleOrNull()?.let {
        it.boxTool && it.tool!=Tool.Text && (!it.oriented || abs(it.localBox().x.x*it.localBox().x.y)<.0001f)
    }==true
    private fun beginGesture(p:Pt):Boolean {
        val bounds=selectionBounds ?: return false
        val grip=bounds.handles(handleUnit,canStretch).entries
            .minByOrNull { it.value.distance(p) }?.takeIf { it.value.distance(p)<=18f*handleUnit }?.key
            ?: if(bounds.expand(8f*handleUnit).contains(p)) Grip.Move else return false
        gesture=ObjectGesture(bounds,grip,p,handleUnit)
        return true
    }
    fun applyTransform(transform:ObjectTransform) {
        val items=selection.map(transform::apply)
        val frame=items.bounds() ?: return
        if(items.any { it.pts.any { p -> abs(p.x)>99000f || abs(p.y)>99000f } }) return
        // Keep the frame reachable even if the pointer leaves the canvas.
        fun correction(start:Float,end:Float,limit:Float):Float =
            if(end-start<=limit) max(-start,0f)+min(limit-end,0f)
            else (limit/2-(start+end)/2)
        val shift=Pt(correction(frame.left,frame.right,WIDTH),correction(frame.top,frame.bottom,HEIGHT))
        val changed=items.associateBy { it.key }
        styleSelected {
            val item=changed.getValue(it.key)
            if(shift.x==0f && shift.y==0f) item else item.moved(shift)
        }
    }
    private var anchor=Pt(0f,0f)
    private var actual=Tool.Pen
    private val undos=HashMap<String,androidx.compose.runtime.snapshots.SnapshotStateList<Page>>()
    private val redos=HashMap<String,androidx.compose.runtime.snapshots.SnapshotStateList<Page>>()
    private val undo get()=undos.getOrPut(page.key) { mutableStateListOf() }
    private val redo get()=redos.getOrPut(page.key) { mutableStateListOf() }
    val canUndo get()=undo.isNotEmpty()
    val canRedo get()=redo.isNotEmpty()
    val selection by derivedStateOf {
        val keys=selected
        if(keys.isEmpty()) emptyList() else page.items.filter { it.key in keys }
    }
    val selectionBounds by derivedStateOf { selection.bounds() }
    // Both the preview worker and the live canvas read this access-ordered map.
    // Synchronize individual accesses so decoding never holds the UI lock.
    private val images=java.util.Collections.synchronizedMap(object:LinkedHashMap<String,ImageBitmap>(5,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?)=size>DECODED_IMAGES
    })
    fun image(s:String)=runCatching { images.getOrPut(s) { platform.bitmap(Base64.getDecoder().decode(s)) } }.getOrNull()
    fun update(next:Book) { book=next.change(); saveBook(book) }
    fun change(p:Page) {
        if(p==page) return
        push(undo,page); redo.clear()
        replace(p)
    }
    private fun push(stack:MutableList<Page>,p:Page) {
        if(stack.size>=60) stack.removeAt(0)
        stack.add(p)
    }
    private fun replace(p:Page)=update(book.copy(pages=book.pages.toMutableList().apply { set(index,p) }))
    fun history(back:Boolean) {
        val src=if(back) undo else redo
        if(src.isEmpty()) return
        push(if(back) redo else undo,page)
        cancel(); selected=emptySet()
        replace(src.removeAt(src.lastIndex).copy(section=page.section))
    }
    fun go(i:Int) {
        addedPage=null
        pull=0f
        cancel(); selected=emptySet()
        select(i.coerceIn(book.pages.indices))
        shift=Offset(shift.x,clampY(-top(index)*scale*zoom))
    }
    fun reset() { zoom=1f; shift=Offset(0f,clampY(-top(index)*scale)) }
    fun insert(pages:List<Page>) {
        update(book.copy(pages=book.pages.toMutableList().apply { addAll(index+1,pages.map { it.copy(section=page.section) }) }))
        go(index+1)
    }
    fun choose(t:Tool) { cancel(); cropKey=null; selected=emptySet(); multiPick=false; tool=t; loadInk() }
    fun styleSelected(transform:(Item)->Item) {
        if(selected.isNotEmpty()) change(page.copy(items=page.items.map { if(it.key in selected) transform(it) else it }))
    }
    fun reorder(front:Boolean) {
        val (picked,rest)=page.items.partition { it.key in selected }
        change(page.copy(items=if(front) rest+picked else picked+rest))
    }
    fun editSelected(transform:(Item)->Item?) {
        change(page.copy(items=page.items.mapNotNull { if(it.key in selected) transform(it) else it }))
        selected=emptySet()
    }
    fun duplicate() {
        val copies=selection.map { it.moved(Pt(32f,48f)).copy(key=id()) }
        change(page.copy(items=page.items+copies))
        selected=copies.map { it.key }.toSet()
    }
    fun transform(center:Offset,pan:Offset,factor:Float) {
        val oldZoom=zoom
        zoom=(zoom*factor).coerceIn(1f,6f)
        val d=center-Offset(viewport.x/2,0f)
        val next=shift+pan+(d-shift)*(1f-zoom/oldZoom)
        val maxX=max(0f,(WIDTH*scale*zoom-viewport.x)/2)
        shift=Offset(next.x.coerceIn(-maxX,maxX),clampY(next.y))
        if(draft==null && gesture==null) select(at(viewport.y/2))
    }
    val startX get()=(viewport.x-WIDTH*scale*zoom)/2+shift.x
    fun position(o:Offset,pressure:Float=1f):Pt {
        val p=Pt((o.x-startX)/(scale*zoom),(o.y-shift.y)/(scale*zoom)-top(index),pressure.coerceIn(.05f,2f))
        if(!snap || actual !in listOf(Tool.Line,Tool.Arrow,Tool.Rect,Tool.Ellipse,Tool.Polygon)) return p
        val axes=page.items.lastOrNull { it.tool==Tool.Axes && it.contains(p,8f) && it.right>it.left && it.bottom>it.top }
        fun grid(v:Float,base:Float,step:Float)=base+round((v-base)/step)*step
        if(axes!=null) with(axes.config) {
            val box=if(axes.oriented) axes.localBox() else null
            val flat=box?.flat(axes) ?: axes
            val local=box?.local(p) ?: p
            if(!flat.contains(local,8f)) return p
            val x=(flat.right-flat.left)/(xmax-xmin)
            val y=(flat.bottom-flat.top)/(ymax-ymin)
            val snapped=Pt(grid(local.x,flat.left-xmin*x,x*dx),grid(local.y,flat.bottom+ymin*y,y*dy))
            return box?.world(snapped) ?: snapped
        }
        return Pt(grid(p.x,20f,24f),grid(p.y,20f,24f))
    }
    fun adjust(horizontal:Boolean,step:Int) {
        val target=selection.singleOrNull()
        val kind=target?.tool ?: tool
        if(kind!=Tool.Axes && kind!=Tool.Table) return
        val old=target?.config ?: if(kind==Tool.Table)table else axes
        val cfg=if(kind==Tool.Table) {
            if(horizontal)old.copy(xmax=(old.xmax+step).coerceIn(1,30))
            else old.copy(ymax=(old.ymax+step).coerceIn(1,30))
        } else if(horizontal) old.copy(dx=old.dx+step) else old.copy(dy=old.dy+step)
        if(!cfg.valid() || cfg==old) return
        if(target!=null) change(page.copy(items=page.items.map { if(it.key==target.key) it.copy(config=cfg) else it }))
        else if(kind==Tool.Table) table=cfg else axes=cfg
    }

    fun down(o:Offset,pressure:Float=1f,erase:Boolean=false) {
        if(cropping!=null) {
            val f=cropPoint(o) ?: return
            val box=cropping!!.let { it.copy(pts=it.corners()).localBox() }
            val reach=22f*handleUnit
            cropGrab=crop.grab(f,reach/box.w,reach/box.h)
            cropFrom=f
            return
        }
        if(draft==null) select(at(o.y))
        addedPage=null
        pull=0f
        if(tool!=Tool.Select) selected=emptySet()
        actual=if(erase) Tool.Erase else tool
        val p=position(o,pressure)
        lastPan=o
        anchor=p
        previousSample=p
        if(p.x !in 0f..WIDTH || p.y !in 0f..HEIGHT) return
        when(actual) {
            Tool.Text -> { textStart=p; dialog="text" }
            Tool.Erase -> erase(p)
            Tool.Pan -> Unit
            Tool.Polygon -> {
                if(polygon!=PolygonKind.Free) {
                    draft=Item(actual,listOf(p),ink,shapeWidth,fill=fill)
                    return
                }
                val points=draft?.pts.orEmpty()
                if(points.size>=3 && points.first().distance(p)<20f) finishPolygon()
                else draft=Item(actual,points+p,ink,shapeWidth,fill=fill)
            }
            Tool.Select -> {
                if(multiPick || !beginGesture(p)) {
                    if(!multiPick) selected=emptySet()
                    draft=Item(actual,listOf(p,p),MINT,2f)
                }
            }
            else -> draft=Item(actual,listOf(p),
                when(actual) { Tool.Pen->penColor; Tool.Marker->markerColor; else->ink },
                when(actual) { Tool.Pen->weight; Tool.Marker->markerWidth; else->shapeWidth },
                config=if(actual==Tool.Table)table else axes,fill=fill,nib=if(actual==Tool.Pen)nib else Nib.Pressure)
                .withCorners(rectCorners)
        }
    }
    private fun erase(p:Pt) {
        eraserAt=p
        if(eraseArea) return cutArea(p)
        val it=page.items.lastOrNull { eraseFilter.accepts(it.tool) && it.key !in removed && it.hit(p,eraserRadius/zoom+it.width/2) }
        if(it!=null) removed=removed+it.key
    }
    private fun cutArea(p:Pt) {
        val r=eraserRadius/zoom
        val from=lastErase ?: p
        lastErase=p
        val steps=ceil(from.distance(p)/(r/2)).toInt().coerceIn(1,200)
        var next=pieces
        for(item in page.items) {
            if(!eraseFilter.accepts(item.tool)) continue
            var parts=next[item.key] ?: listOf(item)
            var touched=false
            for(s in 1..steps) {
                val t=s.toFloat()/steps
                val c=Pt(from.x+(p.x-from.x)*t,from.y+(p.y-from.y)*t)
                parts=parts.flatMap { part -> part.cut(c,r+part.width/2)?.also { touched=true } ?: listOf(part) }
            }
            if(touched) next=next+(item.key to parts)
        }
        if(next!==pieces) { pieces=next; removed=next.keys }
    }
    private var lastPan=Offset.Zero
    fun move(o:Offset,pressure:Float=1f) {
        if(cropping!=null) {
            val f=cropPoint(o) ?: return
            cropGrab?.let { crop=crop.dragCrop(it,f-cropFrom); cropFrom=f }
            return
        }
        val p=position(o,pressure)
        gesture?.let {
            preview=if(p.distance(it.start)>2f*it.unit) it.transform(p) else null
            return
        }
        when(actual) {
            Tool.Pan -> { if(lastPan!=Offset.Zero) transform(o,o-lastPan,1f); lastPan=o }
            Tool.Erase -> erase(p)
            Tool.Text -> Unit
            Tool.Polygon -> if(polygon!=PolygonKind.Free) {
                draft=draft?.copy(pts=polygon.vertices(anchor,p))
            }
            Tool.Pen,Tool.Marker -> draft?.let {
                if(actual==Tool.Marker && straightMarker) draft=it.copy(pts=listOf(anchor,p))
                else if(it.pts.last().distance(p)>.35f) {
                    val points=if(actual==Tool.Pen) smoothing.append(it.pts,previousSample,p) else it.pts+p
                    previousSample=it.pts.last()
                    draft=it.copy(pts=points)
                }
            }
            Tool.Line,Tool.Arrow -> draft=draft?.copy(pts=listOf(anchor,if(angleLock) angleEndpoint(anchor,p) else p))
            Tool.Rect,Tool.Ellipse -> draft=draft?.copy(pts=listOf(anchor,if(equalSides) squareEndpoint(anchor,p) else p))
            else -> draft=draft?.copy(pts=listOf(anchor,p))
        }
    }
    fun up() {
        if(cropping!=null) { cropGrab=null; return }
        if(gesture!=null) {
            preview?.let(::applyTransform)
        } else if(removed.isNotEmpty()) change(page.copy(items=page.items.flatMap { if(it.key in removed) pieces[it.key].orEmpty() else listOf(it) }))
        else draft?.let { d ->
            when(d.tool) {
                Tool.Polygon -> {
                    if(polygon==PolygonKind.Free) return
                    if(d.right-d.left>3f && d.bottom-d.top>3f) change(page.copy(items=page.items+d))
                }
                Tool.Select -> {
                    val hits=if(d.pts.first().distance(d.pts.last())<8f)
                        listOfNotNull(page.items.lastOrNull { it.hit(anchor,10f) })
                    else page.items.filter { it.pts.all { p -> d.contains(p) } }
                    val keys=hits.map { it.key }.toSet()
                    selected=if(!multiPick) keys else if(keys.size==1 && keys.first() in selected)
                        selected-keys else selected+keys
                }
                else -> if(d.tool==Tool.Pen || d.tool==Tool.Marker || d.pts.first().distance(d.pts.last())>3f)
                    {
                        change(page.copy(items=page.items+d))
                        if(d.tool==Tool.Axes || d.tool==Tool.Table) selected=setOf(d.key)
                    }
            }
        }
        cancel()
    }
    fun finishPolygon() {
        draft?.takeIf { it.tool==Tool.Polygon && it.pts.size>=3 }?.let { change(page.copy(items=page.items+it)) }
        cancel()
    }
    fun cancel() { draft=null; gesture=null; preview=null; lastPan=Offset.Zero; removed=emptySet(); pieces=emptyMap(); lastErase=null; eraserAt=null }
}
