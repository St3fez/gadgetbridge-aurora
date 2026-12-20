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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import nodomain.freeyourgadget.gadgetbridge.model.NotificationType;

public class MT10GNotificationsTest {
    @Test
    public void whatsAppAndSmsAreOffByDefault() {
        assertFalse(MT10GNotifications.DEFAULT_WHATSAPP);
        assertFalse(MT10GNotifications.DEFAULT_SMS);
    }

    @Test
    public void whatsAppIsHeldBackUnlessAllowed() {
        assertFalse(MT10GNotifications.shouldForward(NotificationType.WHATSAPP, false, false));
        assertFalse(MT10GNotifications.shouldForward(NotificationType.WHATSAPP, false, true));
        assertTrue(MT10GNotifications.shouldForward(NotificationType.WHATSAPP, true, false));
    }

    @Test
    public void smsIsHeldBackUnlessAllowed() {
        assertFalse(MT10GNotifications.shouldForward(NotificationType.GENERIC_SMS, false, false));
        assertFalse(MT10GNotifications.shouldForward(NotificationType.GENERIC_SMS, true, false));
        assertTrue(MT10GNotifications.shouldForward(NotificationType.GENERIC_SMS, false, true));
    }

    @Test
    public void theMessagesAppOfGoogleCountsAsSms() {
        assertFalse(MT10GNotifications.shouldForward(NotificationType.GOOGLE_MESSENGER, true, false));
        assertTrue(MT10GNotifications.shouldForward(NotificationType.GOOGLE_MESSENGER, false, true));
    }

    @Test
    public void everythingElseIsAlwaysForwarded() {
        assertTrue(MT10GNotifications.shouldForward(NotificationType.TELEGRAM, false, false));
        assertTrue(MT10GNotifications.shouldForward(NotificationType.GENERIC_EMAIL, false, false));
        assertTrue(MT10GNotifications.shouldForward(NotificationType.GENERIC_PHONE, false, false));
        assertTrue(MT10GNotifications.shouldForward(NotificationType.SIGNAL, false, false));
        assertTrue(MT10GNotifications.shouldForward(null, false, false));
    }
}
