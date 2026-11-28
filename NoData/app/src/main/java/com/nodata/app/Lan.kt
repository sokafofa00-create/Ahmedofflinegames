package com.nodata.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

data class Player(val seat: Int, val id: String, val name: String)

/**
 * LAN room manager. One device hosts a WebSocket server, the others connect to it.
 * The host assigns seats and relays every game message to the other players.
 * Wire format: JSON text frames
 *   client->host: hello, move, sock
 *   host->client: welcome, full, players, start, move, sock
 */
object Lan {
    const val PORT = 47821

    enum class Role { NONE, HOST, CLIENT }

    @Volatile var role = Role.NONE
    @Volatile var room = ""
    @Volatile var gameId = ""
    @Volatile var maxPlayers = 2
    @Volatile var minPlayers = 2
    @Volatile var mySeat = 0
    @Volatile var port = PORT
    @Volatile var players: List<Player> = emptyList()
    @Volatile var started = false

    interface Listener {
        fun onPlayers() {}
        fun onGameStart(gameId: String) {}
        fun onMessage(kind: String, seat: Int, data: String) {}
        fun onClosed(reason: String) {}
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val clients = ConcurrentHashMap<Int, WsConn>()
    private var server: ServerSocket? = null
    private var upstream: WsConn? = null
    private val lock = Any()

    fun addListener(l: Listener) { if (!listeners.contains(l)) listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }
    private fun post(f: (Listener) -> Unit) { uiHandler.post { listeners.forEach(f) } }

    private fun playersJson(): String {
        val a = JSONArray()
        players.forEach { a.put(JSONObject().put("seat", it.seat).put("id", it.id).put("name", it.name)) }
        return a.toString()
    }

    private fun parsePlayers(a: JSONArray): List<Player> =
        (0 until a.length()).map { val o = a.getJSONObject(it); Player(o.getInt("seat"), o.getString("id"), o.getString("name")) }

    fun leave() {
        synchronized(lock) {
            role = Role.NONE; started = false; players = emptyList(); room = ""; gameId = ""
            try { server?.close() } catch (e: Exception) {}
            server = null
            clients.values.forEach { it.close() }
            clients.clear()
            upstream?.close(); upstream = null
        }
    }

    // ---------------- host ----------------

    fun host(roomName: String, game: String, min: Int, max: Int): Boolean {
        leave()
        val ss = try { ServerSocket(PORT) } catch (e: Exception) { try { ServerSocket(0) } catch (e2: Exception) { return false } }
        synchronized(lock) {
            server = ss; port = ss.localPort
            role = Role.HOST; room = roomName; gameId = game; minPlayers = min; maxPlayers = max; mySeat = 0
            players = listOf(Player(0, Prefs.id, Prefs.name)); started = false
        }
        thread(isDaemon = true, name = "nodata-accept") {
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (e: Exception) { break }
                thread(isDaemon = true, name = "nodata-peer") { serve(s) }
            }
        }
        return true
    }

    private fun serve(s: Socket) {
        val conn = WsConn(s, false)
        try {
            s.tcpNoDelay = true
            if (!conn.acceptHandshake()) { conn.close(); return }
        } catch (e: Exception) { conn.close(); return }
        var seat = -1
        conn.readLoop { text ->
            val j = try { JSONObject(text) } catch (e: Exception) { return@readLoop }
            when (j.optString("t")) {
                "hello" -> synchronized(lock) {
                    if (seat >= 0 || role != Role.HOST) return@synchronized
                    if (started || players.size >= maxPlayers) {
                        conn.send(JSONObject().put("t", "full").toString()); conn.close()
                    } else {
                        seat = (0 until maxPlayers).first { n -> players.none { it.seat == n } }
                        val p = Player(seat, j.optString("id"), j.optString("name", "Player").take(20))
                        players = players + p
                        clients[seat] = conn
                        Prefs.seen(p.id, p.name)
                        conn.send(JSONObject().put("t", "welcome").put("seat", seat).put("room", room)
                            .put("game", gameId).put("min", minPlayers).put("max", maxPlayers)
                            .put("players", JSONArray(playersJson())).toString())
                        broadcast(JSONObject().put("t", "players").put("players", JSONArray(playersJson())).toString(), -1)
                        post { it.onPlayers() }
                    }
                }
                "move", "sock" -> if (seat >= 0 && started) {
                    val data = j.optString("data")
                    broadcast(JSONObject().put("t", j.optString("t")).put("seat", seat).put("data", data).toString(), seat)
                    post { it.onMessage(j.optString("t"), seat, data) }
                }
            }
        }
        if (seat >= 0) synchronized(lock) {
            if (role == Role.HOST && clients[seat] === conn) {
                clients.remove(seat)
                players = players.filter { it.seat != seat }
                broadcast(JSONObject().put("t", "players").put("players", JSONArray(playersJson())).toString(), -1)
                post { it.onPlayers() }
            }
        }
    }

