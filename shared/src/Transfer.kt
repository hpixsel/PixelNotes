package pixel

import java.net.*
import java.io.*
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.*
import kotlinx.serialization.json.*

private val random=SecureRandom()
fun pairingCode()=buildString { repeat(20) { append("ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[random.nextInt(32)]) } }
private fun seal(mode:Int,code:String,nonce:ByteArray,data:ByteArray):ByteArray {
    val key=MessageDigest.getInstance("SHA-256").digest(code.toByteArray())
    return Cipher.getInstance("AES/GCM/NoPadding").run {
        init(mode,SecretKeySpec(key,"AES"),GCMParameterSpec(128,nonce))
        doFinal(data)
    }
}
const val PORT=39481
private fun Socket.exchange(db:Library,code:String,host:Boolean,store:Store?):Library {
    soTimeout=45000
    val input=DataInputStream(getInputStream().buffered())
    val output=DataOutputStream(getOutputStream().buffered())
    // Both peers contribute fresh randomness so recorded messages cannot be replayed.
    val local=ByteArray(16).also(random::nextBytes)
    output.write(local); output.flush()
    val remote=ByteArray(16).also(input::readFully)
    val context=if(host) local+remote else remote+local
    var sent=0L
    var received=0L
    fun nonce(server:Boolean,seq:Long):ByteArray {
        val label="PixelNotes:2:$server:$seq".toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(context+label).copyOf(12)
    }
    fun send(data:ByteArray) {
        require(data.size<=LIMIT)
        val enc=seal(Cipher.ENCRYPT_MODE,code,nonce(host,sent++),data)
        output.writeInt(enc.size); output.write(enc); output.flush()
    }
    fun receive(max:Int=LIMIT):ByteArray {
        val n=input.readInt()
        require(n in 16..(max+16))
        val data=ByteArray(n).also(input::readFully)
        return seal(Cipher.DECRYPT_MODE,code,nonce(!host,received++),data)
    }
    val merged=if(host) merge(db,decode(receive())).also { send(it.bytes()) }
        else { send(db.bytes()); decode(receive()) }
    val refs=merged.sources()
    if(refs.isNotEmpty()) {
        val disk=requireNotNull(store)
        val chunk=256*1024
        fun supply() {
            for(hash in refs) {
                val wanted=receive(1).single().toInt()
                if(wanted==0) continue
                require(wanted==1)
                disk.pdf(hash).inputStream().use { file ->
                    val buf=ByteArray(chunk)
                    while(true) {
                        val n=file.read(buf)
                        if(n<0) break
                        send(if(n==chunk)buf else buf.copyOf(n))
                    }
                    send(ByteArray(0))
                }
            }
        }
        fun fetch() {
            var budget=MAX_BUNDLE
            for(hash in refs) {
                if(disk.pdf(hash).isFile) { send(byteArrayOf(0)); continue }
                send(byteArrayOf(1))
                val blocks=object:InputStream() {
                    var current=ByteArrayInputStream(ByteArray(0))
                    override fun read():Int=error("Only buffered reads are supported")
                    override fun read(b:ByteArray,off:Int,len:Int):Int {
                        if(current.available()==0) {
                            val data=receive(chunk)
                            if(data.isEmpty()) return -1
                            current=ByteArrayInputStream(data)
                        }
                        return current.read(b,off,len)
                    }
                }
                disk.receivePdf(hash,blocks,budget)
                budget-=disk.pdf(hash).length()
            }
        }
        if(host) { fetch(); supply() } else { supply(); fetch() }
    }
    send(byteArrayOf(1))
    require(receive(1).single()==1.toByte())
    return merged
}
fun hostOnce(db:Library,code:String,port:Int=PORT,store:Store?=null):Library=ServerSocket(port).use {
    it.soTimeout=120000
    it.accept().use { s -> s.exchange(db,code,true,store) }
}
fun joinOnce(db:Library,address:String,code:String,port:Int=PORT,store:Store?=null):Library=Socket().use {
    require(code.length==20)
    it.connect(InetSocketAddress(address,port),8000)
    it.exchange(db,code,false,store)
}
fun addresses()=NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
    .filter { it is Inet4Address && it.isSiteLocalAddress }.joinToString("  •  ") { it.hostAddress ?: "" }

const val REPO="https://github.com/hpixsel/PixelNotes"
fun newer(latest:String,now:String):Boolean {
    fun parts(s:String)=s.removePrefix("v").split('.').map { it.toInt() }.also { require(it.size==3) }
    val a=parts(latest); val b=parts(now)
    for(i in 0..2) if(a[i]!=b[i]) return a[i]>b[i]
    return false
}
fun updateUrl(version:String,ext:String):String? {
    val connection=URI.create("https://api.github.com/repos/hpixsel/PixelNotes/releases/latest").toURL().openConnection() as HttpURLConnection
    connection.connectTimeout=8000; connection.readTimeout=12000
    connection.setRequestProperty("User-Agent","PixelNotes/"+version)
    try {
        val json=Json.parseToJsonElement(connection.inputStream.bufferedReader().use { it.readText() }).jsonObject
        val tag=json.getValue("tag_name").jsonPrimitive.content
        if(!newer(tag,version)) return null
        val name="PixelNotes-"+tag.removePrefix("v")+"."+ext
        require(json.getValue("assets").jsonArray.any { it.jsonObject["name"]?.jsonPrimitive?.content==name })
        return "$REPO/releases/download/$tag/$name"
    } finally { connection.disconnect() }
}
