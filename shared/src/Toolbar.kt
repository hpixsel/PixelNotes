package pixel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
private val pastels=palette+listOf(
    0xffffb3daL,0xffffbf99L,0xffffeda1L,0xffcbec9dL,0xff87dcd9L,0xff92d9ffL,
    0xffc7cfffL,0xffdcaaffL,0xffefb5cdL,0xffdbbcaaL,0xffc2d1d9L,0xff485566L,
    0xff202634L,0xff346db7L,0xff336f64L,0xff8549afL,0xffb34564L,0xff966332L
)
@Composable private fun Swatch(e:Editor,v:Long,done:()->Unit) {
    Box(Modifier.size(37.dp).clip(CircleShape).clickable {
        e.ink=v
        if(e.selected.isNotEmpty()) e.editSelected { it.copy(color=v) }
        done()
    }.padding(5.dp).border(if(e.ink==v)2.dp else 1.dp,if(e.ink==v) Color(v) else Edge,CircleShape)
        .padding(4.dp).background(Color(v),CircleShape))
}
@Composable fun InkColors(e:Editor) {
    var show by remember { mutableStateOf(false) }
    palette.forEach { Swatch(e,it) {} }
    Box {
        if(e.ink in palette) Btn(Icons.Rounded.Palette,"Paleta") { show=true }
        else IconButton({ show=true },Modifier.size(42.dp)) { Icon(Icons.Rounded.Palette,"Paleta",tint=Color(e.ink)) }
        DropdownMenu(show,{ show=false },modifier=Modifier.background(Panel)) {
            Column(Modifier.padding(12.dp)) {
                Text("Paleta",fontWeight=FontWeight.Bold,modifier=Modifier.padding(6.dp))
                pastels.chunked(6).forEachIndexed { i,row ->
                    if(i==3) Text("Na jasny papier",color=Faint,fontSize=12.sp,modifier=Modifier.padding(6.dp))
                    Row { row.forEach { v -> Swatch(e,v) { show=false } } }
                }
            }
        }
    }
}
@Composable fun PenMenu(e:Editor) {
    Box {
        TextButton({ e.dialog="nib" }) {
            Text(e.nib.title,fontWeight=FontWeight.Bold)
            Icon(Icons.Rounded.ExpandMore,"Pisaki",modifier=Modifier.size(18.dp))
        }
        DropdownMenu(e.dialog=="nib",{ e.dialog="" },modifier=Modifier.background(Panel)) {
            Nib.entries.forEach { n ->
                DropdownMenuItem(text={
                    Column {
                        Text(n.title,color=if(n==e.nib)Accent else Color(WHITE),fontWeight=FontWeight.Bold)
                        Text(n.detail,fontSize=12.sp,color=Faint)
                    }
                },onClick={ e.nib=n; e.dialog="" },trailingIcon={
                    if(e.nib==n) Icon(Icons.Rounded.Check,null,tint=Accent)
                })
            }
        }
    }
}
@Composable fun QuickGrid(e:Editor,t:Tool) {
    val table=t==Tool.Table
    val c=e.selection.singleOrNull()?.config ?: if(table)e.table else e.axes
    for(horizontal in listOf(true,false)) {
        val n=if(table) { if(horizontal)c.xmax else c.ymax } else if(horizontal)c.dx else c.dy
        val label=if(table) { if(horizontal)"Kol." else "Wiersze" } else if(horizontal)"Krok X" else "Krok Y"
        Row(Modifier.padding(end=6.dp).clip(round).background(Panel),verticalAlignment=Alignment.CenterVertically) {
            Btn(Icons.Rounded.Remove,"Zmniejsz $label",enabled=n>1) { e.adjust(horizontal,-1) }
            Text("$label  $n",color=Accent,fontSize=13.sp,fontWeight=FontWeight.Bold,modifier=Modifier.clickable { e.dialog="config" })
            Btn(Icons.Rounded.Add,"Zwiększ $label",enabled=n<(if(table)30 else 10000)) { e.adjust(horizontal,1) }
        }
    }
}
@Composable fun PullIndicator(e:Editor,modifier:Modifier) {
    val added=e.addedPage
    LaunchedEffect(added) { if(added!=null) { delay(4500); e.addedPage=null } }
    if(e.pull>.06f || added!=null) {
        Surface(modifier.padding(12.dp),shape=round,color=Edge,shadowElevation=8.dp) {
            Row(Modifier.padding(horizontal=16.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                if(added!=null) {
                    Text("Dodano stronę",color=Color(WHITE))
                    TextButton({ e.undoAdd() }) { Text("Cofnij") }
                } else {
                    CircularProgressIndicator(progress={ e.pull },modifier=Modifier.size(22.dp),color=Accent,strokeWidth=3.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(if(e.pull>=1f)"Puść, aby dodać stronę" else "Przeciągnij dalej",color=Accent)
                }
            }
        }
    }
}
