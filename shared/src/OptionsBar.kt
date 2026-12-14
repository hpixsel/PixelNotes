package pixel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlinx.coroutines.*

private fun polygonIcon(kind:PolygonKind):ImageVector {
    if(kind==PolygonKind.Free) return Icons.Rounded.Polyline
    val pts=kind.vertices(Pt(3f,3f),Pt(21f,21f))
    return ImageVector.Builder(kind.name,24.dp,24.dp,24f,24f).apply {
        path(stroke=SolidColor(Color.Black),strokeLineWidth=1.8f,strokeLineJoin=StrokeJoin.Round) {
            moveTo(pts.first().x,pts.first().y)
            pts.drop(1).forEach { lineTo(it.x,it.y) }
            close()
        }
    }.build()
}

@Composable private fun Chip(label:String,active:Boolean=false,action:()->Unit) {
    Text(label,Modifier.padding(horizontal=2.dp).clip(round).background(if(active) Accent else Edge)
        .clickable(onClick=action).padding(horizontal=13.dp,vertical=10.dp),
        color=if(active) Back else Color(WHITE),fontWeight=FontWeight.SemiBold,fontSize=13.sp,maxLines=1)
}
@Composable fun OptionMenu(icon:ImageVector,name:String,value:String="",open:()->Unit) {
    Hint(name) {
        Row(Modifier.height(42.dp).clip(round).background(Panel).clickable(onClick=open)
            .padding(start=10.dp,end=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(icon,name,tint=Accent,modifier=Modifier.size(21.dp))
            if(value.isNotEmpty()) Text(value,Modifier.padding(start=5.dp),fontSize=13.sp,color=Accent)
            Icon(Icons.Rounded.ExpandMore,null,tint=Faint,modifier=Modifier.size(16.dp))
        }
    }
}
@Composable private fun <T> Choices(current:T,options:List<T>,title:(T)->String,icon:ImageVector?=null,choose:(T)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        if(icon!=null) OptionMenu(icon,title(current)) { open=true }
        else TextButton({ open=true }) {
            Text(title(current),fontWeight=FontWeight.Bold)
            Icon(Icons.Rounded.ExpandMore,null,Modifier.size(18.dp))
        }
        DropdownMenu(open,{ open=false },Modifier.background(Panel)) {
            options.forEach { v ->
                DropdownMenuItem(text={ Text(title(v),color=if(v==current)Accent else Color(WHITE)) },
                    onClick={ choose(v); open=false },trailingIcon={ if(v==current) Icon(Icons.Rounded.Check,null,tint=Accent) })
            }
        }
    }
}

