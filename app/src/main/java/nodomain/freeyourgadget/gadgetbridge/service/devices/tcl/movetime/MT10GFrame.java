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
import java.util.Arrays;
import java.util.List;

/**
 * Wire format of the TCL MOVETIME MT10G, as observed on the watch.
 *
 * <pre>
 * frame   = 20-byte header + payload
 * header  = [0..1] BA AB | [2..3] payload length + 10 (LE) | [6..7] destination (04 00)
 *           [8..9] source (01 00) | [12] 1 for acks | [13] 1 on error | [14..15] CRC16 (LE)
 *           [16..17] sequence (LE) | [18] command class | [19] command id
 * payload = items, each [length LE16][data]; commands always carry at least an empty item (00 00)
 * CRC     = CRC-16/ARC over (class, id, payload), 0 for acks
 * </pre>
 */
public final class MT10GFrame {
    public static final int HEADER_LENGTH = 20;

    private MT10GFrame() {
    }

    /** CRC-16/ARC (polynomial 0xA001 reflected, initial value 0). */
    public static int crc16(final byte[] data) {
        int crc = 0;
        for (final byte b : data) {
            crc ^= b & 0xFF;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xA001 : crc >>> 1;
            }
        }
        return crc & 0xFFFF;
    }

    /** Wraps one data item the way every command payload is wrapped; no data gives an empty item. */
    static byte[] wrap(@Nullable final byte[] data) {
        if (data == null || data.length == 0) {
            return new byte[]{0, 0};
        }
        final byte[] out = new byte[data.length + 2];
        out[0] = (byte) (data.length & 0xFF);
        out[1] = (byte) ((data.length >> 8) & 0xFF);
        System.arraycopy(data, 0, out, 2, data.length);
        return out;
    }

    private static byte[] header(final int seq, final int cls, final int id, final int payloadLength,
                                 final boolean ack, final int crc) {
        final byte[] h = new byte[HEADER_LENGTH];
        h[0] = (byte) 0xBA;
        h[1] = (byte) 0xAB;
        h[2] = (byte) ((payloadLength + 10) & 0xFF);
        h[3] = (byte) (((payloadLength + 10) >> 8) & 0xFF);
        h[6] = 4;
        h[8] = 1;
        h[12] = (byte) (ack ? 1 : 0);
        h[14] = (byte) (crc & 0xFF);
        h[15] = (byte) ((crc >> 8) & 0xFF);
        h[16] = (byte) (seq & 0xFF);
        h[17] = (byte) ((seq >> 8) & 0xFF);
        h[18] = (byte) cls;
        h[19] = (byte) id;
        return h;
    }

    /** Builds a command frame; {@code data} is one item (or null for none). */
    public static byte[] build(final int seq, final int cls, final int id, @Nullable final byte[] data) {
        final byte[] payload = wrap(data);
        final byte[] crcInput = new byte[payload.length + 2];
        crcInput[0] = (byte) cls;
        crcInput[1] = (byte) id;
        System.arraycopy(payload, 0, crcInput, 2, payload.length);

        final byte[] h = header(seq, cls, id, payload.length, false, crc16(crcInput));
        final byte[] frame = Arrays.copyOf(h, HEADER_LENGTH + payload.length);
        System.arraycopy(payload, 0, frame, HEADER_LENGTH, payload.length);
        return frame;
    }

    /** Builds the acknowledgement for a data frame the watch sent. */
    public static byte[] buildAck(final int seq, final int cls, final int id) {
        return header(seq, cls, id, 0, true, 0);
    }

    @Nullable
    public static Parsed parse(@Nullable final byte[] frame) {
        if (frame == null || frame.length < HEADER_LENGTH
                || (frame[0] & 0xFF) != 0xBA || (frame[1] & 0xFF) != 0xAB) {
            return null;
        }
        final int declared = payloadLength(frame, 0);
        final int end = Math.min(frame.length, HEADER_LENGTH + declared);
        return new Parsed(
                (frame[16] & 0xFF) | ((frame[17] & 0xFF) << 8),
                frame[18] & 0xFF,
                frame[19] & 0xFF,
                frame[12] == 1,
                frame[13] == 1,
                Arrays.copyOfRange(frame, HEADER_LENGTH, end));
    }

    private static int payloadLength(final byte[] buf, final int offset) {
        final int field = (buf[offset + 2] & 0xFF) | ((buf[offset + 3] & 0xFF) << 8);
        return Math.max(0, field - 10);
    }

    public static final class Parsed {
        public final int seq;
        public final int cls;
        public final int id;
        public final boolean ack;
        public final boolean error;
        public final byte[] payload;

        Parsed(final int seq, final int cls, final int id, final boolean ack, final boolean error,
               final byte[] payload) {
            this.seq = seq;
            this.cls = cls;
            this.id = id;
            this.ack = ack;
            this.error = error;
            this.payload = payload;
        }

        /** Splits the payload into its [length LE16][data] items, stopping at the first malformed one. */
        public List<byte[]> items() {
            final List<byte[]> out = new ArrayList<>();
            int i = 0;
            while (i + 2 <= payload.length) {
                final int n = (payload[i] & 0xFF) | ((payload[i + 1] & 0xFF) << 8);
                if (n == 0 || i + 2 + n > payload.length) {
                    break;
                }
                out.add(Arrays.copyOfRange(payload, i + 2, i + 2 + n));
                i += 2 + n;
            }
            return out;
        }
    }

    /** The watch notifies in 20-byte pieces; this glues them back into whole frames. */
    public static final class Reassembler {
        /** The official app never sent frames above 520 bytes; anything bigger is not a real header. */
        private static final int MAX_PAYLOAD = 600;

        private byte[] buf = new byte[0];

        public List<byte[]> feed(final byte[] chunk) {
            buf = concat(buf, chunk);
            final List<byte[]> out = new ArrayList<>();
            while (true) {
                final int start = indexOfMagic(buf);
                if (start < 0) {
                    buf = new byte[0];
                    break;
                }
                if (start > 0) {
                    buf = Arrays.copyOfRange(buf, start, buf.length);
                }
                if (buf.length < HEADER_LENGTH) {
                    break;
                }
                final int payload = payloadLength(buf, 0);
                if (payload > MAX_PAYLOAD) {
                    // not a real header (corrupted or the magic bytes appeared by chance): resync
                    buf = Arrays.copyOfRange(buf, 1, buf.length);
                    continue;
                }
                final int total = HEADER_LENGTH + payload;
                if (buf.length < total) {
                    break;
                }
                out.add(Arrays.copyOf(buf, total));
                buf = Arrays.copyOfRange(buf, total, buf.length);
            }
            return out;
        }

        private static int indexOfMagic(final byte[] b) {
            for (int i = 0; i + 1 < b.length; i++) {
                if ((b[i] & 0xFF) == 0xBA && (b[i + 1] & 0xFF) == 0xAB) {
                    return i;
                }
            }
            return -1;
        }

        private static byte[] concat(final byte[] a, final byte[] b) {
            final byte[] out = Arrays.copyOf(a, a.length + b.length);
            System.arraycopy(b, 0, out, a.length, b.length);
            return out;
        }
    }
}
