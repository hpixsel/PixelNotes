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
@Serializable enum class Nib(val title:String,val detail:String) {
    Pressure("Pióro","Nacisk zmienia grubość"),
    Mono("Cienkopis","Stała szerokość linii"),
    Pencil("Ołówek","Ziarnisty ślad, mocniejszy przy nacisku"),
    Brush("Pędzel","Wyraźny kontrast grubości")
}
@Serializable data class Item(
    val tool:Tool, val pts:List<Pt>, val color:Long=WHITE, val width:Float=3f,
    val text:String="", val config:Config=Config(), val key:String=id(), val fill:Boolean=false,
    val nib:Nib=Nib.Pressure
) {
    val left get()=pts.minOf { it.x }
    val right get()=pts.maxOf { it.x }
    val top get()=pts.minOf { it.y }
    val bottom get()=pts.maxOf { it.y }
    fun moved(d: Pt) = copy(pts=pts.map { it+d })
    fun contains(p:Pt, margin:Float=0f) = p.x in left-margin..right+margin && p.y in top-margin..bottom+margin
    fun hit(p: Pt, r:Float):Boolean {
        if (!contains(p,r)) return false
        if(oriented) {
            val box=localBox()
            return box.flat(this).hit(box.local(p),r)
        }
        if(tool==Tool.Rect && cornerPercent>0) {
            val radius=cornerRadius
            val dx=max(0f,radius-min(p.x-left,right-p.x))
            val dy=max(0f,radius-min(p.y-top,bottom-p.y))
            return hypot(dx,dy)<=radius+r
        }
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
// Older clients reject unknown JSON fields. Rectangles can use the existing
// tool-specific payload and still display as plain rectangles on those clients.
val Item.cornerPercent:Int get()=if(tool==Tool.Rect && text.startsWith("corners:"))
    text.substringAfter(':').toIntOrNull()?.coerceIn(0,50) ?: 0 else 0
val Item.cornerRadius:Float get()=min(right-left,bottom-top)*(cornerPercent/100f)
fun Item.withCorners(percent:Int):Item {
    if(tool!=Tool.Rect) return this
    val value=percent.coerceIn(0,50)
    return copy(text=if(value==0) "" else "corners:$value")
}
@Serializable enum class Paper(val label:String) { Dots("Kropki"), Grid("Kratka"), Lines("Linie"), Blank("Gładki") }
@Serializable data class Page(val items:List<Item> = emptyList(), val paper:Paper=Paper.Dots, val key:String=id(),
    val pdf:String?=null, val pdfIndex:Int=0, val section:String="")
@Serializable data class Book(
    val title:String, val subject:String="", val pages:List<Page> = listOf(Page()),
    val key:String=id(), val revision:String=id(), val history:List<String> = emptyList(),
    // Always written: a time-based default would be dropped when saved in the same millisecond.
    @OptIn(ExperimentalSerializationApi::class) @EncodeDefault val edited:Long=System.currentTimeMillis(), val deleted:Boolean=false, val review:String=""
) {
    fun change()=copy(revision=id(),history=history+revision,edited=System.currentTimeMillis())
}
@Serializable data class Library(val books:List<Book> = emptyList(), val format:Int=1)

const val LIMIT = 160*1024*1024
fun Book.check() {
    require(pages.isNotEmpty() && pages.distinctBy { it.key }.size==pages.size)
    pages.forEach { page ->
        require(page.pdf==null || (page.pdf.matches(Regex("[0-9a-f]{64}")) && page.pdfIndex in 0..9999))
        require(page.items.distinctBy { it.key }.size==page.items.size)
        page.items.forEach {
            require(it.config.valid() && it.pts.isNotEmpty() && it.width in .1f..100f)
            require(it.pts.all { p -> abs(p.x)<100000 && abs(p.y)<100000 && p.force in 0f..5f })
        }
    }
}
fun decode(bytes:ByteArray):Library {
    require(bytes.size<=LIMIT)
    val db=Json.decodeFromString<Library>(bytes.decodeToString())
    require(db.format==1 && db.books.distinctBy { it.key }.size==db.books.size)
    db.books.forEach { it.check() }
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
// One file per notebook, so a stroke rewrites only its own notebook. Each file keeps its previous version.
class Store(val dir:File) {
    private val legacy=File(dir,"library.json")
    private val legacyBackup=File(dir,"previous.json")
    private val folder=File(dir,"books")
    private val ready=File(folder,".complete")
    private val written=HashMap<String,Book>()
    private fun name(key:String)=if(key.matches(Regex("[A-Za-z0-9-]{1,100}"))) key
        else java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun load(f:File)=Json.decodeFromString<Book>(f.readText()).also { it.check() }
    @Synchronized fun read():Library {
        written.clear()
        if(!ready.exists()) return readLegacy()
        val names=folder.listFiles().orEmpty().map { it.name }
            .filter { it.endsWith(".json") || it.endsWith(".prev") }.map { it.substringBeforeLast('.') }.toSortedSet()
        val books=names.mapNotNull { n ->
            val current=File(folder,"$n.json")
            val previous=File(folder,"$n.prev")
            runCatching { load(current) }.getOrElse {
                if(current.exists()) Files.move(current.toPath(),File(dir,"broken-${id()}.json").toPath())
                runCatching { load(previous) }.getOrNull()
            }
        }.distinctBy { it.key }
        return Library(books.sortedBy { it.key }).also { db -> db.books.forEach { written[it.key]=it } }
    }
    private fun readLegacy():Library {
        if(!legacy.exists() && !legacyBackup.exists()) return samples()
        return runCatching { decode(legacy.readBytes()) }.getOrElse {
            val restored=decode(legacyBackup.readBytes())
            if(legacy.exists()) Files.move(legacy.toPath(),File(dir,"broken-${id()}.json").toPath())
            restored
        }
    }
    // Last viewed page per notebook and tab, tool settings and the library filter
    // stay on this device and are not synced.
    private val places=Prefs(File(dir,"places.properties"))
    private val settings=Prefs(File(dir,"settings.properties"))
    fun place(book:String):String?=places[book]
    fun remember(book:String,page:String)=places.set(book,page)
    fun setting(name:String):String?=settings[name]
    fun setting(name:String,value:String)=settings.set(name,value)
    /** Waits until preferences reach the disk. */
    fun flush() { places.flush(); settings.flush() }
    @Synchronized fun write(db:Library) {
        folder.mkdirs()
        for(b in db.books) if(written[b.key]!==b) {
            val n=name(b.key)
            val tmp=File(folder,"$n.tmp")
            tmp.outputStream().use { it.write(Json.encodeToString(b).encodeToByteArray()); it.fd.sync() }
            val current=File(folder,"$n.json")
            if(current.exists()) Files.move(current.toPath(),File(folder,"$n.prev").toPath(),REPLACE_EXISTING,ATOMIC_MOVE)
            Files.move(tmp.toPath(),current.toPath(),REPLACE_EXISTING,ATOMIC_MOVE)
            written[b.key]=b
        }
        val keys=db.books.mapTo(HashSet()) { it.key }
        for(k in written.keys.filter { it !in keys }) {
            val n=name(k)
            File(folder,"$n.json").takeIf { it.exists() }?.let { Files.move(it.toPath(),File(folder,"$n.removed").toPath(),REPLACE_EXISTING) }
            File(folder,"$n.prev").delete()
            written.remove(k)
        }
        if(!ready.exists()) {
            ready.createNewFile()
            if(legacy.exists()) Files.move(legacy.toPath(),File(dir,"library-v1.json").toPath(),REPLACE_EXISTING)
        }
    }
}

private fun near(a:Pt,b:Pt,c:Pt):Float {
    val v=b-a
    val t=(((c.x-a.x)*v.x+(c.y-a.y)*v.y)/(v.x*v.x+v.y*v.y).coerceAtLeast(.001f)).coerceIn(0f,1f)
    return c.distance(Pt(a.x+v.x*t,a.y+v.y*t))
}
/** Area eraser: the parts of a freehand stroke left outside a circle, or null when the circle misses it. */
fun Item.cut(c:Pt,r:Float):List<Item>? {
    if(tool!=Tool.Pen && tool!=Tool.Marker || !contains(c,r)) return null
    if(pts.first().distance(c)>r && (1..pts.lastIndex).none { near(pts[it-1],pts[it],c)<=r }) return null
    val runs=mutableListOf<List<Pt>>()
    var run=mutableListOf<Pt>()
    fun keep(p:Pt) {
        if(p.distance(c)>r) run.add(p)
        else if(run.isNotEmpty()) { runs.add(run); run=mutableListOf() }
    }
    keep(pts.first())
    for(i in 1..pts.lastIndex) {
        val a=pts[i-1]; val b=pts[i]
        // Imported strokes are simplified, so long segments are resampled where the circle crosses them.
        if(near(a,b,c)<=r) {
            val n=ceil(a.distance(b)/(r/4).coerceAtLeast(.25f)).toInt().coerceIn(1,4000)
            for(k in 1 until n) { val t=k.toFloat()/n; keep(Pt(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t,a.force+(b.force-a.force)*t)) }
        }
        keep(b)
    }
    if(run.isNotEmpty()) runs.add(run)
    return runs.filter { it.size>=2 }.map { copy(pts=it,key=id()) }
}

/** Device preferences: read once, changed in memory, written by one background thread so a slider never waits for the disk. */
private class Prefs(val file:File) {
    private val values=java.util.Properties().apply { runCatching { file.inputStream().use(::load) } }
    private val queued=java.util.concurrent.atomic.AtomicBoolean()
    private val writer=java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it,"pixelnotes-prefs").apply { isDaemon=true } }
    operator fun get(key:String):String?=synchronized(values) { values.getProperty(key) }
    fun set(key:String,value:String) {
        synchronized(values) { if(values.getProperty(key)==value) return; values.setProperty(key,value) }
        if(queued.compareAndSet(false,true)) writer.execute {
            queued.set(false)
            val copy=synchronized(values) { values.clone() as java.util.Properties }
            runCatching {
                file.parentFile.mkdirs()
                val tmp=File(file.path+".tmp")
                tmp.outputStream().use { copy.store(it,null) }
                Files.move(tmp.toPath(),file.toPath(),REPLACE_EXISTING,ATOMIC_MOVE)
            }
        }
    }
    fun flush() { writer.submit {}.get() }
}
