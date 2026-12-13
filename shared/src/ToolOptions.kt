package pixel

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class EraseFilter(val title:String) {
    All("Wszystko poza zdjęciami"), Ink("Tylko pismo"), Marker("Tylko zakreślacz"), Shapes("Tylko figury");
    fun accepts(tool:Tool)=when(this) {
        All -> tool!=Tool.Image
        Ink -> tool==Tool.Pen
        Marker -> tool==Tool.Marker
        Shapes -> tool in listOf(Tool.Rect,Tool.Ellipse,Tool.Polygon,Tool.Line,Tool.Arrow,Tool.Axes,Tool.Table)
    }
}

enum class PolygonKind(val title:String,val sides:Int) {
    Free("Dowolny",0), Triangle("Trójkąt",3), Right("Prostokątny",3), Diamond("Romb",4),
    Pentagon("Pięciokąt",5), Hexagon("Sześciokąt",6), Octagon("Ośmiokąt",8), Star("Gwiazda",10);

    fun vertices(a:Pt,b:Pt):List<Pt> {
        require(this!=Free)
        if(this==Right) return listOf(a,Pt(a.x,b.y),b)
        val unit=List(sides) { i ->
            val theta=i*2*PI/sides - PI/2
            val radius=if(this==Star && i%2==1) .44f else 1f
            Pt(radius*cos(theta).toFloat(),radius*sin(theta).toFloat())
        }
        val left=unit.minOf { it.x }
        val top=unit.minOf { it.y }
        val width=unit.maxOf { it.x }-left
        val height=unit.maxOf { it.y }-top
        return unit.map { Pt(min(a.x,b.x)+abs(a.x-b.x)*(it.x-left)/width,
            min(a.y,b.y)+abs(a.y-b.y)*(it.y-top)/height) }
    }
}

fun angleEndpoint(a:Pt,b:Pt):Pt {
    val dx=b.x-a.x
    val dy=b.y-a.y
    return when {
        abs(dy)<abs(dx)*.414214f -> Pt(b.x,a.y)
        abs(dx)<abs(dy)*.414214f -> Pt(a.x,b.y)
        else -> squareEndpoint(a,b)
    }
}
fun squareEndpoint(a:Pt,b:Pt):Pt {
    val size=min(abs(b.x-a.x),abs(b.y-a.y))
    return Pt(a.x+size*sign(b.x-a.x),a.y+size*sign(b.y-a.y))
}
fun withOpacity(color:Long,opacity:Float)=(color and 0xffffffL) or ((opacity*255).roundToLong().coerceIn(1,255) shl 24)
fun parseInk(hex:String):Long?=hex.trim().removePrefix("#").takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }
    ?.toLong(16)?.or(0xff000000L)

enum class Smoothing(val title:String,val blend:Float) {
    Off("Bez wygładzania",0f), Gentle("Delikatne",.18f), Strong("Mocne",.33f);

    // Keep tips, corners and pressure. Filter only the newest interior sample.
    fun append(points:List<Pt>,previous:Pt,next:Pt):List<Pt> {
        if(this==Off || points.size<2) return points+next
        val mid=points.last()
        val a=mid-previous
        val b=next-mid
        if(a.x*b.x+a.y*b.y<=0f || previous.distance(mid)>12f || mid.distance(next)>12f) return points+next
        val smooth=mid.copy(x=mid.x+(b.x-a.x)*blend,y=mid.y+(b.y-a.y)*blend)
        return points.toMutableList().apply { set(lastIndex,smooth); add(next) }
    }
}

@Serializable data class Favorite(val nib:Nib,val color:Long,val size:Float,val opacity:Float,
                                  val smoothing:Smoothing=Smoothing.Off) {
    fun applyTo(e:Editor) {
        e.choose(Tool.Pen)
        e.nib=nib; e.ink=color; e.weight=size; e.strokeAlpha=opacity
        e.smoothing=smoothing
    }
}
fun Editor.favorite()=Favorite(nib,ink,weight,strokeAlpha,smoothing)
private val Store.favoritesFile get()=File(dir,"pen-favorites.json")
fun Store.favorites():List<Favorite> = runCatching {
    Json.decodeFromString<List<Favorite>>(favoritesFile.readText()).filter {
        it.size in .5f..16f && it.color in 0xff000000L..0xffffffffL && it.opacity in .1f..1f
    }.distinct().take(6)
}.getOrDefault(emptyList())

fun Store.writeFavorites(values:List<Favorite>) {
    dir.mkdirs()
    val tmp=File(dir,"pen-favorites.tmp")
    tmp.writeText(Json.encodeToString(values))
    Files.move(tmp.toPath(),favoritesFile.toPath(),StandardCopyOption.REPLACE_EXISTING)
}
