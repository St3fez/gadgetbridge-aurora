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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Sends a JPEG to the MT10G as its watch face background: face descriptor, one chunk per acknowledgement, end. */
public final class MT10GWallpaperTransfer {
    public static final int CHUNK_SIZE = 498;
    public static final int MAX_BYTES = 262144;

    /** One command to write to the watch (class 87). */
    public static final class Command {
        public final int id;
        @Nullable
        public final byte[] payload;

        Command(final int id, @Nullable final byte[] payload) {
            this.id = id;
            this.payload = payload;
        }
    }

    private enum State {IDLE, SENDING, ENDING, DONE}

    private final byte[] jpeg;
    private final int faceType;
    private final int needle;
    private int sent = 0;
    private State state = State.IDLE;

    /** The first face type. */
    public MT10GWallpaperTransfer(final byte[] jpeg) {
        this(jpeg, 0);
    }

    /** Needle style 0 (dark hands). */
    public MT10GWallpaperTransfer(final byte[] jpeg, final int faceType) {
        this(jpeg, faceType, 0);
    }

    /**
     * @param faceType which of the six built-in faces (0..5) the picture is shown behind
     * @param needle   the needle (hand) style, 0..4
     * @throws IllegalArgumentException when the bytes are not a JPEG, or empty, or too big for the watch,
     *                                  or the face type or needle style does not exist
     */
    public MT10GWallpaperTransfer(final byte[] jpeg, final int faceType, final int needle) {
        if (faceType < 0 || faceType >= MT10GSettings.FACE_TYPE_COUNT) {
            throw new IllegalArgumentException("Not a face type: " + faceType);
        }
        if (needle < 0 || needle >= MT10GSettings.NEEDLE_COUNT) {
            throw new IllegalArgumentException("Not a needle style: " + needle);
        }
        this.faceType = faceType;
        this.needle = needle;
        if (jpeg == null || jpeg.length < 2) {
            throw new IllegalArgumentException("The picture is empty");
        }
        if (jpeg.length > MAX_BYTES) {
            throw new IllegalArgumentException("The picture is too big for the watch: " + jpeg.length + " bytes");
        }
        if ((jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            throw new IllegalArgumentException("The picture is not a JPEG");
        }
        this.jpeg = jpeg;
    }

    private Command nextChunk() {
        final int length = Math.min(CHUNK_SIZE, jpeg.length - sent);
        final byte[] chunk = new byte[length];
        System.arraycopy(jpeg, sent, chunk, 0, length);
        sent += length;
        return new Command(MT10GCommands.ID_WALLPAPER_DATA, chunk);
    }

    /** The face descriptor (which carries the length of the picture), then the first chunk. */
    public List<Command> begin() {
        state = State.SENDING;
        sent = 0;
        final List<Command> out = new ArrayList<>();
        out.add(new Command(MT10GCommands.ID_WATCH_FACE_DATA, MT10GSettings.watchFaceData(faceType, needle, jpeg.length)));
        out.add(nextChunk());
        return out;
    }

    /** The watch took the last chunk: the next one, or the end once everything has been sent. */
    public List<Command> onChunkAcknowledged() {
        if (state != State.SENDING) {
            return Collections.emptyList();
        }
        if (sent < jpeg.length) {
            return Collections.singletonList(nextChunk());
        }
        state = State.ENDING;
        return Collections.singletonList(new Command(MT10GCommands.ID_WALLPAPER_END, null));
    }

    public void onEndAcknowledged() {
        if (state == State.ENDING) {
            state = State.DONE;
        }
    }

    public boolean isFinished() {
        return state == State.DONE;
    }

    public int percent() {
        return (int) (sent * 100L / jpeg.length);
    }
}