    private fun broadcast(text: String, exceptSeat: Int) {
        clients.forEach { (s, c) -> if (s != exceptSeat) c.send(text) }
    }

    fun startGame(): Boolean {
        synchronized(lock) {
            if (role != Role.HOST || players.size < minPlayers) return false
            started = true
            broadcast(JSONObject().put("t", "start").put("game", gameId).toString(), -1)
        }
        post { it.onGameStart(gameId) }
        return true
    }

    // ---------------- client ----------------

    fun join(host: String, portNum: Int) {
        leave()
        thread(isDaemon = true, name = "nodata-join") {
            val sock = Socket()
            val conn: WsConn
            try {
                sock.connect(InetSocketAddress(host, portNum), 4000)
                sock.tcpNoDelay = true
                conn = WsConn(sock, true)
                if (!conn.clientHandshake(host)) { conn.close(); post { it.onClosed("connect_failed") }; return@thread }
            } catch (e: Exception) {
                try { sock.close() } catch (e2: Exception) {}
                post { it.onClosed("connect_failed") }
                return@thread
            }
            upstream = conn
            conn.send(JSONObject().put("t", "hello").put("id", Prefs.id).put("name", Prefs.name).toString())
            var welcomed = false
            conn.readLoop { text ->
                val j = try { JSONObject(text) } catch (e: Exception) { return@readLoop }
                when (j.optString("t")) {
                    "welcome" -> {
                        welcomed = true
                        synchronized(lock) {
                            role = Role.CLIENT; mySeat = j.getInt("seat"); room = j.optString("room")
                            gameId = j.optString("game"); minPlayers = j.optInt("min", 2); maxPlayers = j.optInt("max", 2)
                            players = parsePlayers(j.getJSONArray("players")); started = false
                        }
                        players.forEach { Prefs.seen(it.id, it.name) }
                        post { it.onPlayers() }
                    }
                    "full" -> post { it.onClosed("full") }
                    "players" -> {
                        players = parsePlayers(j.getJSONArray("players"))
                        players.forEach { Prefs.seen(it.id, it.name) }
                        post { it.onPlayers() }
                    }
                    "start" -> { started = true; post { it.onGameStart(j.optString("game")) } }
                    "move", "sock" -> {
                        val kind = j.optString("t"); val seat = j.optInt("seat"); val data = j.optString("data")
                        post { it.onMessage(kind, seat, data) }
                    }
                }
            }
            if (upstream === conn) {
                val wasClient = role == Role.CLIENT
                leave()
                if (welcomed || wasClient) post { it.onClosed("closed") }
            }
        }
    }

    // ---------------- game traffic (called by the bridge) ----------------

    fun send(kind: String, data: String) {
        when (role) {
            Role.HOST -> if (started) broadcast(JSONObject().put("t", kind).put("seat", 0).put("data", data).toString(), -1)
            Role.CLIENT -> upstream?.send(JSONObject().put("t", kind).put("data", data).toString())
            else -> {}
        }
    }
}
