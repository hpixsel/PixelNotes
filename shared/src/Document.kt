package pixel

import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.UUID
import kotlin.math.*

fun id() = UUID.randomUUID().toString()
const val WIDTH = 1000f
const val HEIGHT = 1414f
const val WHITE = 0xffe6ebf4L
const val MINT = 0xff91e5c1L
const val VIOLET = 0xffb6a4ffL
const val GOLD = 0xffffce7bL
const val BLUE = 0xff76baffL
const val CORAL = 0xffff929dL

@Serializable data class Pt(val x: Float, val y: Float, val force: Float = 1f) {
    fun distance(p: Pt) = hypot(x-p.x, y-p.y)
    operator fun plus(p: Pt) = copy(x=x+p.x, y=y+p.y)
    operator fun minus(p: Pt) = copy(x=x-p.x, y=y-p.y)
}
@Serializable enum class Tool(val title: String) {
    Pen("Pióro"), Marker("Zakreślacz"), Erase("Gumka"), Select("Zaznacz"),
    Line("Odcinek"), Arrow("Strzałka"), Rect("Prostokąt"), Ellipse("Elipsa"),
    Axes("Układ XY"), Table("Tabela"), Polygon("Wielokąt"), Text("Tekst"), Image("Obraz"), Pan("Przesuń")
}
@Serializable data class Config(
    val xmin:Int = -5, val xmax:Int = 5, val ymin:Int = -5, val ymax:Int = 5,
    val dx:Int = 1, val dy:Int = 1, val grid:Boolean = true, val labels:Boolean = true
) {
    fun valid() = xmin in -10000..0 && xmax in 0..10000 && ymin in -10000..0 && ymax in 0..10000 &&
        dx in 1..10000 && dy in 1..10000 && xmax>xmin && ymax>ymin &&
        xmax-xmin <= 60*dx && ymax-ymin <= 60*dy
}
@Serializable data class Item(
    val tool:Tool, val pts:List<Pt>, val color:Long=WHITE, val width:Float=3f,
    val text:String="", val config:Config=Config(), val key:String=id(), val fill:Boolean=false
) {
    val left get()=pts.minOf { it.x }
    val right get()=pts.maxOf { it.x }
    val top get()=pts.minOf { it.y }
    val bottom get()=pts.maxOf { it.y }
    fun moved(d: Pt) = copy(pts=pts.map { it+d })
    fun contains(p:Pt, margin:Float=0f) = p.x in left-margin..right+margin && p.y in top-margin..bottom+margin
    fun hit(p: Pt, r:Float):Boolean {
        if (!contains(p,r)) return false
        if (tool !in listOf(Tool.Pen,Tool.Marker,Tool.Arrow,Tool.Line)) return true
        if (pts.first().distance(p)<=r) return true
        for(i in 1..pts.lastIndex) {
            val a=pts[i-1]
            val v=pts[i]-a
            val t=(((p.x-a.x)*v.x+(p.y-a.y)*v.y)/(v.x*v.x+v.y*v.y).coerceAtLeast(.001f)).coerceIn(0f,1f)
            if (p.distance(Pt(a.x+v.x*t,a.y+v.y*t))<=r) return true
        }
        return false
    }
}
@Serializable enum class Paper(val label:String) { Dots("Kropki"), Grid("Kratka"), Lines("Linie"), Blank("Gładki") }
@Serializable data class Page(val items:List<Item> = emptyList(), val paper:Paper=Paper.Dots, val key:String=id())
@Serializable data class Book(
    val title:String, val subject:String="", val pages:List<Page> = listOf(Page()),
    val key:String=id(), val revision:String=id(), val history:List<String> = emptyList(),
    val edited:Long=System.currentTimeMillis(), val deleted:Boolean=false, val review:String=""
) {
    fun change()=copy(revision=id(),history=history+revision,edited=System.currentTimeMillis())
}
@Serializable data class Library(val books:List<Book> = emptyList(), val format:Int=1)

const val LIMIT = 80*1024*1024
fun decode(bytes:ByteArray):Library {
    require(bytes.size<=LIMIT)
    val db=Json.decodeFromString<Library>(bytes.decodeToString())
    require(db.format==1 && db.books.distinctBy { it.key }.size==db.books.size)
    db.books.forEach { b ->
        require(b.pages.isNotEmpty() && b.pages.distinctBy { it.key }.size==b.pages.size)
        b.pages.forEach { page ->
            require(page.items.distinctBy { it.key }.size==page.items.size)
            page.items.forEach {
                require(it.config.valid() && it.pts.isNotEmpty() && it.width in .1f..100f)
                require(it.pts.all { p -> abs(p.x)<100000 && abs(p.y)<100000 && p.force in 0f..5f })
            }
        }
    }
    return db
}
fun Library.bytes()=Json.encodeToString(this).encodeToByteArray()

// Keep space for handwriting after an import, including all notebooks and trash.
@OptIn(ExperimentalSerializationApi::class)
fun Library.checkImport(candidate:Book,limit:Int=LIMIT-8*1024*1024) {
    val updated=copy(books=books.filterNot { it.key==candidate.key }+candidate)
    Json.encodeToStream(updated,object:java.io.OutputStream() {
        var count=0L
        override fun write(b:Int) = add(1)
        override fun write(b:ByteArray,off:Int,len:Int) = add(len)
        fun add(n:Int) {
            count+=n
            require(count<=limit) { "Za mało miejsca w bibliotece. Zachowano 8 MiB na pisanie." }
        }
    })
}

// Keep both descendants when two devices edited the same notebook offline.
fun merge(a:Library,b:Library):Library {
    val map=a.books.associateBy { it.key }.toMutableMap()
    for(next in b.books) {
        val old=map[next.key]
        when {
            old==null || old.revision in next.history -> map[next.key]=next
            next.revision==old.revision || next.revision in old.history -> Unit
            else -> {
                val (first,second)=listOf(old,next).sortedBy { it.revision }
                val fork=UUID.nameUUIDFromBytes((first.key+second.revision).toByteArray()).toString()
                map.putIfAbsent(fork,second.copy(key=fork,title=second.title+" · kopia",deleted=false))
                map[first.key]=first.copy(history=(first.history+second.history+second.revision).distinct())
            }
        }
    }
    return Library(map.values.sortedBy { it.key })
}
class Store(val dir:File) {
    private val file=File(dir,"library.json")
    private val backup=File(dir,"previous.json")
    fun read():Library {
        if(!file.exists() && !backup.exists()) return samples()
        return runCatching { decode(file.readBytes()) }.getOrElse {
            val restored=decode(backup.readBytes())
            if(file.exists()) Files.move(file.toPath(),File(dir,"broken-${id()}.json").toPath())
            restored
        }
    }
    @Synchronized fun write(db:Library) {
        dir.mkdirs()
        val data=db.bytes()
        require(data.size<=LIMIT) { "Biblioteka przekracza 80 MiB" }
        val tmp=File(dir,"next.tmp")
        tmp.outputStream().use { it.write(data); it.fd.sync() }
        if(file.exists()) {
            val prev=File(dir,"previous.tmp")
            file.copyTo(prev,overwrite=true)
            Files.move(prev.toPath(),backup.toPath(),REPLACE_EXISTING,ATOMIC_MOVE)
        }
        Files.move(tmp.toPath(),file.toPath(),REPLACE_EXISTING,ATOMIC_MOVE)
    }
}
