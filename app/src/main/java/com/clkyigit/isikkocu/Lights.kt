package com.clkyigit.isikkocu

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TAG = "GuzelFotoLights"

/** Uygulama bağlamı (lamba komutları için). LightPrefs oluşturulunca ayarlanır. */
internal var lightsAppContext: Context? = null

/** Telefonun Wi-Fi ağı. Soketleri buna bağlamak, VPN açıkken bile yerel ağa doğrudan erişim sağlar. */
@Suppress("DEPRECATION")
internal fun wifiNetwork(): Network? {
    val ctx = lightsAppContext ?: return null
    val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
    return cm.allNetworks.firstOrNull { n ->
        cm.getNetworkCapabilities(n)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } == true
    }
}

/** Wi-Fi alt ağındaki adresler (en fazla /24, telefonun kendi adresi hariç). */
internal fun subnetHosts(): List<InetAddress> {
    val ctx = lightsAppContext ?: return emptyList()
    val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
    val net = wifiNetwork() ?: return emptyList()
    val la = cm.getLinkProperties(net)?.linkAddresses
        ?.firstOrNull { it.address is java.net.Inet4Address } ?: return emptyList()
    val me = la.address.address
    val base = byteArrayOf(me[0], me[1], me[2], 0)
    return (1..254).filter { it != (me[3].toInt() and 0xFF) }.map {
        base[3] = it.toByte()
        InetAddress.getByAddress(base.copyOf())
    }
}

private fun DatagramSocket.onWifi(): DatagramSocket = also { sock ->
    wifiNetwork()?.let { n -> runCatching { n.bindSocket(sock) }.onFailure { Log.w(TAG, "Wi-Fi'a bağlanamadı", it) } }
}

/** Seçili lambalar ve ayarlar (cihazda saklanır). */
class LightPrefs(context: Context) {
    private val sp = context.getSharedPreferences("lights", Context.MODE_PRIVATE)

    init {
        lightsAppContext = context.applicationContext
    }

