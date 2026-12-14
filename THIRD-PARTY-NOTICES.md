# Third-party notices

Soundstage's jar carries the libraries below. There is one jar for each loader, NeoForge, Forge (Minecraft
1.20.1) and Fabric, and they carry the same libraries, but for MixinExtras, which only the Forge jar carries.
Its own classes are at the top level; each library is a separate jar nested unmodified, under
`META-INF/jarjar/` in the NeoForge and Forge jars and `META-INF/jars/` in the Fabric one,
which the loader loads as its own, so a library several mods carry is loaded once. The nested jars are listed by their Maven coordinates, which are
also how the loader tells them apart. Because these libraries are redistributed with this mod, their
licence terms apply and are reproduced here and inside the jars themselves.

Soundstage itself is under the Apache License 2.0 (see `LICENSE` and `NOTICE`, which the jar carries as
`META-INF/LICENSE` and `META-INF/NOTICE`). Each bundled library's licence text sits in the jar that carries it, and
"Where the licence texts are" below says where. The few texts that no nested jar carries are in `licenses/`, and are
shipped in the jar alongside this file under `META-INF/soundstage/licenses/`.

## Nested jars

| Nested jar | What it is | Licence material inside it |
|---|---|---|
| `dev.armadeus:armalib-audio-1.20.1-forge`, `dev.armadeus:armalib-audio-1.20.1-fabric`, `dev.armadeus:armalib-audio-1.21.1-neoforge`, `dev.armadeus:armalib-audio-1.21.1-fabric`, `dev.armadeus:armalib-audio-1.21.11-neoforge`, `dev.armadeus:armalib-audio-1.21.11-fabric`, `dev.armadeus:armalib-audio-26.1-neoforge`, `dev.armadeus:armalib-audio-26.1-fabric`, `dev.armadeus:armalib-audio-26.2-neoforge`, `dev.armadeus:armalib-audio-26.2-fabric`, `dev.armadeus:armalib-audio-26.3-neoforge`, `dev.armadeus:armalib-audio-26.3-fabric` (the node's own) | ArmaLib's audio mod: the sound instance Soundstage's speakers stream through; nests `dev.armadeus:armalib-lavaplayer`, ArmaLib's wrap of LavaPlayer and its dependencies, the first table below, and `dev.armadeus:armalib-core` and ArmaWeave's `dev.armadeus.armaweave:armaweave-core` | Apache-2.0 (ArmaLib's own licence); carries `META-INF/LICENSE`. The LavaPlayer wrap inside it has one directory per wrapped library under `META-INF/armalib/licenses/`, listed in its `INDEX.txt` |
| `dev.armadeus:armalib-lavaplayer-youtube` | ArmaLib's wrap of youtube-source and nanojson, the second table below | the same, under `META-INF/armalib/licenses/` |
| `dev.armadeus:armalib-config-1.20.1-forge`, `dev.armadeus:armalib-config-1.20.1-fabric`, `dev.armadeus:armalib-config-1.21.1-neoforge`, `dev.armadeus:armalib-config-1.21.1-fabric`, `dev.armadeus:armalib-config-1.21.11-neoforge`, `dev.armadeus:armalib-config-1.21.11-fabric`, `dev.armadeus:armalib-config-26.1-neoforge`, `dev.armadeus:armalib-config-26.1-fabric`, `dev.armadeus:armalib-config-26.2-neoforge`, `dev.armadeus:armalib-config-26.2-fabric`, `dev.armadeus:armalib-config-26.3-neoforge`, `dev.armadeus:armalib-config-26.3-fabric` (the node's own) | ArmaLib's settings mod (Soundstage's settings files and their sync), itself nesting the jars in the table below | Apache-2.0 (ArmaLib's own licence); carries `META-INF/LICENSE` |
| `dev.armadeus:armalib-media-1.20.1-forge`, `dev.armadeus:armalib-media-1.20.1-fabric`, `dev.armadeus:armalib-media-1.21.1-neoforge`, `dev.armadeus:armalib-media-1.21.1-fabric`, `dev.armadeus:armalib-media-1.21.11-neoforge`, `dev.armadeus:armalib-media-1.21.11-fabric`, `dev.armadeus:armalib-media-26.1-neoforge`, `dev.armadeus:armalib-media-26.1-fabric`, `dev.armadeus:armalib-media-26.2-neoforge`, `dev.armadeus:armalib-media-26.2-fabric`, `dev.armadeus:armalib-media-26.3-neoforge`, `dev.armadeus:armalib-media-26.3-fabric` (the node's own) | ArmaLib's media mod: it reads the films a server plays and decodes the pictures a player's displays show; nests ArmaWeave's media module (below) and the same config, platform and screen toolkit jars the config jar carries | Apache-2.0 (ArmaLib's own licence); carries `META-INF/LICENSE` |
| `io.github.llamalad7:mixinextras-forge` (the Forge jar only) | MixinExtras 0.5.5, unmodified: Fabric Loader and NeoForge ship it, Forge 1.20.1 does not, and Soundstage's mixins use it; it nests its common part, `com.github.LlamaLad7:MixinExtras`, as published | MIT; the jar carries the text as `LICENSE_MixinExtras` |

### Inside `dev.armadeus:armalib-config-<node>` and `dev.armadeus:armalib-media-<node>`

Each is part of ArmaLib or ArmaWeave, nested as published for the same loader, and is Apache-2.0. A jar that two parts
carry is the same file in both, and the loader loads it once.

| Nested jar | What it is |
|---|---|
| `dev.armadeus:armalib-ui-<node>` | ArmaLib's screen toolkit, which Soundstage's screens are drawn with; nests the platform and render jars and ArmaWeave's `dev.armadeus.armaweave:armaweave-core` and `dev.armadeus.armaweave:armaweave-opengl`, the page layout engine and its OpenGL renderer for a screen's own window, each carrying `META-INF/LICENSE` and `META-INF/NOTICE` |
| `dev.armadeus:armalib-render-<node>` (inside the screen toolkit) | ArmaLib's render mod: the retained meshes Soundstage's cabinets are drawn from and the registration of its shaders and render pipelines; nests the platform jar |
| `dev.armadeus:armalib-platform-<node>` | ArmaLib's loader layer, which Soundstage's registries, networking and events use directly; nests the core jar |
| `dev.armadeus:armalib-core` | ArmaLib's loader-independent classes, the `Setting`/`ConfigSpec` model among them |
| `dev.armadeus:armalib-net` | ArmaLib's network part, which the mod's own downloads and fetches go through; nests nothing (ArmaWeave's network module is nested beside it, in the screen toolkit) |
| `dev.armadeus.armaweave:armaweave-net` (inside the screen toolkit, beside the network part) | ArmaWeave's network client; it carries `META-INF/LICENSE` and `META-INF/NOTICE`, and the licence texts of the third-party code it includes under `META-INF/license/` and `armaweave/licenses/` |
| `io.netty:netty-codec-http2` on every node, and `io.netty:netty-codec-http` on 1.20.1 and 1.21.1 (in the screen toolkit) | Netty's HTTP/2 and HTTP/1 codecs, at the exact Netty version of the game's own (4.1.82 to 4.2.16), unmodified; the game supplies the rest of Netty. Apache-2.0 | Netty's NOTICE is `licenses/NOTICE-netty.txt`; the jars carry no licence files of their own |
| `dev.armadeus:aon` (in the config jar) | AON (0.0.7), the configuration file format library, which the settings files are written in; carries `META-INF/LICENSE` |
| `dev.armadeus.armaweave:armaweave-media`, `dev.armadeus.armaweave:armaweave-media-ffmpeg` (in the media jar) | ArmaWeave's media module, which reads films and decodes pictures, and its link to the optional codec pack. Its native libraries for five platforms carry their own licence texts inside the jar, under `armaweave/media/natives/licenses/`: dav1d, libvpx (with its `PATENTS` file), Opus, Ogg, Vorbis, FLAC, minimp3, and the FFmpeg, NVIDIA codec and OpenH264 headers; OpenH264's binary licence is under `armaweave/media/licenses/` |

ArmaLib's wraps and parts are built and published by ArmaLib (https://repo.armadeus.dev), Soundstage's
companion library, licensed under the Apache License 2.0; it carries no `NOTICE` file. AON
(https://repo.armadeus.dev), nested here through ArmaLib's config part, and ArmaWeave, nested through its screen
toolkit and media parts, are likewise Apache License 2.0. Inside a wrap,
LavaPlayer's and youtube-source's own packages keep their names; the dependencies that would clash
with the game's or another mod's copies are relocated under `dev.armadeus.armalib.lavaplayer.shadow`
(and nanojson under `dev.armadeus.armalib.lavaplayer_youtube.shadow`). Rhino's service descriptor is
carried with its relocated names, and LavaPlayer's JNI declaration packages keep their original names,
because the native connector's exported symbols are compiled from them.

### Inside `dev.armadeus:armalib-lavaplayer` (nested in `dev.armadeus:armalib-audio-<node>`)

| Library | Version | Licence | Upstream |
|---|---|---|---|
| LavaPlayer / lava-common | `dev.arbjerg:lavaplayer:2.2.7`, `dev.arbjerg:lava-common:2.2.7` | Apache-2.0 | https://github.com/lavalink-devs/lavaplayer |
| LavaPlayer native bundle | `dev.arbjerg:lavaplayer-natives:2.2.7` (`connector`, `libmpg123-0`); Soundstage's own Opus codec uses `connector` too | `connector` is built from libsamplerate 0.1.9 (BSD-2-Clause), FDK-AAC 2.0.0 (Fraunhofer license), libvorbis 1.3.6 and libogg 1.3.3 (BSD-style), and Opus 1.3 (BSD-style); mpg123 1.25.10 (LGPL-2.1) is linked into `connector` on Unix and shipped as `libmpg123-0.dll` on Windows | https://github.com/lavalink-devs/lavaplayer/tree/2.2.7/natives |
| Apache HttpClient | `org.apache.httpcomponents:httpclient:4.5.14` | Apache-2.0 | https://hc.apache.org/ |
| Apache HttpCore | `org.apache.httpcomponents:httpcore:4.4.16` | Apache-2.0 | https://hc.apache.org/ |
| Apache Commons Logging | `commons-logging:commons-logging:1.2` | Apache-2.0 | https://commons.apache.org/proper/commons-logging/ |
| Apache Commons Codec | `commons-codec:commons-codec:1.11` | Apache-2.0 | https://commons.apache.org/proper/commons-codec/ |
| Jackson (databind, core, annotations) | `com.fasterxml.jackson.core:jackson-databind:2.23.1`, `jackson-core:2.23.1`, `jackson-annotations:2.23` | Apache-2.0 | https://github.com/FasterXML/jackson |
| Rhino and Rhino engine | `org.mozilla:rhino:1.9.3`, `rhino-engine:1.9.3` | MPL-2.0; the V8 portions keep their BSD notice and the number formatting its MIT notice | https://github.com/mozilla/rhino |
| jsoup | `org.jsoup:jsoup:1.24.1` | MIT — Copyright (c) 2009–2026 Jonathan Hedley | https://jsoup.org/ |
| JSON-java | `org.json:json:20261213` | Public domain | https://github.com/stleary/JSON-java |
| iharder Base64 | `net.iharder:base64:2.3.9` | Public domain — Robert Harder | https://github.com/omalley/base64 |

### Inside `dev.armadeus:armalib-lavaplayer-youtube`

| Library | Version | Licence | Upstream |
|---|---|---|---|
| youtube-source (`v2`, `common`) | `dev.lavalink.youtube:v2:7e11ffa8e378047f92cf6f61306be769d3bddb80-SNAPSHOT`, `common:7e11ffa8e378047f92cf6f61306be769d3bddb80-SNAPSHOT` | MIT — Copyright (c) 2024 devoxin | https://github.com/lavalink-devs/youtube-source |
| nanojson | `com.grack:nanojson:1.7` | Apache-2.0 | https://github.com/mmastrac/nanojson |

### Plain nested jars, and what this jar itself carries

| Library | Version | Licence | Upstream |
|---|---|---|---|
| Lucide icons (`assets/soundstage/ui/hive365/icons/*.svg`, except `hive-bee.svg`, and `assets/soundstage/ui/icons/pencil.svg`, in this jar) | as drawn by the Hive365 apps | ISC — Copyright Lucide Icons and Contributors; icons from Feather under MIT — Copyright 2013-present Cole Bemis; `licenses/ISC-lucide.txt` | https://github.com/lucide-icons/lucide |

### FFmpeg

Soundstage nests no FFmpeg code, runs no FFmpeg program and downloads nothing from FFmpeg itself. Where a server or
a player's game uses FFmpeg's libraries, they are the system's, a folder an operator sets, or the codec pack ArmaLib's
media part downloads after someone agrees to its terms; the pack's own notices are installed beside it. An FFmpeg that
an earlier Soundstage downloaded into `soundstage-natives` is taken over as that pack, checked against the same pinned
hashes, and is not used from that folder any more.

### Optional downloads on a player's game

Nothing a player's game decodes with is downloaded unless the player agrees. ArmaLib's media page offers two packs:
the full codec pack (FFmpeg's libraries, from Maven Central) and Cisco's OpenH264. Neither is in Soundstage's jar.
Each comes with its own licence and notices, which the page shows and links before the player agrees, and it is kept
in the game's folder by ArmaLib.

### Relocation is a modification

ArmaLib's wraps rewrite the package names of the relocated libraries inside their class files. No
library source code is otherwise modified. The relocation rules are recorded in ArmaLib's build
(`lavaplayer/` and `lavaplayer-youtube/`).

### Where the licence texts are

The same layout holds in every jar, whichever loader and Minecraft version it is for.

| Component | Where its licence text is |
|---|---|
| Soundstage | `META-INF/LICENSE` and `META-INF/NOTICE`, at the top of the jar |
| LavaPlayer and its libraries: HttpClient, HttpCore, Commons Logging, Commons Codec, Jackson, Rhino, jsoup, JSON-java, Base64 | `META-INF/armalib/licenses/<group>_<artifact>/` inside `dev.armadeus:armalib-lavaplayer`, with each library's own notice files and an `INDEX.txt` |
| LavaPlayer's native bundle: libsamplerate, Ogg, Opus, Vorbis, mpg123 (LGPL-2.1) and FDK-AAC | `META-INF/armalib/licenses/dev.arbjerg_lavaplayer-natives/` inside `dev.armadeus:armalib-lavaplayer`; the pinned build's source paths are `natives/samplerate`, `natives/fdk-aac`, `natives/vorbis` and `natives/connector` in https://github.com/lavalink-devs/lavaplayer/tree/2.2.7, which records the source versions and download origins |
| youtube-source and nanojson | `META-INF/armalib/licenses/<group>_<artifact>/` inside `dev.armadeus:armalib-lavaplayer-youtube` |
| MixinExtras (the Forge jar only) | `LICENSE_MixinExtras` inside `io.github.llamalad7:mixinextras-forge` |
| ArmaLib, AON and ArmaWeave parts | `META-INF/LICENSE`, and `META-INF/NOTICE` where there is one, inside each part; third-party code an ArmaWeave part includes has its texts under that part's `armaweave/` folders (the table above) |
| Netty's HTTP codecs | `licenses/NOTICE-netty.txt` here; the Netty jars carry no licence files, and the Apache License 2.0 is `META-INF/LICENSE` |
| Lucide icons | `licenses/ISC-lucide.txt` here |

## Not bundled

These are external runtime or compile-time dependencies and are not present in the Soundstage jar.
They are listed so the resolved dependency set is clear.

| Library | Why it is not bundled |
|---|---|
| NeoForge, Minecraft; on Fabric, Fabric Loader and Fabric API | Provided by the environment the mod runs in; a Fabric player installs Fabric API, as for every Fabric mod. |
| SLF4J, Commons IO | Shipped by both client and server; left out of every nested jar and not relocated, so references resolve to the game's copies. |
| FFmpeg's libraries and the codec pack | The system's, a folder an operator sets, or a download ArmaLib's media part makes only after someone agrees to its terms (above). |
