package com.nachtraben.soundstage.core;

import java.io.ByteArrayOutputStream;
import java.net.IDN;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

// A web link read once, the one way the server judges and fetches it: an http(s) or icy link with its host in ASCII,
// lower case, its port only when not the scheme's own, its path as the server reads it, and no fragment.
public final class Link {

    // Signed storage and CDN links run to a few KiB; longer ones are refused before any pattern reads them.
    public static final int MAX_LENGTH = 8192;

    private final String scheme;
    private final String userInfo;
    private final String host;
    private final String port;
    private final String path;
    private final String query;

    private Link(String scheme, String userInfo, String host, String port, String path, String query) {
        this.scheme = scheme;
        this.userInfo = userInfo;
        this.host = host;
        this.port = port;
        this.path = path;
        this.query = query;
    }

    // True for text that names an http, https or icy link, readable or not.
    public static boolean isWebLink(String text) {
        String scheme = scheme(text);
        return scheme != null && (scheme.equals("http") || scheme.equals("https") || scheme.equals("icy"));
    }

    // The link a web link names, or null when it cannot be read one way: it is then neither judged nor fetched.
    public static Link parse(String text) {
        if (text == null || text.length() > MAX_LENGTH) return null;
        String link = text.strip();
        String scheme = scheme(link);
        if (scheme == null) return null;
        if (scheme.equals("icy")) scheme = "http";
        if (!scheme.equals("http") && !scheme.equals("https")) return null;
        int start = link.indexOf("://") + 3;
        int end = start;
        while (end < link.length() && "/?#".indexOf(link.charAt(end)) < 0) end++;
        String authority = link.substring(start, end);
        int at = authority.lastIndexOf('@');
        String userInfo = at < 0 ? null : authority.substring(0, at);
        if (userInfo != null && !userInfo(userInfo)) return null;
        String hostPort = authority.substring(at + 1);
        String host;
        String port;
        if (hostPort.startsWith("[")) {
            int close = hostPort.indexOf(']');
            if (close < 0) return null;
            host = bracketed(hostPort.substring(1, close));
            port = port(scheme, hostPort.substring(close + 1));
        } else {
            int colon = hostPort.lastIndexOf(':');
            host = named(colon < 0 ? hostPort : hostPort.substring(0, colon));
            port = port(scheme, colon < 0 ? "" : hostPort.substring(colon));
        }
        if (host == null || port == null) return null;
        String rest = link.substring(end);
        int hash = rest.indexOf('#');
        if (hash >= 0) rest = rest.substring(0, hash);
        int mark = rest.indexOf('?');
        String rawPath = mark < 0 ? rest : rest.substring(0, mark);
        // A client sends a quote in a query escaped (the URL Standard), so the lists judge it that way too.
        String query = mark < 0 || mark == rest.length() - 1 ? "" : ascii(rest.substring(mark)).replace("'", "%27");
        String path = withoutDotSegments(unreserved(ascii(rawPath)));
        Link read = new Link(scheme, userInfo, host, port, path.isEmpty() ? "/" : path, query);
        try {
            // What a client reads as the host of the request is the host judged, or the link is not one.
            if (!host.equals(read.fetched().getHost())) return null;
            // The limit holds for the form the patterns read, which escaping can make several times longer.
            if (read.judged().length() > MAX_LENGTH) return null;
        } catch (IllegalArgumentException e) {
            return null;
        }
        return read;
    }

    // What the lists judge for any identifier: a web link as it is read, null when it cannot be; anything else as is.
    public static String canonical(String text) {
        if (text == null) return null;
        if (!isWebLink(text)) return text.length() > MAX_LENGTH ? null : text;
        Link link = parse(text);
        return link == null ? null : link.judged();
    }

    // The link as the lists judge it: no user name, which is the host's business alone.
    public String judged() {
        return scheme + "://" + host + port + path + query;
    }

    // The address a client is asked for: the judged link exactly, with no user name, so a client keeps none.
    public URI fetched() {
        return URI.create(judged());
    }