@Composable fun InkSample(nib:Nib,ink:Long,width:Float,marker:Boolean=false) {
    val measurer=rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().height(50.dp).clip(round).background(
        if(Color(ink).luminance()<.21f) Color(WHITE) else Back)) {
        val pts=List(73) { i ->
            val t=i/72f
            Pt(size.width*(.08f+.84f*t),size.height*(.5f+.18f*sin(t*4*PI).toFloat()),
                .2f+.8f*sin(t*PI).toFloat())
        }
        paint(Item(if(marker) Tool.Marker else Tool.Pen,pts,ink,min(width.dp.toPx(),size.height*.6f),key="preview",nib=nib),measurer) { null }
    }
}
private fun number(v:Float)=v.toString().removeSuffix(".0")
@Composable private fun WidthPicker(e:Editor,kind:Tool) = with(e) {
    val marker=kind==Tool.Marker
    val pen=kind==Tool.Pen
    val text=kind==Tool.Text
    val value=when(kind) { Tool.Marker->markerWidth; Tool.Pen->weight; Tool.Text->textSize; else->shapeWidth }
    val range=when(kind) { Tool.Marker->4f..80f; Tool.Text->10f..80f; else->.5f..16f }
    val quick=when(kind) {
        Tool.Marker->listOf(10f,18f,24f,36f,52f)
        Tool.Text->listOf(14f,20f,28f,36f,48f)
        else->listOf(1f,2f,3f,4f,7f)
    }
    fun set(v:Float) {
        when(kind) { Tool.Marker->markerWidth=v; Tool.Pen->weight=v; Tool.Text->textSize=v; else->shapeWidth=v }
    }
    var open by remember(kind) { mutableStateOf(false) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        val compact=kind in listOf(Tool.Table,Tool.Axes,Tool.Polygon,Tool.Marker,Tool.Rect,Tool.Ellipse)
        (if(compact) listOf(quick[0],quick[2],quick[4]) else quick).forEach { w ->
            Box(Modifier.size(37.dp).clip(round).background(if(value==w)Edge else Color.Transparent)
                .semantics { contentDescription="Rozmiar "+number(w) }.clickable { set(w) },contentAlignment=Alignment.Center) {
                if(text) Text(number(w),color=if(value==w)Accent else Color(WHITE))
                else Box(Modifier.size(21.dp,(if(marker)w/4 else w).dp).background(if(value==w)Accent else Color(WHITE),CircleShape))
            }
        }
        Box {
            TextButton({ open=true }) {
                Text(number(value),fontWeight=FontWeight.Bold)
                Spacer(Modifier.width(5.dp))
                Icon(Icons.Rounded.Tune,"Dokładny rozmiar",Modifier.size(17.dp))
            }
            DropdownMenu(open,{ open=false },Modifier.background(Panel)) {
                Column(Modifier.width(294.dp).padding(horizontal=16.dp,vertical=10.dp)) {
                    Text(if(text)"Rozmiar tekstu" else "Grubość kreski",fontWeight=FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    if(!text) InkSample(if(pen)nib else Nib.Mono,if(marker)markerColor else if(pen)penColor else ink,value,marker)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        val step=if(text || marker)1f else .5f
                        Btn(Icons.Rounded.Remove,"Cieńsza",enabled=value>range.start) { set((value-step).coerceIn(range)) }
                        Slider(value,{ set((it/step).roundToInt()*step) },Modifier.weight(1f),valueRange=range)
                        Btn(Icons.Rounded.Add,"Grubsza",enabled=value<range.endInclusive) { set((value+step).coerceIn(range)) }
                    }
                    Text("Rozmiar  "+number(value),color=Accent,fontSize=13.sp)
                    if(marker || pen) {
                        val opacity=if(marker)markerAlpha else strokeAlpha
                        Spacer(Modifier.height(15.dp))
                        Text((if(marker)"Intensywność" else "Krycie")+"   "+(opacity*100).roundToInt()+"%",fontSize=14.sp)
                        Slider(opacity,{ if(marker)markerAlpha=it else strokeAlpha=it },valueRange=.1f..1f,steps=17)
                    }
                    if(pen) {
                        Text("Wygładzanie pisma",fontSize=14.sp)
                        Choices(smoothing,Smoothing.entries,{ it.title }) { smoothing=it }
                    }
                }
            }
        }
    }
}

