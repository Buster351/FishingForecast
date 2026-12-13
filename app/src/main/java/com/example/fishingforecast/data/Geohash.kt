package com.example.fishingforecast.data

private const val BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz"

/** Standard geohash. BOM's forecast API addresses a place by the first 6 characters of its geohash. */
fun geohash(lat: Double, lon: Double, length: Int): String {
    var latLo = -90.0
    var latHi = 90.0
    var lonLo = -180.0
    var lonHi = 180.0
    val sb = StringBuilder()
    var bit = 0
    var ch = 0
    var evenBit = true
    while (sb.length < length) {
        if (evenBit) {
            val mid = (lonLo + lonHi) / 2
            if (lon >= mid) { ch = ch * 2 + 1; lonLo = mid } else { ch *= 2; lonHi = mid }
        } else {
            val mid = (latLo + latHi) / 2
            if (lat >= mid) { ch = ch * 2 + 1; latLo = mid } else { ch *= 2; latHi = mid }
        }
        evenBit = !evenBit
        if (++bit == 5) {
            sb.append(BASE32[ch])
            bit = 0
            ch = 0
        }
    }
    return sb.toString()
}