    // The link to keep and pass on, its user name included, for a reader to turn into its own origin's header.
    public String address() {
        return userInfo == null ? judged() : scheme + "://" + userInfo + "@" + host + port + path + query;
    }

    // The header that carries the link's user name and password to its own origin; null without one.
    // RFC 7617's "user:password", with the colon even when there is no password; none for an empty user name.
    public String authorization() {
        if (userInfo == null || userInfo.isEmpty() || userInfo.startsWith(":")) return null;
        String pair = userInfo.indexOf(':') < 0 ? userInfo + ":" : userInfo;
        return "Basic " + Base64.getEncoder().encodeToString(decoded(pair));
    }

    // This link's address with the user name of `own` when it is on that link's own origin and has none of its own.
    public String addressFrom(Link own) {
        if (userInfo != null || own == null || own.userInfo == null || !sameOrigin(own)) return address();
        return scheme + "://" + own.userInfo + "@" + host + port + path + query;
    }

    public boolean hasUserInfo() {
        return userInfo != null;
    }

    public String host() {
        return host;
    }

    public int portNumber() {
        return port.isEmpty() ? (scheme.equals("https") ? 443 : 80) : Integer.parseInt(port.substring(1));
    }

    public boolean sameOrigin(Link other) {
        return other != null && scheme.equals(other.scheme) && host.equals(other.host) && port.equals(other.port);
    }

