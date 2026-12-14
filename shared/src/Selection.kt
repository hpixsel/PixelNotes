package pixel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*

// Box tools normally store two opposite points. After rotating or reflecting,
// store four corners in local TL, TR, BR, BL order. The original bitmap, text
// and table/axis parameters remain untouched.
val Item.boxTool get()=when(tool) {
    Tool.Image,Tool.Text,Tool.Rect,Tool.Ellipse,Tool.Axes,Tool.Table -> true
    else -> false
}
val Tool.colored get()=this !in listOf(Tool.Erase,Tool.Select,Tool.Pan,Tool.Image)
val Item.oriented get()=boxTool && pts.size==4
fun Item.corners()=if(oriented) pts else listOf(Pt(left,top),Pt(right,top),Pt(right,bottom),Pt(left,bottom))

data class LocalBox(val origin:Pt,val x:Pt,val y:Pt,val w:Float,val h:Float) {
    fun local(p:Pt):Pt {
        val d=p-origin
        return Pt(d.x*x.x+d.y*x.y,d.x*y.x+d.y*y.y,p.force)
    }
    fun world(p:Pt)=Pt(origin.x+p.x*x.x+p.y*y.x,origin.y+p.x*x.y+p.y*y.y,p.force)
    val angle get()=atan2(x.y,x.x)*180f/PI.toFloat()
    val handedness get()=if(x.x*y.y-x.y*y.x<0f)-1f else 1f
    fun flat(item:Item)=item.copy(pts=listOf(Pt(0f,0f),Pt(w,h)))
}
fun Item.localBox():LocalBox {
    val a=pts[0]
    val w=a.distance(pts[1]).coerceAtLeast(.001f)
    val h=a.distance(pts[3]).coerceAtLeast(.001f)
    val u=pts[1]-a
    val v=pts[3]-a
    return LocalBox(a,Pt(u.x/w,u.y/w),Pt(v.x/h,v.y/h),w,h)
}

data class SelectionFrame(val left:Float,val top:Float,val right:Float,val bottom:Float) {
    val center get()=Pt((left+right)/2,(top+bottom)/2)
    val width get()=right-left
    val height get()=bottom-top
    fun contains(p:Pt)=p.x in left..right && p.y in top..bottom
    fun expand(d:Float)=SelectionFrame(left-d,top-d,right+d,bottom+d)
    fun at(x:Int,y:Int)=Pt(center.x+x*width/2,center.y+y*height/2)
    fun handleFrame(unit:Float):SelectionFrame {
        val margin=10f*unit
        val w=max(30f*unit,width/2+margin)
        val h=max(30f*unit,height/2+margin)
        return SelectionFrame((center.x-w).coerceAtLeast(margin),(center.y-h).coerceAtLeast(margin),
            (center.x+w).coerceAtMost(WIDTH-margin),(center.y+h).coerceAtMost(HEIGHT-margin))
    }
}
fun List<Item>.bounds():SelectionFrame? {
    if(isEmpty()) return null
    return SelectionFrame(minOf { it.left },minOf { it.top },maxOf { it.right },maxOf { it.bottom })
}

enum class Grip(val x:Int,val y:Int) {
    NW(-1,-1),NE(1,-1),SE(1,1),SW(-1,1),Rotate(0,0),
    Left(-1,0),Right(1,0),Top(0,-1),Bottom(0,1),Move(0,0)
}
fun SelectionFrame.handles(unit:Float,stretch:Boolean):Map<Grip,Pt> {
    val f=handleFrame(unit)
    return buildMap {
        for(g in Grip.entries) when(g) {
            Grip.Rotate -> {
                val y=when {
                    f.top>54*unit -> f.top-38*unit
                    f.bottom<HEIGHT-54*unit -> f.bottom+38*unit
                    else -> f.top+42*unit
                }
                put(g,Pt(f.center.x,y))
            }
            Grip.Move -> Unit
            else -> if(g.x*g.y!=0 || stretch && (if(g.x==0)f.width else f.height)>90*unit)
                put(g,f.at(g.x,g.y))
        }
    }
}

