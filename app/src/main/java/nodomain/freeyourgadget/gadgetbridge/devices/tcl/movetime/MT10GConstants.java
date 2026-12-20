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
package nodomain.freeyourgadget.gadgetbridge.devices.tcl.movetime;

import java.util.UUID;

public final class MT10GConstants {
    /** Vendor service of the MOVETIME watches; the watch advertises as "MOVETIME Smartwatch-XXXX". */
    public static final UUID UUID_SERVICE = UUID.fromString("bfcce9a0-e479-11e3-ac10-0800200c9a66");
    /** Commands go here (write without response). */
    public static final UUID UUID_CHARACTERISTIC_WRITE = UUID.fromString("bfcce9a1-e479-11e3-ac10-0800200c9a66");
    /** Replies and events come back here (notifications, 20 bytes at a time). */
    public static final UUID UUID_CHARACTERISTIC_NOTIFY = UUID.fromString("bfcce9a2-e479-11e3-ac10-0800200c9a66");

    public static final String DEVICE_NAME_PREFIX = "MOVETIME Smartwatch";

    /**
     * The watch remembers one bound user name. This is the neutral name it was bound to on
     * 2026-11-17; if the watch does not know it (login code 1), Aurora binds it again.
     */
    public static final String BIND_USER = "openwatch";
    public static final String BIND_PHONE_NAME = "Aurora";

    /** Device setting: the built-in watch face and style a background picture is shown behind ("faceType:needle"). */
    public static final String PREF_WATCH_LOOK = "pref_mt10g_watch_look";
    /** Device settings: forward WhatsApp and SMS notifications to the watch (both off by default). */
    public static final String PREF_NOTIFY_WHATSAPP = "pref_mt10g_notify_whatsapp";
    public static final String PREF_NOTIFY_SMS = "pref_mt10g_notify_sms";
    /** Device setting: paint the date and the weather on the background picture (see MT10GFaceOverlay). */
    public static final String PREF_FACE_OVERLAY = "pref_mt10g_face_overlay";
    public static final boolean DEFAULT_FACE_OVERLAY = true;
    /** Device setting: whose battery level is painted on the picture (needs the overlay): watch, phone or off. */
    public static final String PREF_FACE_BATTERY = "pref_mt10g_face_battery";
    public static final String FACE_BATTERY_WATCH = "watch";
    public static final String FACE_BATTERY_PHONE = "phone";
    public static final String DEFAULT_FACE_BATTERY = FACE_BATTERY_WATCH;
    /** Buttons of the read-only diagnostics screen (see MT10GProbe): one tap starts one probe. */
    public static final String PREF_PROBE_BANDFS = "pref_mt10g_probe_bandfs";
    public static final String PREF_PROBE_FACTORY = "pref_mt10g_probe_factory";
    /** Starts the manual factory test on the watch (asks for confirmation first). */
    public static final String PREF_PROBE_TEST = "pref_mt10g_probe_test";
    /** Internal trigger, not a setting: the workout button of the device card switches the workout mode. */
    public static final String PREF_WORKOUT_TOGGLE = "pref_mt10g_workout_toggle";
    /** Internal trigger, not a setting: the Wi-Fi password typed in the notification is waiting to be sent. */
    public static final String PREF_WIFI_SEND = "pref_mt10g_wifi_send";
    /** Kept by Aurora itself, not settings: what is painted on the picture the watch has, and when it was sent. */
    public static final String PREF_FACE_LAST_INFO = "mt10g_face_last_info";
    public static final String PREF_FACE_LAST_SENT = "mt10g_face_last_sent";
    /** The look ("faceType:needle") the picture on the watch was sent with: a different look picked later is sent again. */
    public static final String PREF_FACE_LAST_LOOK = "mt10g_face_last_look";

    /** The watch notifies in 20-byte pieces, so commands are written in pieces of the same size. */
    public static final int WRITE_CHUNK = 20;

    /** Notification types the watch has been seen to display. */
    public static final int NOTIFICATION_TYPE_MISSED_CALL = 1;
    public static final int NOTIFICATION_TYPE_SMS = 7;

    private MT10GConstants() {
    }
}
