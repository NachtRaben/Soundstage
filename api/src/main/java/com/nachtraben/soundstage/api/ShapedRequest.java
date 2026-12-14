package com.nachtraben.soundstage.api;

/**
 * The stream Soundstage asks a {@link ShapedSource} for. Soundstage makes these; an add-on reads them, and makes one
 * only in its own tests. A part added within 1.x comes with a new constructor, and the old one stays.
 *
 * @param maxHeight   the tallest picture wanted, in lines
 * @param audioTrack  the {@link AudioOption#index()} of the audio option to play, or a negative number for the item's
 *                    own default
 * @param maxChannels the most sound channels wanted: 2, or 6 for 5.1
 * @param videoKbps   the picture's bitrate Soundstage uses for its own copy of that height, in kilobits a second
 */
public record ShapedRequest(int maxHeight, int audioTrack, int maxChannels, int videoKbps) {
}