    var goveeIps: Set<String>
        get() = sp.getStringSet("govee", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("govee", v).apply()
    var hueIp: String?
        get() = sp.getString("hueIp", null)
        set(v) = sp.edit().putString("hueIp", v).apply()
    var hueUser: String?
        get() = sp.getString("hueUser", null)
        set(v) = sp.edit().putString("hueUser", v).apply()
    var hueLights: Set<String>
        get() = sp.getStringSet("hueLights", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("hueLights", v).apply()
    var goveeKey: String?
        get() = sp.getString("goveeKey", null)
        set(v) = sp.edit().putString("goveeKey", v).apply()
    /** "sku|device" biçiminde bulut cihazları */
    var goveeCloud: Set<String>
        get() = sp.getStringSet("goveeCloud", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("goveeCloud", v).apply()
    var auto: Boolean
        get() = sp.getBoolean("auto", false)
        set(v) = sp.edit().putBoolean("auto", v).apply()

    val hasAny: Boolean
        get() = goveeIps.isNotEmpty() || (hueUser != null && hueLights.isNotEmpty()) ||
            (!goveeKey.isNullOrBlank() && goveeCloud.isNotEmpty())
}

// ---------------- Govee (LAN API) ----------------

data class GoveeDevice(val ip: String, val sku: String, val id: String)

object Govee {
    private const val MULTICAST = "239.255.255.250"

    /** Aynı Wi-Fi'daki, LAN kontrolü açık Govee lambaları bulur. */
    suspend fun scan(context: Context): List<GoveeDevice> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi.createMulticastLock("guzelfoto").apply { setReferenceCounted(false); acquire() }
        val found = LinkedHashMap<String, GoveeDevice>()
        try {
            DatagramSocket(null).use { sock ->
                sock.reuseAddress = true
                sock.broadcast = true
                sock.bind(InetSocketAddress(4002))
                sock.onWifi()
                val msg = """{"msg":{"cmd":"scan","data":{"account_topic":"reserve"}}}""".toByteArray()
                val group = InetAddress.getByName(MULTICAST)
                repeat(3) { sock.send(DatagramPacket(msg, msg.size, group, 4001)) }
                // Yedek: modem multicast'i iletmiyorsa (2,4/5 GHz ayrımı, AP izolasyonu)
                // alt ağdaki her adrese doğrudan tarama gönder
                subnetHosts().forEach { host ->
                    runCatching { sock.send(DatagramPacket(msg, msg.size, host, 4001)) }
                }
                val buf = ByteArray(4096)
                val end = SystemClock.elapsedRealtime() + 3000
                while (true) {
                    val left = end - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    sock.soTimeout = left.toInt().coerceAtLeast(1)
                    val p = DatagramPacket(buf, buf.size)
                    try { sock.receive(p) } catch (e: SocketTimeoutException) { break }
                    runCatching {
                        val m = JSONObject(String(p.data, p.offset, p.length)).getJSONObject("msg")
                        if (m.optString("cmd") == "scan") {
                            val d = m.getJSONObject("data")
                            val ip = d.optString("ip").ifEmpty { p.address.hostAddress ?: "" }
                            if (ip.isNotEmpty()) found[ip] = GoveeDevice(ip, d.optString("sku"), d.optString("device"))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Govee tarama hatası", e)
        } finally {
            lock.release()
        }
        found.values.toList()
    }

    private fun send(ip: String, cmd: String, data: JSONObject) {
        runCatching {
            val m = JSONObject().put("msg", JSONObject().put("cmd", cmd).put("data", data)).toString().toByteArray()
            DatagramSocket().onWifi().use { it.send(DatagramPacket(m, m.size, InetAddress.getByName(ip), 4003)) }
        }.onFailure { Log.w(TAG, "Govee gönderim hatası", it) }
    }

    suspend fun set(ip: String, brightness: Int, kelvin: Int) = withContext(Dispatchers.IO) {
        send(ip, "turn", JSONObject().put("value", 1))
        send(ip, "brightness", JSONObject().put("value", brightness.coerceIn(1, 100)))
        send(
            ip, "colorwc",
            JSONObject()
                .put("color", JSONObject().put("r", 255).put("g", 255).put("b", 255))
                .put("colorTemInKelvin", kelvin.coerceIn(2000, 9000))
        )
    }
}

// ---------------- Govee bulut API'si (yedek) ----------------

data class GoveeCloudDevice(val sku: String, val device: String, val name: String) {
    val key: String get() = "$sku|$device"
}

/** openapi.api.govee.com v1 — LAN'da bulunamayan lambalar için. (Işıklar uygulamasından uyarlandı) */
object GoveeCloud {
    private const val BASE = "https://openapi.api.govee.com/router/api/v1"

    class CloudException(message: String) : Exception(message)

    suspend fun devices(apiKey: String): List<GoveeCloudDevice> {
        val res = request("GET", "/user/devices", apiKey, null)
        val arr = res.optJSONArray("data") ?: return emptyList()
        val list = mutableListOf<GoveeCloudDevice>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            val caps = d.optJSONArray("capabilities") ?: continue
            val names = (0 until caps.length()).mapNotNull { caps.optJSONObject(it)?.optString("instance") }
            if ("brightness" !in names) continue
            val sku = d.optString("sku")
            val dev = d.optString("device")
            if (dev.isEmpty()) continue
            list += GoveeCloudDevice(sku, dev, d.optString("deviceName").ifBlank { "Govee $sku" })
        }
        return list
    }

    suspend fun set(apiKey: String, key: String, brightness: Int, kelvin: Int?) {
        val (sku, dev) = key.split("|", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        runCatching {
            control(apiKey, sku, dev, "devices.capabilities.on_off", "powerSwitch", 1)
            control(apiKey, sku, dev, "devices.capabilities.range", "brightness", brightness.coerceIn(1, 100))
            if (kelvin != null) control(apiKey, sku, dev, "devices.capabilities.color_setting", "colorTemperatureK", kelvin)
        }.onFailure { Log.w(TAG, "Govee bulut hatası", it) }
    }

    private suspend fun control(apiKey: String, sku: String, dev: String, type: String, instance: String, value: Int) {
        val capability = JSONObject().put("type", type).put("instance", instance).put("value", value)
        val body = JSONObject()
            .put("requestId", java.util.UUID.randomUUID().toString())
            .put("payload", JSONObject().put("sku", sku).put("device", dev).put("capability", capability))
        request("POST", "/device/control", apiKey, body)
    }

    private suspend fun request(method: String, path: String, apiKey: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val conn = URL(BASE + path).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Govee-API-Key", apiKey)
            conn.setRequestProperty("Content-Type", "application/json")
            try {
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
                if (code == 401 || code == 403) throw CloudException("API key? ($code)")
                if (code == 429) throw CloudException("Rate limit (429)")
                if (code !in 200..299) throw CloudException("HTTP $code")
                val apiCode = json.optInt("code", 200)
                if (apiCode != 200) throw CloudException(json.optString("message").ifBlank { "Govee $apiCode" })
                json
            } finally {
                conn.disconnect()
            }
        }
}

// ---------------- Philips Hue (yerel köprü) ----------------

sealed class HuePair {
    data class Ok(val user: String) : HuePair()
    object PressButton : HuePair()
    object Error : HuePair()
}

object Hue {
    private fun http(method: String, url: String, body: String?): String {
        val u = URL(url)
        val c = (wifiNetwork()?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 3000
            c.readTimeout = 3000
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    suspend fun pair(ip: String): HuePair = withContext(Dispatchers.IO) {
        try {
            val r = JSONArray(http("POST", "http://$ip/api", """{"devicetype":"guzelfoto#android"}""")).getJSONObject(0)
            when {
                r.has("success") -> HuePair.Ok(r.getJSONObject("success").getString("username"))
                r.optJSONObject("error")?.optInt("type") == 101 -> HuePair.PressButton
                else -> HuePair.Error
            }
        } catch (e: Exception) {
            Log.w(TAG, "Hue eşleme hatası", e)
            HuePair.Error
        }
    }

    /** (id, ad) listesi */
    suspend fun lights(ip: String, user: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val o = JSONObject(http("GET", "http://$ip/api/$user/lights", null))
            o.keys().asSequence().map { it to o.getJSONObject(it).optString("name", it) }.toList()
        }.getOrDefault(emptyList())
    }

    suspend fun set(ip: String, user: String, id: String, brightnessPct: Int, kelvin: Int) =
        withContext(Dispatchers.IO) {
            runCatching {
                val bri = (brightnessPct * 254 / 100).coerceIn(1, 254)
                val ct = (1_000_000 / kelvin).coerceIn(153, 500)
                http("PUT", "http://$ip/api/$user/lights/$id/state", """{"on":true,"bri":$bri,"ct":$ct}""")
            }.onFailure { Log.w(TAG, "Hue gönderim hatası", it) }
        }

    /** Ağdaki Hue köprüsünü mDNS ile bulur. Dönen fonksiyon aramayı durdurur. */
    fun discover(context: Context, onFound: (String) -> Unit): () -> Unit {
        val nsd = context.getSystemService(NsdManager::class.java)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(i: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(i: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        i.host?.hostAddress?.let(onFound)
                    }
                })
            }
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        runCatching { nsd.discoverServices("_hue._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
        return { runCatching { nsd.stopServiceDiscovery(listener) } }
    }
}

// ---------------- Otomatik ışık ayarı ----------------

/** Yüz (ya da sahne) parlaklığını hedefe çekmek için lambaları adım adım ayarlar. */
class AutoLight(private val prefs: LightPrefs) {
    private var bri = 60
    private var kelvin = 5000
    private var last = 0L
    private var sent: Pair<Int, Int>? = null
    private var cloudSent: Pair<Int, Int>? = null
    private var cloudLast = 0L

    suspend fun step(stats: FrameStats, mode: CoachMode) {
        val now = SystemClock.elapsedRealtime()
        if (now - last < 1200) return
        last = now

        val luma = if (mode.needsFace) {
            if (mode == CoachMode.GRUP) stats.faces.map { it.luma }.average().toFloat().takeIf { stats.faces.isNotEmpty() }
            else stats.face?.luma
        } else stats.meanLuma
        if (luma == null) return

        val target = if (mode.needsFace) 145f else 150f
        val err = target - luma
        if (abs(err) > 12f) bri = (bri + (err * 0.25f).roundToInt().coerceIn(-12, 12)).coerceIn(5, 100)
        if (stats.warmth > 15f) kelvin = (kelvin + 250).coerceAtMost(6500)
        else if (stats.warmth < -12f) kelvin = (kelvin - 250).coerceAtLeast(2700)
        push()
    }

    suspend fun push(force: Boolean = false) {
        val now = bri to kelvin
        if (!force && now == sent) return
        sent = now
        prefs.goveeIps.forEach { Govee.set(it, bri, kelvin) }
        val ip = prefs.hueIp
        val user = prefs.hueUser
        if (ip != null && user != null) prefs.hueLights.forEach { Hue.set(ip, user, it, bri, kelvin) }

        // Bulut: istek sınırı nedeniyle en fazla 5 sn'de bir
        val key = prefs.goveeKey
        val t = SystemClock.elapsedRealtime()
        if (!key.isNullOrBlank() && prefs.goveeCloud.isNotEmpty() && (force || t - cloudLast > 5000)) {
            val prev = cloudSent
            if (force || prev == null || abs(prev.first - bri) >= 4 || prev.second != kelvin) {
                cloudLast = t
                val k = if (force || prev?.second != kelvin) kelvin else null
                cloudSent = now
                prefs.goveeCloud.forEach { GoveeCloud.set(key, it, bri, k) }
            }
        }
    }
}
