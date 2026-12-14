# Soundstage in detail

The [README](README.md) covers what Soundstage does, getting started and running a server. This page is for add-on
developers, modpack makers and server owners: the add-on API, every setting and command, the files and folders it uses,
what the server connects to and how to limit it, setting up video, and translating and building.

## The add-on API

An add-on is a mod of its own that extends Soundstage through `com.nachtraben.soundstage:soundstage-api`: plain
Java 17 with no Minecraft or loader types, one jar for every game version and loader. Soundstage's own classes are
internal and change between versions; the API is what stays. It only grows within 1.x: nothing is removed or changes
its meaning, and `api/api-surface-1.1.0.txt` is the 1.1.0 surface. [api/README.md](api/README.md) has the growth rules
and a complete example add-on (`api/src/example`), and each type's Javadoc is the contract for its threads, timeouts,
nulls and units.

**Depend on it** (compile only; Soundstage carries it):

```kotlin
repositories { maven("https://repo.armadeus.dev/releases") }
dependencies { compileOnly("com.nachtraben.soundstage:soundstage-api:1.1.0") }
```

Declare a dependency on `soundstage` in `neoforge.mods.toml`, `mods.toml` or `fabric.mod.json`, implement
`SoundstageAddon` and name the class in `META-INF/services/com.nachtraben.soundstage.api.SoundstageAddon`:

```java
public final class MyAddon implements SoundstageAddon {
    @Override public String id() { return "myaddon"; }          // 1 to 32 of a-z, 0-9 and _
    @Override public String minimumApi() { return "1.1.0"; }    // an older Soundstage refuses the add-on with one log line
    @Override public void register(Registrar registrar, Side side) {
        if (side == Side.SERVER) registrar.library(new MyLibrary());
    }
}
```

Soundstage calls `register` once for the server side, on every game that may host a world and before any world opens,
so work that writes files or starts threads waits for `ReceiverListener.serverStarted` and ends at `serverStopping`;
and once for the client side, on a player's game only. Parts registered on the wrong side do nothing and the log says so.

**What an add-on can extend** (all through the `Registrar`):

- **Libraries** (`library`, `LibraryProvider`, server): a tab in the receiver's Library for players allowed to control
  that receiver. `browse` returns a `Page` of folders and playable entries for a path and an optional search, 50 at a
  time; `enabled()` and `title()` answer at once. An icon, a description, a status and the host the artwork comes from
  when the server owner configured it are optional. Choosing an entry queues `<addon id>:<library id>:<entry id>`.
  Each player's requests share a budget (a burst of 8, then 4 a second) and only the newest is asked at a time.
- **Resolvers** (`resolver`, `MediaResolver`, server): turn identifiers with the add-on's prefix into a `Resolved`: an
  http(s) URL played as a web media file, optional headers and a POST `RequestBody` (at most 16 KB, sent only to that
  URL's host), title, author, length, audio tracks (`AudioOption`), subtitles (`ExternalSubtitle` in WebVTT or SRT,
  `PictureSubtitle`) and, for a library server that makes copies to order, a `ShapedSource` producing an HLS stream at
  the height, audio track and channels Soundstage asks for, with playback reports. The identifier is saved in the queue
  and resolved again after a restart. A host on a private network is allowed only when the resolver says the server
  owner configured it. Tracks carry facts (language, channel count, title, default and forced flags); Soundstage names
  them in each player's language.
- **Visualizers** (`visualizer`, `VisualizerFactory`, `Visualizer`, `VectorVisualizer`, client): scenes for a display's
  Visualizer choice, either a 192 by 108 pixel picture or a scene drawn by the add-on's own fragment shader at the
  card's size, with the music's spectrum, optional bloom and `CardDecor` labels, ticks and artwork drawn over it. Calls
  run on the shared now-playing thread: answer at once and never block. A scene that throws is left out for the session.
- **A player's own audio** (`liveAudio`, `LiveAudio` and `LiveShare`, server; `receiverShare`, `ReceiverShare` and
  `ReceiverPage`, client): play a player's sound through a receiver, add an entry to the receiver page's side bar and show
  the add-on's own page over it, from the add-on's own jar and words. This is what Soundstage Share uses.
- **Settings lines** (`settings`, `SettingsProvider`, server): a group of lines on the Server settings page, at most 8
  groups and 40 lines in all: `text`, `address`, `toggle`, `number`, `choice`, `list`, `secret` and `button`, worded in
  the operator's language through `Requester`. `change(key, value)` applies a change Soundstage already checked and
  answers null or why not; `press(key)` runs a button. A secret is write-only: it reaches the add-on once and the page
  only says whether one is set.
- **Receivers** (`receivers`, `receiverListener`, `startGate`, `actionGate`, `listenerMute`, `command`, server):
  `Receivers` selects every receiver and party box on the server (all, in a dimension, within a radius, or by
  `ReceiverKey`). A `Receiver` shows its state (playing, queue, position, volume, loop, shuffle, owner, lock, the players
  it reaches) and can stop, pause, resume, skip, seek, add a link or identifier (at the end, next or now), remove or
  clear tracks and set volume, loop and shuffle; `broadcast` plays one link on many receivers. Listeners hear tracks
  queued, started and ended; a start gate refuses a track, an action gate (asked after the lock and the permission
  nodes) refuses a player's action, and a mute silences a receiver for chosen players. A carried Portable Mini appears
  under a key of its own (dimension `soundstage:carried/<id>`, position 0, 0, 0). `command` adds a `/soundstage`
  subcommand (a name of 1 to 32 of a-z, 0-9, `_` and `-`, at an operator level, operators by default). Controls act
  with the server's authority and ignore the lock; `resume`, `skip` and `add` start a receiver even past
  `maxPlayingReceivers`, and they and `broadcast` ask the start gates.
- **Text.** A library's, share's or visualizer's title may be a language key from the add-on's own `lang` files and each
  player reads it in their own language; an add-on that runs only on the server words its library text itself, using
  `Requester.language()`.
- **Artwork** for an entry, icon or resolved item is fetched by the server once per address (at most 2 MB within 10
  seconds, from public addresses unless the server owner configured the host), shrunk and sent to the players whose screens
  show it; players never fetch it.

**Threads, time and nulls.** A library's `enabled()`, `title()`, `iconUrl()`, `description()`, `ownerConfiguredHost()`,
`status()`, `artworkHeaders` and `artworkBody` are read on the server thread and answer at once from memory. Receiver
calls are made on the server thread (`Receivers.onServerThread` hands work there). Every other call runs on
Soundstage's own threads with a 10 second timeout. An exception or a timeout counts as no answer and is logged at most
once a minute for each add-on and kind of call. `Registrar.configDir()` is the side's `config` folder, where an add-on
keeps its own settings.

Types Soundstage implements (`Registrar`, `Receiver`, `Receivers`, `LiveAudio` and the like) are called, never implemented,
by an add-on; values with optional parts (`Entry`, `Resolved`, `AudioOption`, `ExternalSubtitle`, `PictureSubtitle`,
`SettingRow`) are made through their builders, so a part added later has a default.