@Composable private fun Favorites(e:Editor,store:Store,message:(String)->Unit) {
    var saved by remember(store) { mutableStateOf(store.favorites()) }
    var open by remember { mutableStateOf(false) }
    val current=e.favorite()
    fun update(next:List<Favorite>) {
        try { store.writeFavorites(next); saved=next }
        catch(_:Exception) { message("Nie udało się zapisać ulubionych pisaków.") }
    }
    Box {
        Btn(if(current in saved)Icons.Rounded.Star else Icons.Rounded.StarBorder,"Ulubione pisaki") { open=true }
        DropdownMenu(open,{ open=false },Modifier.background(Panel)) {
            Column(Modifier.width(285.dp).padding(14.dp)) {
                Text("Ulubione pisaki",fontWeight=FontWeight.Bold)
                Text("Na tym urządzeniu   ·   "+saved.size+" / 6",fontSize=12.sp,color=Faint)
                Spacer(Modifier.height(10.dp))
                saved.forEach { f ->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clip(round).clickable { f.applyTo(e); open=false }.padding(9.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(19.dp).background(Color(f.color),CircleShape))
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(f.nib.title+"  ·  "+number(f.size)+"  ·  "+(f.opacity*100).roundToInt()+"%",fontSize=13.sp)
                                Text(f.smoothing.title,color=Faint,fontSize=11.sp)
                            }
                        }
                        Btn(Icons.Rounded.Close,"Usuń z ulubionych") { update(saved-f) }
                    }
                }
                TextButton({ update(saved+current) },enabled=current !in saved && saved.size<6) {
                    Text(if(current in saved)"Pisak już zapisany" else if(saved.size==6)"Usuń pisak, żeby dodać nowy" else "+ Zapisz bieżący pisak")
                }
            }
        }
    }
    saved.forEach { f ->
        Box(Modifier.size(36.dp).clip(round).background(if(f==current)Edge else Color.Transparent)
            .clickable { f.applyTo(e) }.semantics { contentDescription=f.nib.title+" "+number(f.size) },
            contentAlignment=Alignment.Center) {
            Icon(Icons.Rounded.Edit,null,tint=Color(f.color),modifier=Modifier.size(21.dp))
        }
    }
}
@Composable private fun CornerPicker(percent:Int,apply:(Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OptionMenu(Icons.Rounded.RoundedCorner,"Zaokrąglenie rogów","$percent%") { open=true }
        DropdownMenu(open,{ open=false },Modifier.background(Panel)) {
            var value by remember(percent) { mutableIntStateOf(percent) }
            Column(Modifier.width(305.dp).padding(horizontal=16.dp,vertical=8.dp)) {
                Text("Zaokrąglenie rogów",fontWeight=FontWeight.Bold)
                Text("$value% krótszego boku",color=Faint,fontSize=13.sp)
                Spacer(Modifier.height(10.dp))
                Canvas(Modifier.fillMaxWidth().height(92.dp).clip(round).background(Back)) {
                    val h=size.height*.68f
                    val box=Size(h*2.35f,h)
                    val origin=Offset((size.width-box.width)/2,(size.height-h)/2)
                    val radius=CornerRadius(h*value/100f)
                    drawRoundRect(Accent.copy(alpha=.12f),origin,box,radius)
                    drawRoundRect(Accent,origin,box,radius,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
                Slider(value.toFloat(),{ value=it.roundToInt() },valueRange=0f..50f)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    for(v in listOf(0,10,25,50)) Chip("$v%",value==v) { value=v }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                    TextButton({ open=false }) { Text("Anuluj") }
                    TextButton({ apply(value); open=false }) { Text("Zastosuj") }
                }
            }
        }
    }
}

@Composable private fun SelectionOptions(e:Editor) = with(e) {
    val picked=selection
    if(tool==Tool.Select) {
        Btn(if(multiPick)Icons.Rounded.Check else Icons.Rounded.LibraryAddCheck,
            if(multiPick)"Zakończ wybieranie" else "Wybierz wiele",multiPick) { multiPick=!multiPick }
        if(multiPick) {
            return@with
        }
    }
    var menu by remember { mutableStateOf(false) }
    Box {
        OptionMenu(Icons.Rounded.Transform,"Przekształć") { menu=true }
        DropdownMenu(menu,{ menu=false },Modifier.background(Panel)) {
            val center=picked.bounds()?.center ?: Pt(0f,0f)
            fun apply(t:ObjectTransform) { applyTransform(t); menu=false }
            DropdownMenuItem({ Text("Obróć w lewo o 90°") },{ apply(ObjectTransform(center,degrees=-90f)) })
            DropdownMenuItem({ Text("Obróć w prawo o 90°") },{ apply(ObjectTransform(center,degrees=90f)) })
            DropdownMenuItem({ Text("Odbij w poziomie") },{ apply(ObjectTransform(center,sx=-1f)) })
            DropdownMenuItem({ Text("Odbij w pionie") },{ apply(ObjectTransform(center,sy=-1f)) })
            HorizontalDivider()
            DropdownMenuItem({ Text("Wyśrodkuj na stronie") },{
                apply(ObjectTransform(center,dx=WIDTH/2-center.x,dy=HEIGHT/2-center.y))
            })
            DropdownMenuItem({ Text("Zmniejsz do 75%") },{ apply(ObjectTransform(center,sx=.75f,sy=.75f)) })
            DropdownMenuItem({ Text("Powiększ do 125%") },{ apply(ObjectTransform(center,sx=1.25f,sy=1.25f)) })
        }
    }
    picked.firstOrNull { it.tool==Tool.Rect }?.let { rect ->
        CornerPicker(rect.cornerPercent) { v -> styleSelected { it.withCorners(v) } }
    }
    if(picked.size==1 && picked[0].tool==Tool.Image) Btn(Icons.Rounded.Crop,"Przytnij") { startCrop() }
    Btn(Icons.Rounded.FlipToFront,"Na wierzch") { reorder(true) }
    Btn(Icons.Rounded.FlipToBack,"Na spód") { reorder(false) }
    if(picked.any { it.tool!=Tool.Image && it.tool!=Tool.Text }) {
        fun adjustWidth(f:Float)=styleSelected {
            if(it.tool==Tool.Image || it.tool==Tool.Text) it else it.copy(width=(it.width*f).coerceIn(.5f,100f))
        }
        Btn(Icons.Rounded.Remove,"Cieńsza kreska") { adjustWidth(.8f) }
        Btn(Icons.Rounded.Add,"Grubsza kreska") { adjustWidth(1.25f) }
    }
    val shapes=picked.filter { it.tool in listOf(Tool.Rect,Tool.Ellipse,Tool.Polygon) }
    if(shapes.isNotEmpty()) {
        val filled=shapes.all { it.fill }
        Btn(Icons.Rounded.FormatColorFill,"Wypełnienie",filled) {
            styleSelected { if(it.tool in listOf(Tool.Rect,Tool.Ellipse,Tool.Polygon)) it.copy(fill=!filled) else it }
        }
    }
    if(picked.any { it.tool!=Tool.Image }) InkColors(e)
}
@Composable private fun CropOptions(e:Editor) = with(e) {
    Btn(Icons.Rounded.AspectRatio,"Przywróć cały obraz") { crop=FULL_CROP }
    Btn(Icons.Rounded.Close,"Anuluj kadrowanie") { cropKey=null }
    Btn(Icons.Rounded.Check,"Przytnij",true) { applyCrop() }
}
@Composable fun ToolOptions(e:Editor,store:Store,message:(String)->Unit) = with(e) {
    if(cropping!=null) CropOptions(e)
    else if(selected.isNotEmpty()) SelectionOptions(e)
    else when(tool) {
        Tool.Erase -> {
            Btn(Icons.Rounded.Gesture,"Wymaż całe linie",!eraseArea) { eraseArea=false }
            Btn(Icons.Rounded.Adjust,"Wymaż obszar",eraseArea) { eraseArea=true; if(eraseFilter==EraseFilter.Shapes) eraseFilter=EraseFilter.All }
            // The area eraser only cuts handwriting and highlighter strokes.
            Choices(eraseFilter,EraseFilter.entries.filter { !eraseArea || it!=EraseFilter.Shapes },{ it.title },when(eraseFilter) {
                EraseFilter.All -> Icons.Rounded.FilterList
                EraseFilter.Ink -> Icons.Rounded.Edit
                EraseFilter.Marker -> Icons.Rounded.Brush
                EraseFilter.Shapes -> Icons.Rounded.Category
            }) { eraseFilter=it }
            listOf(5f,12f,24f,40f).forEach { r ->
                Chip(number(r),eraserRadius==r) { eraserRadius=r }
            }
        }
        Tool.Pan -> {
            for(p in listOf(100,125,150,200,300)) Chip("$p%",zoom==p/100f) {
                if(p==100) reset() else transform(viewport/2f,Offset.Zero,p/100f/zoom)
            }
        }
        Tool.Select -> {
            Btn(Icons.Rounded.LibraryAddCheck,"Wybierz wiele",multiPick) { multiPick=!multiPick }
            Btn(Icons.Rounded.SelectAll,"Zaznacz całą stronę") { selected=page.items.map { it.key }.toSet() }
            Btn(Icons.Rounded.Image,"Zaznacz obrazy") { selected=page.items.filter { it.tool==Tool.Image }.map { it.key }.toSet() }
            Btn(Icons.Rounded.Edit,"Zaznacz pismo") { selected=page.items.filter { it.tool==Tool.Pen }.map { it.key }.toSet() }
            Btn(Icons.Rounded.Brush,"Zaznacz zakreślenia") { selected=page.items.filter { it.tool==Tool.Marker }.map { it.key }.toSet() }
        }
        else -> {
            if(tool==Tool.Rect) CornerPicker(rectCorners) { rectCorners=it }
            when(tool) {
                Tool.Polygon -> {
                    Choices(polygon,PolygonKind.entries,{ it.title },remember(polygon) { polygonIcon(polygon) }) { if(it!=polygon) { cancel(); polygon=it } }
                    if(polygon==PolygonKind.Free) Btn(Icons.Rounded.Check,"Zamknij",enabled=(draft?.pts?.size ?: 0)>=3) { finishPolygon() }
                }
                Tool.Marker -> Btn(Icons.Rounded.Straighten,"Proste zakreślenie",straightMarker) { straightMarker=!straightMarker }
                Tool.Line,Tool.Arrow -> Btn(Icons.Rounded.Architecture,"Blokada kąta co 45°",angleLock) { angleLock=!angleLock }
                Tool.Rect,Tool.Ellipse -> Btn(Icons.Rounded.Lock,if(tool==Tool.Rect)"Kwadrat" else "Koło",equalSides) { equalSides=!equalSides }
                else -> Unit
            }
            if(tool in listOf(Tool.Rect,Tool.Ellipse,Tool.Polygon,Tool.Line,Tool.Arrow,Tool.Axes))
                Btn(Icons.Rounded.Grid4x4,if(tool==Tool.Axes)"Podziałka z kratki" else "Przyciąganie",snap) { snap=!snap }
            if(tool==Tool.Pen) Btn(Icons.Rounded.CleaningServices,"Zamaż, aby usunąć",scribbleErase) { scribbleErase=!scribbleErase }
            if(tool in listOf(Tool.Rect,Tool.Ellipse,Tool.Polygon))
                Btn(Icons.Rounded.FormatColorFill,"Wypełnienie",fill) { fill=!fill }
            InkColors(e)
            WidthPicker(e,tool)
            if(tool==Tool.Pen) Favorites(e,store,message)
        }
    }
}
