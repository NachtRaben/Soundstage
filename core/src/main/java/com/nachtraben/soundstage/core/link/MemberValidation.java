package com.nachtraben.soundstage.core.link;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

// The link rules over plain data. A member belongs to the receiver its own saved data names; the receiver's lists and
// table are caches of that, checked against the member whenever it can be read.
public final class MemberValidation {

    private MemberValidation() {}

    public enum Verdict { KEEP, RECLAIM, DROP, UNSEEN }

    // What a listed position holds, as read from its loaded block: nothing loaded, no member there, or a member and the
    // receiver it names (null for none).
    public record Seen(boolean loaded, boolean present, Long names) {
        public static final Seen UNLOADED = new Seen(false, false, null);
        public static final Seen GONE = new Seen(true, false, null);

        public static Seen naming(Long receiver) {
            return new Seen(true, true, receiver);
        }
    }

    // A receiver whose data arrived from elsewhere takes back a member naming no receiver, which nothing else claims,
    // and one still naming its old place once no receiver stands there.
    public static Verdict judge(long receiver, Seen seen, Long movedFrom, boolean oldPlaceFree) {
        if (!seen.loaded()) return Verdict.UNSEEN;
        if (!seen.present()) return Verdict.DROP;
        if (seen.names() != null && seen.names() == receiver) return Verdict.KEEP;
        if (movedFrom != null && (seen.names() == null || oldPlaceFree && movedFrom.equals(seen.names()))) {
            return Verdict.RECLAIM;
        }
        return Verdict.DROP;
    }

    // A member read from its saved chunk is judged as a loaded one, but the read decides nothing once the member has
    // changed since it began or its chunk has loaded, and a member to reclaim waits until it loads and can be relinked.
    public static Verdict judgeSaved(long receiver, Seen saved, long events, long readStamp, boolean loadedNow,
                                     Long movedFrom, boolean oldPlaceFree) {
        if (loadedNow || events > readStamp) return Verdict.UNSEEN;
        Verdict verdict = judge(receiver, saved, movedFrom, oldPlaceFree);
        return verdict == Verdict.RECLAIM ? Verdict.UNSEEN : verdict;
    }

    // Why a member left a table, in plain words for a log line.
    public static String why(Seen seen, boolean saved) {
        String what = !seen.present() ? "no speaker or screen stands there"
                : seen.names() == null ? "it is linked to no receiver" : "it is linked to another receiver";
        return saved ? what + " in its saved chunk" : what;
    }

    // The lists decide who is listed, in their order and once each; a saved entry lends its values to the position and
    // list it matches, and every other listed member waits unseen. Nothing read back is confirmed.
    public static List<MemberEntry> reconcile(long[] speakers, long[] screens, List<MemberEntry> saved) {
        Map<MemberEntry.Key, MemberEntry> savedByKey = new LinkedHashMap<>();
        for (MemberEntry entry : saved) savedByKey.putIfAbsent(entry.key(), entry);
        Map<MemberEntry.Key, MemberEntry> out = new LinkedHashMap<>();
        addListed(out, speakers, false, savedByKey);
        addListed(out, screens, true, savedByKey);
        return List.copyOf(out.values());
    }

    private static void addListed(Map<MemberEntry.Key, MemberEntry> out, long[] listed, boolean screen,
                                  Map<MemberEntry.Key, MemberEntry> saved) {
        for (long pos : listed) {
            MemberEntry.Key key = new MemberEntry.Key(pos, screen);
            if (out.containsKey(key)) continue;
            MemberEntry found = saved.get(key);
            out.put(key, found == null ? MemberEntry.unseen(pos, screen)
                    : found.withBookkeeping(found.events(), false));
        }
    }

    public record Difference(String what, String recorded, String playing) {}

    // How a table entry differs from what the member plays with now, in plain words for a log line.
    public static List<Difference> differences(MemberEntry recorded, MemberEntry playing) {
        List<Difference> out = new ArrayList<>();
        differ(out, "kind", recorded.kind(), playing.kind());
        differ(out, "volume", recorded.trim(), playing.trim());
        differ(out, "channel", recorded.channel(), playing.channel());
        differ(out, "delay", recorded.delayFrames(), playing.delayFrames());
        differ(out, "aim", recorded.yawStep() + "/" + recorded.pitchStep(),
                playing.yawStep() + "/" + playing.pitchStep());
        differ(out, "hang", recorded.hang(), playing.hang());
        differ(out, "dock", dock(recorded), dock(playing));
        differ(out, "placement", recorded.placement(), playing.placement());
        return out;
    }

    private static String dock(MemberEntry entry) {
        return entry.docked() ? entry.dockX() + "/" + entry.dockY() + "/" + entry.dockZ() : "none";
    }

    private static void differ(List<Difference> out, String what, Object recorded, Object playing) {
        if (!Objects.equals(recorded, playing)) out.add(new Difference(what, String.valueOf(recorded),
                String.valueOf(playing)));
    }
}
