# Changelog

Newest first.

## 1.1.1

### Before you update

- Sharing your computer's audio is now a separate, optional mod, Soundstage Share, needed on both the server and the game.
- Speakers no longer have a Range setting: Gain now sets both how loud a speaker plays and how far it carries.
- Still pictures and slideshows can no longer be shown on displays; they will come back in another form. Videos without sound still play.

### Sound

- A new sound model: every speaker carries about as far as the real thing would outdoors, from a home speaker across a village to a stage rig across the countryside. Bass, voices and cymbals each fade at their own pace, so music thins out gradually instead of cutting off.
- Sound carries farther at night and less far in rain, and is quieter behind a speaker than in front of it.
- Where a speaker stands matters: walls and corners add bass, and a block right in front muffles it.
- Speakers playing together carry farther, like a real bass stack.
- Above 100% volume, quiet music gets louder and carries farther. Each player sets their own loudness with the game's Jukebox/Note Blocks slider.
- Small speakers give up their deepest notes when turned up, as real ones do; for more bass, add subwoofers. When everything is too loud at once, the game turns down for a moment instead of distorting.
- Big setups play the speakers you hear best, fade them smoothly as you walk, and can play about twice as many speakers at once.
- Speakers play wherever their receiver is loaded, and are in step from the first moment.
- Stopping a receiver or a share, or leaving a world, silences the speakers at once. Music a share interrupted carries on afterwards.
- A new Sound level meter shows how loud the music is where you stand. Turn it on under Notices & privacy in a receiver's Settings.

### Speakers

- Seventeen new speakers: Compact, Slim, Stage, Cardioid and Folded Horn Subwoofers, a 15-Inch PA Top, a Floorstanding Tower, a Sealed Bookshelf speaker, a Soundbar, Studio and Stage Monitors, an In-Ceiling Speaker, a PA Paging Horn, a Line Array Section, a Heritage Monitor, a Garden Bollard Speaker and a Portable Mini. Hover over one in your inventory to see what it is for.
- Speakers go on floors, walls and ceilings, and stands and mounts lift them up. Line Array Sections stack into curved hangs, Soundbars join up and dock under a TV, and the Portable Mini plays while you carry it.
- The speakers were retuned, and the Party Box cuts the deepest bass.
- Speakers fade into fog and water like other blocks, are easier to click, and cost nothing when out of sight.
- Speakers keep their settings when copied or picked up, and keep their links when moved with Carry On or Mekanism's cardboard box. Water and lava no longer wash them away.
- The receiver's tubes warm up while it plays and cool when it stops, its needles move like a real VU meter's, and its signal light shows whether sound is arriving.
- Parrots, allays and sculk no longer react to a speaker turned down to nothing.

### Screens and video

- A new video player: most films, YouTube, Twitch and web videos play with nothing installed, HDR and surround included.
- If your computer can't play a film, the server sends a version it can. If your computer or connection can't keep up, only your picture pauses and the sound plays on.
- Skipping shows the new spot straight away, a loading animation shows while a video starts, and picture and sound stay together.
- Screens are sharper, thinner, and keep their picture after a trip through a portal.
- A screen plays video while you are near it and looking at it, and otherwise shows what's playing, which saves the server and your computer work.
- Blu-ray and DVD subtitles show, and each player picks and styles their own subtitles, in their own language by default.

### The receiver

- New screens for the receiver, party box, speakers, displays and subtitles, on every version of the game, with a pop-out window.
- The queue shows each track's artist and length, adds to the end, next or now, and Clear all, removing a track or Stop can be undone.
- Keyboard shortcuts: Space plays or pauses, Left and Right skip 10 seconds, / jumps to the add bar, Esc closes the top window.
- One Settings with a search box that finds any setting.
- The Speakers tab shows your speakers on a map; pick one or several to change them together.
- The Remote and the receiver's screen reach farther: within 96 blocks of the receiver or its speakers, and farther while you can hear it.
- A locked receiver also locks its far speakers and screens.
- Soundstage speaks 24 more languages, each player in their own. These first translations are machine-made, and corrections are welcome.

### Hive365

- Hive365, an internet radio station, is built in: one click away in the Library, and it plays even where other web links aren't allowed.
- It plays over the queue, and the queue picks up again when you stop or skip it.
- Displays show the Hive365 TV app, where you can vote and send requests and shoutouts to the DJ.

### Server owners

- Operators change Soundstage's settings in game, under Server settings in a receiver's Settings, and see Stats there. `/soundstage reload` applies an edited settings file without a restart.
- `/soundstage tuning` changes how sound behaves while the server runs.
- `reachCap` limits how far any speaker is heard, 1,000 blocks by default.
- Optional limits on how much video each player receives and the whole server sends, off by default. Sound is never held back.
- Permission nodes `soundstage.receiver.add`, `.control`, `.lock` and `.link`. Everyone keeps today's access until you change them.
- Speakers and screens not linked to a receiver follow build protection, such as spawn protection and claims.
- With a Hive365 key, set `hive365Key` and `serverName` under `stations` to send your players' votes under your server's name.
- Each game version works with any NeoForge build for it. Fabric needs Fabric Loader 0.19 or newer.
- The server stops making video nobody has watched for five minutes, and a modified game can't slow the server or flood other players.
- Add-ons can now extend Soundstage. The first three are Share, Visualizers and Media Servers.
- If YouTube asks the server to sign in, run `/soundstage oauth vr` or use the Android VR row on Server settings; it plays the full picture with nothing else to set up.
- When YouTube changes on its side and videos stop playing, operators are told in chat to check https://armadeus.net/soundstage/ for the Soundstage YouTube Update, a quick fix between releases. The server log and Server settings show which YouTube support is running.

