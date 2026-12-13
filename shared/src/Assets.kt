package pixel

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.zip.*

fun Store.importPdf(name:String,src:InputStream,countPages:(File)->Int):Book {
    val hash=receivePdf(null,src)
    val file=pdf(hash)
    val count=countPages(file)
    require(count in 1..10000) { "Nieobsługiwana liczba stron" }
    val stem=name.substringBeforeLast('.')
    val suffix=Regex("_(\\d{6}_\\d{6})$").find(stem)
    val stamp=suffix?.groupValues?.get(1)
    val title=stem.removeSuffix(suffix?.value.orEmpty()).trim().ifBlank { "PDF" }
    val time=stamp?.let { runCatching { java.text.SimpleDateFormat("yyMMdd_HHmmss",java.util.Locale.ROOT).parse(it)?.time }.getOrNull() }
    val key="pdf-$hash"
    return Book(title,"Samsung Notes",List(count) { i ->
        Page(paper=Paper.Blank,key="$key-$i",pdf=hash,pdfIndex=i)
    },key=key,revision=key,edited=time ?: file.lastModified())
}

private val hashPattern=Regex("[0-9a-f]{64}")
const val MAX_PDF=512L*1024*1024
const val MAX_BUNDLE=4L*1024*1024*1024
fun Library.sources()=books.flatMap { it.pages }.mapNotNull { it.pdf }.toSortedSet()
fun Store.pdf(hash:String):File {
    require(hashPattern.matches(hash))
    return File(File(dir,"sources"),"$hash.pdf")
}
fun copyBounded(input:InputStream,out:OutputStream,max:Long):Long {
    val buf=ByteArray(65536)
    var count=0L
    while(true) {
        val n=input.read(buf)
        if(n<0) return count
        count+=n
        require(count<=max) { "Przekroczono limit rozmiaru pliku" }
        out.write(buf,0,n)
    }
}
fun Store.receivePdf(expected:String?,input:InputStream,max:Long=MAX_PDF):String {
    val folder=File(dir,"sources").apply { mkdirs() }
    val tmp=File.createTempFile("source-",".tmp",folder)
    try {
        val md=MessageDigest.getInstance("SHA-256")
        java.security.DigestOutputStream(tmp.outputStream(),md).use { copyBounded(input,it,minOf(max,MAX_PDF)) }
        val hash=md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        require(expected==null || expected==hash) { "Uszkodzony PDF" }
        tmp.inputStream().use { require(it.readNBytesCompat(5).decodeToString()=="%PDF-") { "Nieprawidłowy PDF" } }
        Files.move(tmp.toPath(),pdf(hash).toPath(),ATOMIC_MOVE,REPLACE_EXISTING)
        return hash
    } finally { tmp.delete() }
}
private fun InputStream.readNBytesCompat(n:Int)=ByteArray(n).also { DataInputStream(this).readFully(it) }

fun Store.pack(db:Library,output:OutputStream) {
    val data=db.bytes()
    require(data.size<=LIMIT)
    val hashes=db.sources()
    if(hashes.isEmpty()) { output.write(data); return }
    require(hashes.sumOf { pdf(it).length() }<=MAX_BUNDLE)
    ZipOutputStream(output.buffered()).use { zip ->
        zip.setLevel(1)
        zip.putNextEntry(ZipEntry("library.json"))
        zip.write(data)
        zip.closeEntry()
        hashes.forEach { hash ->
            zip.putNextEntry(ZipEntry("$hash.pdf"))
            pdf(hash).inputStream().use { it.copyTo(zip,65536) }
            zip.closeEntry()
        }
    }
}

fun Store.unpack(input:InputStream):Library {
    val stream=input.buffered()
    stream.mark(4)
    val zip=stream.read()==80 && stream.read()==75
    stream.reset()
    fun readDb(src:InputStream):Library {
        val buf=ByteArrayOutputStream()
        copyBounded(src,buf,LIMIT.toLong())
        return decode(buf.toByteArray())
    }
    if(!zip) return readDb(stream).also { db -> require(db.sources().all { pdf(it).exists() }) }
    ZipInputStream(stream).use { archive ->
        require(archive.nextEntry?.name=="library.json")
        val db=readDb(archive)
        val missing=db.sources()
        var budget=MAX_BUNDLE
        while(missing.isNotEmpty()) {
            val name=archive.nextEntry?.name ?: error("Brakuje stron PDF")
            val hash=name.removeSuffix(".pdf")
            require(name=="$hash.pdf" && missing.remove(hash))
            receivePdf(hash,archive,budget)
            budget-=pdf(hash).length()
        }
        return db
    }
}