data class ObjectTransform(val pivot:Pt=Pt(0f,0f),val dx:Float=0f,val dy:Float=0f,
                           val sx:Float=1f,val sy:Float=1f,val degrees:Float=0f) {
    private val c=cos(degrees*PI/180).toFloat()
    private val s=sin(degrees*PI/180).toFloat()
    fun map(p:Pt):Pt {
        val x=(p.x-pivot.x)*sx
        val y=(p.y-pivot.y)*sy
        return Pt(pivot.x+dx+c*x-s*y,pivot.y+dy+s*x+c*y,p.force)
    }
    fun apply(item:Item):Item {
        val outline=item.boxTool && (degrees!=0f || sx<0 || sy<0)
        val points=if(outline)item.corners() else item.pts
        val width=if(item.tool==Tool.Image || abs(sx)!=abs(sy))item.width else (item.width*abs(sx)).coerceIn(.1f,100f)
        return item.copy(pts=points.map(::map),width=width)
    }
}

class ObjectGesture(val frame:SelectionFrame,val grip:Grip,val start:Pt,val unit:Float) {
    fun transform(p:Pt):ObjectTransform {
        val d=p-start
        if(grip==Grip.Move) return ObjectTransform(dx=d.x,dy=d.y)
        if(grip==Grip.Rotate) {
            val center=frame.center
            fun angle(v:Pt)=atan2(v.y-center.y,v.x-center.x)
            val degrees=(angle(p)-angle(start))*180f/PI.toFloat()
            val nearest=round(degrees/15)*15
            return ObjectTransform(center,degrees=if(abs(degrees-nearest)<2)nearest else degrees)
        }
        val pivot=frame.at(-grip.x,-grip.y)
        val box=frame.handleFrame(unit)
        val w=max(box.width,1f)
        val h=max(box.height,1f)
        val x=grip.x*d.x
        val y=grip.y*d.y
        val scale=(1+(x*w+y*h)/(w*w+h*h)).coerceIn(.05f,20f)
        return if(grip.x*grip.y!=0) ObjectTransform(pivot,sx=scale,sy=scale)
        else ObjectTransform(pivot,sx=(1+x/w).coerceIn(.05f,20f),sy=(1+y/h).coerceIn(.05f,20f))
    }
}

fun DrawScope.selectionHandles(frame:SelectionFrame,unit:Float,stretch:Boolean) {
    val f=frame.handleFrame(unit)
    val handles=frame.handles(unit,stretch)
    val knob=handles.getValue(Grip.Rotate).offset()
    drawRect(Accent,Offset(f.left,f.top),Size(f.width,f.height),
        style=Stroke(1.7f*unit,pathEffect=PathEffect.dashPathEffect(floatArrayOf(7f*unit,4f*unit))))
    drawLine(Accent,Offset(knob.x,if(knob.y>f.bottom)f.bottom else f.top),knob,1.8f*unit)
    for((g,p) in handles) {
        val r=(if(g==Grip.Rotate)13f else 7.5f)*unit
        drawCircle(Back,r+1.6f*unit,p.offset())
        drawCircle(Accent,r,p.offset())
        if(g!=Grip.Rotate) drawCircle(Panel,r*.55f,p.offset())
    }
    val r=6f*unit
    drawArc(Back,-75f,285f,false,knob-Offset(r,r),Size(2*r,2*r),style=Stroke(2*unit))
    val end=knob+Offset(-.87f*r,-.5f*r)
    drawLine(Back,end,end+Offset(-1f,5f)*unit,2*unit)
    drawLine(Back,end,end+Offset(4f,2f)*unit,2*unit)
}

