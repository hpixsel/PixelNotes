package pixel

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import org.apache.pdfbox.Loader
import org.apache.pdfbox.rendering.PDFRenderer
import java.awt.Desktop
import java.awt.image.BufferedImage
import java.io.*
import java.net.URI
import java.util.Properties
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.filechooser.FileNameExtensionFilter

class Computer:Platform {
    override val version=Properties().apply {
        Computer::class.java.getResourceAsStream("/gradle.properties")!!.use { load(it) }
    }.getProperty("versionName")
    override val ext=if(System.getProperty("os.name").startsWith("Windows"))"msi" else "deb"
    override fun openUrl(url:String) {
        runCatching { Desktop.getDesktop().browse(URI(url)) }.onFailure {
            if(ext=="deb") runCatching { ProcessBuilder("xdg-open",url).start() }.onFailure { JOptionPane.showMessageDialog(null,url) }
            else JOptionPane.showMessageDialog(null,url)
        }
    }
    override fun pickPdfs(store:Store,callback:(List<Book>)->Unit) {
        val picker=JFileChooser().apply {
            isMultiSelectionEnabled=true
            fileFilter=FileNameExtensionFilter("PDF","pdf")
        }
        if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION) {
            runCatching { callback(picker.selectedFiles.map { importFile(store,it) }) }
                .onFailure { JOptionPane.showMessageDialog(null,it.message) }
        }
    }
    fun importFile(store:Store,file:File):Book=file.inputStream().use { input ->
        store.importPdf(file.name,input) { pdf -> Loader.loadPDF(pdf).use { it.numberOfPages } }
    }
    override fun saveLibrary(store:Store,db:Library) = saveTo("Biblioteka.pixelnotes") { store.pack(db,it) }
    override fun readLibrary(store:Store,callback:(Library)->Unit) {
        val picker=JFileChooser()
        picker.fileFilter=FileNameExtensionFilter("PixelNotes","pixelnotes")
        if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION) {
            runCatching { callback(picker.selectedFile.inputStream().use(store::unpack)) }
                .onFailure { JOptionPane.showMessageDialog(null,it.message) }
        }
    }
    override fun pdfPage(file:File,index:Int):ImageBitmap=Loader.loadPDF(file).use { doc ->
        val box=doc.getPage(index).cropBox
        PDFRenderer(doc).renderImage(index,minOf(2000f/box.width,2828f/box.height)).toComposeImageBitmap()
    }
    override fun save(name:String,data:ByteArray)=saveTo(name) { it.write(data) }
    private fun saveTo(name:String,write:(OutputStream)->Unit) {
        val picker=JFileChooser().apply { selectedFile=File(name) }
        if(picker.showSaveDialog(null)==JFileChooser.APPROVE_OPTION) {
            val file=picker.selectedFile
            if(file.exists() && JOptionPane.showConfirmDialog(null,"Zastąpić plik?",name,JOptionPane.YES_NO_OPTION)!=0) return
            runCatching { file.outputStream().use(write) }.onFailure { JOptionPane.showMessageDialog(null,it.message) }
        }
    }
    override fun pick(accept:String,callback:(String,ByteArray)->Unit) {
        val picker=JFileChooser()
        picker.fileFilter=if(accept=="image") FileNameExtensionFilter("PDF, PNG, JPG","pdf","png","jpg","jpeg") else FileNameExtensionFilter(accept,accept)
        if(picker.showOpenDialog(null)==JFileChooser.APPROVE_OPTION) {
            val f=picker.selectedFile
            runCatching { require(f.length()<=LIMIT); callback(f.name,f.readBytes()) }.onFailure { JOptionPane.showMessageDialog(null,it.message) }
        }
    }
    override fun bitmap(data:ByteArray)=org.jetbrains.skia.Image.makeFromEncoded(data).toComposeImageBitmap()
    override fun crop(data:ByteArray,l:Float,t:Float,r:Float,b:Float):ByteArray {
        val src=checkNotNull(ImageIO.read(java.io.ByteArrayInputStream(data)))
        val x=Math.round(l*src.width).coerceIn(0,src.width-1)
        val y=Math.round(t*src.height).coerceIn(0,src.height-1)
        val w=Math.round((r-l)*src.width).coerceIn(1,src.width-x)
        val h=Math.round((b-t)*src.height).coerceIn(1,src.height-y)
        return ByteArrayOutputStream().use { out -> check(ImageIO.write(src.getSubimage(x,y,w,h),if(isJpeg(data))"jpg" else "png",out)); out.toByteArray() }
    }
    override fun png(bitmap:ImageBitmap)=org.jetbrains.skia.Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData()!!.bytes
    override fun pages(data:ByteArray,pdf:Boolean):List<Item> {
        var total=0
        fun item(img:BufferedImage):Item {
            val bytes=ByteArrayOutputStream().use { out -> check(ImageIO.write(img,if(pdf)"jpg" else "png",out)); out.toByteArray() }
            total+=bytes.size
            require(total<30*1024*1024) { "Za duży dokument" }
            return imageItem(bytes,img.width.toFloat()/img.height)
        }
        if(!pdf) return listOf(item(ImageIO.read(data.inputStream()) ?: error("Nieznany format")))
        return Loader.loadPDF(data).use { doc ->
            require(doc.numberOfPages<=80) { "Maksymalnie 80 stron" }
            val renderer=PDFRenderer(doc)
            List(doc.numberOfPages) { i ->
                val box=doc.getPage(i).cropBox
                item(renderer.renderImage(i,minOf(1500f/box.width,2121f/box.height)))
            }
        }
    }
    override fun pointer(editor:Editor)=Modifier.pointerInput(editor) {
        awaitPointerEventScope {
            var down=false
            while(true) {
                val event=awaitPointerEvent()
                val p=event.changes.first()
                when(event.type) {
                    PointerEventType.Press -> { down=true; editor.down(p.position,erase=event.buttons.isSecondaryPressed) }
                    PointerEventType.Move -> if(down) editor.move(p.position) else editor.hover(p.position)
                    PointerEventType.Exit -> editor.hover(null)
                    PointerEventType.Release -> { if(down) editor.up(); down=false }
                    // The wheel scrolls the pages; Ctrl or Cmd with the wheel zooms.
                    PointerEventType.Scroll -> if(event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed)
                        editor.transform(p.position,androidx.compose.ui.geometry.Offset.Zero,if(p.scrollDelta.y<0) 1.12f else .89f)
                    else editor.transform(p.position,androidx.compose.ui.geometry.Offset(-p.scrollDelta.x*60f,-p.scrollDelta.y*90f),1f)
                }
                p.consume()
            }
        }
    }
}
fun main() {
    val store=Store(File(System.getProperty("user.home"),".pixelnotes"))
    store.dir.mkdirs()
    RandomAccessFile(File(store.dir,"library.lock"),"rw").use { file ->
        val lock=file.channel.tryLock()
        if(lock==null) {
            JOptionPane.showMessageDialog(null,"PixelNotes jest już uruchomiony.")
            return
        }
        lock.use {
            application(exitProcessOnExit=false) {
                val platform=remember { Computer() }
                Window(onCloseRequest={ exitApplication() },state=rememberWindowState(width=1180.dp,height=860.dp),title="PixelNotes",
                    onPreviewKeyEvent={ activeEditor?.shortcut(it)==true }) {
                    App(platform,store)
                }
            }
        }
    }
}
