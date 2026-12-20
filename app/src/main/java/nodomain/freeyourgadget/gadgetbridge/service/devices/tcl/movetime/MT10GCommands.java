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

/** Command classes/ids of the MT10G and the closed list of the ones Aurora may send. */
public final class MT10GCommands {
    public static final int CLASS_ACCOUNT = 86;
    public static final int ID_BIND = 1;
    public static final int ID_LOGIN = 2;

    public static final int CLASS_SETTINGS = 87;
    public static final int ID_SET_TIME = 4;
    public static final int ID_BATTERY = 8;
    /** Do not disturb schedule: [1, on, start hour, start minute, end hour, end minute]. */
    public static final int ID_BLOCK_MODE = 14;
    public static final int ID_PROFILE = 5;
    public static final int ID_TARGET = 10;
    public static final int ID_MUSIC_SWITCH = 134;
    public static final int ID_CAMERA_SWITCH = 135;
    public static final int ID_VIDEO_SWITCH = 137;
    /** Read-only: the watch answers with its firmware description. */
    public static final int ID_MAINCODE_VERSION = 114;
    /**
     * Background picture of the watch face (watches named "MOVETIME...", the type 2 flow of the official
     * app): the face descriptor with the picture length, the JPEG in chunks, then the end.
     */
    public static final int ID_WATCH_FACE_DATA = 152;
    /** Start of a picture in the older (type 1) flow: not used for the MT10G and not allowed. */
    public static final int ID_WALLPAPER_START = 144;
    public static final int ID_WALLPAPER_DATA = 145;
    public static final int ID_WALLPAPER_END = 146;

    public static final int CLASS_NOTIFICATION = 81;
    public static final int ID_NOTIFICATION_POST = 128;
    public static final int ID_NOTIFICATION_STATUS = 131;

    /** The watch asks for these; Aurora answers (or pushes) using the same class and id. */
    public static final int CLASS_WEATHER = 96;
    public static final int ID_WEATHER_LOCATION = 1;
    public static final int ID_WEATHER_CURRENT = 2;
    public static final int ID_WEATHER_HOURLY = 3;
    public static final int ID_WEATHER_DAILY = 4;
    public static final int ID_WEATHER_INFO = 5;
    public static final int ID_WEATHER_ERROR = 6;
    public static final int ID_WEATHER_LOCATION_KEY = 7;

    /** History sync: Aurora asks (32), the watch pushes blocks (33) and Aurora answers each one with 33. */
    public static final int CLASS_HEALTH = 77;
    public static final int ID_SYNC_BEGIN = 32;
    public static final int ID_SYNC_DATA = 33;
    public static final int ID_SYNC_END = 34;
    /** Realtime switch (1 = the watch pushes data as it happens, 0 = normal). Only the workout mode sends it. */
    public static final int ID_SET_SYNC = 3;
    /** Asks for the realtime workout data (distance, speed, heart rate); the watch answers with the same id. */
    public static final int ID_WORKOUT_REALTIME = 11;

    /** Remote camera: the watch asks (1..3), Aurora answers (100..103). */
    public static final int CLASS_CAMERA = 74;
    public static final int ID_CAMERA_OPEN = 1;
    public static final int ID_CAMERA_TAKE = 2;
    public static final int ID_CAMERA_EXIT = 3;
    public static final int ID_CAMERA_OPENED = 100;
    public static final int ID_CAMERA_CLOSED = 101;
    public static final int ID_CAMERA_TAKEN = 102;
    public static final int ID_CAMERA_FAILED = 103;

    /** Music: the watch sends the keys (1..8), Aurora sends the track (100) and the play state (101). */
    public static final int CLASS_MEDIA = 75;
    public static final int ID_MEDIA_OPEN = 1;
    public static final int ID_MEDIA_PLAY = 2;
    public static final int ID_MEDIA_PAUSE = 3;
    public static final int ID_MEDIA_STOP = 4;
    public static final int ID_MEDIA_NEXT = 5;
    public static final int ID_MEDIA_PREVIOUS = 6;
    public static final int ID_MEDIA_VOLUME_UP = 7;
    public static final int ID_MEDIA_VOLUME_DOWN = 8;
    public static final int ID_MEDIA_INFO = 100;
    public static final int ID_MEDIA_STATE = 101;

    /** Calls: Aurora tells the watch (100, 101, 103), the watch can silence or reject (1, 2). */
    public static final int CLASS_CALL = 80;
    public static final int ID_CALL_MUTE = 1;
    public static final int ID_CALL_REJECT = 2;
    public static final int ID_CALL_ACCEPTED = 100;
    public static final int ID_CALL_ENDED = 101;
    public static final int ID_CALL_RINGING = 103;

    /** Find my phone (the watch asks, 1 and 3) and find my watch (Aurora asks, 6 and 8). */
    public static final int CLASS_FIND = 82;
    public static final int ID_FIND_PHONE_START = 1;
    public static final int ID_FIND_PHONE_CANCEL = 3;
    public static final int ID_FIND_WATCH_START = 6;
    public static final int ID_FIND_WATCH_CANCEL = 8;

    private MT10GCommands() {
    }

    /**
     * Only these commands are ever written to the watch. Firmware update, formatting, factory reset,
     * memory dump and unbinding are deliberately absent.
     */
    public static boolean isAllowed(final int cls, final int id) {
        switch (cls) {
            case CLASS_ACCOUNT:
                return id == ID_BIND || id == ID_LOGIN;
            case CLASS_SETTINGS:
                return id == ID_SET_TIME || id == ID_BATTERY || id == ID_BLOCK_MODE || id == ID_MAINCODE_VERSION
                        || id == ID_PROFILE || id == ID_TARGET
                        || id == ID_MUSIC_SWITCH || id == ID_CAMERA_SWITCH || id == ID_VIDEO_SWITCH
                        || id == ID_WATCH_FACE_DATA || id == ID_WALLPAPER_DATA || id == ID_WALLPAPER_END;
            case CLASS_NOTIFICATION:
                return id == ID_NOTIFICATION_POST || id == ID_NOTIFICATION_STATUS;
            case CLASS_WEATHER:
                return id >= ID_WEATHER_LOCATION && id <= ID_WEATHER_LOCATION_KEY;
            case CLASS_HEALTH:
                return id == ID_SYNC_BEGIN || id == ID_SYNC_DATA || id == ID_SET_SYNC || id == ID_WORKOUT_REALTIME
                        || id == MT10GRealtime.ID_SPORT || id == MT10GRealtime.ID_SLEEP;
            case MT10GCalendar.CLASS_CALENDAR:
                return id == MT10GCalendar.ID_ADD || id == MT10GCalendar.ID_UPDATE
                        || id == MT10GCalendar.ID_SYNC_END || id == MT10GCalendar.ID_DELETE;
            case CLASS_MEDIA:
                return id == ID_MEDIA_INFO || id == ID_MEDIA_STATE;
            case CLASS_CALL:
                return id == ID_CALL_ACCEPTED || id == ID_CALL_ENDED || id == ID_CALL_RINGING;
            case CLASS_FIND:
                return id == ID_FIND_WATCH_START || id == ID_FIND_WATCH_CANCEL;
            case CLASS_CAMERA:
                return id >= ID_CAMERA_OPENED && id <= ID_CAMERA_FAILED;
            case MT10GWifi.CLASS_WIFI:
                return id == MT10GWifi.ID_PASSWORD; // the password the user typed for the network the watch asked about
            default:
                return false;
        }
    }
}
