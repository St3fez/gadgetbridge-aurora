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

import nodomain.freeyourgadget.gadgetbridge.model.NotificationType;

/** Which phone notifications are worth sending to the watch. */
public final class MT10GNotifications {
    /** Both are noisy on a wrist, so they are off until the user turns them on in the device settings. */
    public static final boolean DEFAULT_WHATSAPP = false;
    public static final boolean DEFAULT_SMS = false;

    private MT10GNotifications() {
    }

    /**
     * WhatsApp needs {@code whatsapp}; SMS (the stock messages app and Google Messages) needs {@code sms};
     * everything else is always forwarded.
     */
    public static boolean shouldForward(@Nullable final NotificationType type, final boolean whatsapp, final boolean sms) {
        if (type == NotificationType.WHATSAPP) {
            return whatsapp;
        }
        if (type == NotificationType.GENERIC_SMS || type == NotificationType.GOOGLE_MESSENGER) {
            return sms;
        }
        return true;
    }
}