## Compatibility

- **Minecraft and loaders:** 1.20.1 on Forge and Fabric; 1.21.1, 1.21.11, 26.1, 26.2 and 26.3 on NeoForge and Fabric.
  Any NeoForge or Forge build for a supported game version works. **Fabric needs Fabric Loader 0.19 or newer** and
  Fabric API; everything else the mod uses is bundled.
- **Install** it on the server and on every player's game.
- **Optional:** Iris (or Oculus on Forge), Sodium and Embeddium work and none is required. Three add-on mods, each
  needing Soundstage 1.1.0 or newer: Soundstage Media Servers (Jellyfin, Emby, Plex and Navidrome libraries; server
  only), Soundstage Visualizers (animated scenes on screens; players' games only) and Soundstage Share (a player's own
  audio; server and games).
- **Other sound mods:** Sound Physics Remastered and Sound Physics Perfected both work. Soundstage sets its speakers'
  own falloff and direction and leaves a sound model another mod set on them alone. Where either of those mods
  processes a speaker's sound, it decides what a block in front of the speaker does and Soundstage's own muffling is
  left off. Sound Physics Remastered's attenuation setting does not apply to the speakers, and its reverb reaches them
  only with its `update_moving_sounds` option on.
- **No sound** on Windows on ARM computers (such as Snapdragon laptops) or on Linux with musl (Alpine and the
  `-alpine` server images), because LavaPlayer has no decoders for them. Hosting panels' standard images use glibc and
  are fine. On macOS, sharing audio needs a virtual device such as BlackHole and microphone permission for the game.

## For server owners

Settings live in `config/soundstage.aon`; each player's own display settings are in `config/soundstage-client.aon`. In
singleplayer that is the game's own config folder. Most settings change while the server runs, and `/soundstage reload`
(operators, also from the console) reads an edited file without a restart, refreshes open Server settings pages and
asks each add-on to read its settings again.

### What the defaults protect, and what turning them on accepts

- `enableHttp` (off): players may play any direct http(s) link. The server fetches whatever address a player types, so
  it can be used to poke at addresses only your server can reach. Even on, private and local addresses are refused unless
  `allowPrivateNetworkHosts` is on. Files players choose reach the media decoder process and FFmpeg's libraries for the
  containers and sounds that need them, so keep those up to date.
- `allowPrivateNetworkHosts` (off): operators, and only operators, may play links on your own network. Everyone else is
  still refused, through redirects and playlists too. An add-on library reaches the server you set up in it even
  with this off.
- `enableMediaFolder` (on): anyone may play and see the names of the files in the `soundstage-media` folder in the
  server's directory, by name only: no paths, subfolders or hidden files. Put only files there you are happy to share.
  The log warns once at start if the folder is missing (it is created), is a file, can't be listed or has unreadable
  files, and the Library says "The server can't read its media folder" meanwhile.
- YouTube sign-in: `/soundstage oauth vr` (operators) links the server to a Google account when YouTube starts asking
  servers to sign in, in game or from the console; `/soundstage oauth` signs in the TV client instead, which needs a
  cipher service. Use a spare account. The token is saved in `config/soundstage.aon`,
  so keep that file private. In singleplayer and for a LAN host the sign-in screen opens by itself when a video needs it.
  If Google can't be reached when the server starts, the server keeps trying, every 30 seconds at first and every
  10 minutes at most; a sign-in Google turns down (a revoked or expired one) needs signing in again.
- YouTube sign-in for Android VR: `/soundstage oauth vr`, or **Sign in** on the row of that name in Server settings,
  signs in the `AndroidVrWithThumbnail` client with its own token (`vrOauthRefreshToken`). That client needs no cipher
  service, and signed in it offers pictures and sound for videos that otherwise ask a server to sign in. It is used
  only while `AndroidVrWithThumbnail` is in `youtubeClients`, as it is by default.
