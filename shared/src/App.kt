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
import java.text.SimpleDateFormat
import java.util.Date

val Back=Color(0xff101319)
val Panel=Color(0xff1a1f29)
val Faint=Color(0xffa0acbf)
val Edge=Color(0xff303847)
val Violet=Color(VIOLET)
val round=RoundedCornerShape(14.dp)
val palette=listOf(WHITE,MINT,VIOLET,GOLD,BLUE,CORAL)
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Hint(name:String,content:@Composable ()->Unit) {
    TooltipBox(positionProvider=TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip={ PlainTooltip { Text(name) } },state=rememberTooltipState(),content=content)
}
@Composable fun Btn(icon:androidx.compose.ui.graphics.vector.ImageVector,name:String,active:Boolean=false,enabled:Boolean=true,action:()->Unit) {
    Hint(name) {
        IconButton(onClick=action,enabled=enabled,modifier=Modifier.size(42.dp).clip(round).background(if(active) Accent else Color.Transparent)) {
            Icon(icon,name,tint=if(!enabled) Edge else if(active) Back else Color(WHITE),modifier=Modifier.size(21.dp))
        }
    }
}
@Composable fun modal(title:String,close:()->Unit,ok:String="Gotowe",valid:Boolean=true,apply:()->Unit=close,body:@Composable ColumnScope.()->Unit) {
    AlertDialog(onDismissRequest=close,title={ Text(title,fontWeight=FontWeight.Bold) },
        text={ Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp),content=body) },
        confirmButton={ TextButton(onClick=apply,enabled=valid) { Text(ok) } },
        dismissButton={ if(apply!==close) TextButton(onClick=close) { Text("Anuluj") } },containerColor=Panel)
}
@Composable fun Field(value:String,label:String,modifier:Modifier=Modifier,onValue:(String)->Unit) {
    OutlinedTextField(value,onValue,modifier,label={ Text(label) },singleLine=true,shape=round)
}
@Composable fun App(platform:Platform,store:Store,registerBack:((()->Boolean)->Unit)={}) {
    MaterialTheme(colorScheme=darkColorScheme(primary=Accent,onPrimary=Back,background=Back,surface=Panel,onSurface=Color(WHITE),secondary=Violet)) {
        val scope=rememberCoroutineScope()
        val load=remember { runCatching { store.read() } }
        if(load.isFailure) {
            Surface(Modifier.fillMaxSize()) { Text("Błąd odczytu biblioteki. Zachowano pliki. "+load.exceptionOrNull()?.message,Modifier.padding(40.dp)) }
            return@MaterialTheme
        }
        var db by remember { mutableStateOf(load.getOrThrow()) }
        var editor by remember { mutableStateOf<Editor?>(null) }
        var dialog by remember { mutableStateOf("") }
        var result by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var save by remember { mutableStateOf("Lokalnie") }
        val queue=remember { kotlinx.coroutines.channels.Channel<Library>(kotlinx.coroutines.channels.Channel.CONFLATED) }
        DisposableEffect(store) {
            val writer=CoroutineScope(Dispatchers.IO).launch {
                for(next in queue) {
                    val error=runCatching { store.write(next) }.exceptionOrNull()
                    scope.launch {
                        if(next==db) save=if(error==null)"Zapisano" else "Błąd zapisu"
                        if(error!=null) result="Nie zapisano zmian. "+error.message
                    }
                }
            }
            onDispose {
                queue.close()
                runBlocking { writer.join() }
            }
        }
        fun persist(next:Library) { db=next; save="Zapisywanie…"; queue.trySend(next) }
        fun put(b:Book)=persist(db.copy(books=db.books.filterNot { it.key==b.key }+b))
        fun open(b:Book) { editor=Editor(platform,b,store.place(b.key),{ store.remember(b.key,it) },store,::put) }
        fun job(task:suspend ()->Unit) {
            busy=true
            scope.launch {
                try { task() } catch(e:Exception) { result="Operacja nie powiodła się. "+(e.message ?: "Sprawdź dane i połączenie.") }
                finally { busy=false }
            }
        }
        fun back():Boolean {
            if(busy) return true
            val ed=editor ?: return false
            if(ed.draft!=null) ed.cancel() else if(ed.selected.isNotEmpty()) ed.choose(ed.tool) else editor=null
            return true
        }
        SideEffect { registerBack(::back) }
        Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),color=Back) {
            val ed=editor
            if(ed!=null) key(ed) { Workspace(ed,db,store,save,{ editor=null },{ result=it }) }
            else LibraryScreen(db,store,::open,{ dialog=it },::put)
        }
        val close={ dialog="" }
        when(dialog) {
            "new" -> {
                var title by remember { mutableStateOf("") }
                var subject by remember { mutableStateOf("") }
                modal("Nowy zeszyt",close,"Utwórz",title.isNotBlank(),{
                    val note=Book(title.trim(),subject.trim()); put(note); open(note); close()
                }) {
                    Field(title,"Tytuł") { title=it }
                    Field(subject,"Przedmiot lub folder") { subject=it }
                }
            }
            "sync" -> {
                val host=platform.ext!="apk"
                val code=remember { pairingCode() }
                var address by remember { mutableStateOf("") }
                var input by remember { mutableStateOf("") }
                modal("Synchronizacja w sieci lokalnej",close,if(host)"Nasłuchuj" else "Połącz",host || (address.isNotBlank() && input.length==20),{
                    close()
                    job {
                        val before=db
                        val after=withContext(Dispatchers.IO) { if(host) hostOnce(before,code,store=store) else joinOnce(before,address.trim(),input,store=store) }
                        persist(after)
                        result="Wymieniono zeszyty. Równoległe zmiany zachowano w osobnych kopiach."
                    }
                }) {
                    Text("Oba urządzenia wymienią bibliotekę, oryginały PDF oraz kosz. Użyj wersji 0.2 lub nowszej na obu urządzeniach i zaufanej sieci Wi-Fi.")
                    if(host) {
                        Text("Adres komputera",color=Faint); Text(remember { addresses() },color=Accent)
                        Text("Jednorazowy kod",color=Faint); Text(code.chunked(5).joinToString(" "),color=Accent,fontWeight=FontWeight.Bold)
                        Text("Wpisz dane na tablecie. Uruchom nasłuch przed wybraniem „Połącz”. Limit czasu wynosi 2 minuty.")
                    } else {
                        Field(address,"Adres IP komputera") { address=it }
                        Field(input,"Kod z komputera") { input=it.uppercase().filter(Char::isLetterOrDigit).take(20) }
                    }
                }
            }
            "purge" -> {
                val gone=db.books.filter { it.deleted }
                modal("Opróżnić kosz?",close,"Usuń na zawsze",true,{
                    persist(db.copy(books=db.books.filterNot { it.deleted }))
                    close()
                }) { Text("Zeszyty w koszu: ${gone.size}. Usunięcia nie można cofnąć na tym urządzeniu. Urządzenie, które ma jeszcze te zeszyty, przywróci je przy synchronizacji.") }
            }
            "settings" -> {
                modal("PixelNotes  "+platform.version,close) {
                    Text("Dane są przechowywane na tym urządzeniu. Zachowaj kopię przed aktualizacją.",color=Faint)
                    TextButton(onClick={
                        close()
                        platform.pickPdfs(store) { imported -> job {
                            val before=db
                            val added=imported.distinctBy { it.key }.filter { b -> before.books.none { it.key==b.key } }
                            val next=Library(before.books+added)
                            withContext(Dispatchers.IO) {
                                require(next.bytes().size<=LIMIT-8*1024*1024)
                                require(next.sources().sumOf { store.pdf(it).length() }<=MAX_BUNDLE)
                            }
                            if(added.isNotEmpty()) persist(next)
                            result="Dodano zeszyty: ${added.size}. Strony: ${added.sumOf { it.pages.size }}. Pominięto duplikaty: ${imported.size-added.size}."
                        } }
                    }) { Text("Importuj PDF jako zeszyt") }
                    TextButton(onClick={ platform.saveLibrary(store,db) }) { Text("Eksportuj bibliotekę") }
                    TextButton(onClick={
                        close()
                        platform.readLibrary(store) { imported -> job {
                            val local=db
                            persist(withContext(Dispatchers.IO) {
                                merge(local,imported).also { require(it.bytes().size<=LIMIT) { "Za duża biblioteka" } }
                            })
                            result="Zaimportowano zeszyty: ${imported.books.size}. Strony: ${imported.books.sumOf { it.pages.size }}."
                        } }
                    }) { Text("Scal z plikiem .pixelnotes") }
                    TextButton(onClick={
                        close()
                        platform.readLibrary(store) { imported -> job {
                            val before=db
                            val restored=withContext(Dispatchers.IO) {
                                imported.books.filterNot { it.deleted }.map {
                                    it.copy(key=id(),revision=id(),history=emptyList(),title=it.title+" · odzyskano")
                                }
                            }
                            val after=Library(before.books+restored)
                            require(withContext(Dispatchers.IO) { after.bytes().size<=LIMIT }) { "Za duża biblioteka" }
                            persist(after)
                            result="Przywrócono kopie zeszytów: "+restored.size
                        } }
                    }) { Text("Odzyskaj osobne kopie z pliku") }
                    TextButton(onClick={
                        close()
                        job {
                            val url=withContext(Dispatchers.IO) { updateUrl(platform.version,platform.ext) }
                            if(url==null) result="Masz aktualną wersję PixelNotes." else { result=url }
                        }
                    }) { Text("Sprawdź aktualizacje na GitHubie") }
                    TextButton(onClick={ platform.openUrl(REPO+"/releases") }) { Text("Historia wydań") }
                }
            }
        }
        if(busy) AlertDialog(onDismissRequest={},confirmButton={},text={ Text("Trwa operacja… Przy synchronizacji połącz tablet z komputerem i poczekaj na przesłanie dokumentów.") },title={ LinearProgressIndicator() })
        if(result.isNotEmpty()) {
            val url=result
            val done={ result="" }
            if(url.startsWith(REPO+"/releases/download/")) modal("Dostępna aktualizacja",done,"Pobierz",true,{ platform.openUrl(url); done() }) {
                Text("Pobierz "+url.substringAfterLast('/')+" z GitHub Releases i uruchom instalator.")
            } else modal("PixelNotes",done) { Text(url) }
        }
    }
}

