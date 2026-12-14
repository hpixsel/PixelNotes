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
    /** A tool setting kept on this device between notebooks and launches. */
    private inner class Pref<T>(val name:String,default:T,parse:(String)->T?):kotlin.properties.ReadWriteProperty<Any?,T> {
        private val state=mutableStateOf(store?.setting(name)?.let(parse) ?: default)
        override fun getValue(thisRef:Any?,property:kotlin.reflect.KProperty<*>)=state.value
        override fun setValue(thisRef:Any?,property:kotlin.reflect.KProperty<*>,value:T) {
            state.value=value
            store?.setting(name,(value as? Enum<*>)?.name ?: value.toString())
        }
    }
    private fun pref(name:String,default:Float)=Pref(name,default) { it.toFloatOrNull() }
    private fun pref(name:String,default:Boolean)=Pref(name,default) { it.toBooleanStrictOrNull() }
    private inline fun <reified E:Enum<E>> pref(name:String,default:E)=Pref(name,default) { v -> enumValues<E>().firstOrNull { it.name==v } }
    var weight by pref("pen.width",4f)
    var markerWidth by pref("marker.width",24f)
    var shapeWidth by pref("shape.width",3f)
    var textSize by pref("text.size",28f)
    var straightMarker by pref("marker.straight",false)
    var smoothing by pref("pen.smoothing",Smoothing.Off)
    /** Scratching over writing with the pen deletes it, as on iPad. */
    var scribbleErase by pref("pen.scribble",true)
    private var previousSample=Pt(0f,0f)
    var eraserRadius by pref("eraser.size",12f)
    var eraseFilter by pref("eraser.filter",EraseFilter.All)
    var eraseArea by pref("eraser.area",false)
    /** Area eraser: what is left of each cut stroke, keyed by the original stroke. */
    var pieces by mutableStateOf(emptyMap<String,List<Item>>())
    private var lastErase:Pt?=null
    /** Where the eraser reaches: shown while erasing and while the pen hovers. */
    var eraserAt by mutableStateOf<Pt?>(null)
    var cropKey by mutableStateOf<String?>(null)
    var crop by mutableStateOf(FULL_CROP)
    private var cropGrab:Set<Grip>?=null
    // A dragged axes grip (see axesHandles) and the page before the drag, for one undo step.
    private var axesPart=-1
    private var axesBase:Page?=null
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
    var angleLock by pref("shape.angleLock",false)
    var strokeAlpha by pref("pen.opacity",1f)
    var markerAlpha by pref("marker.opacity",1f)
    val penColor get()=withOpacity(ink,strokeAlpha)
    val markerColor get()=withOpacity(ink,markerAlpha)
    var nib by pref("pen.nib",Nib.Pressure)
    var pull by mutableFloatStateOf(0f)
    /** Short-lived feedback the workspace animates: what changed, what disappeared, what to announce. */
    class Flash(val page:String,val frame:SelectionFrame)
    class Fade(val page:String,val items:List<Item>)
    class Notice(val text:String,val undo:Boolean)
    var flash by mutableStateOf<Flash?>(null)
    var fade by mutableStateOf<Fade?>(null)
    var notice by mutableStateOf<Notice?>(null)
    /** Target scroll position the workspace glides to after a page jump. */
    var glide by mutableStateOf<Float?>(null)
    var haptic:()->Unit={}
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
        store?.remember(book.key+"/"+page.section,page.key)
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
    fun step(by:Int) { inSection.let { s -> s.getOrNull(s.indexOf(index)+by)?.let(::glideTo) } }
    fun openSection(name:String) {
        val saved=store?.place(book.key+"/"+name)?.let { k -> book.pages.indexOfFirst { it.key==k && it.section==name } } ?: -1
        (if(saved>=0) saved else book.pages.indexOfFirst { it.section==name }).takeIf { it>=0 }?.let(::go)
    }
    /** Like [go], but the workspace scrolls there smoothly so the jump keeps its place in the stack. */
    fun glideTo(i:Int) {
        cancel(); selected=emptySet(); addedPage=null
        select(i)
        glide=clampY(-top(index)*scale*zoom)
    }
    fun addSection(name:String) {
        update(book.copy(pages=book.pages+Page(paper=page.paper,section=name)))
        go(book.pages.lastIndex)
    }
    fun deletePage() {
        val own=inSection
        if(own.size<2) return
        val gone=index
        val target=own.getOrNull(own.indexOf(gone)-1) ?: own[1]
        record(Step(page.key,pages=book.pages))
        go(target)
        update(book.copy(pages=book.pages.filterIndexed { i,_ -> i!=gone }))
        if(target>gone) index=target-1
        shift=Offset(shift.x,clampY(-top(index)*scale*zoom))
        notice=Notice("Usunięto stronę",true)
        haptic()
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
    var snap by pref("shape.snap",false)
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
        val items=selection.map { old ->
            val moved=transform.apply(old)
            // With snapping on, resized axes gain units on the paper grid instead of stretching them.
            if(snap && old.tool==Tool.Axes && !moved.oriented && transform.degrees==0f && (transform.sx!=1f || transform.sy!=1f)) {
                val fixed=transform.map(transform.pivot)
                val x=if(abs(moved.left-fixed.x)<=abs(moved.right-fixed.x)) moved.left else moved.right
                val y=if(abs(moved.top-fixed.y)<=abs(moved.bottom-fixed.y)) moved.top else moved.bottom
                moved.fitAxes(Pt(x,y),Pt(moved.left+moved.right-x,moved.top+moved.bottom-y))
            } else moved
        }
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
    /** One undo step for the whole notebook: a page's earlier content, or the earlier page list after a page delete. */
    private class Step(val key:String,val page:Page?=null,val pages:List<Page>?=null)
    private val undo=mutableStateListOf<Step>()
    private val redo=mutableStateListOf<Step>()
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
        record(Step(page.key,page=page))
        replace(p)
    }
    private fun record(s:Step) { push(undo,s); redo.clear() }
    private fun push(stack:MutableList<Step>,s:Step) {
        if(stack.size>=100) stack.removeAt(0)
        stack.add(s)
    }
    private fun replace(p:Page)=update(book.copy(pages=book.pages.toMutableList().apply { set(index,p) }))
    /** Undo or redo the notebook's last change, scrolling to its page when it is out of view. */
    fun history(back:Boolean) {
        val src=if(back) undo else redo
        val dst=if(back) redo else undo
        while(src.isNotEmpty()) {
            val s=src.removeAt(src.lastIndex)
            cancel(); selected=emptySet()
            val pages=s.pages
            if(pages!=null) {
                push(dst,Step(page.key,pages=book.pages))
                index=index.coerceAtMost(pages.lastIndex)
                update(book.copy(pages=pages))
                val i=pages.indexOfFirst { it.key==s.key }.takeIf { it>=0 } ?: index
                if(i==index) { onPage(page.key); glide=clampY(-top(index)*scale*zoom) } else glideTo(i)
                notice=Notice(if(back)"Przywrócono stronę" else "Usunięto stronę",false)
                return
            }
            val i=book.pages.indexOfFirst { it.key==s.key }
            if(i<0) continue
            if(i!=index) {
                if(i in shown()) select(i) else glideTo(i)
                val own=inSection
                notice=Notice((if(back)"Cofnięto" else "Ponowiono")+" · str. ${own.indexOf(i)+1}",false)
            }
            val before=page
            push(dst,Step(page.key,page=before))
            val after=s.page!!.copy(section=before.section)
            replace(after)
            changedFrame(before,after)?.let { flash=Flash(after.key,it) }
            return
        }
    }
    fun go(i:Int) {
        glide=null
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
    fun choose(t:Tool) { backTool=null; cancel(); cropKey=null; selected=emptySet(); multiPick=false; tool=t; loadInk() }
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
        glide=null
        val oldZoom=zoom
        zoom=(zoom*factor).coerceIn(.5f,6f)
        val d=center-Offset(viewport.x/2,0f)
        val next=shift+pan+(d-shift)*(1f-zoom/oldZoom)
        val maxX=max(0f,(WIDTH*scale*zoom-viewport.x)/2)
        shift=Offset(next.x.coerceIn(-maxX,maxX),clampY(next.y))
        if(draft==null && gesture==null && selected.isEmpty()) select(at(viewport.y/2))
    }
    val startX get()=(viewport.x-WIDTH*scale*zoom)/2+shift.x
    // The tool to return to after a finger tap picked an object for editing.
    private var backTool:Tool?=null
    /** A finger tap on a shape, picture, chart or table selects it for editing; tapping empty paper afterwards returns to the previous tool. */
    fun tap(o:Offset):Boolean {
        if(tool==Tool.Select || cropping!=null) return false
        select(at(o.y))
        val p=raw(o)
        // Fingers pick only objects: writing, highlights and typed text stay put, and so do
        // full-page pictures such as imported PDF pages.
        val hit=page.items.lastOrNull { it.tool !in listOf(Tool.Pen,Tool.Marker,Tool.Text) && it.hit(p,12f/zoom+it.width/2) &&
            !(it.tool==Tool.Image && (it.right-it.left)*(it.bottom-it.top)>WIDTH*HEIGHT*.6f) } ?: return false
        val back=tool
        choose(Tool.Select)
        backTool=back
        selected=setOf(hit.key)
        haptic()
        return true
    }
    private fun raw(o:Offset,pressure:Float=1f)=Pt((o.x-startX)/(scale*zoom),(o.y-shift.y)/(scale*zoom)-top(index),pressure.coerceIn(.05f,2f))
    fun position(o:Offset,pressure:Float=1f):Pt {
        val p=raw(o,pressure)
        if(!snap || actual !in listOf(Tool.Line,Tool.Arrow,Tool.Rect,Tool.Ellipse,Tool.Polygon,Tool.Axes)) return p
        val axes=if(actual==Tool.Axes) null else page.items.lastOrNull { it.tool==Tool.Axes && it.contains(p,8f) && it.right>it.left && it.bottom>it.top }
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
        glide=null
        if(draft==null) select(at(o.y))
        addedPage=null
        pull=0f
        actual=if(erase) Tool.Erase else tool
        val p=position(o,pressure)
        // Selected axes show grips for their origin and units, also right after drawing them.
        if(!erase && !multiPick && (tool==Tool.Select || tool==Tool.Axes)) {
            val at=raw(o)
            val part=selection.singleOrNull()?.takeIf { it.tool==Tool.Axes }?.axesHandles()?.withIndex()
                ?.minByOrNull { it.value.distance(at) }?.takeIf { it.value.distance(at)<=16f*handleUnit }?.index
            if(part!=null) { axesPart=part; axesBase=page; return }
        }
        if(tool!=Tool.Select) selected=emptySet()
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
        axesBase?.let { base ->
            val old=page.items.firstOrNull { it.key in selected } ?: return
            val next=base.items.first { it.key==old.key }.dragAxes(axesPart,raw(o),snap)
            if(next.config!=old.config) {
                haptic()
                book=book.copy(pages=book.pages.toMutableList().apply { set(index,page.copy(items=page.items.map { if(it.key==old.key) next else it })) })
            }
            return
        }
        gesture?.let {
            val next=if(p.distance(it.start)>2f*it.unit) it.transform(p) else null
            if(next!=null && next.degrees!=0f && next.degrees%15f==0f && next.degrees!=preview?.degrees) haptic()
            preview=next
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
            Tool.Axes -> draft=draft?.let { if(snap) it.fitAxes(anchor,p,axes) else it.copy(pts=listOf(anchor,p)) }
            else -> draft=draft?.copy(pts=listOf(anchor,p))
        }
    }
    fun up() {
        if(cropping!=null) { cropGrab=null; return }
        if(gesture!=null) {
            preview?.let(::applyTransform)
        } else if(removed.isNotEmpty()) {
            if(pieces.isEmpty()) fade=Fade(page.key,page.items.filter { it.key in removed })
            change(page.copy(items=page.items.flatMap { if(it.key in removed) pieces[it.key].orEmpty() else listOf(it) }))
        }
        else draft?.let { d ->
            when(d.tool) {
                Tool.Polygon -> {
                    if(polygon==PolygonKind.Free) return
                    if(d.right-d.left>3f && d.bottom-d.top>3f) change(page.copy(items=page.items+d))
                }
                Tool.Select -> {
                    val hits=if(d.pts.first().distance(d.pts.last())<8f)
                        listOfNotNull(page.items.lastOrNull { it.hit(anchor,10f) })
                    else SelectionFrame(d.left,d.top,d.right,d.bottom).let { f -> page.items.filter { it.touches(f) } }
                    val keys=hits.map { it.key }.toSet()
                    selected=if(!multiPick) keys else if(keys.size==1 && keys.first() in selected)
                        selected-keys else selected+keys
                    if(selected.isEmpty()) backTool?.let { cancel(); choose(it) }
                }
                else -> {
                    val gone=if(d.tool==Tool.Pen && scribbleErase) scribbled(d.pts,page.items) else emptyList()
                    if(gone.isNotEmpty()) {
                        val keys=gone.mapTo(HashSet()) { it.key }
                        fade=Fade(page.key,gone+d)
                        change(page.copy(items=page.items.filterNot { it.key in keys }))
                        notice=Notice("Zamazano: ${gone.size}",true)
                        haptic()
                    }
                    else if(d.tool==Tool.Pen || d.tool==Tool.Marker || d.pts.first().distance(d.pts.last())>3f) {
                        change(page.copy(items=page.items+d))
                        if(d.tool==Tool.Axes || d.tool==Tool.Table) selected=setOf(d.key)
                    }
                }
            }
        }
        cancel()
    }
    fun finishPolygon() {
        draft?.takeIf { it.tool==Tool.Polygon && it.pts.size>=3 }?.let { change(page.copy(items=page.items+it)) }
        cancel()
    }
    private fun finishAxes() {
        val base=axesBase ?: return
        axesBase=null; axesPart=-1
        if(page.key==base.key && page!=base) { record(Step(base.key,page=base)); update(book) }
    }
    fun cancel() { finishAxes(); draft=null; gesture=null; preview=null; lastPan=Offset.Zero; removed=emptySet(); pieces=emptyMap(); lastErase=null; eraserAt=null }
}
