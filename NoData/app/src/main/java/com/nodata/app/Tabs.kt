package com.nodata.app

import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.AdapterView
import android.widget.Toast

interface Tab { fun build(a: MainActivity): View }

private fun MainActivity.page(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(16), dp(16), dp(16), dp(16))
}

private fun MainActivity.heading(s: String) = label(s, 18f, Colors.TEXT, true).apply { setPadding(0, dp(4), 0, dp(10)) }

/** Values the Rooms tab keeps between rebuilds. */
object RoomsState {
    var roomName = ""
    var addr = ""
    var gameIndex = 0
}

object HomeTab : Tab {
    override fun build(a: MainActivity): View = a.run {
        val p = page()
        p.addView(label(AppDict.t("hello", Prefs.name), 24f, Colors.TEXT, true))
        p.addView(spacer(8))
        p.addView(label(AppDict.t("offline_note"), 14f, Colors.MUTED))
        p.addView(spacer(16))
        val ips = localIps()
        p.addView(card(
            label(AppDict.t("your_address"), 13f, Colors.MUTED),
            label(if (ips.isEmpty()) AppDict.t("no_network") else ips.joinToString("  "), 18f, Colors.TEAL, true)
        ))
        val games = GameStore.list(this)
        val first = games.firstOrNull { it.bot || it.solo }
        if (first != null) {
            p.addView(card(
                label(first.title(Prefs.lang), 18f, Colors.TEXT, true),
                spacer(10),
                row(
                    button(AppDict.t("quick_bot")) { GameActivity.launch(this, first.id, "bot") },
                    View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) },
                    button(AppDict.t("quick_host"), false) { RoomsState.gameIndex = games.indexOf(first); show(2) }
                )
            ))
        }
        p
    }
}

object GamesTab : Tab {
    override fun build(a: MainActivity): View = a.run {
        val p = page()
        p.addView(heading(AppDict.t("games_title")))
        val games = GameStore.list(this)
        if (games.isEmpty()) p.addView(label(AppDict.t("no_games"), 15f, Colors.MUTED))
        games.forEachIndexed { idx, g ->
            val range = if (g.minPlayers == g.maxPlayers) "${g.maxPlayers}" else "${g.minPlayers}-${g.maxPlayers}"
            val buttons = row()
            if (g.bot || g.solo) {
                buttons.addView(button(AppDict.t(if (g.bot) "play_bot" else "play_solo")) { GameActivity.launch(this, g.id, "bot") })
                buttons.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) })
            }
            if (g.maxPlayers > 1) buttons.addView(button(AppDict.t("host_lan"), !(g.bot || g.solo)) { RoomsState.gameIndex = idx; show(2) })
            p.addView(card(
                label(g.title(Prefs.lang), 18f, Colors.TEXT, true),
                label(AppDict.t("players_range", range) + "   v" + g.version, 13f, Colors.MUTED),
                spacer(10), buttons
            ))
        }
        p
    }
}

object RoomsTab : Tab {
    override fun build(a: MainActivity): View = a.run {
        val p = page()
        a.notice?.let {
            p.addView(card(label(it, 15f, Colors.DANGER, true)))
            a.notice = null
        }
        val games = GameStore.list(this)
        if (Lan.role != Lan.Role.NONE) return@run lobby(a, p, games)

        // Host
        val gameSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, games.map { it.title(Prefs.lang) })
            if (RoomsState.gameIndex in games.indices) setSelection(RoomsState.gameIndex)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { RoomsState.gameIndex = pos }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        val roomInput = input(AppDict.t("room_name"), RoomsState.roomName.ifEmpty { Prefs.name })
        p.addView(card(
            label(AppDict.t("host_title"), 18f, Colors.TEXT, true), spacer(8),
            label(AppDict.t("room_name"), 13f, Colors.MUTED), roomInput, spacer(8),
            label(AppDict.t("game"), 13f, Colors.MUTED), gameSpinner, spacer(10),
            button(AppDict.t("host_btn")) {
                val g = games.getOrNull(gameSpinner.selectedItemPosition) ?: return@button
                val name = roomInput.text.toString().trim().ifEmpty { Prefs.name }
                RoomsState.roomName = name
                if (Lan.host(name, g.id, g.minPlayers, g.maxPlayers)) {
                    a.discovery.register(name, g.id, Lan.port)
                    show(2)
                } else Toast.makeText(this, AppDict.t("connect_failed"), Toast.LENGTH_SHORT).show()
            }
        ))

        // Discovered rooms
        val found = a.discovery.rooms.values.sortedBy { it.room }
        p.addView(heading(AppDict.t("found_rooms")))
        if (found.isEmpty()) p.addView(label(AppDict.t("searching"), 14f, Colors.MUTED))
        found.forEach { r ->
            val title = games.firstOrNull { it.id == r.game }?.title(Prefs.lang) ?: r.game
            p.addView(card(
                label(r.room, 17f, Colors.TEXT, true),
                label("$title  -  ${r.host}:${r.port}", 13f, Colors.MUTED),
                spacer(8),
                button(AppDict.t("join")) { Lan.join(r.host, r.port) }
            ))
        }

