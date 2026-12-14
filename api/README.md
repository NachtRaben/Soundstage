# Soundstage add-on API

The API other mods use to extend Soundstage: libraries in a receiver's Library tab, resolvers that turn their entries
into something to play, visualizers for displays, lines on the Server settings page, a page for sharing a player's own
sound, and the receiver part, which finds, controls and listens to every receiver on a server.

It is plain Java 17 with no Minecraft or loader types, and the same jar serves every Minecraft version and loader
Soundstage supports. Soundstage carries it; an add-on compiles against it and never ships a copy. The Javadoc is the
contract: each type says which thread calls it, how long it may take, what null means and the units of its numbers.

## Getting started

```kotlin
repositories {
    maven("https://repo.armadeus.dev/releases")
}

dependencies {
    compileOnly("com.nachtraben.soundstage:soundstage-api:1.1.0")
}
```

An add-on is a mod of its own that:

- depends on `soundstage` in its loader metadata (`neoforge.mods.toml`, `mods.toml` or `fabric.mod.json`);
- implements `SoundstageAddon` and names that class in
  `META-INF/services/com.nachtraben.soundstage.api.SoundstageAddon`;
- returns an `id()` of 1 to 32 of `a-z`, `0-9` and `_`, and a `minimumApi()` naming the oldest API version it needs.
  An older Soundstage then refuses it with one log line instead of failing at a call.

Soundstage calls `register` once for each side. `Side.SERVER` comes on every game that may host a world, a player's
game included, before any world opens: work that writes files or starts threads waits for
`ReceiverListener.serverStarted` and stops at `serverStopping`. `Side.CLIENT` comes only on a player's game, for
screens and visualizers.

Most calls into an add-on come on the server thread or the game's render thread, and must answer at once from what
the add-on already knows: gates, mutes, a library's tab questions, artwork headers. Work that fetches goes on the
add-on's own threads, behind the `CompletableFuture` the method returns. An exception from an add-on is caught and
logged, and counts as no answer.

`src/example/java/com/example/jukebox/JukeboxAddon.java` is a small add-on that uses a resolver, a start gate, a
listener that keeps a count in the world's save, and a `/soundstage jukebox` command that adds a link to a receiver.

## How the API grows

- Within 1.x nothing is removed and nothing changes its meaning. A member to retire is deprecated and stays until 2.0.
- From 1.2.0, every member added says `@since` the version that added it. An add-on that uses one names that version
  in `minimumApi()`.
- An interface an add-on implements gains only default methods.
- Soundstage implements these interfaces, and they may gain methods of any kind: an add-on calls them and never
  implements them, not even in its tests. `Registrar`, `LiveAudio`, `LiveShare`, `VectorTarget`, `ReceiverPage`,
  `ReceiverPage.Shown`, `Receiver`, `Receivers`, `Selection`, `Broadcast` and `CommandContext`.
- Soundstage makes these values, and they may gain parts, keeping their old constructor: an add-on reads them and makes
  one only in its own tests. `BrowseRequest`, `ShapedRequest`, `Requester`, `VisualizerInput`, `LiveStart`, `Track`,
  `QueuedTrack`, `StartRequest` and `ActionRequest`.
- A value an add-on makes with optional parts (`Entry`, `Resolved`, `AudioOption`, `ExternalSubtitle`,
  `PictureSubtitle`, `SettingRow`) is made through its builder or factories, so a part added later has a default.
- An enum may gain constants.