    // RFC 3986's user information: unreserved, escaped, sub-delims and ':'; nothing a client could read as more.
    private static boolean userInfo(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean unreserved = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || "-._~!$&'()*+,;=:".indexOf(c) >= 0;
            if (c == '%') {
                if (i + 2 >= text.length() || Character.digit(text.charAt(i + 1), 16) < 0
                        || Character.digit(text.charAt(i + 2), 16) < 0) {
                    return false;
                }
                i += 2;
            } else if (!unreserved) {
                return false;
            }
        }
        return true;
    }

    private static byte[] decoded(String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '%') {
                out.write(Character.digit(text.charAt(i + 1), 16) * 16 + Character.digit(text.charAt(i + 2), 16));
                i += 2;
            } else {
                out.write(c);
            }
        }
        return out.toByteArray();
    }

    // Characters past ASCII as UTF-8 escapes with upper-case hex, as a client puts them on the request line.
    private static String ascii(String text) {
        if (plain(text)) return text;
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 128) {
                out.append(c);
                continue;
            }
            int end = Character.isHighSurrogate(c) && i + 1 < text.length() ? i + 2 : i + 1;
            for (byte b : text.substring(i, end).getBytes(StandardCharsets.UTF_8)) {
                out.append('%').append(HEX[(b >> 4) & 15]).append(HEX[b & 15]);
            }
            i = end - 1;
        }
        return out.toString();
    }

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    // The scheme before "://" in lower case, when the text begins with one; null otherwise.
    private static String scheme(String text) {
        if (text == null) return null;
        int colon = text.indexOf("://");
        if (colon <= 0) return null;
        for (int i = 0; i < colon; i++) {
            char c = text.charAt(i);
            boolean letter = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
            if (!letter && (i == 0 || (c < '0' || c > '9') && c != '+' && c != '-' && c != '.')) return null;
        }
        return text.substring(0, colon).toLowerCase(Locale.ROOT);
    }

    private static boolean plain(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c <= ' ' || c >= 127 || c == '/' || c == '\\') return false;
        }
        return true;
    }

    // ":<port>" for a port other than the scheme's own, "" for none or the default, null for one that is not a port.
    private static String port(String scheme, String port) {
        if (port.isEmpty() || port.equals(":")) return "";
        if (port.charAt(0) != ':' || port.length() > 6) return null;
        int number = 0;
        for (int i = 1; i < port.length(); i++) {
            char c = port.charAt(i);
            if (c < '0' || c > '9') return null;
            number = number * 10 + (c - '0');
        }
        if (number < 1 || number > 65535) return null;
        return number == (scheme.equals("https") ? 443 : 80) ? "" : ":" + number;
    }

    // A host name in ASCII (IDNA2003, Java's IDN) or a dotted-quad IPv4 address: nothing two resolvers read apart.
    private static String named(String raw) {
        String ascii = plain(raw) ? raw : idn(raw);
        if (ascii == null) return null;
        String name = ascii.toLowerCase(Locale.ROOT);
        if (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        if (name.isEmpty() || name.length() > 253) return null;
        boolean numeric = true;
        int label = 0;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '.') {
                if (label == 0) return null;
                label = 0;
                continue;
            }
            if (++label > 63) return null;
            boolean digit = c >= '0' && c <= '9';
            if (!digit && !(c >= 'a' && c <= 'z') && c != '-') return null;
            numeric &= digit;
        }
        if (label == 0) return null;
        int lastDot = name.lastIndexOf('.');
        boolean numericEnd = Character.isDigit(name.charAt(lastDot + 1));
        if (numeric) return dottedQuad(name) ? name : null;
        // A name that ends in a number but is not an address is read differently by different resolvers.
        return numericEnd ? null : name;
    }

    // Four decimal parts of 0 to 255, with no leading zero: the only IPv4 spelling every reader agrees on.
    private static boolean dottedQuad(String name) {
        int parts = 0;
        int from = 0;
        while (from <= name.length()) {
            int dot = name.indexOf('.', from);
            int to = dot < 0 ? name.length() : dot;
            int length = to - from;
            if (length < 1 || length > 3 || length > 1 && name.charAt(from) == '0') return false;
            if (Integer.parseInt(name, from, to, 10) > 255) return false;
            parts++;
            from = to + 1;
        }
        return parts == 4;
    }

    private static String idn(String name) {
        try {
            return IDN.toASCII(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // An IPv6 literal in Java's form, or the IPv4 address an IPv4-mapped one carries; no zone.
    private static String bracketed(String literal) {
        if (literal.isEmpty() || literal.indexOf('%') >= 0) return null;
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            if (Character.digit(c, 16) < 0 && c != ':' && c != '.') return null;
        }
        try {
            InetAddress address = InetAddress.getByName("[" + literal + "]");
            if (address instanceof Inet4Address) return address.getHostAddress();
            return "[" + address.getHostAddress() + "]";
        } catch (UnknownHostException | RuntimeException e) {
            return null;
        }
    }

    // Percent escapes of letters, digits and "-._~" as the characters, others with upper-case hex (RFC 3986, 6.2.2).
    private static String unreserved(String path) {
        if (path.indexOf('%') < 0) return path;
        StringBuilder out = new StringBuilder(path.length());
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            int high = c == '%' && i + 2 < path.length() ? Character.digit(path.charAt(i + 1), 16) : -1;
            int low = high < 0 ? -1 : Character.digit(path.charAt(i + 2), 16);
            if (low < 0) {
                out.append(c);
                continue;
            }
            char decoded = (char) (high * 16 + low);
            boolean keep = decoded >= 'a' && decoded <= 'z' || decoded >= 'A' && decoded <= 'Z'
                    || decoded >= '0' && decoded <= '9' || "-._~".indexOf(decoded) >= 0;
            if (keep) {
                out.append(decoded);
            } else {
                out.append('%').append(Character.toUpperCase(path.charAt(i + 1)))
                        .append(Character.toUpperCase(path.charAt(i + 2)));
            }
            i += 2;
        }
        return out.toString();
    }

    // RFC 3986, 5.2.4, for a path from the root, in one pass over its segments; empty segments stay, as they are sent.
    private static String withoutDotSegments(String path) {
        if (path.indexOf('.') < 0 || !path.startsWith("/")) return path;
        List<String> kept = new ArrayList<>();
        int from = 1;
        while (from <= path.length()) {
            int slash = path.indexOf('/', from);
            int to = slash < 0 ? path.length() : slash;
            String segment = path.substring(from, to);
            boolean last = slash < 0;
            if (segment.equals("..")) {
                if (!kept.isEmpty()) kept.remove(kept.size() - 1);
                if (last) kept.add("");
            } else if (segment.equals(".")) {
                if (last) kept.add("");
            } else {
                kept.add(segment);
            }
            from = to + 1;
        }
        return "/" + String.join("/", kept);
    }
}
