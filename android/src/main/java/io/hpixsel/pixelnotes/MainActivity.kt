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
    private var pending:ByteArray?=null
    private fun toast(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_LONG).show()
    private val reader=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb=receive
        receive=null
        if(uri==null || cb==null) {
            picking.value=false
            return@registerForActivityResult
        }
        lifecycleScope.launch {
            try {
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
                cb(uri.lastPathSegment ?: "",data)
            } catch(_:Exception) { toast("Błąd odczytu. Limit pliku wynosi 80 MiB.") }
            finally { picking.value=false }
        }
    }
    private val writer=registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data=pending
        pending=null
        if(uri!=null && data!=null) lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri,"wt")!!.use { it.write(data) } }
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
    override fun save(name:String,data:ByteArray) { pending=data; writer.launch(name) }
    override fun pick(accept:String,callback:(String,ByteArray)->Unit) {
        if(picking.value) return
        picking.value=true
        receive=callback
        try {
            reader.launch(if(accept=="image") arrayOf("image/*","application/pdf") else arrayOf("*/*"))
        } catch(_:android.content.ActivityNotFoundException) {
            picking.value=false
            receive=null
            toast("Brak systemowego selektora plików")
        }
    }
    override fun bitmap(data:ByteArray)=BitmapFactory.decodeByteArray(data,0,data.size).asImageBitmap()
    private fun encode(b:Bitmap,format:Bitmap.CompressFormat)=ByteArrayOutputStream().use {
        check(b.compress(format,90,it)); it.toByteArray()
    }
    override fun png(bitmap:ImageBitmap)=encode(bitmap.asAndroidBitmap(),Bitmap.CompressFormat.PNG)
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

    @OptIn(ExperimentalComposeUiApi::class)
    override fun pointer(editor:Editor)=Modifier.pointerInteropFilter { event ->
        val action = event.actionMasked
        val changed = event.actionIndex
        val isPen = when (event.getToolType(changed)) {
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER, MotionEvent.TOOL_TYPE_MOUSE -> true
            else -> false
        }
        fun point(i:Int) = Offset(event.getX(i),event.getY(i))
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
            else -> {
                val pos=point(0)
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
