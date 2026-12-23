package com.drts.launcher

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/** Поиск сервера Home Assistant в локальной сети: mDNS (_home-assistant._tcp), затем home-assistant.local. */
object HaDiscovery {
    private const val TYPE = "_home-assistant._tcp"

    /** Ищет до ~6 с. onResult (на главном потоке) — http://ip:port или null. */
    fun find(ctx: Context, onResult: (String?) -> Unit) {
        val app = ctx.applicationContext
        val nsd = app.getSystemService(Context.NSD_SERVICE) as? NsdManager
        val handler = Handler(Looper.getMainLooper())
        val done = AtomicBoolean(false)
        var listener: NsdManager.DiscoveryListener? = null

        fun finish(url: String?) {
            if (!done.compareAndSet(false, true)) return
            listener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
            handler.post { onResult(url) }
        }

        if (nsd == null) {
            Thread { finish(probeLocal()) }.start()
            return
        }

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
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Thread { finish(probeLocal()) }.start()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        listener = l

        if (!runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.isSuccess) {
            Thread { finish(probeLocal()) }.start()
            return
        }
        handler.postDelayed({ if (!done.get()) Thread { finish(probeLocal()) }.start() }, 6000)
    }

    /** Запасной вариант: имя home-assistant.local:8123 (нужен рабочий mDNS в сети/на ТВ). */
    private fun probeLocal(): String? = runCatching {
        val host = java.net.InetAddress.getByName("home-assistant.local").hostAddress ?: return null
        "http://$host:8123"
    }.getOrNull()
}