@Composable fun LibraryScreen(db:Library,store:Store,open:(Book)->Unit,menu:(String)->Unit,put:(Book)->Unit) {
    var search by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(store.setting("filter").orEmpty()) }
    var trash by remember { mutableStateOf(false) }
    var trashed by remember { mutableStateOf<Book?>(null) }
    LaunchedEffect(trashed) { if(trashed!=null) { kotlinx.coroutines.delay(4000); trashed=null } }
    val books=db.books.filter { it.deleted==trash }
    // Newest semesters first; folders without a year follow alphabetically.
    val subjects=books.map { it.subject }.filter { it.isNotBlank() }.distinct()
        .sortedWith(compareBy<String> { !it.first().isDigit() }.thenByDescending { if(it.first().isDigit()) it else "" }.thenBy { it })
    val subject=chosen.takeIf { it in subjects }
    fun choose(s:String?) { chosen=s.orEmpty(); store.setting("filter",chosen) }
    val filtered=books.filter { (subject==null || it.subject==subject) && (it.title+" "+it.subject).contains(search,true) }.sortedByDescending { it.edited }
    Column(Modifier.fillMaxSize().padding(horizontal=24.dp)) {
        Row(Modifier.fillMaxWidth().height(80.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Accent),contentAlignment=Alignment.Center) {
                Icon(Icons.Rounded.Edit,"",tint=Back)
            }
            Spacer(Modifier.width(12.dp))
            Text("PixelNotes",fontSize=22.sp,fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Btn(Icons.Rounded.Sync,"Synchronizuj") { menu("sync") }
            Btn(Icons.Rounded.Settings,"Ustawienia") { menu("settings") }
        }
        HorizontalDivider(color=Edge)
        Spacer(Modifier.height(32.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(if(trash)"Kosz" else "Moje zeszyty",Modifier.weight(1f),fontSize=28.sp,fontWeight=FontWeight.Bold)
            if(!trash) Button({ menu("new") },shape=round) { Icon(Icons.Rounded.Add,null); Text("  Nowy zeszyt") }
            else if(books.isNotEmpty()) OutlinedButton({ menu("purge") },shape=round) { Icon(Icons.Rounded.DeleteForever,null); Text("  Opróżnij kosz") }
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth().clip(round).background(Panel).padding(15.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search,null,tint=Faint); Spacer(Modifier.width(10.dp))
            BasicTextField(search,{ search=it },singleLine=true,modifier=Modifier.weight(1f),textStyle=TextStyle(color=Color.White,fontSize=16.sp),cursorBrush=SolidColor(Accent),
                decorationBox={ if(search.isEmpty()) Text("Szukaj po tytule lub przedmiocie",color=Faint); it() })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical=16.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            FilterChip(!trash && subject==null,{ choose(null); trash=false },{ Text("Wszystkie") })
            subjects.forEach { s ->
                FilterChip(subject==s,{ choose(if(subject==s)null else s) },{ Text(s) })
            }
            FilterChip(trash,{ trash=!trash },{ Text("Kosz") })
        }
        if(filtered.isEmpty()) Text("Brak zeszytów w tym widoku",color=Faint)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns=(maxWidth/270.dp).toInt().coerceIn(1,5)
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(18.dp)) {
                filtered.chunked(columns).forEachIndexed { row,chunk ->
                    Row(horizontalArrangement=Arrangement.spacedBy(18.dp)) {
                        repeat(columns) { col ->
                            val b=chunk.getOrNull(col)
                            if(b==null) Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f).clip(round).background(Panel).clickable { if(!trash) open(b) }) {
                                val color=Color(palette[1+(row*columns+col)%5])
                                Box(Modifier.fillMaxWidth().height(145.dp).clipToBounds().background(color.copy(alpha=.12f))) {
                                    Canvas(Modifier.matchParentSize()) {
                                        val u=size.width/12
                                        for(i in 0..15) {
                                            val a=Offset(i*u,0f)
                                            drawLine(color.copy(alpha=.15f),a,a+Offset(-size.height,size.height),1.5f)
                                        }
                                        for(i in 0..4) drawCircle(color.copy(alpha=.4f),u*(1+i*.36f),Offset(size.width*.85f,size.height*.72f),style=Stroke(2f))
                                    }
                                    Icon(Icons.Rounded.MenuBook,null,tint=color,modifier=Modifier.padding(19.dp).size(28.dp))
                                    Text(b.subject.ifBlank { "Zeszyt" },Modifier.align(Alignment.BottomStart).padding(19.dp),color=color,fontWeight=FontWeight.Bold,maxLines=1)
                                }
                                Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(b.title,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                                        Text("${b.pages.size} str.   ·   "+if(b.edited==0L)"Przykład" else SimpleDateFormat("dd.MM.yyyy").format(Date(b.edited)),color=Faint,fontSize=12.sp)
                                    }
                                    Btn(if(trash) Icons.Rounded.Restore else Icons.Rounded.DeleteOutline,if(trash)"Przywróć" else "Do kosza") {
                                        put(b.copy(deleted=!trash).change())
                                        trashed=if(trash) null else b
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val gone=trashed
            if(gone!=null) Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp),shape=round,color=Edge,shadowElevation=8.dp) {
                Row(Modifier.padding(start=16.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("„${gone.title}” w koszu",color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=320.dp))
                    TextButton({ db.books.firstOrNull { it.key==gone.key }?.let { put(it.copy(deleted=false).change()) }; trashed=null }) { Text("Cofnij") }
                }
            }
        }
    }
}
