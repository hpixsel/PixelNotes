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
    fun save(name:String,data:ByteArray)
    fun pick(accept:String,callback:(String,ByteArray)->Unit)
    fun bitmap(data:ByteArray):ImageBitmap
    fun pages(data:ByteArray,pdf:Boolean):List<Item>
    fun png(bitmap:ImageBitmap):ByteArray
    fun pointer(editor:Editor):Modifier
}

fun imageItem(data:ByteArray,ratio:Float):Item {
    val width=min(WIDTH,HEIGHT*ratio)
    return Item(Tool.Image,listOf(Pt(0f,0f),Pt(width,width/ratio)),text=Base64.getEncoder().encodeToString(data))
}
class Editor(val platform:Platform, initial:Book, val saveBook:(Book)->Unit) {
    var book by mutableStateOf(initial)
    var index by mutableIntStateOf(0)
    val page get()=book.pages[index]
    var tool by mutableStateOf(Tool.Pen)
    var ink by mutableLongStateOf(WHITE)
    var weight by mutableFloatStateOf(4f)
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
    var removed by mutableStateOf(emptySet<String>())
    var delta by mutableStateOf(Pt(0f,0f))
    private var moving=false
    private var anchor=Pt(0f,0f)
    private var actual=Tool.Pen
    private val undo=mutableStateListOf<Page>()
    private val redo=mutableStateListOf<Page>()
    val canUndo get()=undo.isNotEmpty()
    val canRedo get()=redo.isNotEmpty()
    val selection get()=page.items.filter { it.key in selected }
    private val images=object:LinkedHashMap<String,ImageBitmap>(5,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?)=size>3
    }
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
        replace(src.removeAt(src.lastIndex))
    }
    fun go(i:Int) {
        cancel(); selected=emptySet()
        undo.clear(); redo.clear()
        index=i.coerceIn(book.pages.indices)
        reset()
    }
    fun reset() { zoom=1f; shift=Offset.Zero }
    fun insert(pages:List<Page>) {
        update(book.copy(pages=book.pages.toMutableList().apply { addAll(index+1,pages) }))
        go(index+1)
    }
    fun choose(t:Tool) { cancel(); selected=emptySet(); tool=t }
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
        shift=Offset(next.x.coerceIn(-maxX,maxX),next.y.coerceIn(min(0f,viewport.y-HEIGHT*scale*zoom-40),0f))
    }
    val startX get()=(viewport.x-WIDTH*scale*zoom)/2+shift.x
    fun position(o:Offset,pressure:Float=1f):Pt {
        val p=Pt((o.x-startX)/(scale*zoom),(o.y-shift.y)/(scale*zoom),pressure.coerceIn(.05f,2f))
        if(!snap || actual !in listOf(Tool.Line,Tool.Arrow,Tool.Rect,Tool.Ellipse,Tool.Polygon)) return p
        val axes=page.items.lastOrNull { it.tool==Tool.Axes && it.contains(p,8f) && it.right>it.left && it.bottom>it.top }
        fun grid(v:Float,base:Float,step:Float)=base+round((v-base)/step)*step
        if(axes!=null) with(axes.config) {
            val x=(axes.right-axes.left)/(xmax-xmin)
            val y=(axes.bottom-axes.top)/(ymax-ymin)
            return Pt(grid(p.x,axes.left-xmin*x,x*dx),grid(p.y,axes.bottom+ymin*y,y*dy))
        }
        return Pt(grid(p.x,20f,24f),grid(p.y,20f,24f))
    }
    fun down(o:Offset,pressure:Float=1f,erase:Boolean=false) {
        actual=if(erase) Tool.Erase else tool
        val p=position(o,pressure)
        lastPan=o
        anchor=p
        if(p.x !in 0f..WIDTH || p.y !in 0f..HEIGHT) return
        when(actual) {
            Tool.Text -> { textStart=p; dialog="text" }
            Tool.Erase -> erase(p)
            Tool.Pan -> Unit
            Tool.Polygon -> {
                val points=draft?.pts.orEmpty()
                if(points.size>=3 && points.first().distance(p)<20f) finishPolygon()
                else draft=Item(actual,points+p,ink,weight,fill=fill)
            }
            Tool.Select -> {
                moving=selection.any { it.contains(p,10f) }
                if(!moving) {
                    selected=emptySet()
                    draft=Item(actual,listOf(p,p),MINT,2f)
                }
            }
            else -> draft=Item(actual,listOf(p),ink,if(actual==Tool.Marker) weight*6 else weight,
                config=if(actual==Tool.Table)table else axes,fill=fill)
        }
    }
    private fun erase(p:Pt) {
        val it=page.items.lastOrNull { it.tool!=Tool.Image && it.key !in removed && it.hit(p,12f/zoom+it.width/2) }
        if(it!=null) removed=removed+it.key
    }
    private var lastPan=Offset.Zero
    fun move(o:Offset,pressure:Float=1f) {
        val p=position(o,pressure)
        if(moving) { delta=p-anchor; return }
        when(actual) {
            Tool.Pan -> { if(lastPan!=Offset.Zero) transform(o,o-lastPan,1f); lastPan=o }
            Tool.Erase -> erase(p)
            Tool.Text,Tool.Polygon -> Unit
            Tool.Pen,Tool.Marker -> draft?.let { if(it.pts.last().distance(p)>.35f) draft=it.copy(pts=it.pts+p) }
            else -> draft=draft?.copy(pts=listOf(anchor,p))
        }
    }
    fun up() {
        if(moving) {
            val keys=selected
            change(page.copy(items=page.items.map { if(it.key in keys) it.moved(delta) else it }))
        } else if(removed.isNotEmpty()) change(page.copy(items=page.items.filterNot { it.key in removed }))
        else draft?.let { d ->
            when(d.tool) {
                Tool.Polygon -> return
                Tool.Select -> {
                    val hits=if(d.pts.first().distance(d.pts.last())<8f)
                        listOfNotNull(page.items.lastOrNull { it.hit(anchor,10f) })
                    else page.items.filter { it.pts.all { p -> d.contains(p) } }
                    selected=hits.map { it.key }.toSet()
                }
                else -> if(d.tool==Tool.Pen || d.tool==Tool.Marker || d.pts.first().distance(d.pts.last())>3f)
                    change(page.copy(items=page.items+d))
            }
        }
        cancel()
    }
    fun finishPolygon() {
        draft?.takeIf { it.tool==Tool.Polygon && it.pts.size>=3 }?.let { change(page.copy(items=page.items+it)) }
        cancel()
    }
    fun cancel() { draft=null; moving=false; lastPan=Offset.Zero; delta=Pt(0f,0f); removed=emptySet() }
}
