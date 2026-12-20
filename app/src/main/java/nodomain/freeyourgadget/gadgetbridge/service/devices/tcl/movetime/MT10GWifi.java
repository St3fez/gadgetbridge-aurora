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
import java.util.regex.Pattern;

/**
 * Wi-Fi set-up of the watch: the watch scans for networks on its own screen and, when its owner picks one,
 * asks the phone for the password (class 112, id 1, the item is the network name); the phone answers with
 * class 112, id 2 carrying [name length][name][password length][password]. The watch uses the network to
 * download its own firmware updates.
 */
public final class MT10GWifi {
    public static final int CLASS_WIFI = 112;
    /** The watch asks for the password of a network. */
    public static final int ID_REQUEST = 1;
    /** The phone sends the name and password. */
    public static final int ID_PASSWORD = 2;

    private static final int MAX_SSID_BYTES = 32;
    /** The rule of the official app: 8 to 33 printable ASCII characters, no spaces. */
    private static final Pattern PASSWORD = Pattern.compile("[\\x21-\\x7E]{8,33}");

    private MT10GWifi() {
    }

    /**
     * The network name in the item of a request: its first byte is the length of the name, followed by the
     * name and a zero. Anything that does not fit that layout is read the way the official app did, as text
     * with the control characters trimmed. Null when there is no usable name.
     */
    @Nullable
    public static String parseSsid(@Nullable final byte[] item) {
        if (item == null || item.length == 0) {
            return null;
        }
        final int length = item[0] & 0xFF;
        String name = null;
        if (length > 0 && 1 + length <= item.length) {
            name = new String(item, 1, length, StandardCharsets.UTF_8);
        }
        if (name == null) {
            name = new String(item, StandardCharsets.UTF_8).trim();
        }
        return name.trim().isEmpty() ? null : name;
    }

    public static boolean isValidPassword(@Nullable final String password) {
        return password != null && PASSWORD.matcher(password).matches();
    }

    /** The payload of the answer: [name length][name][password length][password]. */
    public static byte[] passwordPayload(final String ssid, final String password) {
        final byte[] name = ssid.getBytes(StandardCharsets.UTF_8);
        if (name.length == 0 || name.length > MAX_SSID_BYTES) {
            throw new IllegalArgumentException("A network name has 1 to 32 bytes");
        }
        if (!isValidPassword(password)) {
            throw new IllegalArgumentException("The password must be 8 to 33 printable characters without spaces");
        }
        final byte[] secret = password.getBytes(StandardCharsets.US_ASCII);
        final byte[] out = new byte[name.length + secret.length + 2];
        out[0] = (byte) name.length;
        System.arraycopy(name, 0, out, 1, name.length);
        out[1 + name.length] = (byte) secret.length;
        System.arraycopy(secret, 0, out, 2 + name.length, secret.length);
        return out;
    }

    /** A name and password typed in the notification, waiting for the device support to send them. */
    public static final class Pending {
        public final String ssid;
        public final String password;

        Pending(final String ssid, final String password) {
            this.ssid = ssid;
            this.password = password;
        }
    }

    private static Pending pending;

    /**
     * Hands a password from the notification to the device support. It lives only in memory and is
     * dropped as soon as it is taken: it is never written to a file, a preference or the log.
     */
    public static synchronized void offer(final String ssid, final String password) {
        pending = new Pending(ssid, password);
    }

    @Nullable
    public static synchronized Pending take() {
        final Pending out = pending;
        pending = null;
        return out;
    }
}
