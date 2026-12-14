# Soundstage

**Speakers, an A/V receiver and wall-sized screens for Minecraft.**

Hook up a few speakers, put something on, and the whole room hears it, from where the speakers actually are and in time with each other. Add a wall of screens and you've got a cinema.

![Speakers, the receiver and a glass subwoofer in a lamp-lit den](https://armadeus.net/soundstage/img/gallery/den.webp)

## Getting started

1. Craft an A/V Receiver, a couple of speakers and a Speaker Linker. JEI or EMI will show you the recipes.
2. Place the speakers where you want the sound to come from.
3. With the Speaker Linker, click the receiver, then each speaker.
4. Open the receiver, paste a link or a search like `ytsearch:your song`, and hit play.

To unlink a speaker, sneak and click it with the linker.

Just want music somewhere? The Party Box is a receiver and speaker in one block.

![The Party Box playing on a pier at night, with parrots dancing](https://armadeus.net/soundstage/img/gallery/party-box.webp)

## Speakers

There are twenty-two, from bookshelf speakers, towers, soundbars and ceiling speakers to subwoofers, studio and stage monitors, PA tops, line arrays, a folded horn subwoofer and the Party Box.

You can aim each one and turn it up or down on its own. Each carries as far as its real counterpart would outdoors, and a louder speaker carries farther. Give them channels and you can run anything from plain stereo to full 5.1 with a center, surrounds and a sub. However big the build gets, the speakers on a receiver play in step with each other, unless you give one a delay on purpose.

Cabinets can be any wood, concrete, terracotta or glass, and grilles come in every wool colour. Right-click a speaker with the block you want. In a glass cabinet you can watch the speaker working.

![Cabinets in different woods, concrete, terracotta and glass](https://armadeus.net/soundstage/img/gallery/cabinets.webp)

![A glass subwoofer showing its driver](https://armadeus.net/soundstage/img/gallery/glass-subwoofer.webp)

The cones move with the actual music, not a canned animation. The receiver's needles swing, its tubes glow, and parrots dance.

![A glass subwoofer playing a bass drop beside its receiver, slowed 32 times](https://armadeus.net/soundstage/img/gallery/bass-drop-32x.gif)

## What it plays

Paste a link, or search with a prefix:

- **YouTube:** a video or playlist link, or `ytsearch:` and what you're looking for, like `ytsearch:lofi beats`
- **YouTube Music:** `ytmsearch:` and a song
- **SoundCloud:** a link, or `scsearch:` and a search
- **Bandcamp:** a link
- **Vimeo:** a video link
- **Twitch:** a channel link, live
- **The server's media folder:** `media:` and a file name, or pick it in the receiver's Library
- **Radio:** Hive365, from the Stations tab in the receiver's Library
- **Direct links** to audio and video files, if the server has turned them on
- **Your own computer's audio**, with the optional Soundstage Share mod installed on both the server and your game, from the **Share your audio** button on the receiver screen. On Linux that's one button; on Windows you'll need a free virtual cable such as VB-CABLE. Only you can start it, and a microphone sign shows in the corner of your screen while it's being shared.

## Screens

Put Screen blocks side by side on a wall and they join into one display, up to 16 by 16 blocks. YouTube videos, Twitch streams and films play in sync with the sound, and films and YouTube videos can show subtitles, the picture kind on Blu-ray and DVD rips too: in your language, or whichever track you pick, each player choosing their own. Songs get a now-playing card instead, with the cover art, a live spectrum and the time.

Screens make good signs too: videos without sound play.

![A film with subtitles on a display](https://armadeus.net/soundstage/img/gallery/film-subtitles.webp)

*The Amazing Spider-Man 2, © 2014 Columbia Pictures.*

![The now-playing card on a display](https://armadeus.net/soundstage/img/gallery/now-playing-card.webp)

A screen you're not looking at isn't sent its picture, so a big wall costs less while you face the other way. Its sound carries on.

## Best with headphones

Every speaker plays from where it actually stands. Put on headphones and turn on **Directional Audio** (Options → Music & Sounds), and the left speaker is on your left and the surrounds are behind you.

## Other sound mods worth a look

- [Sound Physics Remastered](https://modrinth.com/mod/sound-physics-remastered) gives sounds the echo and muffling of the rooms around you. It's available for every version Soundstage runs on.
- [Sound Physics Perfected](https://modrinth.com/mod/sound-physics-perfected) takes a similar approach, for 1.20.1, 1.21.1 and Fabric up to 26.2.

I've tried both with Soundstage on 1.21.1 NeoForge, and the speakers stay in sync with either. If something sounds off, let me know.

## The receiver

Everything lives on the receiver's screen: what's playing, the queue, your displays, your speakers and their channels, and settings. Volume goes up to 200%, and the loudest moments are turned down rather than clipping. For films there's Levelling, which brings quiet dialogue up and keeps explosions down. Films and videos with more than one language, including YouTube's dubbed videos, can switch language on the Now playing page, and the receiver remembers your choice for what plays next. Lock it and nobody but you (and server operators) can touch your setup.

A Remote opens the receiver's screen from across the room. Sneak and use it on the receiver to link it; after that, using it in the same dimension within 96 blocks of the receiver or of any of its speakers, or anywhere you can hear it playing, opens that receiver's screen, as long as the receiver's area is still loaded. It matches the receiver's finish and lights up with it.

![The receiver with its valves glowing](https://armadeus.net/soundstage/img/gallery/receiver.webp)

![The receiver's screen](https://armadeus.net/soundstage/img/gallery/receiver-page.webp)

## Add-ons

Three optional mods add to Soundstage. Each needs Soundstage 1.1.0 or newer.

- **Soundstage Media Servers** puts your Jellyfin, Emby, Plex or Navidrome library in the receiver's Library. Server only.
- **Soundstage Visualizers** gives screens animated scenes while music plays. Players' games only.
- **Soundstage Share** plays your own computer's audio through a receiver. Server and players' games.

## Versions

- Minecraft 1.20.1 on Forge and Fabric
- Minecraft 1.21.1, 1.21.11, 26.1, 26.2 and 26.3 on NeoForge and Fabric
- Fabric needs Fabric API. Nothing else to install.
- Shader packs work (Iris, or Oculus on Forge), and so do Sodium and Embeddium. None of them are required.
- Windows on ARM computers (such as Snapdragon laptops) and servers on Alpine Linux get no sound.

Install it on the server and on every player's game.

## Running a server

The defaults are meant for servers with players you don't know. Players can't point your server at arbitrary web addresses or anything on your home network, and only 16 receivers can play at once. You can change all of it in `config/soundstage.aon`. Video only goes to players looking at a screen, and if the server can't keep up, the picture quality drops first so the sound keeps going.

Films play on screens with nothing installed on the server. Old file types such as AVI, FLV, WMV and MPG, and films with Dolby or DTS sound, need FFmpeg's libraries on the server: an operator may need to allow the codec pack's download, on the Video and audio decoders page under Server settings in the receiver's Settings, or name a folder of FFmpeg's libraries in the server's config file.

If YouTube starts blocking your server, an operator can run `/soundstage oauth vr` and sign in with a spare Google account.

## More detail

Every server setting and command, the files it uses, what the server connects to, setting up video, the add-on API,
translating and building from source are in [DEVELOPERS.md](https://github.com/NachtRaben/Soundstage/blob/main/DEVELOPERS.md).

## Good to know

Soundstage plays whatever people put into it. I don't host or check any of that, and streaming goes through your server's connection, so those sites' rules apply to you. Soundstage isn't made by or connected to any of them.

Soundstage sends nothing to me: no telemetry, no analytics, no update check. Your server only connects to the services and links you allow, and each player's game downloads cover art from wherever the service keeps it, fonts for the screens the first time they're needed, and Hive365's sound, votes and requests straight from the station. [DEVELOPERS.md](https://github.com/NachtRaben/Soundstage/blob/main/DEVELOPERS.md) lists everything it connects to, runs and stores.

Soundstage is Apache 2.0. Put it in your modpack, fork it, change it however you like. Just keep the NOTICE file with it so I get the credit.
