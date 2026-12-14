package pixel

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.*
import kotlin.math.*

val PaperColor=Color(0xff171c24)
val Accent=Color(MINT)
fun Pt.offset()=Offset(x,y)
// A short object list can still contain thousands of brush samples or
// more photos than the editor can keep decoded at once.
internal const val DECODED_IMAGES=3
internal fun Page.canPreviewInk()=items.needsPreview()
internal fun List<Item>.needsPreview():Boolean {
    if(size>=100) return true
    var samples=0
    var images=0
    for(item in this) {
        when(item.tool) {
            Tool.Image -> if(++images>DECODED_IMAGES) return true
            Tool.Pen -> samples+=item.pts.size * (if(item.nib==Nib.Pencil) 12 else 1)
            Tool.Marker,Tool.Polygon -> samples+=item.pts.size
            Tool.Axes -> samples+=400
            Tool.Text -> samples+=100
            else -> Unit
        }
        if(samples>=2000) return true
    }
    return false
}

fun DrawScope.paper(p:Paper) {
    drawRect(PaperColor, size=Size(WIDTH,HEIGHT))
    val ink=Color(0xff343b48)
    if(p==Paper.Blank) return
    for(y in 20..HEIGHT.toInt() step 24) {
        if(p==Paper.Dots) for(x in 20..WIDTH.toInt() step 24) drawCircle(ink,1.65f,Offset(x.toFloat(),y.toFloat()))
        else drawLine(ink,Offset(0f,y.toFloat()),Offset(WIDTH,y.toFloat()),1f)
    }
    if(p==Paper.Grid) for(x in 20..WIDTH.toInt() step 24) drawLine(ink,Offset(x.toFloat(),0f),Offset(x.toFloat(),HEIGHT),1f)
}
fun Item.penWidth(force:Float):Float = width * when(nib) {
    Nib.Mono -> 1f
    Nib.Pressure -> .28f+.72f*force
    Nib.Pencil -> .65f+.45f*force
    Nib.Brush -> .2f+force.coerceAtMost(1.5f).pow(1.6f)*2.1f
}

