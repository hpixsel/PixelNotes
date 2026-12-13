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
    private var receive:((String,ByteArray)->Unit)?=null
    private var pending:ByteArray?=null
    private fun toast(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_LONG).show()
    private val reader=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb=receive
        receive=null
        if(uri!=null && cb!=null) lifecycleScope.launch {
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
        setContent { App(this,store) { back=it } }
    }
    override fun openUrl(url:String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }.onFailure { toast(url) }
    }
    override fun save(name:String,data:ByteArray) { pending=data; writer.launch(name) }
    override fun pick(accept:String,callback:(String,ByteArray)->Unit) {
        receive=callback
        reader.launch(if(accept=="image") arrayOf("image/*","application/pdf") else arrayOf("*/*"))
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
    private var stylus=false
    private var last=Offset.Zero
    private var span=0f
    @OptIn(ExperimentalComposeUiApi::class)
    override fun pointer(editor:Editor)=Modifier.pointerInteropFilter { event ->
        val action=event.actionMasked
        val pen=event.getToolType(0)==MotionEvent.TOOL_TYPE_STYLUS || event.getToolType(0)==MotionEvent.TOOL_TYPE_ERASER
        val pos=Offset(event.x,event.y)
        if(action==MotionEvent.ACTION_CANCEL) { editor.cancel(); stylus=false }
        else if(pen || event.getToolType(0)==MotionEvent.TOOL_TYPE_MOUSE) {
            when(action) {
                MotionEvent.ACTION_DOWN -> {
                    stylus=true
                    window.decorView.requestUnbufferedDispatch(event)
                    editor.down(pos,event.pressure,event.getToolType(0)==MotionEvent.TOOL_TYPE_ERASER || event.isButtonPressed(MotionEvent.BUTTON_STYLUS_PRIMARY))
                }
                MotionEvent.ACTION_MOVE -> if(stylus) {
                    for(i in 0 until event.historySize) editor.move(Offset(event.getHistoricalX(i),event.getHistoricalY(i)),event.getHistoricalPressure(i))
                    editor.move(pos,event.pressure)
                }
                MotionEvent.ACTION_UP -> { if(stylus) editor.up(); stylus=false }
            }
        } else if(!stylus) {
            val second=if(event.pointerCount>=2) Offset(event.getX(1),event.getY(1)) else pos
            val middle=(second+pos)/2f
            val distance=(second-pos).getDistance()
            if(action==MotionEvent.ACTION_MOVE) editor.transform(middle,middle-last,if(span>0 && distance>0) distance/span else 1f)
            last=if(action==MotionEvent.ACTION_POINTER_UP) { if(event.actionIndex==0) second else pos } else middle
            span=if(action==MotionEvent.ACTION_POINTER_UP) 0f else distance
        }
        true
    }
}