- YouTube cipher service: `youtubeCipherAddress` (empty, off) names a service you run that reads YouTube's player script
  in the server's place, such as [yt-cipher](https://github.com/kikkia/yt-cipher) at `http://localhost:8001`. Set one when
  the videos that need it matter to you. `youtubeCipherPassword` is its password (yt-cipher's `API_TOKEN`); use `https://`
  for a service on another machine and give the service's own address, as a redirect would carry the password along.
  The service is sent YouTube's player script address, the stream address and the values to unlock, never anything about
  players. A change applies to videos started after it.

### Settings reference

All of these are on the Server settings page, grouped as the file is, except the YouTube secrets, `hive365Key` (file only) and `encodersOff` (Video Decoders).

- **General:** `allowYoutubeSearch`; `youtubeClients` (which YouTube clients to try, in order, by youtube-source's
  names such as `Tv` or `IosWithThumbnail`; an unknown name is skipped with a warning, and a different order is the usual
  fix when YouTube breaks one); `youtubeCipherAddress` and `youtubeCipherPassword` (above). A change to these three
  applies, on the page or after `/soundstage reload`, to every video that starts or loops after it, queued ones
  included; a video already playing carries on as it was.
  `oauthRefreshToken`, `vrOauthRefreshToken`, `poToken` and `visitorData` hold the YouTube sign-ins and are not shown.
- **Sources:** `enableYoutube`, `enableSoundCloud`, `enableBandcamp`, `enableVimeo`, `enableTwitch`, `enableHttp` and
  `enableMediaFolder`: which sources players may load from (all on but `enableHttp`). A change applies at once.
- **Sound:** `resamplingQuality` (*Sound conversion quality*: `low`, `medium` or `high`, the default; music and radio at
  44.1 kHz keep more treble the higher it is and the server's processor works more; applies from the next track);
  `reachCap` (the farthest, in blocks, any receiver is heard: 1,000 by default, 16 to 1,024, or 0 for none; a system still
  audible there fades out before it).
- **Video:** `enableVideo` (on; off, displays show what is playing); `maxVideoHeight` (the tallest copy the server makes,
  1080 by default, and the tallest version it picks from a source with several); `maxPicturesEncoding` (most receivers
  showing video at once; 0, the default, lets the server's own pace decide); `maxPlayerKbps` and `maxUploadKbps` (below);
  `encodersOff` (processor and graphics card encoders the server may not use, by name: `nvenc`, `libavcodec`,
  `openh264`, `ffmpeg-pack`; also switched on Video Decoders).
- **Limits:** `maxPlaylistTracks` (most tracks one playlist link queues, 25), `maxQueueSize` (most tracks a receiver
  queues, 100) and `maxPlayingReceivers` (most receivers playing at once, 16, or 0 for none; each one fetches and streams
  to everyone near).
- **Filters:** `urlAllowPatterns` and `urlDenyPatterns` (below).
- **Stations:** `hive365Key` and `serverName`, which only the file holds. Set both to have the server send its players'
  Hive365 votes, requests and shoutouts itself, each under the player's account name and the server's name; the key stays
  on the server and is never sent, logged or shown. `serverName` is at most 32 characters.

`/soundstage tuning` (operators) opens a page that changes how sound carries while the server runs and graphs how far
systems reach; Save keeps the changes in `config/soundstage-sound-model.txt` for the next start, and the log names the
model in use. Client settings are named under "Player settings" below.

### Link filters

`urlAllowPatterns` and `urlDenyPatterns` are regular expressions matched, ignoring case, against the whole address of
every link players add. If the allow list has entries, a link must match one and the deny list is not consulted;
otherwise a link is accepted unless it matches a deny entry. An entry that isn't a valid expression is skipped with a
warning, and an allow list none of whose entries are valid allows nothing. They do not apply to addresses an operator
sets in Server settings.

- **Everything a link leads to is checked:** redirects, entries in M3U or PLS playlists and every playlist, piece and
  key of a web stream, so an allow list must name a stream's CDN hosts and the hosts its links redirect to.
- **The form matched is the form fetched:** `icy://` read as `http://`, scheme and host in lower case, no trailing dot or
  default port, an IPv6 address in Java's full form (`[::1]` is written `\[0:0:0:0:0:0:0:1\]`), an IPv4-in-IPv6 address as
  the IPv4 address, an international host name in its `xn--` form, dot segments resolved, characters beyond ASCII escaped
  as UTF-8, no `#` part and no user name. A site's root matches with or without its `/`. Empty path segments are kept as
  sent, so a path entry should allow them (`https?://files\.example/+private/.*`). Matching ignores case for ASCII
  letters only: write an international host name in its `xn--` form and other letters as `%`-escapes; an entry with
  other letters is skipped with a warning and the Server settings page refuses it.
- **Refused on every server, lists or not:** an IPv4 address that is not four plain decimal numbers (`127.1`,
  `0x7f.0.0.1`, `051.75.12.34`, `2130706433`), a host whose last part starts with a digit, a host with `_` or `%`, an IPv6
  address with a zone, a user name with characters outside RFC 3986, a port that isn't a number, a path or query Java
  can't read, or an address over 8,192 characters.
- A user name and password in a link (a private Icecast mount) go with that link's own requests only.
- **Hive365** has no switch of its own: it plays even with `enableHttp` off, and each player's game connects to the
  station directly, with no setting on the player's side to stop that. What stops it is these lists: the station's
  stream address is screened like any link when it is played, so a deny entry such as
  `https://stream\.hive365\.radio/.*`, or an allow list that leaves it out, refuses it. The Stations tab stays in the
  Library either way.

### Permissions and commands

A receiver's own lock, its owner and operators decide as before. On top of that, a permission mod (LuckPerms and the
like) can limit four actions with nodes that are level 0 (everyone) until changed: `soundstage.receiver.add` (add music
or play it), `soundstage.receiver.control` (play, pause, skip, stop and change a receiver and its queue),
`soundstage.receiver.lock` and `soundstage.receiver.link` (link, unlink and set up a receiver's speakers and screens).
The lock is asked first, then the node, then any add-on that refuses actions. Whoever places a receiver or party box
owns it. A speaker or screen not linked to a receiver follows the game's build rules (spawn protection, adventure mode,
claim mods).

Soundstage's own commands need permission level 2 (an ordinary operator) or the console: `/soundstage oauth vr`, `/soundstage oauth`,
`/soundstage reload`, `/soundstage tuning`, `/soundstage status` (each receiver showing video, whether its picture is
passed on or copied and why, and who is watching with what their game decodes), and whatever add-ons add; an add-on
command has an operator level and the console may run every one.

### Changing settings in game

An operator sees **Server settings** and **Stats** as topics in a receiver's or party box's Settings, also when the page
was opened with a remote. Server settings lists the settings above (not the three YouTube secrets, `hive365Key` or
`encodersOff`, which Video Decoders holds) with the file's own descriptions, and add-ons' lines below them; the search
box at the top of every Settings topic finds them too. The server checks every change against the setting's type and
range (a URL pattern must be a valid expression of at most 300 characters, a list holds at most 64 entries), saves it to
`config/soundstage.aon` at once and logs it with the operator's name; a refused value turns its row red with the reason.
The YouTube row carries the server's sign-in (**Sign in**, **Sign out**, and a check of it at most once a minute when
the list is open), and the row "YouTube sign-in for Android VR" the same for that client's own sign-in. A row shows
signed in only once the server is using the sign-in. Requests
are accepted only from operators within reach of a loaded receiver, four changes a second at most. Secrets never leave
the server or appear in the log.

### Video on the server

- **Passed on or copied.** A film whose picture every watching player's game can decode (H.264, HEVC, VP9 or AV1, 4:2:0
  in 8 or 10 bits, SDR or HDR, up to 60 frames a second and 8,192 pixels a side) is sent as it is, 4K and HDR included,
  and costs the server nothing to encode. Otherwise the server makes one shared copy in the smallest format every watcher
  decodes, on its graphics card where that can, or on its processor for 1080 lines or fewer. A film that can't be copied
  plays its sound and its displays say why. A change in who is watching is acted on after 10 seconds.
- **Size.** A copy suits its display: 240 lines per block of height, at least 480 and at most `maxVideoHeight`.
  YouTube, Twitch and HLS streams use the tallest version at or under that size.
- **Pace.** The server watches how fast each picture is made. One that falls behind is made one step smaller (1080p,
  720p, 480p) and then turned off, its screen showing what is playing and why; it comes back when there is room. New
  pictures start only while the others keep up. `maxPicturesEncoding` adds a fixed ceiling.
- **Bandwidth** (both off at 0, in kilobits a second, in Server settings' Video section): `maxUploadKbps` is the most
  all pictures together may send, to everyone; set it below your upload speed, leaving room for the game (25,000 to
  30,000 on a 40 Mbit/s line). `maxPlayerKbps` is the most a picture may send each player. Sound and subtitles are never
  held back. A picture over a limit uses a smaller version of its source, or a smaller copy, or, where neither exists,
  plays sound only and says the server can't keep up. A viewer whose own connection can't keep up stops being sent the
  picture while everyone else keeps it, and is tried again after 10 seconds, then 20, 40 and so on up to two minutes.
- **FFmpeg's libraries.** Soundstage runs no ffmpeg program and downloads nothing itself. MP4, WebM, Matroska, MPEG-TS
  and WAV files are read in Java and play with nothing installed. Other containers (AVI, FLV, WMV, MPG) and sound the
  server can't decode itself (MPEG-1 Layer II, WMA, ALAC, Dolby Digital, DTS, TrueHD) need FFmpeg's libraries, taken in the
  order set on the **Video and audio decoders** page: the system's FFmpeg, the optional codec pack (downloaded from Maven
  Central only after an operator agrees to its licence), or a folder of FFmpeg's shared libraries named on the
  `media.ffmpegFolder=` line of `config/armalib-media-server.aon` (restart the server; the page shows it read-only). With
  none of them, such files are refused with a message, and a film with such sound plays its picture silently and the
  receiver says why. An FFmpeg a test build downloaded is no longer used, and a `downloadFfmpeg`, `imageDisplaySeconds` or
  `enableLiveInput` line left in `config/soundstage.aon` is removed at start.
