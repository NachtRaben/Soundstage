package com.nachtraben.soundstage.audio.media;

import com.nachtraben.soundstage.api.RequestBody;
import com.nachtraben.soundstage.api.Resolved;
import com.nachtraben.soundstage.core.video.RangedReader;

import java.nio.charset.StandardCharsets;
import java.util.Map;

record AddonFetch(Map<String, String> headers, RequestBody body) {

    static final int MAX_BODY = 16_384;
    private static final int MAX_CONTENT_TYPE = 256;
    static final AddonFetch NONE = new AddonFetch(Map.of(), RequestBody.NONE);

    AddonFetch {
        headers = AddonWebSources.clean(headers);
        body = usable(body) ? body : RequestBody.NONE;
    }

    static AddonFetch headers(Map<String, String> headers) {
        return new AddonFetch(headers, RequestBody.NONE);
    }

    static AddonFetch of(Resolved resolved) {
        return resolved == null ? NONE : new AddonFetch(resolved.headers(), resolved.body());
    }

    // What every request to the library's own origin carries: its headers, and its body as a POST.
    RangedReader.Ask ask() {
        if (!body.present()) return RangedReader.Ask.headers(headers);
        return new RangedReader.Ask(headers, body.content().getBytes(StandardCharsets.UTF_8), body.contentType());
    }

    private static boolean usable(RequestBody body) {
        if (body == null || !body.present() || body.content().length() > MAX_BODY) return false;
        String type = body.contentType();
        return !type.isBlank() && type.length() <= MAX_CONTENT_TYPE && type.indexOf('\r') < 0
                && type.indexOf('\n') < 0 && type.indexOf('\0') < 0;
    }
}
