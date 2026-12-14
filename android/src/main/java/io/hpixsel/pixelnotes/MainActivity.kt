package io.hpixsel.pixelnotes

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import pixel.*
import java.io.*
import kotlin.math.*

class MainActivity:ComponentActivity(),Platform {
    override val version=BuildConfig.VERSION_NAME
    override val ext="apk"
    private var back:()->Boolean={ false }
    private val picking=androidx.compose.runtime.mutableStateOf(false)
    private var receive:((String,ByteArray)->Unit)?=null
    private var pending:((OutputStream)->Unit)?=null
    private var libraryRead:((InputStream)->Library)?=null
    private var onLibrary:((Library)->Unit)?=null
    private fun toast(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_LONG).show()
    private var batch:((List<Book>)->Unit)?=null
    private val pdfPicker=registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val done=batch
        batch=null
        lifecycleScope.launch {
            try {
                if(done==null || uris.isEmpty()) return@launch
                val imported=withContext(Dispatchers.IO) {
                    val store=Store(filesDir)
                    uris.map { uri ->
                        val field=android.provider.OpenableColumns.DISPLAY_NAME
                        val name=contentResolver.query(uri,arrayOf(field),null,null,null)?.use {
                            if(it.moveToFirst()) it.getString(0) else null
                        } ?: "PDF"
                        contentResolver.openInputStream(uri)!!.use { input ->
                            store.importPdf(name,input) { file ->
                                PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount }
                            }
                        }
                    }
                }
                done(imported)
            } catch(ex:Exception) { toast("Błąd importu PDF: "+ex.message) }
            finally { picking.value=false }
        }
    }
    override fun pickPdfs(store:Store,callback:(List<Book>)->Unit) {
        if(picking.value) return
        picking.value=true
        batch=callback
        try { pdfPicker.launch(arrayOf("application/pdf")) }
        catch(_:android.content.ActivityNotFoundException) {
            picking.value=false
            batch=null
            toast("Brak systemowego selektora plików")
        }
    }
    private val reader=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb=receive
        receive=null
        val read=libraryRead
        val onDone=onLibrary
        libraryRead=null
        onLibrary=null
        if(uri==null || (cb==null && read==null)) {
            picking.value=false
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            try {
                if(read!=null && onDone!=null) {
                    val db=withContext(Dispatchers.IO) { contentResolver.openInputStream(uri)!!.use(read) }
                    onDone(db)
                    return@launch
                }
                val data=withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)!!.use { input ->
                        val out=ByteArrayOutputStream()
                        val buf=ByteArray(32768)
                        while(true) {
                            val n=input.read(buf)
                            if(n<0) break
                            require(out.size()+n<=LIMIT)
                            out.write(buf,0,n)
                        }
                        out.toByteArray()
                    }
                }
                cb?.invoke(uri.lastPathSegment ?: "",data)
            } catch(ex:Exception) { toast("Błąd odczytu: "+ex.message) }
            finally { picking.value=false }
        }
    }
    private val writer=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data=pending
        pending=null
        if(uri!=null && data!=null) lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri,"wt")!!.use(data) }
                toast("Zapisano plik")
            } catch(_:Exception) { toast("Nie udało się zapisać pliku") }
        }
    }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        val store=Store(filesDir)
        onBackPressedDispatcher.addCallback(this) { if(!back()) moveTaskToBack(true) }
        setContent {
            App(this,store) { back=it }
            if(picking.value) androidx.compose.material3.AlertDialog(
                onDismissRequest={}, confirmButton={},
                text={ androidx.compose.material3.Text("Odczytywanie pliku…") }
            )
        }
    }
    override fun openUrl(url:String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }.onFailure { toast(url) }
    }
    override fun save(name:String,data:ByteArray) { pending={ it.write(data) }; writer.launch(name) }
    override fun saveLibrary(store:Store,db:Library) {
        pending={ store.pack(db,it) }
        writer.launch("Biblioteka.pixelnotes")
    }
    override fun readLibrary(store:Store,callback:(Library)->Unit) {
        if(picking.value) return
        libraryRead=store::unpack
        onLibrary=callback
        pick("pixelnotes") { _,_ -> }
    }
    override fun pdfPage(file:File,index:Int):ImageBitmap {
        PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use { doc ->
            doc.openPage(index).use { page ->
                val factor=min(2000f/page.width,2828f/page.height)
                val b=Bitmap.createBitmap(max(1,(page.width*factor).toInt()),max(1,(page.height*factor).toInt()),Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return b.asImageBitmap()
            }
        }
    }
    override fun pick(accept:String,callback:(String,ByteArray)->Unit) {
        if(picking.value) return
        picking.value=true
        receive=callback
        try {
            reader.launch(if(accept=="image") arrayOf("image/*","application/pdf") else arrayOf("*/*"))
        } catch(_:android.content.ActivityNotFoundException) {
            picking.value=false
            receive=null
            libraryRead=null
            onLibrary=null
            toast("Brak systemowego selektora plików")
        }
    }
    override fun bitmap(data:ByteArray)=BitmapFactory.decodeByteArray(data,0,data.size).asImageBitmap()
    private fun encode(b:Bitmap,format:Bitmap.CompressFormat)=ByteArrayOutputStream().use {
        check(b.compress(format,90,it)); it.toByteArray()
    }
    override fun png(bitmap:ImageBitmap)=encode(bitmap.asAndroidBitmap(),Bitmap.CompressFormat.PNG)
    override fun crop(data:ByteArray,l:Float,t:Float,r:Float,b:Float):ByteArray {
        val src=checkNotNull(BitmapFactory.decodeByteArray(data,0,data.size))
        val x=(l*src.width).roundToInt().coerceIn(0,src.width-1)
        val y=(t*src.height).roundToInt().coerceIn(0,src.height-1)
        val w=((r-l)*src.width).roundToInt().coerceIn(1,src.width-x)
        val h=((b-t)*src.height).roundToInt().coerceIn(1,src.height-y)
        return encode(Bitmap.createBitmap(src,x,y,w,h),if(isJpeg(data)) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG)
    }
    override fun pages(data:ByteArray,pdf:Boolean):List<Item> {
        if(!pdf) {
            val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            BitmapFactory.decodeByteArray(data,0,data.size,opts)
            while(max(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>2400)
                opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
            opts.inJustDecodeBounds=false
            val b=BitmapFactory.decodeByteArray(data,0,data.size,opts) ?: error("Nieznany format")
            return listOf(imageItem(encode(b,Bitmap.CompressFormat.PNG),b.width.toFloat()/b.height))
        }
        val tmp=File.createTempFile("pdf",".pdf",cacheDir)
        try {
            tmp.writeBytes(data)
            return PdfRenderer(ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY)).use { doc ->
                require(doc.pageCount<=80) { "Maksymalnie 80 stron" }
                var total=0
                List(doc.pageCount) { i -> doc.openPage(i).use { page ->
                    val ratio=page.width.toFloat()/page.height
                    val w=min(1500f,2121f*ratio).toInt().coerceAtLeast(1)
                    val b=Bitmap.createBitmap(w,min(2121,(w/ratio).toInt()).coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                    b.eraseColor(android.graphics.Color.WHITE)
                    page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val bytes=encode(b,Bitmap.CompressFormat.JPEG)
                    b.recycle()
                    total+=bytes.size
                    require(total<30*1024*1024) { "Za duży dokument" }
                    imageItem(bytes,ratio)
                } }
            }
        } finally { tmp.delete() }
    }
    private var penId = -1
    private var last = Offset.Zero
    private var span = 0f
    private var resetTouch = false
    private var pullStart:Offset?=null
    private val velocity=android.view.VelocityTracker.obtain()
    private var fling:Job?=null
    private var pinched=false
    private var selectingByTouch=false
    private var tapStart=Offset.Zero
    private var tapTime=0L
    // Palm rejection: a hand that lands while the S Pen hovers or just lifted is not a scroll or a selection.
    private var penNear=false
    private var penSeen=0L
    private var palm=false

    @OptIn(ExperimentalComposeUiApi::class)
    override fun pointer(editor:Editor)=Modifier.pointerInteropFilter { event ->
        val action = event.actionMasked
        val changed = event.actionIndex
        val isPen = when (event.getToolType(changed)) {
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER, MotionEvent.TOOL_TYPE_MOUSE -> true
            else -> false
        }
        fun point(i:Int) = Offset(event.getX(i),event.getY(i))
        val stylus=(0 until event.pointerCount).any {
            event.getToolType(it).let { t -> t==MotionEvent.TOOL_TYPE_STYLUS || t==MotionEvent.TOOL_TYPE_ERASER }
        }
        if(stylus) penSeen=android.os.SystemClock.uptimeMillis()
        if(stylus && (action==MotionEvent.ACTION_HOVER_ENTER || action==MotionEvent.ACTION_HOVER_MOVE)) penNear=true
        if(action==MotionEvent.ACTION_HOVER_EXIT) penNear=false
        if(action==MotionEvent.ACTION_DOWN && !isPen) palm=penNear || android.os.SystemClock.uptimeMillis()-penSeen<400
        // Two fingers are a pinch, not a resting palm.
        if(palm && action==MotionEvent.ACTION_POINTER_DOWN && event.pointerCount==2 && !stylus) palm=false
        if(palm && !isPen && penId==-1) {
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) palm=false
            return@pointerInteropFilter true
        }
        if(action==MotionEvent.ACTION_HOVER_ENTER || action==MotionEvent.ACTION_HOVER_MOVE) {
            editor.hover(point(0),event.getToolType(0)==MotionEvent.TOOL_TYPE_ERASER || event.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY))
            return@pointerInteropFilter true
        }
        if(action==MotionEvent.ACTION_HOVER_EXIT) { editor.hover(null); return@pointerInteropFilter true }
        if(action==MotionEvent.ACTION_DOWN) { fling?.cancel(); velocity.clear(); pinched=false }
        if(event.pointerCount>1) pinched=true
        // A second finger changes a selection gesture into a canvas pinch.
        // Discard the pending preview before handing input to the pen or pan.
        if(selectingByTouch && (event.pointerCount>1 || isPen || action==MotionEvent.ACTION_CANCEL)) {
            editor.cancel()
            selectingByTouch=false
            resetTouch=true
        }
        if(!isPen) velocity.addMovement(event)
        if(event.pointerCount>1 || isPen || action==MotionEvent.ACTION_CANCEL) {
            pullStart=null
            editor.pull=0f
        }
        when {
            action==MotionEvent.ACTION_CANCEL -> {
                editor.cancel()
                penId=-1
                resetTouch=true
            }
            isPen && (action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN) -> {
                penId=event.getPointerId(changed)
                window.decorView.requestUnbufferedDispatch(event)
                editor.down(point(changed),event.getPressure(changed),
                    event.getToolType(changed)==MotionEvent.TOOL_TYPE_ERASER ||
                        event.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY))
            }
            penId != -1 -> {
                val i=event.findPointerIndex(penId)
                if(i<0) {
                    editor.cancel()
                    penId=-1
                    resetTouch=true
                } else if(action==MotionEvent.ACTION_MOVE) {
                    for(h in 0 until event.historySize) editor.move(
                        Offset(event.getHistoricalX(i,h),event.getHistoricalY(i,h)),event.getHistoricalPressure(i,h))
                    editor.move(point(i),event.getPressure(i))
                } else if(changed==i && (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP)) {
                    editor.up()
                    penId=-1
                    resetTouch=true
                }
            }
            selectingByTouch || (action==MotionEvent.ACTION_DOWN && editor.tool==Tool.Select) -> {
                when(action) {
                    MotionEvent.ACTION_DOWN -> {
                        selectingByTouch=true
                        pullStart=null
                        editor.down(point(0))
                    }
                    MotionEvent.ACTION_MOVE -> editor.move(point(0))
                    MotionEvent.ACTION_UP -> {
                        editor.up()
                        selectingByTouch=false
                        resetTouch=true
                    }
                }
            }
            else -> {
                val pos=point(0)
                val density=resources.displayMetrics.density
                if(action==MotionEvent.ACTION_DOWN) {
                    tapStart=pos; tapTime=event.eventTime
                    pullStart=pos.takeIf { editor.atBottom &&
                        editor.draft==null && (editor.zoom<=1f || pos.y>editor.viewport.y*.58f) }
                }
                val from=pullStart
                if(from!=null && action==MotionEvent.ACTION_MOVE) {
                    val dy=pos.y-from.y
                    if(abs(pos.x-from.x)>48*density || (editor.zoom>1f && dy>0f)) {
                        pullStart=null
                        editor.pull=0f
                    } else {
                        val before=editor.pull
                        editor.pull=((abs(dy)/density-16f)/104f).coerceIn(0f,1f)
                        if(editor.pull==1f && before<1f) window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    }
                }
                val pages=editor.book.pages.size
                // A short, still finger tap picks the object under it for editing.
                if(action==MotionEvent.ACTION_UP && !pinched && event.eventTime-tapTime<300 &&
                    (pos-tapStart).getDistance()<12*density && editor.tap(pos)) {
                    pullStart=null; editor.pull=0f
                    return@pointerInteropFilter true
                }
                if(action==MotionEvent.ACTION_UP && from!=null) {
                    editor.finishPull()
                    pullStart=null
                }
                // A pull gesture adds a page; flinging after it would leave the new page and its undo.
                if(action==MotionEvent.ACTION_UP && !pinched && editor.book.pages.size==pages) {
                    velocity.computeCurrentVelocity(1000)
                    var v=Offset(velocity.xVelocity,velocity.yVelocity)
                    // Momentum scroll: decay the release velocity until it is too slow to see.
                    if(v.getDistance()>300f) fling=lifecycleScope.launch {
                        var time=System.nanoTime()
                        while(v.getDistance()>40f) {
                            delay(8)
                            val now=System.nanoTime()
                            val dt=(now-time)/1e9f
                            time=now
                            editor.transform(Offset.Zero,v*dt,1f)
                            v*=exp(-3.2f*dt)
                        }
                    }
                }
                val second=if(event.pointerCount>=2) point(1) else pos
                val middle=(second+pos)/2f
                val distance=(second-pos).getDistance()
                if(action==MotionEvent.ACTION_MOVE && !resetTouch)
                    editor.transform(middle,middle-last,if(span>0 && distance>0) distance/span else 1f)
                resetTouch=action==MotionEvent.ACTION_POINTER_UP
                last=middle
                span=distance
            }
        }
        true
    }
}
