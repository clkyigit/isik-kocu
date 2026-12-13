package com.clkyigit.isikkocu

import android.content.Context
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

/** Seçili lambalar ve ayarlar (cihazda saklanır). */
class LightPrefs(context: Context) {
    private val sp = context.getSharedPreferences("lights", Context.MODE_PRIVATE)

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
    var auto: Boolean
        get() = sp.getBoolean("auto", false)
        set(v) = sp.edit().putBoolean("auto", v).apply()

    val hasAny: Boolean get() = goveeIps.isNotEmpty() || (hueUser != null && hueLights.isNotEmpty())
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
            DatagramSocket(null).use { recv ->
                recv.reuseAddress = true
                recv.bind(InetSocketAddress(4002))
                recv.soTimeout = 400
                val msg = """{"msg":{"cmd":"scan","data":{"account_topic":"reserve"}}}""".toByteArray()
                DatagramSocket().use { s ->
                    repeat(2) { s.send(DatagramPacket(msg, msg.size, InetAddress.getByName(MULTICAST), 4001)) }
                }
                val buf = ByteArray(2048)
                val end = SystemClock.elapsedRealtime() + 2500
                while (SystemClock.elapsedRealtime() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { recv.receive(p) } catch (e: SocketTimeoutException) { continue }
                    runCatching {
                        val d = JSONObject(String(p.data, 0, p.length)).getJSONObject("msg").getJSONObject("data")
                        val ip = d.getString("ip")
                        found[ip] = GoveeDevice(ip, d.optString("sku"), d.optString("device"))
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
            DatagramSocket().use { it.send(DatagramPacket(m, m.size, InetAddress.getByName(ip), 4003)) }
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

// ---------------- Philips Hue (yerel köprü) ----------------

sealed class HuePair {
    data class Ok(val user: String) : HuePair()
    object PressButton : HuePair()
    object Error : HuePair()
}

object Hue {
    private fun http(method: String, url: String, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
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
    }
}