fun DrawScope.paint(item:Item,measurer:TextMeasurer, image:(String)->ImageBitmap?) {
    if(item.oriented) {
        val box=item.localBox()
        withTransform({
            translate(box.origin.x,box.origin.y)
            rotate(box.angle,Offset.Zero)
            scale(1f,box.handedness,Offset.Zero)
        }) { paint(box.flat(item),measurer,image) }
        return
    }
    val pts=item.pts
    val c=Color(item.color)
    val w=item.width
    val start=pts.first().offset()
    val end=pts.last().offset()
    fun label(s:String,o:Offset,h:Float) {
        val result=measurer.measure(AnnotatedString(s),TextStyle(color=c,fontSize=h.toSp()),softWrap=false)
        drawText(result,topLeft=o)
    }
    if(item.tool==Tool.Pen || item.tool==Tool.Marker) {
        val marker=item.tool==Tool.Marker
        if(pts.size==1) drawCircle(if(marker)c.copy(alpha=.36f*c.alpha) else c,if(marker)w/2 else item.penWidth(pts.first().force)/2,start)
        else if(marker) {
            val path=Path().apply { moveTo(start.x,start.y); for(p in pts) lineTo(p.x,p.y) }
            drawPath(path,c.copy(alpha=.36f*c.alpha),style=Stroke(w,cap=StrokeCap.Round,join=StrokeJoin.Round))
        } else for(i in 1..pts.lastIndex) {
            val a=pts[i-1].offset()
            val b=pts[i].offset()
            val thickness=item.penWidth(pts[i].force)
            if(item.nib!=Nib.Pencil) drawLine(c,a,b,thickness,StrokeCap.Round)
            else {
                val strength=c.alpha*(.15f+.55f*pts[i].force.coerceAtMost(1f))
                drawLine(c.copy(alpha=strength*.42f),a,b,thickness,StrokeCap.Round)
                // Seed by sample index so the graphite does not flicker on redraw or zoom.
                var seed=i*1103515245
                fun grain():Float {
                    seed=seed*1664525+1013904223
                    return (seed ushr 8)/16777216f
                }
                repeat(((b-a).getDistance()*thickness*.6f).toInt().coerceIn(2,120)) {
                    val p=a+(b-a)*grain()+Offset(grain()-.5f,grain()-.5f)*thickness
                    drawCircle(c.copy(alpha=strength),.35f+.5f*grain(),p)
                }
            }
        }
        return
    }
    val l=item.left; val t=item.top; val r=item.right; val b=item.bottom
    val origin=Offset(l,t)
    val box=Size(r-l,b-t)
    when(item.tool) {
        Tool.Line,Tool.Arrow -> {
            drawLine(c,start,end,w,StrokeCap.Round)
            if(item.tool==Tool.Arrow) {
                val angle=atan2(end.y-start.y,end.x-start.x)
                for(a in listOf(angle-.5f,angle+.5f)) drawLine(c,end,end-Offset(cos(a),sin(a))*(14+w),w,StrokeCap.Round)
            }
        }
        Tool.Rect,Tool.Select -> {
            val corners=CornerRadius(item.cornerRadius)
            if(item.fill) drawRoundRect(c.copy(alpha=.10f),origin,box,corners)
            drawRoundRect(c,origin,box,corners,style=Stroke(w))
        }
        Tool.Ellipse -> {
            if(item.fill) drawOval(c.copy(alpha=.35f),origin,box)
            drawOval(c,origin,box,style=Stroke(w))
        }
        Tool.Polygon -> {
            val path=Path().apply { moveTo(start.x,start.y); pts.forEach { lineTo(it.x,it.y) }; close() }
            if(item.fill) drawPath(path,c.copy(alpha=.22f))
            drawPath(path,c,style=Stroke(w))
        }
        Tool.Text -> label(item.text,start,w)
        Tool.Image -> image(item.text)?.let { drawImage(it,dstOffset=IntOffset(l.toInt(),t.toInt()),dstSize=IntSize(box.width.toInt().coerceAtLeast(1),box.height.toInt().coerceAtLeast(1))) }
        Tool.Table -> {
            val cols=item.config.xmax.coerceIn(1,30)
            val rows=item.config.ymax.coerceIn(1,30)
            for(i in 0..cols) { val x=l+box.width*i/cols; drawLine(c,Offset(x,t),Offset(x,b),w) }
            for(i in 0..rows) { val y=t+box.height*i/rows; drawLine(c,Offset(l,y),Offset(r,y),w) }
        }
        Tool.Axes -> with(item.config) {
            fun x(v:Int)=l+box.width*(v-xmin)/(xmax-xmin)
            fun y(v:Int)=b-box.height*(v-ymin)/(ymax-ymin)
            val zeroX=x(0); val zeroY=y(0)
            val thin=c.copy(alpha=.14f)
            for(i in (xmin/dx)..(xmax/dx)) {
                val u=x(i*dx)
                if(grid) drawLine(thin,Offset(u,t),Offset(u,b),1.2f)
                drawLine(c,Offset(u,zeroY-5),Offset(u,zeroY+5),w)
                if(labels && i!=0 && box.width*dx/(xmax-xmin)>27) label((i*dx).toString(),Offset(u-5,zeroY+9),16f)
            }
            for(i in (ymin/dy)..(ymax/dy)) {
                val v=y(i*dy)
                if(grid) drawLine(thin,Offset(l,v),Offset(r,v),1.2f)
                drawLine(c,Offset(zeroX-5,v),Offset(zeroX+5,v),w)
                if(labels && i!=0 && box.height*dy/(ymax-ymin)>22) label((i*dy).toString(),Offset(zeroX-25,v-10),16f)
            }
            drawLine(c,Offset(l,zeroY),Offset(r+14,zeroY),w)
            drawLine(c,Offset(zeroX,b),Offset(zeroX,t-14),w)
            for(s in listOf(-1,1)) {
                drawLine(c,Offset(r+14,zeroY),Offset(r+3,zeroY+s*6),w)
                drawLine(c,Offset(zeroX,t-14),Offset(zeroX+s*6,t-3),w)
            }
            label("x",Offset(r+20,zeroY-14),20f); label("y",Offset(zeroX+9,t-26),20f)
        }
        else -> Unit
    }
}

/** Highlighter sits under writing whatever order it was drawn in, so marking old notes never dims them. */
val List<Item>.inkOrder:List<Item> get()=if(none { it.tool==Tool.Marker }) this else filter { it.tool==Tool.Marker }+filter { it.tool!=Tool.Marker }

/** Draws [block] at [alpha] as one layer, so overlapping strokes fade together. */
fun DrawScope.faded(alpha:Float,block:DrawScope.()->Unit) {
    drawContext.canvas.saveLayer(Rect(0f,0f,WIDTH,HEIGHT),Paint().apply { this.alpha=alpha })
    block()
    drawContext.canvas.restore()
}
