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

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only exploration of the hidden parts of the MT10G protocol the official app only uses from its
 * secret test menu: the band file system read (class 65) and the factory interface (class 66).
 * <p>
 * Nothing here writes to the watch. The closed list in {@link #isProbeAllowed} has the file system read
 * (start, data request, end) and four factory reads (echo, rom, serial number, read flag); the factory
 * writes, the tests that run on the band, the memory dump, the firmware update and the factory reset are
 * not on it. This class only decides what to send next and keeps what the watch answers; the device
 * support does the Bluetooth part.
 */
public final class MT10GProbe {
    public static final int CLASS_DEBUG = 65;
    public static final int ID_FS_START = 32;
    public static final int ID_FS_DATA = 33;
    public static final int ID_FS_END = 34;
    public static final int CLASS_FACTORY = 66;

    /** Echo, rom, serial number, read flag. */
    private static final int[] FACTORY_READS = {1, 2, 7, 8};

    /** A file system read stops here, however big the watch says the file is. */
    public static final int MAX_FS_BYTES = 1024 * 1024;

    /** One command to write to the watch; {@code data} null sends the empty item. */
    public static final class Step {
        public final int cls;
        public final int id;
        @Nullable
        public final byte[] data;

        Step(final int cls, final int id, @Nullable final byte[] data) {
            this.cls = cls;
            this.id = id;
            this.data = data;
        }
    }

    /** Starts the manual test on the band (driven from the watch screen); the only command that starts something. */
    public static final int ID_FACTORY_TEST_MANUAL = 3;
    private static final int ID_FACTORY_READ_FLAG = 8;
    private static final long FS_TIMEOUT_MS = 20000L;
    private static final long FACTORY_TIMEOUT_MS = 4000L;
    /** After the test start, the probe only listens for this long. */
    private static final long TEST_LISTEN_MS = 15000L;

    private enum Mode {IDLE, FS_START, FS_READING, FACTORY, TEST_FLAG, TEST_LISTEN, DONE}

    private Mode mode = Mode.IDLE;
    private boolean success;
    @Nullable
    private String failure;
    private int expected;
    private ByteArrayOutputStream fs = new ByteArrayOutputStream();
    private int factoryIndex;
    private final StringBuilder factoryLog = new StringBuilder();

    /** The commands the probe may write to the watch, and nothing else. */
    public static boolean isProbeAllowed(final int cls, final int id) {
        if (cls == CLASS_DEBUG) {
            return id == ID_FS_START || id == ID_FS_DATA || id == ID_FS_END;
        }
        if (cls == CLASS_FACTORY) {
            for (final int read : FACTORY_READS) {
                if (read == id) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The one command outside the read-only list that may be written, and only through
     * {@link #startFactoryTest()}: the manual test, which shows its test screens on the watch. The automatic
     * test (it may write results), the one driven by the phone and every write are not allowed.
     */
    public static boolean isTestAllowed(final int cls, final int id) {
        return cls == CLASS_FACTORY && id == ID_FACTORY_TEST_MANUAL;
    }

    /** What the status byte of the file system start answer means (names from the official app's debug screen). */
    public static String statusName(final int code) {
        switch (code) {
            case 0:
                return "OK";
            case 1:
                return "KO";
            case 2:
                return "GET_NOT_ENABLE";
            case 3:
                return "DIR_READ_ERR";
            case 4:
                return "FILE_READ_ERR";
            case 5:
                return "MALLOC_ERR";
            case 6:
                return "ERR_MAX";
            default:
                return "UNKNOWN(" + code + ")";
        }
    }

    // ---- state ----------------------------------------------------------------------------------

    public boolean isActive() {
        return mode != Mode.IDLE && mode != Mode.DONE;
    }

    public boolean isFinished() {
        return mode == Mode.DONE;
    }

    public boolean isSuccess() {
        return mode == Mode.DONE && success;
    }

    @Nullable
    public String failure() {
        return failure;
    }

    /** How many bytes the read will fetch (the size the watch reported, held at {@link #MAX_FS_BYTES}). */
    public int expectedBytes() {
        return expected;
    }

    public byte[] bandFsBytes() {
        return fs.toByteArray();
    }

    public String factoryLog() {
        return factoryLog.toString();
    }

    // ---- file system read -------------------------------------------------------------------------

    /** Starts the band file system read: the start command first, the watch answers its status and size. */
    public List<Step> startBandFs() {
        reset();
        mode = Mode.FS_START;
        return Collections.singletonList(new Step(CLASS_DEBUG, ID_FS_START, null));
    }

    // ---- factory interface ------------------------------------------------------------------------

    /** Starts the factory reads, one command at a time: the next one goes out when the watch answered or timed out. */
    public List<Step> startFactory() {
        reset();
        mode = Mode.FACTORY;
        factoryIndex = 0;
        return Collections.singletonList(factoryStep());
    }

    private Step factoryStep() {
        return new Step(CLASS_FACTORY, FACTORY_READS[factoryIndex], null);
    }

    /**
     * Starts the manual factory test: the flag is read first (to compare afterwards), then the test is
     * started, then the probe only listens and keeps every factory frame the watch sends.
     */
    public List<Step> startFactoryTest() {
        reset();
        mode = Mode.TEST_FLAG;
        return Collections.singletonList(new Step(CLASS_FACTORY, ID_FACTORY_READ_FLAG, null));
    }

    private List<Step> startTestNow() {
        mode = Mode.TEST_LISTEN;
        return Collections.singletonList(new Step(CLASS_FACTORY, ID_FACTORY_TEST_MANUAL, null));
    }

    /** How long to wait for the watch in the current phase before {@link #onTimeout()} or {@link #abort}. */
    public long timeoutMillis() {
        switch (mode) {
            case FS_START:
            case FS_READING:
                return FS_TIMEOUT_MS;
            case TEST_LISTEN:
                return TEST_LISTEN_MS;
            default:
                return FACTORY_TIMEOUT_MS;
        }
    }

    // ---- input ----------------------------------------------------------------------------------

    /** A frame from the watch with its first data item (null or empty for none). */
    public List<Step> onFrame(final int cls, final int id, @Nullable final byte[] firstItem) {
        return onFrame(cls, id, Collections.singletonList(firstItem == null ? new byte[0] : firstItem));
    }

    public List<Step> onFrame(final int cls, final int id, final List<byte[]> items) {
        final byte[] first = items.isEmpty() ? new byte[0] : items.get(0);
        switch (mode) {
            case FS_START:
                if (cls == CLASS_DEBUG && id == ID_FS_START) {
                    return onFsStart(first);
                }
                return Collections.emptyList();
            case FS_READING:
                if (cls == CLASS_DEBUG && id == ID_FS_DATA) {
                    return onFsData(first);
                }
                return Collections.emptyList();
            case FACTORY:
                if (cls == CLASS_FACTORY && id == FACTORY_READS[factoryIndex]) {
                    factoryLog.append(CLASS_FACTORY).append('/').append(id).append(" items=").append(items.size())
                            .append(": ").append(hexItems(items)).append('\n');
                    return nextFactory();
                }
                return Collections.emptyList();
            case TEST_FLAG:
                if (cls == CLASS_FACTORY && id == ID_FACTORY_READ_FLAG) {
                    factoryLog.append("flag before: ").append(CLASS_FACTORY).append('/').append(id).append(" items=")
                            .append(items.size()).append(": ").append(hexItems(items)).append('\n');
                    return startTestNow();
                }
                return Collections.emptyList();
            case TEST_LISTEN:
                if (cls == CLASS_FACTORY) {
                    factoryLog.append(CLASS_FACTORY).append('/').append(id).append(" items=").append(items.size())
                            .append(": ").append(hexItems(items)).append('\n');
                }
                return Collections.emptyList();
            default:
                return Collections.emptyList();
        }
    }

    /** The watch did not answer in time: note it and go on (or, after the test start, end the listening). */
    public List<Step> onTimeout() {
        if (mode == Mode.TEST_FLAG) {
            factoryLog.append("flag before: ").append(CLASS_FACTORY).append('/').append(ID_FACTORY_READ_FLAG)
                    .append(": no answer\n");
            return startTestNow();
        }
        if (mode == Mode.TEST_LISTEN) {
            factoryLog.append("listening window over\n");
            finish(true, null);
            return Collections.emptyList();
        }
        if (mode != Mode.FACTORY) {
            return Collections.emptyList();
        }
        factoryLog.append(CLASS_FACTORY).append('/').append(FACTORY_READS[factoryIndex]).append(": no answer\n");
        return nextFactory();
    }

    /**
     * Gives up. A file system read that was started is closed with the end command so that the watch
     * does not stay in its dump mode; nothing is sent when nothing was started.
     */
    public List<Step> abort(final String reason) {
        final boolean needsEnd = mode == Mode.FS_START || mode == Mode.FS_READING;
        if (mode == Mode.IDLE || mode == Mode.DONE) {
            return Collections.emptyList();
        }
        finish(false, reason);
        return needsEnd ? Collections.singletonList(new Step(CLASS_DEBUG, ID_FS_END, null)) : Collections.<Step>emptyList();
    }

    // ---- internals --------------------------------------------------------------------------------

    private void reset() {
        mode = Mode.IDLE;
        success = false;
        failure = null;
        expected = 0;
        fs = new ByteArrayOutputStream();
        factoryIndex = 0;
        factoryLog.setLength(0);
    }

    private void finish(final boolean ok, @Nullable final String why) {
        mode = Mode.DONE;
        success = ok;
        failure = ok ? null : why;
    }

    private List<Step> onFsStart(final byte[] reply) {
        if (reply.length < 1) {
            finish(false, "empty start answer");
            return Collections.emptyList();
        }
        final int status = reply[0] & 0xFF;
        if (status != 0) {
            finish(false, statusName(status));
            return Collections.emptyList();
        }
        if (reply.length < 5) {
            finish(false, "start answer too short");
            return Collections.emptyList();
        }
        final long size = (reply[1] & 0xFFL) | ((reply[2] & 0xFFL) << 8) | ((reply[3] & 0xFFL) << 16) | ((reply[4] & 0xFFL) << 24);
        if (size <= 0) {
            finish(false, "the watch reports an empty file (size 0)");
            return Collections.emptyList();
        }
        expected = (int) Math.min(size, MAX_FS_BYTES);
        mode = Mode.FS_READING;
        return Collections.singletonList(new Step(CLASS_DEBUG, ID_FS_DATA, littleEndian(0)));
    }

    private List<Step> onFsData(final byte[] block) {
        if (block.length == 0) {
            finish(false, "empty data block");
            return Collections.singletonList(new Step(CLASS_DEBUG, ID_FS_END, null));
        }
        final int room = expected - fs.size();
        fs.write(block, 0, Math.min(block.length, room));
        if (fs.size() >= expected) {
            finish(true, null);
            return Collections.singletonList(new Step(CLASS_DEBUG, ID_FS_END, null));
        }
        return Collections.singletonList(new Step(CLASS_DEBUG, ID_FS_DATA, littleEndian(fs.size())));
    }

    private List<Step> nextFactory() {
        factoryIndex++;
        if (factoryIndex >= FACTORY_READS.length) {
            finish(true, null);
            return Collections.emptyList();
        }
        final List<Step> steps = new ArrayList<>(1);
        steps.add(factoryStep());
        return steps;
    }

    private static byte[] littleEndian(final int value) {
        return new byte[]{(byte) value, (byte) (value >> 8), (byte) (value >> 16), (byte) (value >> 24)};
    }

    private static String hexItems(final List<byte[]> items) {
        final StringBuilder out = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                out.append(" | ");
            }
            final byte[] item = items.get(i);
            for (int j = 0; j < item.length; j++) {
                if (j > 0) {
                    out.append(' ');
                }
                out.append(String.format("%02x", item[j] & 0xFF));
            }
        }
        return out.toString();
    }
}
