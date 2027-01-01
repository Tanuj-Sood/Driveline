package com.beru.driveline

import android.os.Build
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** HTTPS that works on old head units: Android < 5.0/6.0-era stacks (and
 *  some API 23 vendor builds) ship TLS 1.2 but do not enable it by default
 *  for HttpURLConnection, so GitHub/OSM (TLS 1.2+ only) fail with handshake
 *  errors that look like "unreachable". Force TLS 1.2 on those. */
object Net {
    private val tls12Factory: SSLSocketFactory? by lazy {
        try {
            val ctx = SSLContext.getInstance("TLSv1.2")
            ctx.init(null, null, null)
            val base = ctx.socketFactory
            object : SSLSocketFactory() {
                override fun getDefaultCipherSuites() = base.defaultCipherSuites
                override fun getSupportedCipherSuites() = base.supportedCipherSuites
                private fun wrap(s: java.net.Socket): java.net.Socket {
                    (s as? SSLSocket)?.enabledProtocols =
                        arrayOf("TLSv1.2", "TLSv1.3")
                    return s
                }
                override fun createSocket(s: java.net.Socket, host: String,
                    port: Int, autoClose: Boolean) =
                    wrap(base.createSocket(s, host, port, autoClose))
                override fun createSocket(host: String, port: Int) =
                    wrap(base.createSocket(host, port))
                override fun createSocket(host: String, port: Int,
                    local: java.net.InetAddress, localPort: Int) =
                    wrap(base.createSocket(host, port, local, localPort))
                override fun createSocket(address: java.net.InetAddress, port: Int) =
                    wrap(base.createSocket(address, port))
                override fun createSocket(address: java.net.InetAddress, port: Int,
                    local: java.net.InetAddress, localPort: Int) =
                    wrap(base.createSocket(address, port, local, localPort))
            }
        } catch (_: Throwable) { null }
    }

    fun open(url: String, userAgent: String = "Driveline"): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection && Build.VERSION.SDK_INT < 24) {
            tls12Factory?.let { conn.sslSocketFactory = it }
        }
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", userAgent)
        return conn
    }
}
