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
private fun Socket.exchange(db:Library,code:String,host:Boolean):Library {
    soTimeout=45000
    val input=DataInputStream(getInputStream().buffered())
    val output=DataOutputStream(getOutputStream().buffered())
    // Both peers contribute fresh randomness so recorded messages cannot be replayed.
    val local=ByteArray(16).also(random::nextBytes)
    output.write(local); output.flush()
    val remote=ByteArray(16).also(input::readFully)
    val context=if(host) local+remote else remote+local
    fun nonce(server:Boolean)=MessageDigest.getInstance("SHA-256").digest(context+if(server) 1.toByte() else 0.toByte()).copyOf(12)
    fun send(value:Library) {
        val data=value.bytes()
        require(data.size<=LIMIT)
        val enc=seal(Cipher.ENCRYPT_MODE,code,nonce(host),data)
        output.writeInt(enc.size); output.write(enc); output.flush()
    }
    fun receive():Library {
        val n=input.readInt()
        require(n in 17..(LIMIT+16))
        val data=ByteArray(n).also(input::readFully)
        return decode(seal(Cipher.DECRYPT_MODE,code,nonce(!host),data))
    }
    return if(host) merge(db,receive()).also(::send) else { send(db); receive() }
}
fun hostOnce(db:Library,code:String,port:Int=PORT):Library=ServerSocket(port).use {
    it.soTimeout=120000
    it.accept().use { s -> s.exchange(db,code,true) }
}
fun joinOnce(db:Library,address:String,code:String,port:Int=PORT):Library=Socket().use {
    require(code.length==20)
    it.connect(InetSocketAddress(address,port),8000)
    it.exchange(db,code,false)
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