- **Graphics cards.** Films are decoded and encoded on the graphics card where the media module can; each card decoder
  has a switch on the Video and audio decoders page and each encoder on Video Decoders (below). A switch applies at once:
  a film being copied with an encoder switched off moves to another, or plays its sound alone. A film over 1080 lines is
  copied only when the card both decodes and encodes it; elsewhere it is sent as it is.
- **Two pages with nearly one name.** *Video and audio decoders* is ArmaLib's page, reached from Server settings: decoder
  and graphics card switches, the codec pack and the FFmpeg folder. *Video Decoders* is Soundstage's own topic in a
  receiver's Settings (the Video section's **Video Decoders** line opens it): the server's view lists the decoders, downloads
  and copy encoders with their state and switches, and says above its list what passing pictures on needs. Stats shows an
  operator how each picture is made and why one waits or was given up, and totals for the server. Only operators see
  these figures; players see only their own decoding. If the decoder process crashes three times in a row the server
  stops using the graphics card's decoders, and a restart brings them back.
- **Memory.** Pictures held ready are kept to 256 MiB across receivers.

### Files and folders

- **Server:** `config/soundstage.aon`; `config/soundstage-sound-model.txt` (saved tuning); `config/armalib-media-server.aon`
  (the FFmpeg folder); the `soundstage-media` folder you fill; `soundstage-cache/artwork` (pictures other mods' libraries
  show, up to 256 MB, least recently used first; delete it any time);
  `<world>/soundstage/carried-speakers.json` (the state of every Portable Mini not placed in the world, saved at stop
  and about every five minutes after a change; delete it to forget them all).
- **Player's game:** `config/soundstage-client.aon`, `armalib-ui/fonts/` (screen fonts, fetched the first time) and
  `armalib-media/` (an optional decoder pack the player downloaded).
- The YouTube sign-ins' tokens are stored in `config/soundstage.aon`.

### Player settings

