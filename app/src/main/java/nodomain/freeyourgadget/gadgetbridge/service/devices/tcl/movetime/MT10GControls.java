/*  Copyright (C) 2026 Aurora contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.tcl.movetime;

import androidx.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** What the watch asks of the phone (music keys, calls, find my phone, camera) and what Aurora tells it. */
public final class MT10GControls {
    /** Longest artist or title sent to the music screen, in bytes. */
    public static final int MAX_MUSIC_TEXT = 60;
    /** Longest caller name sent to the call screen, in bytes (the firmware limit is not known, so it is kept short). */
    public static final int MAX_CALLER = 32;

    public enum Request {
        MEDIA_OPEN, MEDIA_CLOSE, MEDIA_PLAY, MEDIA_PAUSE, MEDIA_NEXT, MEDIA_PREVIOUS, MEDIA_VOLUME_UP, MEDIA_VOLUME_DOWN,
        CALL_SILENCE, CALL_REJECT,
        FIND_PHONE_START, FIND_PHONE_STOP,
        CAMERA_OPEN, CAMERA_SHOOT, CAMERA_EXIT
    }

    private MT10GControls() {
    }

    /** The request in a frame sent by the watch, or null when it is not one of these. */
    @Nullable
    public static Request decode(final int cls, final int id, @Nullable final byte[] firstItem) {
        switch (cls) {
            case MT10GCommands.CLASS_MEDIA:
                switch (id) {
                    case MT10GCommands.ID_MEDIA_OPEN:
                        return firstItem != null && firstItem.length > 0 && firstItem[0] == 1
                                ? Request.MEDIA_OPEN : Request.MEDIA_CLOSE;
                    case MT10GCommands.ID_MEDIA_PLAY:
                        return Request.MEDIA_PLAY;
                    case MT10GCommands.ID_MEDIA_PAUSE:
                    case MT10GCommands.ID_MEDIA_STOP:
                        return Request.MEDIA_PAUSE;
                    case MT10GCommands.ID_MEDIA_NEXT:
                        return Request.MEDIA_NEXT;
                    case MT10GCommands.ID_MEDIA_PREVIOUS:
                        return Request.MEDIA_PREVIOUS;
                    case MT10GCommands.ID_MEDIA_VOLUME_UP:
                        return Request.MEDIA_VOLUME_UP;
                    case MT10GCommands.ID_MEDIA_VOLUME_DOWN:
                        return Request.MEDIA_VOLUME_DOWN;
                    default:
                        return null;
                }
            case MT10GCommands.CLASS_CALL:
                if (id == MT10GCommands.ID_CALL_MUTE) {
                    return Request.CALL_SILENCE;
                }
                return id == MT10GCommands.ID_CALL_REJECT ? Request.CALL_REJECT : null;
            case MT10GCommands.CLASS_FIND:
                if (id == MT10GCommands.ID_FIND_PHONE_START) {
                    return Request.FIND_PHONE_START;
                }
                return id == MT10GCommands.ID_FIND_PHONE_CANCEL ? Request.FIND_PHONE_STOP : null;
            case MT10GCommands.CLASS_CAMERA:
                switch (id) {
                    case MT10GCommands.ID_CAMERA_OPEN:
                        return Request.CAMERA_OPEN;
                    case MT10GCommands.ID_CAMERA_TAKE:
                        return Request.CAMERA_SHOOT;
                    case MT10GCommands.ID_CAMERA_EXIT:
                        return Request.CAMERA_EXIT;
                    default:
                        return null;
                }
            default:
                return null;
        }
    }

    /** Artist and title as the music screen takes them: one length byte then the text, twice. */
    public static byte[] musicInfo(@Nullable final String artist, @Nullable final String title) {
        final byte[] a = utf8(artist, MAX_MUSIC_TEXT);
        final byte[] t = utf8(title, MAX_MUSIC_TEXT);
        final byte[] out = new byte[a.length + t.length + 2];
        out[0] = (byte) a.length;
        System.arraycopy(a, 0, out, 1, a.length);
        out[1 + a.length] = (byte) t.length;
        System.arraycopy(t, 0, out, 2 + a.length, t.length);
        return out;
    }

    public static byte[] playState(final boolean playing) {
        return new byte[]{(byte) (playing ? 1 : 0)};
    }

    /** The name or number shown while the phone rings. */
    public static byte[] caller(@Nullable final String nameOrNumber) {
        return utf8(nameOrNumber, MAX_CALLER);
    }

    /** UTF-8 of {@code text}, cut to at most {@code maxBytes} without splitting a character. */
    private static byte[] utf8(@Nullable final String text, final int maxBytes) {
        if (text == null || text.isEmpty()) {
            return new byte[0];
        }
        final byte[] all = text.getBytes(StandardCharsets.UTF_8);
        if (all.length <= maxBytes) {
            return all;
        }
        int end = maxBytes;
        // a continuation byte is 10xxxxxx: step back to the start of the character that would be split
        while (end > 0 && (all[end] & 0xC0) == 0x80) {
            end--;
        }
        return Arrays.copyOf(all, end);
    }
}