        // Manual join
        val addr = input(AppDict.t("address_hint"), RoomsState.addr)
        p.addView(spacer(8))
        p.addView(card(
            label(AppDict.t("join_manual"), 16f, Colors.TEXT, true), spacer(8), addr, spacer(8),
            button(AppDict.t("join")) {
                val s = addr.text.toString().trim()
                RoomsState.addr = s
                if (s.isEmpty()) return@button
                val host = s.substringBefore(':')
                val port = s.substringAfter(':', "").toIntOrNull() ?: Lan.PORT
                Lan.join(host, port)
            }
        ))
        p
    }

    private fun lobby(a: MainActivity, p: LinearLayout, games: List<GameInfo>): View = a.run {
        val g = games.firstOrNull { it.id == Lan.gameId }
        p.addView(heading(AppDict.t("lobby_room", Lan.room)))
        p.addView(label(g?.title(Prefs.lang) ?: Lan.gameId, 15f, Colors.MUTED))
        p.addView(spacer(10))
        val list = card(label(AppDict.t("lobby_players") + "  ${Lan.players.size}/${Lan.maxPlayers}", 14f, Colors.MUTED))
        Lan.players.sortedBy { it.seat }.forEach { pl ->
            list.addView(label(pl.name + if (pl.seat == Lan.mySeat) "  " + AppDict.t("lobby_you") else "", 18f, Colors.TEXT, true)
                .apply { setPadding(0, dp(6), 0, dp(6)) })
        }
        p.addView(list)
        if (Lan.role == Lan.Role.HOST) {
            val ips = localIps()
            if (ips.isNotEmpty()) p.addView(label(AppDict.t("share_ip", ips.joinToString(", ") { "$it:${Lan.port}" }), 14f, Colors.TEAL))
            p.addView(spacer(12))
            val ready = Lan.players.size >= Lan.minPlayers
            if (!ready) p.addView(label(AppDict.t("need_players"), 14f, Colors.MUTED))
            p.addView(spacer(8))
            p.addView(button(AppDict.t("start")) { if (!Lan.startGame()) Toast.makeText(this, AppDict.t("need_players"), Toast.LENGTH_SHORT).show() }
                .apply { isEnabled = ready; alpha = if (ready) 1f else 0.4f })
        } else {
            p.addView(spacer(12))
            p.addView(label(AppDict.t("waiting_host"), 14f, Colors.MUTED))
        }
        p.addView(spacer(12))
        p.addView(button(AppDict.t("leave"), false) { Lan.leave(); a.discovery.unregister(); show(2) })
        p
    }
}

object PeopleTab : Tab {
    override fun build(a: MainActivity): View = a.run {
        val p = page()
        p.addView(heading(AppDict.t("people_title")))
        p.addView(card(label(Prefs.name + "  (" + AppDict.t("you") + ")", 18f, Colors.TEXT, true)))
        val inRoom = Lan.players.filter { it.id != Prefs.id }.map { it.id }.toSet()
        val ppl = Prefs.people()
        val list = ppl.keys().asSequence().map { id -> Triple(id, ppl.getJSONObject(id).optString("name"), ppl.getJSONObject(id).optLong("seen")) }
            .sortedByDescending { it.third }.toList()
        if (list.isEmpty()) p.addView(label(AppDict.t("no_people"), 14f, Colors.MUTED))
        list.forEach { (id, name, seen) ->
            val rel = DateUtils.getRelativeTimeSpanString(seen, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            val sub = if (id in inRoom) AppDict.t("in_room") else AppDict.t("last_seen", rel)
            p.addView(card(label(name, 17f, Colors.TEXT, true), label(sub, 13f, if (id in inRoom) Colors.TEAL else Colors.MUTED)))
        }
        p
    }
}

object SettingsTab : Tab {
    override fun build(a: MainActivity): View = a.run {
        val p = page()
        val name = input(AppDict.t("settings_name"), Prefs.name)
        p.addView(card(
            label(AppDict.t("settings_name"), 14f, Colors.MUTED), name, spacer(8),
            button(AppDict.t("save")) {
                Prefs.name = name.text.toString()
                Toast.makeText(this, AppDict.t("saved"), Toast.LENGTH_SHORT).show()
            }
        ))
        val langRow = row(
            button("العربية", Prefs.lang == "ar") { if (Prefs.lang != "ar") { Prefs.lang = "ar"; recreate() } },
            View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) },
            button("English", Prefs.lang == "en") { if (Prefs.lang != "en") { Prefs.lang = "en"; recreate() } }
        )
        p.addView(card(label(AppDict.t("language"), 14f, Colors.MUTED), spacer(8), langRow))
        p.addView(card(
            button(AppDict.t("reinstall"), false) { GameStore.installBundled(this, true); Toast.makeText(this, AppDict.t("done"), Toast.LENGTH_SHORT).show() },
            spacer(8),
            button(AppDict.t("clear_people"), false) { Prefs.clearPeople(); Toast.makeText(this, AppDict.t("done"), Toast.LENGTH_SHORT).show() }
        ))
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        p.addView(card(label(AppDict.t("about"), 14f, Colors.MUTED), spacer(4), label(AppDict.t("about_text", ver), 14f, Colors.TEXT)))
        p
    }
}
