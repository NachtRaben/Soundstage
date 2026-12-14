package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.network.QueueOpC2SPacket;
import com.nachtraben.soundstage.client.armaweave.browse.Browser;
import com.nachtraben.soundstage.client.armaweave.browse.MediaSource;
import dev.armadeus.armaweave.bind.UiAction;
import lombok.Getter;

// Right-click menus opened at the pointer; each item does its one thing, then closes the menu.
public final class PageMenus {
    private PageMenus() {}

    static void open(Shown shown, String page, Menu model) {
        if (shown != null) shown.menu(page, model);
    }

    public abstract static class Menu {
        @Getter
        private final String title;
        private Runnable closer = () -> {
        };

        Menu(String title) { this.title = title; }

        void closer(Runnable closer) { this.closer = closer; }

        void done(Runnable item) {
            item.run();
            closer.run();
        }
    }

    public static final class QueueMenu extends Menu {
        private final ReceiverModel.PlayerPart player;
        private final long id;
        private final int index, size;

        QueueMenu(ReceiverModel.PlayerPart player, long id, int index, int size, String title) {
            super(title);
            this.player = player;
            this.id = id;
            this.index = index;
            this.size = size;
        }

        public boolean isFirst() { return index == 0; }
        public boolean isLast() { return index >= size - 1; }

        @UiAction
        public void playNow() { done(() -> player.queued(id, QueueOpC2SPacket.Action.PLAY_NOW, at -> 0)); }

        @UiAction
        public void top() { done(() -> player.queued(id, QueueOpC2SPacket.Action.MOVE, at -> 0)); }

        @UiAction
        public void up() { done(() -> player.queued(id, QueueOpC2SPacket.Action.MOVE, at -> at - 1)); }

        @UiAction
        public void down() { done(() -> player.queued(id, QueueOpC2SPacket.Action.MOVE, at -> at + 1)); }

        @UiAction
        public void remove() { done(() -> player.queued(id, QueueOpC2SPacket.Action.REMOVE, at -> 0)); }
    }

    public static final class EntryMenu extends Menu {
        private final Browser.Sink sink;
        private final MediaSource source;
        private final MediaSource.Entry entry;

        EntryMenu(Browser.Sink sink, MediaSource source, MediaSource.Entry entry) {
            super(entry.title());
            this.sink = sink;
            this.source = source;
            this.entry = entry;
        }

        @UiAction
        public void playNow() { done(() -> sink.playNow(source, entry)); }

        @UiAction
        public void playNext() { done(() -> sink.playNext(source, entry)); }

        @UiAction
        public void enqueue() { done(() -> sink.enqueue(source, entry)); }
    }
}
