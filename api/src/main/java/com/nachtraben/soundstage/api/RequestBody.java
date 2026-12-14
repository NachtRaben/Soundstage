package com.nachtraben.soundstage.api;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.StringJoiner;

/**
 * A body to fetch an address with: given one, Soundstage fetches with POST and this body, so a sign-in need not ride
 * in the address. Immutable; {@link #NONE} fetches with GET. Its {@link #toString()} never prints the content, which
 * may be a sign-in.
 *
 * @param contentType the body's media type, such as {@link #FORM}; null reads as ""
 * @param content     the body; null reads as ""
 */
public record RequestBody(String contentType, String content) {

    public static final String FORM = "application/x-www-form-urlencoded";
    public static final RequestBody NONE = new RequestBody("", "");

    public RequestBody {
        contentType = contentType == null ? "" : contentType;
        content = content == null ? "" : content;
    }

    /** A form body from the fields, URL-encoded as UTF-8; null or no fields give {@link #NONE}. */
    public static RequestBody form(Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) return NONE;
        StringJoiner form = new StringJoiner("&");
        for (Map.Entry<String, String> field : fields.entrySet()) {
            if (field.getKey() == null) continue;
            String value = field.getValue() == null ? "" : field.getValue();
            form.add(URLEncoder.encode(field.getKey(), StandardCharsets.UTF_8) + "="
                    + URLEncoder.encode(value, StandardCharsets.UTF_8));
        }
        return new RequestBody(FORM, form.toString());
    }

    /** True when there is content to POST. */
    public boolean present() {
        return !content.isEmpty();
    }

    @Override
    public String toString() {
        return "RequestBody[" + contentType + ", " + content.length() + " chars]";
    }
}
