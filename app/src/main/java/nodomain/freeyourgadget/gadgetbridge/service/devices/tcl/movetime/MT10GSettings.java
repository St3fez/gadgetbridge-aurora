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

/** Watch settings Aurora can change, and what the watch says about itself. */
public final class MT10GSettings {
    /** What the watch reports about its firmware. */
    public static final class Version {
        /** Hardware or product name, for example "MT10G-2CLCWE1". */
        public final String model;
        /** The main firmware code, for example "10BF000D170705" (the last six digits are the build date). */
        public final String mainCode;

        Version(final String model, final String mainCode) {
            this.model = model;
            this.mainCode = mainCode;
        }
    }

    /** The watch has six built-in face types (classic, sport, elegant, digital, chronograph, complications). */
    public static final int FACE_TYPE_COUNT = 6;
    /** Needle (hand) styles, 0..4; the first one exists in every face type. */
    public static final int NEEDLE_COUNT = 5;

    private MT10GSettings() {
    }

    /**
     * The face descriptor the official app sent (for watches named "MOVETIME...") before a background
     * picture: 12 bytes with the face type, the needle style, the wallpaper type (2), the wallpaper index
     * (0xFF = a picture of the user), the notification icon style (2 for a picture), the home time flag
     * (0) and two zero bytes, then the picture length (little endian).
     */
    public static byte[] watchFaceData(final int faceType, final int needle, final int imageLength) {
        if (faceType < 0 || faceType >= FACE_TYPE_COUNT) {
            throw new IllegalArgumentException("Not a face type: " + faceType);
        }
        if (needle < 0 || needle >= NEEDLE_COUNT) {
            throw new IllegalArgumentException("Not a needle style: " + needle);
        }
        if (imageLength <= 0) {
            throw new IllegalArgumentException("The picture is empty");
        }
        final byte[] out = new byte[12];
        out[0] = (byte) faceType;
        out[1] = (byte) needle;
        out[2] = 2;
        out[3] = (byte) 0xFF;
        out[4] = 2;
        putInt(out, 8, imageLength);
        return out;
    }

    /**
     * The look nobody has to choose: face type 3 (digital), needle 0 (its first dial: big white digits and an
     * arc, with free space above and below for the date and the weather that Aurora paints on the picture).
     */
    public static final String DEFAULT_LOOK = "3:0";

    /**
     * The face type (0..5) and needle style (0..4) of a device setting value "faceType:needle"; the
     * default look for anything missing, broken or out of range.
     */
    public static int[] look(@Nullable final String value) {
        final int[] fallback = {3, 0};
        if (value == null) {
            return fallback;
        }
        final String[] parts = value.trim().split(":");
        if (parts.length != 2) {
            return fallback;
        }
        try {
            final int faceType = Integer.parseInt(parts[0].trim());
            final int needle = Integer.parseInt(parts[1].trim());
            if (faceType < 0 || faceType >= FACE_TYPE_COUNT || needle < 0 || needle >= NEEDLE_COUNT) {
                return fallback;
            }
            return new int[]{faceType, needle};
        } catch (final NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * The user profile the watch counts steps and calories with: 16 bytes, a leading 1, height in cm,
     * weight in kg, gender (1 male), age in years and the unit system (0 metric). Missing values get
     * the defaults of the official app, absurd ones are held inside sane limits.
     */
    public static byte[] profile(final int heightCm, final int weightKg, final boolean male, final int age) {
        final int height = heightCm <= 0 ? (male ? 170 : 160) : clamp(heightCm, 50, 250);
        final int weight = weightKg <= 0 ? (male ? 70 : 50) : clamp(weightKg, 20, 250);
        final byte[] out = new byte[16];
        out[0] = 1;
        putInt(out, 4, height);
        putInt(out, 8, weight);
        out[12] = (byte) (male ? 1 : 0);
        out[13] = (byte) clamp(age, 1, 120);
        return out;
    }

    /** The daily goals: steps, calories, distance (m), active seconds and sleep seconds, each little endian. */
    public static byte[] target(final int steps, final int sleepHours) {
        final int goalSteps = steps <= 0 ? 10000 : clamp(steps, 1000, 100000);
        final int goalSleepHours = sleepHours <= 0 ? 8 : clamp(sleepHours, 4, 12);
        final byte[] out = new byte[20];
        putInt(out, 0, goalSteps);
        putInt(out, 4, 500);
        putInt(out, 8, 5000);
        putInt(out, 12, 3600);
        putInt(out, 16, goalSleepHours * 3600);
        return out;
    }

    /** An on/off switch of a watch feature (music, camera and video screens). */
    public static byte[] featureSwitch(final boolean on) {
        return new byte[]{(byte) (on ? 1 : 0)};
    }

    private static int clamp(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void putInt(final byte[] out, final int offset, final int value) {
        out[offset] = (byte) value;
        out[offset + 1] = (byte) (value >> 8);
        out[offset + 2] = (byte) (value >> 16);
        out[offset + 3] = (byte) (value >> 24);
    }

    /** The do not disturb schedule; while enabled the watch stays silent between the two times. */
    public static byte[] blockMode(final boolean enabled, final int startHour, final int startMinute,
                                   final int endHour, final int endMinute) {
        checkTime(startHour, startMinute);
        checkTime(endHour, endMinute);
        return new byte[]{1, (byte) (enabled ? 1 : 0), (byte) startHour, (byte) startMinute,
                (byte) endHour, (byte) endMinute};
    }

    private static void checkTime(final int hour, final int minute) {
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            throw new IllegalArgumentException("Not a time of day: " + hour + ":" + minute);
        }
    }

    /** Reads the watch's firmware description (fields separated by "@"), or null when it is not one. */
    @Nullable
    public static Version parseVersion(@Nullable final byte[] item) {
        if (item == null || item.length == 0) {
            return null;
        }
        final String text = new String(item, StandardCharsets.US_ASCII).trim().replace("\0", "");
        final String[] fields = text.split("@");
        if (fields.length < 2 || fields[0].isEmpty()) {
            return null;
        }
        for (int i = 1; i < fields.length; i++) {
            if (fields[i].length() > 1 && fields[i].charAt(0) == 'M') {
                return new Version(fields[0], fields[i].substring(1));
            }
        }
        return null;
    }
}
