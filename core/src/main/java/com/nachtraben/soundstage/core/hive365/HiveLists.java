package com.nachtraben.soundstage.core.hive365;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

// A station's lists as the app shows them: recently played, the Top 40, the schedule and the news.
public record HiveLists(String stationId, List<Played> recent, List<Top40> top40, List<Show> schedule,
                        List<News> news) {

    public enum Part { RECENT, TOP40, SCHEDULE, NEWS }

    public static final int MAX_RECENT = 20;
    public static final int MAX_TOP40 = 40;
    // From a day back to a week ahead, a show every hour or so at the most.
    public static final int MAX_SHOWS = 200;
    public static final int MAX_NEWS = 20;
    public static final int MAX_IMAGES = 4;
    public static final int MAX_TEXT = 256;
    public static final int MAX_ID = 64;
    // Discord's limit on a post for most users.
    public static final int MAX_NEWS_TEXT = 2000;
    // The most a part may take: the server leaves off the rows past it before it sends one, and the client refuses a
    // longer part. A full schedule in a script of three bytes a character can take more, so its last shows go first.
    public static final int MAX_PART_BYTES = 256 * 1024;

    public record Played(String title, String artist, String art, long playedAtMillis) {
        public Played {
            title = text(title, MAX_TEXT);
            artist = text(artist, MAX_TEXT);
            art = text(art, MAX_TEXT);
        }
    }

    public record Top40(int place, String title, String artist, String art) {
        public Top40 {
            place = Math.max(0, Math.min(MAX_TOP40, place));
            title = text(title, MAX_TEXT);
            artist = text(artist, MAX_TEXT);
            art = text(art, MAX_TEXT);
        }
    }

    // A slot of the schedule; the station's own AutoDJ slots carry autoDj, every other streamer is a live show.
    public record Show(int streamerId, String dj, String djArt, String title, long startMillis, long endMillis,
                       boolean autoDj) {
        public Show {
            dj = text(dj, MAX_TEXT);
            djArt = text(djArt, MAX_TEXT);
            title = text(title, MAX_TEXT);
            endMillis = Math.max(startMillis, endMillis);
        }

        public boolean liveShow() {
            return !autoDj;
        }

        public boolean onAir(long nowMillis) {
            return nowMillis >= startMillis && nowMillis < endMillis;
        }
    }

    public record News(String id, String author, String authorId, String content, long timeMillis,
                       List<String> images) {
        public News {
            id = text(id, MAX_ID);
            author = text(author, MAX_TEXT);
            authorId = text(authorId, MAX_ID);
            content = text(content, MAX_NEWS_TEXT);
            images = images == null ? List.of() : List.copyOf(images.subList(0, Math.min(MAX_IMAGES, images.size())))
                    .stream().map(s -> text(s, MAX_ID)).toList();
        }
    }

    public HiveLists {
        stationId = text(stationId, 32);
        recent = bound(recent, MAX_RECENT);
        top40 = bound(top40, MAX_TOP40);
        schedule = bound(schedule, MAX_SHOWS);
        news = bound(news, MAX_NEWS);
    }

    public static HiveLists empty(String stationId) {
        return new HiveLists(stationId, List.of(), List.of(), List.of(), List.of());
    }

    public HiveLists with(Part part, List<?> list) {
        return new HiveLists(stationId,
                part == Part.RECENT ? cast(list) : recent,
                part == Part.TOP40 ? cast(list) : top40,
                part == Part.SCHEDULE ? cast(list) : schedule,
                part == Part.NEWS ? cast(list) : news);
    }

    public List<?> part(Part part) {
        return switch (part) {
            case RECENT -> recent;
            case TOP40 -> top40;
            case SCHEDULE -> schedule;
            case NEWS -> news;
        };
    }

    public byte[] encode(Part part) {
        ByteArrayOutputStream rows = new ByteArrayOutputStream();
        int kept = 0;
        int keptBytes = 0;
        try (DataOutputStream out = new DataOutputStream(rows)) {
            for (Object o : part(part)) {
                write(out, part, o);
                if (Short.BYTES + rows.size() > MAX_PART_BYTES) break;
                kept++;
                keptBytes = rows.size();
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        byte[] data = new byte[Short.BYTES + keptBytes];
        data[0] = (byte) (kept >>> 8);
        data[1] = (byte) kept;
        System.arraycopy(rows.toByteArray(), 0, data, Short.BYTES, keptBytes);
        return data;
    }

    private static void write(DataOutputStream out, Part part, Object o) throws IOException {
        switch (part) {
            case RECENT -> {
                Played p = (Played) o;
                out.writeUTF(p.title);
                out.writeUTF(p.artist);
                out.writeUTF(p.art);
                out.writeLong(p.playedAtMillis);
            }
            case TOP40 -> {
                Top40 t = (Top40) o;
                out.writeByte(t.place);
                out.writeUTF(t.title);
                out.writeUTF(t.artist);
                out.writeUTF(t.art);
            }
            case SCHEDULE -> {
                Show s = (Show) o;
                out.writeInt(s.streamerId);
                out.writeUTF(s.dj);
                out.writeUTF(s.djArt);
                out.writeUTF(s.title);
                out.writeLong(s.startMillis);
                out.writeLong(s.endMillis);
                out.writeBoolean(s.autoDj);
            }
            case NEWS -> {
                News n = (News) o;
                out.writeUTF(n.id);
                out.writeUTF(n.author);
                out.writeUTF(n.authorId);
                out.writeUTF(n.content);
                out.writeLong(n.timeMillis);
                out.writeByte(n.images.size());
                for (String image : n.images) out.writeUTF(image);
            }
        }
    }

    // Reads a part the server sent; anything over the bounds or malformed is refused whole.
    public HiveLists decode(Part part, byte[] data) throws IOException {
        if (data.length > MAX_PART_BYTES) throw new IOException("list too large");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int size = in.readUnsignedShort();
        int max = switch (part) {
            case RECENT -> MAX_RECENT;
            case TOP40 -> MAX_TOP40;
            case SCHEDULE -> MAX_SHOWS;
            case NEWS -> MAX_NEWS;
        };
        if (size > max) throw new IOException("too many rows");
        List<Object> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            list.add(switch (part) {
                case RECENT -> new Played(read(in, MAX_TEXT), read(in, MAX_TEXT), read(in, MAX_TEXT), in.readLong());
                case TOP40 -> new Top40(in.readUnsignedByte(), read(in, MAX_TEXT), read(in, MAX_TEXT),
                        read(in, MAX_TEXT));
                case SCHEDULE -> new Show(in.readInt(), read(in, MAX_TEXT), read(in, MAX_TEXT), read(in, MAX_TEXT),
                        in.readLong(), in.readLong(), in.readBoolean());
                case NEWS -> {
                    String id = read(in, MAX_ID);
                    String author = read(in, MAX_TEXT);
                    String authorId = read(in, MAX_ID);
                    String content = read(in, MAX_NEWS_TEXT);
                    long time = in.readLong();
                    int images = in.readUnsignedByte();
                    if (images > MAX_IMAGES) throw new IOException("too many images");
                    List<String> ids = new ArrayList<>(images);
                    for (int k = 0; k < images; k++) ids.add(read(in, MAX_ID));
                    yield new News(id, author, authorId, content, time, ids);
                }
            });
        }
        if (in.available() > 0) throw new IOException("trailing bytes");
        return with(part, list);
    }

    // A text longer than its bound was not written by this codec, so the whole part is refused.
    private static String read(DataInputStream in, int max) throws IOException {
        String s = in.readUTF();
        if (s.length() > max) throw new IOException("text too long");
        return s;
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> cast(List<?> list) {
        return (List<T>) list;
    }

    private static <T> List<T> bound(List<T> list, int max) {
        if (list == null) return List.of();
        List<T> out = new ArrayList<>(Math.min(max, list.size()));
        for (T t : list) {
            if (out.size() >= max) break;
            if (t != null) out.add(t);
        }
        return List.copyOf(out);
    }

    static String text(String s, int max) {
        String t = Objects.requireNonNullElse(s, "").strip();
        if (t.length() <= max) return t;
        int end = max;
        if (Character.isHighSurrogate(t.charAt(end - 1))) end--;
        return t.substring(0, end).strip();
    }
}
