package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.core.AcceptedSignIn;
import com.nachtraben.soundstage.core.PlayerText;
import com.nachtraben.soundstage.network.ServerSettingsRows;
import dev.armadeus.armalib.config.SettingsPayloads;
import dev.armadeus.armalib.config.client.ServerSettingsSource;
import dev.armadeus.armalib.core.config.SettingsView;
import dev.armadeus.armalib.ui.UiLinks;
import dev.armadeus.armaweave.widgets.SettingsPanel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

// The operators' settings over ArmaLib's page protocol, with what only this game knows: YouTube clients' names, the
// media folder's buttons, the way to Video Decoders. Every page that shows them shares one subscription.
public final class ServerSettingsPage extends ServerSettingsSource {
    // A page that shows the server's settings or status.
    public interface Holder {
        PageHost host();

        // Whether the settings rows show there, so a change an operator makes was made on that page.
        boolean editing();

        // Video Decoders on the server's view, in the holder's own page.
        void openServerDecoders();
    }

    private static final SharedHold<ServerSettingsPage, Holder> SHARED = new SharedHold<>(ServerSettingsPage::close);
    private static final String SOURCES = "gui.soundstage.server_settings.group.sources";
    public static final String DECODERS = ServerSettingsRows.DECODERS;

    private final SettingsPanel panel;
    private String mediaFolder = "";
    // This operator's last change, until the server answers it.
    private record Sent(String path, Object value) {}

    private Sent sent;
    // A sign-in code is shown only for the request this game made, and only for Google's own address.
    private static final AcceptedSignIn ACCEPTED = new AcceptedSignIn();

    private final PageWorld game;

    private ServerSettingsPage(PageWorld game) {
        super(ServerSettingsRows.MOD);
        this.game = game;
        panel = new SettingsPanel(this, () -> { }, () -> { });
        panel.section = game.text(SOURCES);
        attach(panel);
    }

    // The settings for holder's page; null for a player who isn't an operator, whose game never asks the server.
    public static SettingsPanel hold(PageWorld game, Holder holder) {
        ServerSettingsPage page = SHARED.hold(holder, game::operator, () -> {
            ServerSettingsPage made = new ServerSettingsPage(game);
            made.open();
            return made;
        });
        return page == null ? null : page.panel;
    }

    public static void release(Holder holder) {
        SHARED.release(holder);
    }

    @Override
    protected boolean isShowing() {
        return SHARED.value() == this;
    }

    // The newest page that shows the rows, else the newest that holds them.
    private static Holder editor() {
        List<Holder> holders = SHARED.holders();
        for (int i = holders.size() - 1; i >= 0; i--) if (holders.get(i).editing()) return holders.get(i);
        return holders.isEmpty() ? null : holders.get(holders.size() - 1);
    }

    // Every answer the server sends: a new sign-in code is taken only as it arrives, while this game's own request
    // holds.
    public static void received(SettingsPayloads.State state) {
        ServerSettingsPage page = SHARED.value();
        if (page != null) page.answered(state);
        SettingsPayloads.SignIn signIn = state.signIn();
        if (signIn == null) {
            ACCEPTED.cleared();
        } else {
            ACCEPTED.received(signIn.code(), signIn.address(), PageGame.GAME::acceptsSignIn);
        }
    }

    public static boolean shows(SettingsPayloads.SignIn signIn) {
        return signIn != null && ACCEPTED.shows(signIn.code(), signIn.address());
    }

    @Override
    protected boolean showsSignIn(SettingsPayloads.SignIn signIn) {
        return shows(signIn);
    }

    @Override
    public void send(String path, Object value) {
        sent = new Sent(path, value);
        super.send(path, value);
    }

    // The server's answer that holds this operator's own change says so over the page; a refusal shows on its row.
    private void answered(SettingsPayloads.State state) {
        if (sent == null) return;
        if (sent.path().equals(state.refused())) {
            sent = null;
            return;
        }
        for (SettingsView.Row row : state.rows()) {
            boolean mine = row.id().equals(sent.path())
                    && String.valueOf(row.value()).equals(String.valueOf(sent.value()));
            if (!mine) continue;
            sent = null;
            Holder editor = editor();
            if (editor == null) return;
            editor.host().toasts().show(game.text(row.pending() ? "gui.soundstage.page.server.saved_restart"
                    : "gui.soundstage.page.server.saved"), "info");
            return;
        }
    }

    @Override
    protected Entry entry(SettingsView.Row row) {
        Entry e = super.entry(row);
        if (!ServerSettingsRows.MEDIA_FOLDER.equals(row.id()) || row.note().isEmpty()) return e;
        List<String> args = PlayerText.decode(row.note()).args();
        mediaFolder = args.isEmpty() ? "" : args.get(0);
        return new Entry(e.path(), e.title(), e.group(), e.kind(), e.help(), e.value(), e.min(), e.max(), e.options(),
                e.ordered(), e.requires(), game.text("gui.soundstage.page.server.media_folder_note"), e.pending(),
                e.checkable(), e.account(), e.accountNote());
    }

    @Override
    public void act(String path, String action) {
        if (DECODERS.equals(path)) {
            Holder editor = editor();
            if (action.equals(ServerSettingsRows.OPEN) && game.operator() && editor != null) {
                editor.openServerDecoders();
            }
            return;
        }
        if (ServerSettingsRows.TUNING.equals(path)) {
            if (action.equals(ServerSettingsRows.OPEN) && game.operator()) TuningModel.changed(true);
            return;
        }
        if (ServerSettingsRows.MEDIA_FOLDER.equals(path)) {
            if (mediaFolder.isEmpty()) return;
            if (action.equals(ServerSettingsRows.COPY)) {
                game.copy(mediaFolder);
            } else if (action.equals(ServerSettingsRows.OPEN) && game.localServer()) {
                Path folder = Path.of(mediaFolder);
                if (Files.isDirectory(folder)) UiLinks.open(folder.toUri());
            }
            return;
        }
        super.act(path, action);
    }

    // YouTube's clients read by plain names; the name the config file stores stays as the chip's tooltip.
    @Override
    public String label(String path, String value) {
        if (!ServerSettingsRows.YOUTUBE_CLIENTS.equals(path)) return value;
        String key = "gui.soundstage.page.server.client." + value;
        return game.hasText(key) ? game.text(key) : value;
    }

    @Override
    public void signIn(String path) {
        game.signInClicked();
        super.signIn(path);
    }

}
