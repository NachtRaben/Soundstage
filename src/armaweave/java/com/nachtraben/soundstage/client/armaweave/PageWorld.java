package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.block.IAudioReceiver;
import com.nachtraben.soundstage.block.PartyBoxBlockEntity;
import com.nachtraben.soundstage.block.ScreenBlockEntity;
import com.nachtraben.soundstage.block.SpeakerEndpoint;
import com.nachtraben.soundstage.block.speaker.SpeakerMount;
import com.nachtraben.soundstage.client.audio.ClientAudioReceiver;
import com.nachtraben.soundstage.client.video.ClientDisplayInfo;
import com.nachtraben.soundstage.core.ChannelMode;
import com.nachtraben.soundstage.core.video.CaptionStyle;
import com.nachtraben.soundstage.core.video.DecodeMetrics;
import com.nachtraben.soundstage.hive365.armaweave.StationSettingsModel;
import com.nachtraben.soundstage.core.video.backend.ReceiverStats;
import com.nachtraben.soundstage.core.video.backend.ServerVideoStats;
import dev.armadeus.armaweave.widgets.SettingsPanel;

import java.util.List;
import java.util.Set;
import java.util.UUID;

// What the pages need of the game, handed to each model, so a model can be built and tested without one.
public interface PageWorld {
    // A display as the pages show it: its anchor, size in blocks, the way it faces and its anchor's fit.
    record Display(PagePos anchor, int width, int height, String facing, boolean fill) {
    }

    // A row a page offers: what choosing it sets, and its words. Labels may repeat, so a page sends the key.
    record Choice(String key, String label) {
        // Adds a row unless its key is offered already; a label already shown gets its count, so each row reads apart.
        static void add(List<Choice> rows, String key, String label) {
            int same = 0;
            for (Choice row : rows) {
                if (row.key.equals(key)) return;
                if (row.label.equals(label) || counted(row.label, label)) same++;
            }
            rows.add(new Choice(key, same == 0 ? label : label + " (" + (same + 1) + ")"));
        }

        private static boolean counted(String shown, String label) {
            int open = label.length() + 2;
            if (!shown.startsWith(label + " (") || !shown.endsWith(")") || shown.length() <= open + 1) return false;
            for (int i = open; i < shown.length() - 1; i++) if (!Character.isDigit(shown.charAt(i))) return false;
            return true;
        }
    }

    // A caption painted as the displays paint theirs, in units of the game's font line; null while it has none.
    record Caption(String src, float lines, float widthUnits, float heightUnits, float footUnits) {
    }

    String text(String key, Object... args);

    // Where the pages' text comes from: made anew when the game's language changes or its resources reload.
    Object language();

    boolean hasText(String key);

    // A line the server sent in its encoded form, in this player's language.
    String decoded(String encoded);

    void send(Object packet);

    void serverSetting(String id, Object value);

    void serverSettingAction(String id, String action);

    // The server's last answer to this player's settings, open or not; compared by identity to see a newer one.
    Object serverSettingsState();

    // Why the server refused the last change to this line, in the player's words; empty when it did not.
    String serverSettingRefusal(String id);

    boolean acceptsSignIn(String address);

    void signInClicked();

    void copy(String text);

    String clipboard();

    boolean localServer();

    void closeScreen();

    void execute(Runnable task);

    // The dimension the player is in now, compared only for equality; null outside a world.
    Object dimension();

    // The same dimension by the name the server gives it, sent with a view's ask and end; empty outside a world.
    String dimensionId();

    IAudioReceiver receiver(PagePos pos);

    PagePos aimedReceiver();

    PartyBoxBlockEntity partyBox(PagePos pos);

    // The server's settings, one subscription shared by every page that holds them; null for a non-operator.
    SettingsPanel holdServerSettings(ServerSettingsPage.Holder holder);

    void releaseServerSettings(ServerSettingsPage.Holder holder);

    // The featured stations' name sheet for this player, closing through host; null with no player.
    StationSettingsModel stationNameSheet(PageHost host);

    SpeakerEndpoint speaker(PagePos pos);

    ScreenBlockEntity screen(PagePos pos);

    PagePos posOf(Object blockEntity);

    PagePos receiverOf(SpeakerEndpoint speaker);

    PagePos receiverOf(ScreenBlockEntity screen);

    boolean isPartyBox(Object blockEntity);

    default String receiverTitleKey(PagePos pos, boolean partyBox) {
        return partyBox ? "block.soundstage.party_box" : "block.soundstage.receiver";
    }

    boolean mayControl(IAudioReceiver receiver);

    boolean operator();

    // This player's own id, which a receiver's lock is judged against.
    UUID self();

    // A linked speaker's name by its kind's name, as the server sends it; empty for a kind this game does not know.
    String memberTitle(String kind);

    boolean subwooferKind(String kind);

    String title(SpeakerEndpoint speaker);

    ChannelMode[] channelModes(SpeakerEndpoint speaker);

    boolean grille(SpeakerEndpoint speaker);

    boolean subwoofer(SpeakerEndpoint speaker);

    SpeakerMount[] allowedMounts(SpeakerEndpoint speaker);

    boolean supportsTilt(SpeakerEndpoint speaker);

    float maxPitch(SpeakerEndpoint speaker);

    float pitchStep(SpeakerEndpoint speaker);

    boolean supportsMirror(SpeakerEndpoint speaker);

    String profileNote(SpeakerEndpoint speaker);

    // The display this screen is part of.
    Display displayOf(ScreenBlockEntity screen);

    ClientAudioReceiver audio(PagePos receiver);

    boolean pictureStopped(PagePos receiver);

    boolean needsSetup(PagePos receiver);

    String decoderName(PagePos receiver);

    ClientDisplayInfo.Info displayInfo(PagePos receiver);

    // The artwork at a web address once it has arrived, by the name a page draws it with; null until then.
    String artwork(String url);

    // The receiver's own card in a style, stepped at most every stepNanos; a still one steps only stillSteps times.
    String card(PagePos receiver, String style, int height, long stepNanos, int stillSteps);

    // The preview cards drawn again since the last call, by the names pages draw them with.
    Set<String> drawnCards();

    void holdCards(PagePos receiver);

    void releaseCards(PagePos receiver);

    void showCaptionSample(PagePos display);

    void hideCaptionSample(PagePos display);

    Caption caption(String key, int maxUnits, CaptionStyle style);

    int fontLineHeight();

    // The choices the pages offer, each row's label in the player's language with the value it sets.
    List<Choice> visualizers();

    List<Choice> subtitleTracks(PagePos receiver);

    boolean subtitlesOffered(PagePos receiver);

    String chosenSubtitleTrack(PagePos receiver);

    void rememberSubtitleTrack(PagePos receiver, String key);

    // The game's languages by their own names, after the row that follows the game's. Built again only when the game's
    // language or its list changes: every page tick asks, and building it reads every language's name.
    List<Choice> subtitleLanguages();

    String captionLook(CaptionStyle style);

    // The server's video figures for one receiver, which only an operator is sent: asked for, then read as they come.
    void openServerStats(PagePos receiver);

    void closeServerStats(PagePos receiver);

    // The server's last answer, or null while it has not answered.
    ServerVideoStats serverStats();

    ReceiverStats receiverStats(PagePos receiver);

    // This computer's decoding figures of the last second.
    DecodeMetrics.Snapshot decodeMetrics();

    String decoderTitle(String provider);
}
