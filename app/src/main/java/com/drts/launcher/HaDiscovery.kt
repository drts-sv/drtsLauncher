package com.drts.launcher

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Поиск сервера Home Assistant в локальной сети.
 * Два пути параллельно: mDNS (_home-assistant._tcp) и скан порта 8123 по своей /24 подсети.
 * Второй надёжнее: mDNS на многих ТВ/роутерах не проходит (multicast режется), а HTTP-порт виден всегда.
 */
object HaDiscovery {
    private const val TYPE = "_home-assistant._tcp"
    private const val PORT = 8123

    /** Ищет до ~10 с. onResult (на главном потоке) — http://ip:port или null. */
    fun find(ctx: Context, onResult: (String?) -> Unit) {
        val app = ctx.applicationContext
        val handler = Handler(Looper.getMainLooper())
        val done = AtomicBoolean(false)
        val lock = (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createMulticastLock("ha-scan")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }

        fun finish(url: String?) {
            if (!done.compareAndSet(false, true)) return
            runCatching { lock?.release() }
            handler.post { onResult(url) }
        }

        // 1) mDNS — быстрый, если сеть пропускает multicast
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsd != null) {
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) {}
                override fun onServiceFound(service: NsdServiceInfo) {
                    runCatching {
                        nsd.resolveService(service, object : NsdManager.ResolveListener {
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                val host = info.host?.hostAddress ?: return
                                finish("http://$host:${info.port}")
                            }

                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                        })
                    }
                }

                override fun onServiceLost(service: NsdServiceInfo) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            if (runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.isSuccess) {
                handler.postDelayed({ runCatching { nsd.stopServiceDiscovery(l) } }, 9000)
            }
        }

        // 2) скан /24 по порту 8123
        Thread {
            val url = scanSubnet()
            if (url != null) finish(url)
        }.start()

        handler.postDelayed({ finish(null) }, 10000)
    }

    /** Перебор адресов своей подсети: ищем, кто отвечает как Home Assistant на :8123. */
    private fun scanSubnet(): String? {
        val bases = localBases()
        if (bases.isEmpty()) return null
        val hit = AtomicReference<String?>(null)
        val pool = Executors.newFixedThreadPool(48)
        for (base in bases) {
            for (i in 1..254) {
                val host = "$base.$i"
                pool.execute {
                    if (hit.get() != null) return@execute
                    if (isHa(host)) hit.compareAndSet(null, "http://$host:$PORT")
                }
            }
        }
        pool.shutdown()
        runCatching { pool.awaitTermination(8, TimeUnit.SECONDS) }
        pool.shutdownNow()
        return hit.get()
    }

    /** Адрес отвечает как Home Assistant: /api/ даёт 401 (нужен токен) или 200 с "API running". */
    private fun isHa(host: String): Boolean {
        var c: HttpURLConnection? = null
        return try {
            c = URL("http://$host:$PORT/api/").openConnection() as HttpURLConnection
            c.connectTimeout = 350
            c.readTimeout = 500
            c.instanceFollowRedirects = false
            when (c.responseCode) {
                401 -> true
                200 -> (c.inputStream.bufferedReader().use { it.readText() }).contains("API running")
                else -> false
            }
        } catch (_: Exception) {
            false
        } finally {
            runCatching { c?.disconnect() }
        }
    }

    /** Префиксы IPv4-подсетей /24 своих активных интерфейсов (192.168.1, 10.0.0, ...). */
    private fun localBases(): List<String> {
        val out = LinkedHashSet<String>()
        runCatching {
            for (nif in NetworkInterface.getNetworkInterfaces() ?: return@runCatching) {
                if (!nif.isUp || nif.isLoopback) continue
                for (a in nif.inetAddresses) {
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        val p = (a.hostAddress ?: continue).split(".")
                        if (p.size == 4) out.add("${p[0]}.${p[1]}.${p[2]}")
                    }
                }
            }
        }
        return out.toList()
    }
}
