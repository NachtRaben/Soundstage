package com.nachtraben.soundstage.core.view;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

// Who follows which receiver's view, and how: a page shows all of it, a remote only its settings. Each player follows a
// few receivers per kind at most; asking for one more lets that kind's oldest go. Not thread-safe.
public final class ViewerTable<K> {
    public static final int PAGE = 1;
    public static final int PANEL = 2;
    public static final int MAX_PAGES = 4;
    public static final int MAX_PANELS = 8;

    // reach is what the player was last told; owed, that a whole view of its scopes is due once it is in reach.
    public static final class Viewer {
        private int scopes;
        private boolean reach;
        private boolean owed;

        public int scopes() {
            return scopes;
        }

        public boolean page() {
            return (scopes & PAGE) != 0;
        }

        public boolean reach() {
            return reach;
        }

        public boolean owed() {
            return owed;
        }

        public void paid() {
            owed = false;
        }

        // The parts this viewer is sent: all of them for a page, the settings alone for a remote.
        public int sections() {
            return page() ? ReceiverView.ALL : ReceiverView.CONTROLS;
        }
    }

    private final Map<K, Map<UUID, Viewer>> receivers = new LinkedHashMap<>();
    private final Map<UUID, Deque<K>> pages = new HashMap<>();
    private final Map<UUID, Deque<K>> panels = new HashMap<>();

    // A request in one scope, which asks for the whole view again; the viewer it made or widened.
    public Viewer open(K key, UUID player, int scope) {
        Map<UUID, Deque<K>> mine = scope == PAGE ? pages : panels;
        int cap = scope == PAGE ? MAX_PAGES : MAX_PANELS;
        Deque<K> held = mine.computeIfAbsent(player, p -> new ArrayDeque<>());
        if (!held.remove(key) && held.size() >= cap) drop(held.pollFirst(), player, scope);
        held.addLast(key);
        Viewer viewer = receivers.computeIfAbsent(key, k -> new LinkedHashMap<>()).computeIfAbsent(player,
                p -> new Viewer());
        viewer.scopes |= scope;
        viewer.owed = true;
        return viewer;
    }

    // Every one of this player's followings in a scope that matches.
    public void close(UUID player, int scope, Predicate<K> match) {
        Map<UUID, Deque<K>> mine = scope == PAGE ? pages : panels;
        Deque<K> held = mine.get(player);
        if (held == null) return;
        for (Iterator<K> it = held.iterator(); it.hasNext(); ) {
            K key = it.next();
            if (!match.test(key)) continue;
            it.remove();
            drop(key, player, scope);
        }
        if (held.isEmpty()) mine.remove(player);
    }

    public void forgetPlayer(UUID player) {
        Deque<K> held = pages.remove(player);
        if (held != null) for (K key : held) drop(key, player, PAGE);
        held = panels.remove(player);
        if (held != null) for (K key : held) drop(key, player, PANEL);
    }

    // A player no longer on the server, every scope at once.
    public void remove(K key, UUID player) {
        Map<UUID, Viewer> viewers = receivers.get(key);
        Viewer viewer = viewers == null ? null : viewers.get(player);
        if (viewer == null) return;
        if (viewer.page()) close(player, PAGE, key::equals);
        if ((viewer.scopes & PANEL) != 0) close(player, PANEL, key::equals);
    }

    private void drop(K key, UUID player, int scope) {
        if (key == null) return;
        Map<UUID, Viewer> viewers = receivers.get(key);
        Viewer viewer = viewers == null ? null : viewers.get(player);
        if (viewer == null) return;
        viewer.scopes &= ~scope;
        if (viewer.scopes != 0) return;
        viewers.remove(player);
        if (viewers.isEmpty()) receivers.remove(key);
    }

    // Records what the player is now told; true when that changed, and coming into reach owes the whole view.
    public static boolean setReach(Viewer viewer, boolean inReach) {
        if (viewer.reach == inReach) return false;
        viewer.reach = inReach;
        viewer.owed = inReach;
        return true;
    }

    // A viewer told it is out of reach, without a message, when it is somewhere the receiver's news cannot reach it.
    public static void unseen(Viewer viewer) {
        viewer.reach = false;
        viewer.owed = false;
    }

    public Map<UUID, Viewer> viewers(K key) {
        Map<UUID, Viewer> viewers = receivers.get(key);
        return viewers == null ? Map.of() : viewers;
    }

    public Set<K> receivers() {
        return receivers.keySet();
    }

    // Whether an open page in reach follows it: such a page keeps the receiver's session from being let go as idle.
    public boolean pinned(K key) {
        for (Viewer viewer : viewers(key).values()) if (viewer.page() && viewer.reach) return true;
        return false;
    }

    // Whether only remotes follow it, so the settings alone need reading.
    public boolean panelsOnly(K key) {
        for (Viewer viewer : viewers(key).values()) if (viewer.page()) return false;
        return true;
    }

    public void clear() {
        receivers.clear();
        pages.clear();
        panels.clear();
    }
}