// Image crop, in 0..1 fractions of the image's own width and height.
val FULL_CROP=SelectionFrame(0f,0f,1f,1f)
fun isJpeg(d:ByteArray)=d.size>2 && d[0]==0xFF.toByte() && d[1]==0xD8.toByte()
/** Edges near [f] (left, top, right, bottom) the finger grabs; empty moves the whole crop; null misses it. */
fun SelectionFrame.grab(f:Pt,tx:Float,ty:Float):Set<Grip>? {
    val inY=f.y in top-ty..bottom+ty
    val inX=f.x in left-tx..right+tx
    val edges=buildSet {
        if(inY && abs(f.x-left)<tx) add(Grip.Left)
        if(inY && abs(f.x-right)<tx) add(Grip.Right)
        if(inX && abs(f.y-top)<ty) add(Grip.Top)
        if(inX && abs(f.y-bottom)<ty) add(Grip.Bottom)
    }
    return if(edges.isNotEmpty()) edges else if(contains(f)) emptySet() else null
}
fun SelectionFrame.dragCrop(edges:Set<Grip>,d:Pt,min:Float=.05f):SelectionFrame {
    if(edges.isEmpty()) {
        val dx=d.x.coerceIn(-left,1f-right)
        val dy=d.y.coerceIn(-top,1f-bottom)
        return SelectionFrame(left+dx,top+dy,right+dx,bottom+dy)
    }
    return SelectionFrame(
        if(Grip.Left in edges) (left+d.x).coerceIn(0f,right-min) else left,
        if(Grip.Top in edges) (top+d.y).coerceIn(0f,bottom-min) else top,
        if(Grip.Right in edges) (right+d.x).coerceIn(left+min,1f) else right,
        if(Grip.Bottom in edges) (bottom+d.y).coerceIn(top+min,1f) else bottom)
}
/** The image item showing only the cropped part, in the same place on the page. */
fun Item.cropped(c:SelectionFrame,data:String):Item {
    val box=copy(pts=corners()).localBox()
    val corners=listOf(Pt(c.left,c.top),Pt(c.right,c.top),Pt(c.right,c.bottom),Pt(c.left,c.bottom))
        .map { box.world(Pt(it.x*box.w,it.y*box.h)) }
    val pts=if(oriented) corners else listOf(Pt(corners.minOf { it.x },corners.minOf { it.y }),Pt(corners.maxOf { it.x },corners.maxOf { it.y }))
    return copy(pts=pts,text=data)
}

// One axis unit spans two background squares, as in a school notebook.
const val AXIS_CELL=48f
private fun gridSnap(v:Float)=20f+round((v-20f)/24f)*24f
/** Axes whose box sits on the paper grid and whose range grows with the box, keeping the origin's relative place in [base]. */
fun Item.fitAxes(anchor:Pt,toward:Pt,base:Config=config,cell:Float=AXIS_CELL):Item {
    val ax=gridSnap(anchor.x); val ay=gridSnap(anchor.y)
    val nx=max(2,round(abs(toward.x-ax)/cell).toInt())
    val ny=max(2,round(abs(toward.y-ay)/cell).toInt())
    val bx=ax+(if(toward.x<ax)-1 else 1)*nx*cell
    val by=ay+(if(toward.y<ay)-1 else 1)*ny*cell
    fun range(lo:Int,hi:Int,n:Int):Pair<Int,Int> {
        val below=round(n*(-lo).toFloat()/(hi-lo).coerceAtLeast(1)).toInt().coerceIn(0,n)
        return -below to n-below
    }
    val (x0,x1)=range(base.xmin,base.xmax,nx)
    val (y0,y1)=range(base.ymin,base.ymax,ny)
    val next=base.copy(xmin=x0,xmax=x1,ymin=y0,ymax=y1)
    return copy(pts=listOf(Pt(min(ax,bx),min(ay,by)),Pt(max(ax,bx),max(ay,by))),config=if(next.valid()) next else config)
}

// Liang-Barsky: whether segment a-b enters the frame.
private fun SelectionFrame.crosses(a:Pt,b:Pt):Boolean {
    var t0=0f; var t1=1f
    val dx=b.x-a.x; val dy=b.y-a.y
    for((p,q) in listOf(-dx to a.x-left,dx to right-a.x,-dy to a.y-top,dy to bottom-a.y)) {
        if(p==0f) { if(q<0f) return false; continue }
        val r=q/p
        if(p<0f) { if(r>t1) return false; if(r>t0) t0=r } else { if(r<t0) return false; if(r<t1) t1=r }
    }
    return true
}
/** Whether a selection frame touches the item: any piece of a stroke or line, or any overlap with a shape's box. */
fun Item.touches(f:SelectionFrame):Boolean {
    if(right<f.left || left>f.right || bottom<f.top || top>f.bottom) return false
    if(tool !in listOf(Tool.Pen,Tool.Marker,Tool.Arrow,Tool.Line)) return true
    return f.contains(pts[0]) || pts.zipWithNext().any { (a,b) -> f.crosses(a,b) }
}

