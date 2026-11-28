package com.nodata.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/** Finds and advertises rooms on the local network with NSD (mDNS). Manual IP join also works. */
class Discovery(ctx: Context) {
    data class Room(val key: String, val host: String, val port: Int, val game: String, val room: String)

    private val nsd = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    val rooms = ConcurrentHashMap<String, Room>()
    var onChange: (() -> Unit)? = null

    private var regL: NsdManager.RegistrationListener? = null
    private var discL: NsdManager.DiscoveryListener? = null
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val selfTag = Prefs.id.take(6)

    fun register(room: String, game: String, port: Int) {
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = "NoData-$selfTag"
            serviceType = "_nodata._tcp."
            setPort(port)
            setAttribute("game", game)
            setAttribute("room", room)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onServiceRegistered(i: NsdServiceInfo?) {}
            override fun onServiceUnregistered(i: NsdServiceInfo?) {}
        }
        regL = l
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) { regL = null }
    }

    fun unregister() {
        regL?.let { try { nsd.unregisterService(it) } catch (e: Exception) {} }
        regL = null
    }

    fun startDiscovery() {
        if (discL != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String?, e: Int) { discL = null }
            override fun onStopDiscoveryFailed(t: String?, e: Int) {}
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                if (i.serviceName.contains(selfTag)) return
                synchronized(queue) { queue.add(i) }
                next()
            }
            override fun onServiceLost(i: NsdServiceInfo) {
                rooms.remove(i.serviceName)
                uiHandler.post { onChange?.invoke() }
            }
        }
        discL = l
        try { nsd.discoverServices("_nodata._tcp.", NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) { discL = null }
    }

    fun stopDiscovery() {
        discL?.let { try { nsd.stopServiceDiscovery(it) } catch (e: Exception) {} }
        discL = null
        rooms.clear()
        synchronized(queue) { queue.clear(); resolving = false }
    }

    private fun next() {
        val i: NsdServiceInfo
        synchronized(queue) {
            if (resolving || queue.isEmpty()) return
            i = queue.poll(); resolving = true
        }
        try {
            @Suppress("DEPRECATION")
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) { synchronized(queue) { resolving = false }; next() }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    val host = s.host?.hostAddress
                    if (host != null) {
                        val attrs = s.attributes
                        val game = attrs["game"]?.toString(Charsets.UTF_8) ?: ""
                        val room = attrs["room"]?.toString(Charsets.UTF_8) ?: s.serviceName
                        rooms[s.serviceName] = Room(s.serviceName, host, s.port, game, room)
                        uiHandler.post { onChange?.invoke() }
                    }
                    synchronized(queue) { resolving = false }
                    next()
                }
            })
        } catch (e: Exception) { synchronized(queue) { resolving = false } }
    }
}
