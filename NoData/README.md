# NoData

Offline Android game hub for the local network. Kotlin app shell, games are JavaScript packages
run by an app-owned runtime through a `nodata` bridge, and rooms are WebSocket host/join over the LAN.
Original implementation: no third-party game code, assets or branding. No cloud calls, no analytics, no accounts.

## What is in the app

- Top bar shows **NoData**. Five bottom tabs: Home, Games, Rooms, People, Settings.
- UI is Arabic (RTL) by default with English fallback; switch in Settings. Strings live in
  `app/src/main/assets/app/dictionary.json`, each game has its own `dictionary.json`.
- **Games**: list of installed packages, play vs bot or host a room.
- **Rooms**: host a room (game + room name), discover rooms nearby (NSD / mDNS), or join by `ip[:port]`. Lobby shows players; the host presses Start.
- **People**: local players seen in rooms (name, last seen), stored on the device only.
- Included test game: `games/xo` (Tic-Tac-Toe, 2 players over LAN, or vs a bot on one device).

## Architecture

| Part | File | Role |
|---|---|---|
| Shell + tabs | `MainActivity.kt`, `Tabs.kt` | Chrome, navigation, native screens (programmatic views, no libraries) |
| Game runner | `GameActivity.kt` + `assets/runtime/host.*` | WebView running the runtime page; exposes the `nodata` bridge |
| Package store | `GameStore.kt` | Unzips packages to `files/games/<id>/`, loads by id, checks SHA-256 of each file |
| Rooms | `Lan.kt`, `Ws.kt` | Host WebSocket server (own RFC 6455 code), seats, relay of game messages |
| Discovery | `Discovery.kt` | NSD advertise/find `_nodata._tcp` |

The app owns session, network, asset loading and chrome. The game owns its rules and drawing.
The WebView blocks every non-local request, so a game cannot reach the internet.

Permissions: `INTERNET` (Android requires it for any socket, only LAN addresses are used), `ACCESS_NETWORK_STATE`,
`ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` (mDNS). Cleartext `ws://` is allowed because rooms are plain LAN sockets.

## Game package format

A package is a zip named `<id>.zip`:

```
manifest.json      id, version, name{en,ar}, minPlayers, maxPlayers, bot, entry, dictionary, files
main.js            game script (entry)
dictionary.json    {"en": {...}, "ar": {...}}
assets/...         optional images / audio
```

Put the package sources in `games/<id>/`. The Gradle task `packGames` zips each folder into the APK
(`assets/packages/<id>.zip`) and writes `files` (SHA-256 of every file except the manifest) into the manifest.
On launch the app installs bundled packages whose version is newer than the installed one.

## Writing a game: `NoData` API

`main.js` runs inside the runtime page. It sets `window.Game` and draws into `NoData.stage`.

```js
window.Game = {
  start(session) {},            // session: {gameId, mode:'bot'|'lan', seat, isHost, players:[{seat,id,name}], lang, rtl, name}
  onMessage(kind, seat, data) {}, // kind 'move' | 'sock'; data is the JSON string the other player sent
  onPlayers(list) {},           // room membership changed
  onClosed(reason) {},          // room/connection closed
  render() {}                   // called after NoData.requestRender()
};
```

Available globals (bridge calls in brackets):

| Call | Meaning |
|---|---|
| `NoData.session` | the session object above |
| `NoData.stage` | DOM element to draw in |
| `NoData.t(key)` | translate with the game dictionary, then the app dictionary (current language, English fallback) |
| `NoData.loadFileAsString(path)` | read a package file as text (hash checked) |
| `NoData.fetchTexture(path)` / `fetchAudio(path)` | Promise of an `Image` / `Audio` from a package file |
| `NoData.sendMove(obj)` | send a game move to the other players (LAN mode only) |
| `NoData.socketSend(obj)` | send a raw message, delivered as kind `'sock'` |
| `NoData.requestRender()` | schedule `Game.render()` on the next frame |
| `NoData.finish(result)` | report the result to the app |
| `NoData.log(msg)`, `NoData.exit()` | logcat line, close the game |

Message routing: the host relays every move to all other players. A sender does not receive its own message,
so apply your own move locally and send it. Seat 0 is the host.

## Build

Requirements: JDK 11 or newer, Android SDK with platform 33 and build-tools 33.0.2 (`local.properties` with `sdk.dir=...` or `ANDROID_HOME`).

```
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk  (debug-signed, installable)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Without the wrapper use Gradle 7.6.x. Test the sample game logic without a device: `node tools/test-xo.js`.

## Try LAN play

1. Put two phones on the same Wi-Fi (or one phone's hotspot).
2. Phone A: Rooms, Host. Phone B: Rooms, tap the discovered room, or type the address shown on phone A.
3. Phone A presses Start. Both open the game.

## Engines (0.2.0)

A game picks its engine in `manifest.json`: `"engine": "web"` (default, WebView, DOM/canvas, the original runtime)
or `"engine": "gl"` (native). `"solo": true` marks a single-player game that has a Play button.

**GL engine** (`GlGameView.kt`, `assets/runtime/engine.js`): embedded V8 (J2V8 6.2.1, open source, Maven Central)
runs `main.js` on the GL thread, an own OpenGL ES 2 batch renderer draws the sprites the game queues.
The same `nodata` bridge object serves both engines. There is no DOM in this engine: `main.js` uses `NoData.gfx`:

| Call | Meaning |
|---|---|
| `gfx.clear(r,g,b)` | clear colour (0..1) |
| `gfx.sprite(tex,x,y,w,h,rot,r,g,b,a)` | textured quad, top-left x,y in pixels, rotation in radians about the centre, colour tint |
| `gfx.rect(x,y,w,h,r,g,b,a)` | solid rectangle |
| `gfx.loadTexture(path)` / `NoData.fetchTexture(path)` | PNG/JPG from the package, returns a handle (a number, not a Promise) |
| `gfx.textTexture(str,size,argb)`, `gfx.textureSize(id)`, `gfx.freeTexture(id)` | text rendered by Android into a texture |
| `gfx.width`, `gfx.height` | surface size in pixels |

Game object: `Game.start(session)`, `Game.update(dt)`, `Game.render()` (called every frame), `Game.onTouch(type,x,y)`
(`down`/`move`/`up`), `Game.resize(w,h)`, plus the same `onMessage`/`onPlayers`/`onClosed` as the web engine.
Existing web games (like `xo`) are unchanged and keep running in the WebView.

Benchmark scene: `games/bench` (2000 bouncing sprites, tap adds 1000, FPS shown). `node tools/test-engine.js` checks the prelude and scene headlessly.

## APK variants

`./gradlew :app:assembleDebug` builds arm64-v8a, armeabi-v7a and x86_64 (about 30 MB because V8 is large).
`./gradlew :app:assembleDebug -Parm64only` builds an arm64-only APK (about 11 MB), enough for almost all current phones.