private fun Item.axesFrame()=if(oriented) localBox() else LocalBox(Pt(left,top),Pt(1f,0f),Pt(0f,1f),right-left,bottom-top)
/** Grips on axes: the origin, then the first tick of the x and the y axis. */
fun Item.axesHandles():List<Pt> = with(config) {
    val b=axesFrame()
    val ox=b.w*-xmin/(xmax-xmin); val oy=b.h-b.h*-ymin/(ymax-ymin)
    val ux=b.w*dx/(xmax-xmin)*(if(xmax>=dx) 1 else -1)
    val uy=b.h*dy/(ymax-ymin)*(if(ymax>=dy) 1 else -1)
    listOf(Pt(ox,oy),Pt(ox+ux,oy),Pt(ox,oy-uy)).map(b::world)
}
/** Axes with grip [part] dragged to [p]: the origin moves by whole units; a first tick sets the unit length and the range follows. */
fun Item.dragAxes(part:Int,p:Pt,snap:Boolean):Item = with(config) {
    val b=axesFrame(); val q=b.local(p)
    val sx=xmax-xmin; val sy=ymax-ymin
    val ox=b.w*-xmin/sx; val oy=b.h-b.h*-ymin/sy
    fun rescale(dist:Float,len:Float,lo:Int,span:Int,step:Int):Pair<Int,Int> {
        val d=(if(snap) round(dist/24f)*24f else dist).coerceAtLeast(8f)
        val n=round(len*step/d).toInt().coerceIn(1,60*step)
        val below=round(n*(-lo).toFloat()/span).toInt().coerceIn(0,n)
        return -below to n-below
    }
    val next=when(part) {
        0 -> {
            val kx=round(q.x/b.w*sx).toInt().coerceIn(0,sx)
            val ky=round((b.h-q.y)/b.h*sy).toInt().coerceIn(0,sy)
            copy(xmin=-kx,xmax=sx-kx,ymin=-ky,ymax=sy-ky)
        }
        1 -> rescale(abs(q.x-ox),b.w,xmin,sx,dx).let { (lo,hi) -> copy(xmin=lo,xmax=hi) }
        else -> rescale(abs(q.y-oy),b.h,ymin,sy,dy).let { (lo,hi) -> copy(ymin=lo,ymax=hi) }
    }
    if(next.valid()) this@dragAxes.copy(config=next) else this@dragAxes
}

/** Items a pen scribble scratches out: the stroke must zigzag at least five times and mostly cover what it deletes. */
fun scribbled(stroke:List<Pt>,items:List<Item>):List<Item> {
    if(stroke.size<12) return emptyList()
    val l=stroke.minOf { it.x }; val r=stroke.maxOf { it.x }
    val t=stroke.minOf { it.y }; val b=stroke.maxOf { it.y }
    val wide=r-l>=b-t
    val extent=max(r-l,b-t)
    if(extent<16f) return emptyList()
    val tol=extent*.3f
    var dir=0; var peak=if(wide) stroke[0].x else stroke[0].y; var turns=0
    for(p in stroke) {
        val v=if(wide) p.x else p.y
        when {
            dir==0 -> if(abs(v-peak)>tol) { dir=if(v>peak) 1 else -1; peak=v }
            dir>0 -> if(v>peak) peak=v else if(peak-v>tol) { turns++; dir=-1; peak=v }
            else -> if(v<peak) peak=v else if(v-peak>tol) { turns++; dir=1; peak=v }
        }
    }
    if(turns<4) return emptyList()
    val box=SelectionFrame(l,t,r,b).expand(4f)
    // Fill long segments so fast, sparse strokes still touch what lies between their samples.
    val dense=stroke.zipWithNext { u,v ->
        val n=(hypot(v.x-u.x,v.y-u.y)/4f).toInt().coerceAtLeast(1)
        (0 until n).map { Pt(u.x+(v.x-u.x)*it/n,u.y+(v.y-u.y)*it/n) }
    }.flatten()+stroke.last()
    return items.filter { item ->
        if(item.tool==Tool.Image) return@filter false
        val points=if(item.boxTool) item.corners() else item.pts
        points.count(box::contains)>=points.size*.6f && dense.any { item.hit(it,item.width/2+6f) }
    }
}

/** Bounds of everything that differs between two versions of a page. */
fun changedFrame(a:Page,b:Page):SelectionFrame? {
    val before=a.items.associateBy { it.key }
    val after=b.items.associateBy { it.key }
    return (a.items.filter { after[it.key]!=it }+b.items.filter { before[it.key]!=it }).bounds()
}