`config/soundstage-client.aon`, mostly set from a receiver's Settings: `driverExcursionGain` (Speaker movement, 25 to 400%;
how far speaker cones move), `smoothUnshownMotion` (smooth cone motion to what the frame rate can show),
`stationPage` (draw a featured station on displays as a live page instead of the painted card), `stationVoteName` (the name
a player's Hive365 votes carry, up to 32 characters), `stationMatchArtwork` (colour the station's look from cover art),
`trackChangeToast` (announce track changes), `trackChangeToastArtwork` (**Cover art from other sites**: off, the game
downloads no cover or station pictures from outside sites), `levelMeter` (the Sound level meter), `meterPlace` (`TOP_LEFT`,
`TOP`, `TOP_RIGHT`, `LEFT`, `CENTRE`, `RIGHT`, `BOTTOM_LEFT`, `BOTTOM` or `BOTTOM_RIGHT`; `LEFT` by default) with
`meterOffsetX` and `meterOffsetY` (to move it clear of another mod's overlay), `showSubtitles`, `subtitleLanguage` (the
language Auto picks subtitles in; empty is the game's), the `caption…` keys (set from the Caption style page) and `cardStyle`
(what a display shows without a picture: `card`, or a scene an installed visualizer offers).

## Playing, speakers and screens

### Speakers

There are twenty-two kinds. Each speaker has its own settings screen (use it with an empty hand): where it aims, its Gain
from 0 to 100% (how loud it plays and how far it carries; there is no range setting) and a delay of up to 500 ms. Speakers
get quieter with distance and carry farther outdoors, at night and when louder; a receiver's speakers add together, and
where a speaker stands (floor, wall, corner, a block in front) changes it. Each kind has its own level and beam. Speakers
under one receiver stay in step with each other. Parrots and allays dance to a playing speaker and sculk sensors hear it as
they hear a jukebox, unless the speaker or its receiver is at 0%.

Sound is sent only to players within 16 blocks of the distance where a receiver's whole system is still faintly audible,
never past `reachCap`; speakers in unloaded chunks still count. The game has 64 sound channels for speakers (fewer on a sound
device with under 128 sources), four of them left to the game's music, and when more speakers are in reach the ones heard
loudest play. On Minecraft 1.20.1 a receiver's speakers are instead chosen when its music starts, or when a speaker is
linked or unlinked, and kept while it plays, in reach or not; a newer game whose sound library lacks the device clock,
source latency or start delay does the same.

The receiver's Speakers tab sets each speaker's channel (mono, left, right, centre, the surround pair or the subwoofer's
LFE), which is enough for stereo or full 5.1; sneaking and right-clicking a speaker with an empty hand steps through its
channels. Mono, the centre speaker and the party box play the sum of a song's left and right channels, so a few songs mixed
with one channel slightly behind the other sound hollow on them. With a subwoofer linked, the receiver hands over between
it and the other speakers at 80 Hz by default (60, 100, 120 or 150 Hz per receiver); the Tower and the Heritage Monitor keep
their own bass, and the PA Paging Horn and the Party Box take no part in the split. Right-click a speaker or the receiver with a log, planks,
terracotta, concrete or glass to change its casing, or a speaker with wool to change its grille; shears take the grille off.

The Sound level meter (a switch under **Notices & privacy** in a receiver's Settings, or a key in Controls) shows the level
at the player's ears for deep bass, bass, mids and treble. It reads the model, not real speakers.

| Speaker | Usual place | Goes on |
|---|---|---|
| Speaker | free air | floor, wall, ceiling |
| Satellite | free air | floor, wall, ceiling |
| Center | free air | floor, wall, ceiling |
| Subwoofer | floor | floor |
| Compact Subwoofer | floor | floor |
| Slim Subwoofer | floor | floor, wall |
| Stage Subwoofer | floor | floor |
| Cardioid Subwoofer | floor | floor |
| Folded Horn Subwoofer | floor | floor |
| Floorstanding Tower | floor | floor |
| Sealed Bookshelf | free air | floor, wall, ceiling |
| Soundbar | free air | floor, wall, ceiling |
| Studio Monitor | free air | floor, wall, ceiling |
| Stage Monitor | floor | floor, wall, ceiling |
| 15-Inch PA Top | free air | floor, wall, ceiling |
| Party Box | floor | floor |
| In-Ceiling Speaker | ceiling | wall, ceiling |
| PA Paging Horn | free air | floor, wall, ceiling |
| Line Array Section | free air | floor, wall, ceiling |
| Heritage Monitor | floor | floor |
| Garden Bollard | floor | floor |
| Portable Mini | free air | floor |

- **Mounting.** The face you click picks the mount: the top of a block is the floor, the underside the ceiling and a
  side a wall. A kind that can't go there takes its own default mount instead. The Mount control in a speaker's settings
  changes it, among the places that kind allows. Where a speaker sits is part of the block, so it needs no support
  behind it: it hangs on whatever face was clicked.
- **Line arrays.** Line Array Sections placed one above another hang as one stack of up to 4 that aims together from the
  top box. Each block holds two cabinets, wide and short like a touring array's, hinged at their fronts to each other
  and to the blocks above and below. Each block below the top turns a little more (5, 6, then 7 degrees), half at the joint above it and half between
  its own two cabinets, so the stack curves to 18 degrees at the 4th block. A fifth section starts its own stack, with
  its own top box and aim.
- **Soundbar groups.** Soundbars placed side by side along a wall join into one bar, up to 4 blocks long, when they face
  the same way and have the same grille setting; a block with the other setting starts another bar. A fifth also starts
  another bar. The first block of a bar draws all of it, so its casing and grille show on every member.
- **Docking.** Clicking any block of a TV (a screen wall) with a Soundbar docks one bar under the wall's bottom edge. A wall
  holds one dock, wherever on the wall it is; a second is refused. The bar is a speaker the receiver lists: it keeps
  its channel, delay and Gain, plays from the middle of the TV and can't be tilted or mirrored. Right-clicking
  the TV with shears takes the grille off, and again takes the bar back out; right-clicking it with casing or wool
  material changes its finish. Taking away the screen that holds the dock passes it to the wall's next screen; breaking
  the last one drops the bar, except in creative.
- **The Floorstanding Tower and the Folded Horn Subwoofer** are two blocks tall, as a door is: each needs a free block
  above where it is placed, and breaking either half removes the whole speaker with one drop. Either half acts as the
  speaker, as either half of a door is the door: open its settings, change its channel, refinish it, link it or pick it
  from either. A pushing piston breaks it as it breaks a door.
- **The Portable Mini.** Right-click in the air for its controls, and Shift+right-click a placed one with an empty hand
  to pick it up (the game's build rules apply). A carried Mini plays from its carrier: only the people near the carrier hear it, within
  the Mini's own reach, which is fixed (the server's reach cap, when smaller, applies). Only its holder can control it, then the lock applies as usual. The item
  carries the speaker by an id, so a Mini handed to a friend or left in a chest keeps its queue for whoever holds it
  next. A copy of the stack (made in creative or by a command) is the same speaker, not a new one: while one copy plays,
  the others say it is playing for someone else, and while it is put away, whichever copy is used first takes it over,
  queue and position included. A copy of a Mini placed in the world starts as a new speaker. While the Mini is in your inventory
  or on the cursor it keeps playing, moving between slots included (in creative, a stack held on the cursor for up to three seconds keeps playing). Dropping it, a container, dying, changing dimension, logging
  out and stopping the server all pause it with its track position, queue, volume and settings kept. Only placing it from
  the hand and picking a placed one up carry playback across. It never starts playing on its own, and add-ons' live audio and
  their lists of receivers do not include carried speakers.
- **Limits on carried speakers.** The server plays at most 1,024 carried speakers at once and keeps at most 512 (the ones playing
  count too; a Mini set down in the world does not), at most 32 for any one player. A placed Mini its owner picks up, or
  mines and gets the item back (not in creative, and with block drops on), is always kept, letting their oldest kept
  speaker go if they are at 32. One removed by anything else (a command,
  an explosion, another player) is kept only while there is room among its owner's 32, so it never pushes out one they
  keep; otherwise its item starts as a new speaker. A kept speaker nobody has touched for 90 days is forgotten. The queue a
  carried speaker keeps is the server's own queue limit.

### The receiver

The receiver's screen has these tabs, and a pop-out button that keeps it open in a window of its own:

- **Now Playing**: what's on, the controls, volume, loop and shuffle, the audio and subtitle choices when a film or
  video has more than one, and **Up Next**, the queue: drag to reorder, double-click to play from any point,
  right-click for more.
- **Library**: the media folder, Hive365 and any libraries other mods add, with a search across all of them.
- **Speakers**: the linked speakers on a map beside a list, the channel each one plays and where a subwoofer takes over.
  Pick speakers (shift or control adds, shift-drag draws a box), then press Edit, or double-click or right-click one,
  to change their settings; a speaker too far away for your game can't be changed from here.
- **Displays**: the screens linked to it, and the Video switch.
- **Share your audio**, with Soundstage Share installed, and **Settings**, a list of topics: this receiver (Levelling
  and the lock), Look, Notices & privacy and Video Decoders, and for operators Server settings and Stats. A search box at the
  top of every topic finds any setting.

The bar above Up Next takes words or a link. Words are searched for on YouTube, YouTube Music or SoundCloud (the
choice beside the bar), and what the search finds opens in a window over the screen, with pictures, each with **Play
now** and **Add to queue**. It stays open while you add tracks, so you can pick several, and closes after Play now. A
playlist link (a YouTube list, a SoundCloud set or a Bandcamp album) lists its tracks the same way, with **Add all**
for the whole playlist; any other link is added as it is. Adding a track says so at the top of the screen.

Hive365 plays like an app rather than a queue entry: picking it starts it at once over whatever was on, and the
interrupted track waits at the head of the queue at the point it reached. Skip or Play now on a queued track ends the
station and the queue carries on; Stop ends it and keeps the queue for the next Play. A shared player's audio

The receiver's valves glow at their heater's level: they warm up within about 15 seconds when it starts playing and cool down
when it pauses or stops, whatever the music does.

Volume goes up to 200%: past 100% a limiter turns the loudest moments down rather than letting them distort, and quiet
music carries farther. New receivers start at 50%. A receiver's volume is the same for everyone who hears it, and each
player's Jukebox/Note Blocks volume slider multiplies it for them. More subwoofers give more bass, and a speaker's Gain
balances one against the rest. Where everything together would go over full scale, the game's sound engine turns the
mix down for a moment (on 1.20.1 Soundstage asks it to), and a system OpenAL without floating-point buffers gets
16-bit samples, where sound over full scale clips; the log says so once at start.

**Levelling** brings quiet dialogue up and holds loud scenes down. It's meant for films and changes
music too, which is why it's a switch and starts off.

**Video**, on the Displays tab, turns a receiver's picture off when you only want the sound of
something; its screens then show a now-playing card instead.

**Audio language**: a film with several audio tracks, or a YouTube video with dubs, gets a dropdown at
the end of the Now playing page's artist line. Pick a language and the receiver keeps it for everything that
plays after, falling back to each one's own track where that language isn't there; **Default** goes
back to each one's own track. Commentary and audio-description tracks can be picked for the film
playing. Changing language plays from where you are, after a moment's pause.

**Lock** stops anyone but you (and server operators) from changing a receiver, its speakers or its
screens. Whoever places a receiver or party box owns it.

### The Remote

Craft a **Remote** from a stone button over redstone over a copper ingot. Sneak and use it on an A/V
receiver to link it; after that, using it in the same dimension within 96 blocks of that receiver or
of any of its speakers, or anywhere its sound reaches you while it plays, opens its screen. The
receiver must still be loaded on the server (a player near it, or a chunk loader); your own render
distance does not matter, since the server sends the screen everything it shows. It answers to the
receiver's lock, both for linking and for opening. It takes on the linked receiver's trim, and its
keys and power lamp light up as the receiver's do wherever the Remote could open it. Put it alone in
a crafting grid to unlink it.

The receiver's screen and its pop-out window follow the same reach: walk beyond it with one open and
it greys out with a note until you come back; your changes there are not sent. The same reach applies
to every control; a speaker's settings and a display's Fit, Fill and Unlink also work within 96
blocks of that speaker or display.

### What it can play

- **YouTube** links, or a search such as `ytsearch:Me at the zoo`; `ytmsearch:` searches YouTube Music.
- **SoundCloud** links, or a search with `scsearch:`. It needs no ffmpeg.
- **Bandcamp** links.
- **Vimeo** links.
- **Twitch** channels, live, including channels using Twitch's enhanced broadcasting, and past broadcasts
  (`twitch.tv/videos/<number>` links), which can be skipped through. A deleted, subscriber-only or restricted
  video is reported as not available.
- **Files from the server's media folder**, with `media:<file name>`, or from the receiver's **Library**. The folder is the
  host's: on a LAN world it is the `soundstage-media` folder on the computer hosting the world, and a guest's own
  files are never read.
- **Direct links** to audio and video files, and to HLS playlists (`.m3u8`, such as a media server's streams), if
  the server allows them (off by default). A playlist plays from its start and can't be skipped through; its picture
  shows on screens when it is H.264 or HEVC, and an AV1-only playlist plays its sound with the now-playing card.
- **Your own computer's audio**, with the optional Soundstage Share mod (see below).

### Screens

Place screen blocks side by side on a wall, all facing the same way, and they work as one display of up to 16×16
blocks. Link a display to a receiver with the Speaker Linker, as for a speaker: click the receiver, then any screen of
the display. The display must be within 128 blocks of the receiver or of one of its speakers, and a screen placed beside a
linked display joins it only within that reach. A receiver shows its picture on at most 1,024 screens.

YouTube videos (live streams play sound only), Twitch streams, films from the media folder and linked video files show
their picture. Songs, and anything played with Video switched off, get a now-playing card with the artwork, a spectrum and
the time. A screen nobody is looking at isn't sent or decoded and shows the card unless another display of that receiver
is watched; its sound carries on. Right-click a screen with an empty hand for its menu: your own subtitle choices, and for
the whole display **Fit**, **Fill** or unlink; the receiver's Displays tab lists the same. Displays also work as signs: a
video with no sound plays its picture alone.

Films show their own text subtitles (and the picture kind, Blu-ray PGS and DVD VobSub, from the media folder, Jellyfin and
Emby) and YouTube videos their captions; each player chooses their own. On Auto you see the track in your language (the
game's, or the one you set as your subtitle language), else the film's default track, else none. A film's 5.1 track plays
through a Center Speaker or a pair of surround speakers; without them you get the stereo mix.

### Setting up video on your computer

Each player's game decodes the pictures it shows with ArmaWeave's media module, which ships inside Soundstage and tries the
operating system's decoders (Media Foundation on Windows, VideoToolbox on macOS, VA-API on Linux), the graphics card's
(NVDEC on NVIDIA) and its own for AV1 and VP9. Some formats need a decoder your computer may not have. H.264, HEVC and AAC
sound come from the system, or from an **optional download** you agree to first: the codec pack (FFmpeg's libraries, from
Maven Central) or Cisco's OpenH264 on Linux. Nothing downloads until you press its button.

When no decoder can play a display's picture, the display says "Right-click this display to set up video". Right-click it and
press **Decoders** (a receiver's Settings has the same view as its **Video Decoders** topic): it lists this computer's decoders
with their switches and a **Check**, the optional downloads with their licence and **Download** or **Remove**, and a chart of
the last two minutes of decoding. The same settings are on ArmaLib's page in the mod list. If this computer can't decode
fast enough, only your picture stops and the sound plays on; it tries again by itself, and changing something here, the next
video or a seek tries at once. HDR films are sent as they are to players whose computers show them and tone-mapped on
their screens.

### Sharing your own audio

A receiver or party box can play what your own computer is playing, with the separate, optional mod Soundstage
Share installed on both the server and your game. It adds a **Share your audio** button to the receiver screen's side
bar, a share screen to pick an input device, and its own settings. Without it on both sides there is no Share option, and
players with or without it can join either kind of server: it adds no blocks or items and its network channels are
optional. Its README explains setting up a device on each system.

## Data packs, resource packs and other mods

What other mods, data packs and resource packs can rely on, besides the add-on API:

- **`#soundstage:speaker_casing`** (block tag): the blocks a player can right-click onto a speaker or receiver as its
  casing. It ships logs, planks, terracotta, every concrete colour, glass, tinted glass and every stained glass, and
  does not replace other packs' entries. A cabinet is drawn from the block's own side texture, and is see-through
  when the block is, so a modded glass works. Grilles take any block in vanilla's `#minecraft:wool`.
- **`#soundstage:music_source`** (block tag): blocks parrots and allays dance to, beside the jukebox. It ships all twenty-two
  speakers. A block of another mod added to it keeps parrots and allays dancing within vanilla's jukebox
  distance; allays start when that block raises `minecraft:jukebox_play`, and parrots when it plays the jukebox's
  level event, as a jukebox does.
- **Game events:** every speaker that is playing raises `minecraft:jukebox_play` at its position once a second, and
  `minecraft:jukebox_stop_play` when it stops, so sculk sensors and other mods' listeners hear it as a jukebox.
- **Item data components** (item NBT on 1.20.1): `soundstage:speaker_finish` (`casing` and `grille`, block ids) on
  speaker, receiver and remote items; `soundstage:speaker_settings` (`channel_mode`, `pitch`, `yaw_offset`,
  `delay_ms`, `volume_percent`) on speaker items (a stored `range` is ignored); `soundstage:remote_link` (a dimension and position) on a linked
  remote. A stack carrying a finish is drawn in it.
- **Recipes and loot tables** are ordinary data under the `soundstage` namespace and can be replaced. A replacement
  speaker loot table must copy `soundstage:speaker_finish`, `soundstage:speaker_settings` and the `grille` block
  property, or a broken speaker drops plain. 26.3 uses the newer loot table field names.
- **Resource packs** can replace the textures under `assets/soundstage/textures/`, the language files and the
  subtitle font (`assets/soundstage/font/subtitle.json`). The screens and their styles live under
  `assets/soundstage/ui/` and can be overridden too: the variables in `theme.css` (colours, sizes, fonts) are the
  stable part to change, while a whole replaced page may stop working when a later version changes that screen. `game-picture.png` there is the still the receiver's own window shows, beside a game drawing with Vulkan, in place of a picture only the game's graphics card holds (a visualizer or a caption preview); beside OpenGL the window shows the game's own picture. Speakers, the receiver, the remote and screens are drawn in
  code, so block and item models only affect particles and the fallback item look. The block texture `white` must
  stay a plain white 16x16 image.
- **Fonts** are not in the jar: the screens load Noto Sans, Noto Serif, Noto Sans Mono, Atkinson Hyperlegible and Inter
  from `cdn.jsdelivr.net` the first time, and show the computer's own fonts until they arrive or when offline.
- **Sound:** speakers play streamed audio in the Jukebox/Note Blocks (`records`) volume category. There are no sound
  events to replace.
- **Files:** the server's settings are in `config/soundstage.aon`, a player's display preferences in
  `config/soundstage-client.aon`; files in the `soundstage-media` folder play as `media:<name>`.

## What Soundstage connects to, runs and stores

- **Nothing goes to the author.** Soundstage has no telemetry, no analytics and no update check.
- **Maven Central** (`repo1.maven.org`), through ArmaLib, only when an operator agrees to the full codec pack on the
  server's Video and audio decoders page, or a player on this computer's decoders page.
- **Cisco** (`ciscobinary.openh264.org`), through ArmaLib, only when a player agrees to the OpenH264 download.
- **The server** connects to the services you leave enabled (YouTube, SoundCloud, Bandcamp, Vimeo,
  Twitch), to web links when `enableHttp` is on, and to Google's sign-in while an operator signs it in (with
  `/soundstage oauth vr`, `/soundstage oauth` or **Sign in** on Server settings; in singleplayer or a LAN world, also by itself when the host
  plays a YouTube video that needs it), while a signed-in server checks its sign-in, to revoke the sign-in when an
  operator signs out, and to the YouTube cipher service when `youtubeCipherAddress` names one (see "For server owners"). It reaches addresses on your own network only as described under "Direct links and your network" in "Please read".
- **Featured stations.** While any receiver plays a featured station (Hive365), the server keeps one song-info
  connection for that station, shared by every receiver playing it: `GET https://stream.hive365.radio/api/nowplaying/hive365`
  on each connect, then the station's websocket (`wss://stream.hive365.radio/api/live/nowplaying/websocket`) for each
  change. It reconnects after 1 s, doubling to at most 60 s, treats 90 s without a word as a lost connection, and
  closes 30 s after the last receiver stops. This connection only reads. The server never opens the station's sound.
- **A featured station's sound** is fetched by each player's own game, so the station counts its real listeners. The
  server names the station by its id, and the game takes the address from its own copy of the mod
  (`https://stream.hive365.radio/listen/hive365/radio.mp3`), over HTTPS to public addresses only, with no redirects. A game connects
  while its player is in reach of a speaker playing the station, uses one connection for every receiver nearby playing
  it, and hangs up 15 s after its player stops hearing them. A station it can't reach is tried again after 1 s,
  doubling to at most 60 s, and the player is told once. Receiver volume, levelling, the speakers' channels, delays and
  trims and the subwoofer crossover apply as for any other sound; players' games are not kept in step with each
  other: as with any radio, each hears the station live over its own connection.
- **Votes on a featured station** are sent only when a player right-clicks Choon, Poon or DJFTW on a station's screen.
  The player's own game sends the vote over HTTPS to the station's address built into the mod, never one a server or
  resource pack supplies: `POST https://backend.hive365.radio/rating/song` with `{"name", "source": "soundstage",
  "type": "CHOON" or "POON"}`, or `/rating/streamer` without a type for DJFTW. The name is the one the player chose on
  their first vote (any text up to 32 characters, `stationVoteName` in `config/soundstage-client.aon`, changed from the
  gear on the screen); nothing else about the player is sent. Hive365 counts one vote per song, or per DJ, from each
  internet connection, so players sharing a connection share a vote, and a short message above the hotbar says when it was
  already counted. DJFTW rates whoever is on air, the AutoDJ's character included. Each answer shows there, in the
  Hive365 apps' wording.
  A vote is sent once, never retried, and a redirect is refused rather than followed. The Minecraft server takes no
  part, unless its operator sets `hive365Key` and `serverName` under `stations` in `config/soundstage.aon`. Then the
  server sends each vote itself to `/key-secure/rating/…`, under the player's account name followed by the server's
  name in brackets, so each player has a vote of their own and nobody can vote there as someone else. The key stays on
  the server: it is never sent to players, logged or shown. The gear's other setting, `stationMatchArtwork`, keeps the
  station's own colours instead of the cover's when off.
- **Song requests and shoutouts** are sent only when a player presses Send on the station screen's Requests page, and
  only while a DJ is live. The player's own game sends them over HTTPS to the station's built-in address:
  `PUT https://backend.hive365.radio/shoutout` with `{"name", "source": "soundstage", "message"}`, or `/songrequest`
  with `{"name", "source": "soundstage", "songName": "artist - title"}`. The text is what the player typed, cleaned of
  control characters and clipped to 255 characters for a message and 120 each for artist and title, under the name
  they chose for votes. Hive365 stores it for the DJs to read, on air too. Hive365 takes one shoutout and one request
  from each internet connection every 5 minutes, so the Send button counts down 5 minutes after one goes or Hive365
  says one came from that connection lately. With `hive365Key` and `serverName` set, the server sends them instead,
  to `/key-secure/shoutout` and `/key-secure/songrequest` under the player's account name and the server's name, after
  checking the player is at the screen, a DJ is live, and the same 5-minute limit per player; the server logs who sent
  which and how the station answered, never the text.
- **Station lists.** While a receiver plays a featured station, the server also reads the station's Top 40, news and
  schedule (`GET https://backend.hive365.radio/top40`, `/announcement` and `/schedule`), the Top 40 and news every
  30 minutes and the schedule every 15, and sends them to the players looking at that station's screens. Recently
  played comes from the song-info connection. These reads send nothing about anyone.
- **Cover art** is downloaded by each player's own game from wherever the service keeps it, so that
  host sees the player's address. A player can turn it off with the **Cover art from other sites** switch under
  **Notices & privacy** in a receiver's Settings, or `trackChangeToastArtwork` in `config/soundstage-client.aon`. Pictures
  from the server's own libraries come through the server, so they still show with it off.
- **Fonts.** Every player's game fetches the screens' and subtitles' fonts from `cdn.jsdelivr.net` the first time a
  font is needed, so that host sees the player's address, and keeps them in `armalib-ui/fonts/` in the game folder.
  Nothing else is sent. A font is fetched again only if its file is deleted.
- **A JavaScript engine** (Rhino) runs YouTube's player script on the server, in a sandbox with no access
  to the rest of Java and a time limit. With a YouTube cipher service set, the service reads it instead.
- **Native libraries.** LavaPlayer's audio decoders are unpacked into Java's temporary folder
  (`java.io.tmpdir`, `/tmp` on Linux) on every launch and removed when the game or server stops. If that folder is
  mounted `noexec`, the libraries cannot load and no sound plays: start the game or server with
  `-Djava.io.tmpdir=<a folder that allows programs>`.
- **Programs.** The server starts ArmaLib's media decoder process, which reads and decodes what the server doesn't in
  Java, with FFmpeg's libraries where they are needed. No ffmpeg program is run, on the server or on a player's
  computer.
- **Web and YouTube files.** The server fetches a web video and a YouTube video's picture and sound itself, in Java,
  by range, with the usual certificate checks, and hands them to its media reader in the same process: it opens no port
  for them, and FFmpeg's libraries never connect to the internet. A player's link to a private address is refused.
  An operator's link is fetched at a private address when `allowPrivateNetworkHosts` is on, and an add-on library's
  own server that the server owner set up (a media server on your network, say) at whatever address it has.
- **Carried speakers.** The server keeps the state of every Portable Mini that isn't placed in the world in
  `<world>/soundstage/carried-speakers.json`: its track, position, queue, volume and the other receiver settings, and
  the player it belongs to. It is saved when the server stops and about every five minutes after a change. Delete the file to
  forget them all.

## Please read

**What gets played.** Soundstage plays what people give it. It doesn't host, supply or check any of
it, and we aren't responsible for what anyone plays through it. That's down to the person playing it
and the server that lets them.

**Streaming services.** Soundstage fetches audio and video from the services you leave enabled, over
your server's connection and under your server's address. Whether that's allowed depends on those
services' terms and on where you are, and that part is up to you. Services also block or rate-limit
servers that fetch a lot, which is what `maxPlayingReceivers` and the queue limits are there to help
with. YouTube in particular may start asking the server to sign in. Soundstage isn't affiliated with
or endorsed by any of these services.

**The media folder** is a folder of your own files that every player on the server can play. Only you
decide what goes in it, so only put files there that you're allowed to share with your players.

**Direct links and your network.** `enableHttp` lets players have your server fetch any public web
address they give it, and `allowPrivateNetworkHosts` lets operators reach machines on your own
network. Both are off unless you turn them on, and what they reach once you do is your responsibility. An add-on's
library reaches the server you set up in it (a media server on your network, say) even with `allowPrivateNetworkHosts`
off.

**FFmpeg's libraries** have their own licence. Soundstage doesn't include them: the server uses the system's, the codec
pack an operator agreed to, or the folder an operator named.

Soundstage comes with no warranty; see the licence.

## Troubleshooting and limits

**A display says "Right-click this display to set up video".** Your game has no video decoder for that picture.
Right-click the display, press **Decoders**, and set one up ("Setting up video on your computer").

**A video file is refused, or plays without its sound.** Its type or its sound needs FFmpeg's libraries, which the
server doesn't have. An operator can allow the codec pack's download on the server's **Video and audio decoders** page.
Or name a folder of FFmpeg's libraries on the `media.ffmpegFolder=` line of `config/armalib-media-server.aon` and
restart the server: the page shows that folder but can't change it.

**The server's log warns "pool segment made in …, not in /dev/shm".** The server runs in a container whose shared
memory is small (Docker's default is 64 MB). Video still plays: the server keeps the pictures it is working on in its
temp folder instead, and says so once. To keep them in memory, give the container more shared memory. Each film the
server is converting holds about 50 MB there at up to 1080 lines, about 200 MB in 4K, and twice as much in HDR. So
`--shm-size=256m` covers one film up to 1080 lines converted at a time, `512m` one 4K film, and `1g` one 4K HDR film;
a server converting several films at once needs room for each of them. On a hosting panel, ask your host to raise it.

**YouTube says to sign in to confirm you're not a bot.** YouTube is blocking the server's address.
An operator can run `/soundstage oauth vr`, and `/soundstage oauth` as well, in game or from the server console, and
sign in at the address each shows with a spare Google account. The first signs in the Android VR client, which needs no
cipher service; the second the TV client, which does when YouTube changes its player script. In singleplayer, and for
the host of a LAN world, the sign-in screen opens by itself.

**YouTube stops playing after it changes something.** YouTube changes often, and Soundstage can stop playing it until
an update. When every YouTube client is refused, the player script can't be read, or YouTube asks the server to sign
in, operators get one chat line with a link, once per server start, and the log gets one line. When YouTube asked the
server to sign in, the line says so first: sign the server in with `/soundstage oauth vr`, and check for the update
only if YouTube still refuses. Check https://armadeus.net/soundstage/ for the Soundstage
YouTube Update, a server-only mod that carries a newer YouTube library between releases. Private, removed,
age-limited and region-blocked videos don't show it. Which YouTube library runs is named in the log as the server
starts, on the line beginning "YouTube support", and on the row of that name in Server settings: Soundstage's own
copy, or a newer one from another mod such as the YouTube Update.

**Known limitations.**

- Subtitles that are pictures (the PGS and DVD subtitles on many Blu-ray rips) show only for films in the media folder
  and from Jellyfin or Emby libraries.
- Dolby Vision profile 5 films play with their colours off. Other Dolby Vision profiles are fine.
- Two players watching one screen can be a few milliseconds apart from each other. Each sees the
  picture in step with what they hear.
- A file with neither sound nor picture is refused. A video with no sound plays its picture on a silent
  soundtrack.

## Translating

Soundstage follows the game's language setting and shows English wherever a translation is missing. It ships in
English, Spanish (Spain and Mexico), German, French, Brazilian Portuguese, Russian, Simplified and Traditional Chinese,
Japanese, Korean, Italian, Polish, Ukrainian, Turkish, Dutch, Czech, Swedish, Vietnamese, Indonesian, Hungarian,
Norwegian (Bokmål), Romanian, Danish, Finnish and Greek. A regional variant the game offers reads its nearest language:
Argentine, Chilean, Ecuadorian, Uruguayan and Venezuelan Spanish read the Mexican file, Andalusian the Spanish one,
European Portuguese the Brazilian one, Canadian and Swiss French the French one, Austrian and Swiss German the German one,
Belgian Dutch the Dutch one and Hong Kong Chinese the Traditional Chinese one. Every language but English is a
machine-made first version, and corrections are very welcome.

- Each language has two files named by the game's language code (`es_es`, `pt_br`, `zh_tw`...):
  `src/main/resources/assets/soundstage/lang/<code>.json` for the game's own text and `src/armaweave/lang/<code>.json`
  for the mod's screens. The build joins them into one; a key may be in only one of the two. The `en_us.json` in each
  folder is the reference: every key comes from it.
- Keep each `%s` (or numbered `%1$s`, `%2$s`) and `%%` from the English text; numbered ones may change order to suit
  the sentence. Use the game's own words for its things, as the game's own translation does (blocks, sneaking,
  operators).
- A key you leave out shows in English, so a partial file is fine.
- Run `./gradlew checkTranslations` before sending: it fails on a file that isn't valid JSON, a key en_us.json
  doesn't have, or text whose `%s` don't match the English, and lists the keys still untranslated.
- Open a pull request on the public repository with your file.

## Building

You need JDK 25 to run Gradle; each Minecraft version compiles for its own Java (17, 21 or 25), which Gradle
finds or downloads.

```sh
./gradlew build
```

Each Minecraft version and loader is its own jar,
`versions/<version>-<loader>/build/libs/soundstage-<version>-<loader>-<mod version>.jar`.

Issues and pull requests are welcome.

## Licence

Apache 2.0 (see [LICENSE](LICENSE)). Put it in your modpack, fork it, change it however you like. Just
keep the [NOTICE](NOTICE) file with it so I get the credit.

The libraries Soundstage bundles are other people's work; [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)
lists them and their licences, and says where each licence text is: in the jar that carries the library, or in `licenses/`
for the few that no nested jar carries.
