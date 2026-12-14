package com.clkyigit.isikkocu

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Güneş yüksekliği ve altın saat hesabı (internet gerekmez). */
object Sun {

    /** Verilen anda güneşin ufkun üstündeki yüksekliği (derece). */
    fun altitude(lat: Double, lon: Double, epochMillis: Long): Double {
        val d = epochMillis / 86_400_000.0 + 2440587.5 - 2451545.0
        val g = Math.toRadians((357.529 + 0.98560028 * d) % 360)
        val q = (280.459 + 0.98564736 * d) % 360
        val lambda = Math.toRadians((q + 1.915 * sin(g) + 0.020 * sin(2 * g)) % 360)
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val ra = atan2(cos(e) * sin(lambda), cos(lambda))
        val dec = asin(sin(e) * sin(lambda))
        val gmst = (18.697374558 + 24.06570982441908 * d) % 24
        val ha = Math.toRadians(gmst * 15 + lon) - ra
        val la = Math.toRadians(lat)
        return Math.toDegrees(asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(ha)))
    }

    private fun golden(alt: Double) = alt in -4.0..6.0

    /** Altın saat durumu: şu an içindeyse bitişine, değilse başlangıcına kalan dakika. */
    data class GoldenInfo(val now: Boolean, val atMillis: Long, val minutes: Int)

    fun golden(lat: Double, lon: Double, now: Long = System.currentTimeMillis()): GoldenInfo? {
        val inNow = golden(altitude(lat, lon, now))
        var t = now
        val end = now + 26L * 3600_000
        while (t < end) {
            t += 60_000
            val g = golden(altitude(lat, lon, t))
            if (g != inNow) return GoldenInfo(inNow, t, ((t - now) / 60_000).toInt())
        }
        return null
    }
}