### Fixes

- Ogg files repeat properly, SoundCloud plays again, and shuffle with repeat plays every song once before any comes round again.
- A receiver whose sound stops on a rare error starts again by itself.
- Skip or Play at the end of a track no longer drops or doubles a track.
- Speakers linked while music plays stay in step with the others.
- On 1.21.11 and newer, speaker parts are lit the right way up, and glass-cased speakers no longer show thin gaps.
- Fixed a crash on 1.21.1 with Sodium, and flickering on glass receivers.
- A display's or speaker's menu closes when its block is broken or you change worlds.
- Stopping the server mid-song and starting it again resumes where the song was.
- The bars on a display and on the receiver's screen show the same moment of the music.

## 1.0.1

- Server owners updating from 1.0.0: your config keeps 1.0.0's lower video quality limit. To get the new, sharper default, delete the `maxVideoHeight` line from `config/soundstage.aon`.
- Added the Remote: open your A/V receiver's screen from up to 96 blocks away in the same dimension. Craft it from a stone button, redstone and a copper ingot, then sneak and use it on the receiver to link it. It matches the receiver's finish, lights up with it, and respects the receiver's lock. Put it alone in a crafting grid to unlink it.
- Films and videos that have more than one language, including YouTube's dubbed videos, can switch language from the receiver's Playing tab. The receiver remembers your choice for what plays next. Director's commentary and audio description can be picked too.
- Displays can show pictures (PNG or JPEG) from the media folder, or from a web link on servers that allow direct links, and videos without sound now play too, for signs and promotional videos. A picture alone in the queue stays up until it's skipped; with something queued after it, it moves on after 10 seconds, so a looping queue of pictures makes a slideshow. Pictures and videos without sound need ffmpeg on the server. Server owners can change the time with `imageDisplaySeconds`.
- Video is sharper: the bigger the display, the sharper the picture, up to full HD. Sharper video uses more of each watching player's internet connection, which is worth knowing if you host from home.
- Servers now show video on as many receivers as they can handle, instead of a fixed four. A receiver waiting its turn plays the sound and shows what's playing until its picture can start. Server owners can set a fixed limit with `maxPicturesEncoding`.
- If the server can't keep up with a video, it lowers the picture quality first, so the sound keeps playing. If that's still too much, the sound plays on and the screen shows what's playing instead.
- Players who aren't looking at a display no longer download its video, and turning to the screen still shows the picture straight away.
- Linking a display while a video plays now shows the picture within a second or two, instead of waiting for the next track.
- Receivers with no display linked no longer prepare video, so they cost the server only the sound.
- Video plays more smoothly on slower computers, and skips frames to stay in sync with the sound instead of falling behind. It also eases off if playing it would slow your game down.
- Twitch streams broadcast at a demanding quality now play smoothly on displays, and some Twitch streams that showed no picture now do.
- On servers that allow direct links, more video files play: some files whose sound couldn't be read before now play with sound and picture.
- Large displays no longer shimmer when seen from a distance.
- Fixed films starting on the director's commentary when it's listed first.
- Fixed screens at the edge of your view sometimes showing the now-playing card instead of their part of the video.
- Fixed a speaker picked with the middle mouse button showing its grille in your hand and inventory when it had been removed.
- Fixed speakers, subwoofers, party boxes and receivers being invisible on Minecraft 26.2 and 26.3 when held by another player, dropped on the ground or placed in an item frame.
- Fixed a way a modified client could make the server work hard by switching subtitles over and over.

## 1.0.0

The first release of Soundstage!

- Build a real sound system: speakers, satellites, a center speaker, a subwoofer and the Party Box, all driven by an A/V receiver. Start with a stereo pair or go all the way to 5.1 surround.
- Every speaker linked to a receiver plays in sync with the others.
- Play music and videos from YouTube, SoundCloud, Bandcamp, Vimeo and Twitch, or from your server's media folder, with a queue, loop and shuffle.
- Put screens side by side to build a display up to 16 by 16 blocks. Videos, streams and films play on it in time with the sound.
- Films and videos can show subtitles. Pick a track or turn them off from the display's menu or the receiver's Displays tab, and each track remembers your choice. They start off unless the film marks a default track or has one in the language of whoever last used the receiver, and YouTube's auto-generated captions only show if you pick them.
- Turn the receiver up to 200% without it distorting, switch on Levelling to even out quiet dialogue and loud scenes in films, and lock it so only you (and server operators) can change it.
- Share your computer's audio with everyone near a receiver.
- Works with shader packs (Iris, or Oculus on Forge) and Sodium: speaker cones still move, screens keep their true colours, and the receiver's tubes glow.
- Available for Minecraft 1.20.1 (Forge and Fabric) and for 1.21.1, 1.21.11, 26.1, 26.2 and 26.3 (NeoForge and Fabric). On Fabric you'll also need Fabric API; nothing else is required.
- NeoForge for 26.3 is still in beta, so the 26.3 NeoForge version is built for its latest beta.
- On 1.21.1, Minecraft's Directional Audio setting now actually works. Without this fix, headphones always got directional audio, even with the setting off. This affects every sound in the game.
- Fixes a Sodium issue where a block placed while a shader pack was reloading, or while its area was still loading, could stay invisible. This helps every block, not just Soundstage's.
