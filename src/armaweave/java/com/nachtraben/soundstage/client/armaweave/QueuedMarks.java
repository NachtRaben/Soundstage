package com.nachtraben.soundstage.client.armaweave;

import com.nachtraben.soundstage.network.ReceiverNoticeS2CPacket.Severity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

// What a receiver page queued, shown as checks on the rows it was queued from. Each add is a numbered request, and
// only a line the server sends in answer to that request settles it: a refusal or a partial add takes its check back.
public final class QueuedMarks {
    private static final AtomicLong NEXT = new AtomicLong(1);

    // One list's checks: the search dialog's or the Library's.
    public static final class Marks {
        private final Set<String> ids = new HashSet<>();
        private boolean all;

        public boolean has(String id) { return all || ids.contains(id); }

        public boolean all() { return all; }
    }

    private record Pending(Marks marks, String id, boolean was, boolean all) {}

    private final Map<Long, Pending> pending = new HashMap<>();
    private int version;

    public Marks list() { return new Marks(); }

    // The request's number, which the add sends with it.
    public long queued(Marks marks, String id) {
        long request = NEXT.getAndIncrement();
        pending.put(request, new Pending(marks, id, marks.ids.contains(id), false));
        marks.ids.add(id);
        version++;
        return request;
    }

    public long queuedAll(Marks marks) {
        long request = NEXT.getAndIncrement();
        pending.put(request, new Pending(marks, "", false, true));
        marks.all = true;
        version++;
        return request;
    }

    public void answered(long request, Severity severity) {
        Pending done = pending.remove(request);
        if (done == null || severity == Severity.INFO) return;
        if (done.all()) done.marks().all = false;
        else if (!done.was()) done.marks().ids.remove(done.id());
        version++;
    }

    // A list shown afresh starts with no checks; its answers still due find nothing to take back.
    public void clear(Marks marks) {
        marks.ids.clear();
        marks.all = false;
        pending.values().removeIf(p -> p.marks() == marks);
        version++;
    }

    public int version() { return version; }
}
