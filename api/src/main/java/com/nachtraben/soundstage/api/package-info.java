/**
 * Soundstage's add-on API: what another mod adds to Soundstage, and how it reaches receivers.
 *
 * <p>An add-on implements {@link SoundstageAddon}, names it in
 * {@code META-INF/services/com.nachtraben.soundstage.api.SoundstageAddon}, and registers its parts with the
 * {@link Registrar} it is handed: libraries in the receiver's Library tab, resolvers that turn their entries into
 * something to play, visualizers for displays, lines on the Server settings page, a page for sharing a player's own
 * sound, and the receiver part, {@code com.nachtraben.soundstage.api.receiver}. The API is nested in Soundstage; an
 * add-on compiles against it and never ships a copy. {@link SoundstageApi} says how it grows within a major version.
 *
 * <p>Each type says which thread calls it and how long it may take. Soundstage catches every exception an add-on's
 * code throws, logs it with the add-on's id, and treats it as no answer; none stops playback or a screen.
 *
 * <h2>Text</h2>
 * <ul>
 *   <li>Text an add-on gives to a player's game for its own screens (a library's tab title, a visualizer's title, the
 *       share button's words, the words of a page it shows with {@link ReceiverPage}) is shown translated when that
 *       game knows it as a language key, and otherwise as written. The add-on ships the keys in its own language
 *       files.</li>
 *   <li>Text made on the server (setting rows, browse entries, library statuses, refusal reasons, command replies,
 *       track titles) is shown as written. An add-on translates it itself, with the
 *       {@link Requester#language()} where one is given.</li>
 * </ul>
 *
 * <h2>The vector scene shader</h2>
 * A {@link VectorVisualizer} is drawn by a fragment shader the add-on ships at
 * {@code assets/<namespace>/shaders/core/<name>.fsh}, named by
 * {@link VisualizerFactory#shader()} as {@code <namespace>:<name>}. It is GLSL 330, run
 * once for each pixel of the card on every version of the game, with Soundstage's own vertex shader before it:
 * <ul>
 *   <li>{@code layout(location = 0) out vec4 fragColor;} is the card's pixel; write an opaque colour.</li>
 *   <li>{@code gl_FragCoord.xy} is that pixel, counted from the card's top left corner, as
 *       {@link CardDecor} counts.</li>
 *   <li>{@code in vec2 texCoord;} runs from 0 to 1 across the card, for a shader that wants it.</li>
 *   <li>Three samplers, each read with {@code texelFetch} (nearest, clamped to the edge):
 *     <ul>
 *       <li>{@code uniform sampler2D Data;} the data picture the steps wrote with
 *           {@link VectorTarget#data}, RGBA with 8 bits each, its first row at
 *           {@code y = 0}; it keeps what was written until its size changes, when it starts clear;</li>
 *       <li>{@code uniform sampler2D Background;} the card's background picture for the track, at its own size, which
 *           the shader scales to the card itself;</li>
 *       <li>{@code uniform sampler2D Params;} the values the step set with
 *           {@link VectorTarget#param}, 64 texels wide and 4 high: value {@code i} is
 *           at {@code ivec2(i & 63, i >> 6)}, its high byte in red and its low byte in green.</li>
 *     </ul>
 *   </li>
 * </ul>
 * Every value is the scene's own: Soundstage reads none of them and sets none, so the shader and its steps agree on
 * their layout. A value is read back as {@code int(t.r * 255.0 + 0.5) * 256 + int(t.g * 255.0 + 0.5)}. A shader that
 * fails to compile leaves its scenes out, with one log line naming it.
 */
package com.nachtraben.soundstage.api;
