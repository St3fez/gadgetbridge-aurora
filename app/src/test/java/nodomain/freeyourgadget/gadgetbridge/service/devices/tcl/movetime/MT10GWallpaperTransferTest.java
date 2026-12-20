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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;

public class MT10GWallpaperTransferTest {
    /** A fake JPEG: the real start-of-image marker followed by a recognisable pattern. */
    private static byte[] jpeg(final int length) {
        final byte[] b = new byte[length];
        for (int i = 0; i < length; i++) {
            b[i] = (byte) (i % 251);
        }
        b[0] = (byte) 0xFF;
        b[1] = (byte) 0xD8;
        return b;
    }

    @Test
    public void beginSendsTheFaceDescriptorWithTheLengthAndTheFirstChunk() {
        final byte[] image = jpeg(1000);
        final List<MT10GWallpaperTransfer.Command> commands = new MT10GWallpaperTransfer(image, 3).begin();

        assertEquals(2, commands.size());
        assertEquals(MT10GCommands.ID_WATCH_FACE_DATA, commands.get(0).id);
        // face type 3, needle 0, wallpaper type 2, custom picture (0xFF), icon style 2, home time off, 1000 bytes
        assertArrayEquals(new byte[]{3, 0, 2, (byte) 0xFF, 2, 0, 0, 0, (byte) 0xE8, 0x03, 0x00, 0x00},
                commands.get(0).payload);
        assertEquals(MT10GCommands.ID_WALLPAPER_DATA, commands.get(1).id);
        assertArrayEquals(Arrays.copyOfRange(image, 0, 498), commands.get(1).payload);
    }

    @Test
    public void theNeedleStyleGoesIntoTheDescriptor() {
        final byte[] light = new MT10GWallpaperTransfer(jpeg(1000), 0, 1).begin().get(0).payload;
        assertEquals(0, light[0]);
        assertEquals(1, light[1]);
        assertEquals(0, new MT10GWallpaperTransfer(jpeg(1000), 0, 0).begin().get(0).payload[1]);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNeedleStyleOutsideTheFiveIsRejected() {
        new MT10GWallpaperTransfer(jpeg(100), 0, 5);
    }

    @Test
    public void theTypeTwoFlowHasNoStartCommand() {
        for (final MT10GWallpaperTransfer.Command c : new MT10GWallpaperTransfer(jpeg(1000)).begin()) {
            assertFalse(c.id == MT10GCommands.ID_WALLPAPER_START);
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void aFaceTypeOutsideTheSixIsRejected() {
        new MT10GWallpaperTransfer(jpeg(100), 6);
    }

    @Test
    public void aSmallImageFitsInASingleChunk() {
        final byte[] image = jpeg(100);
        final List<MT10GWallpaperTransfer.Command> commands = new MT10GWallpaperTransfer(image).begin();
        assertEquals(2, commands.size());
        assertArrayEquals(image, commands.get(1).payload);
    }

    @Test
    public void everyAcknowledgementReleasesTheNextChunkAndThenTheEnd() {
        final byte[] image = jpeg(1000);
        final MT10GWallpaperTransfer transfer = new MT10GWallpaperTransfer(image);
        transfer.begin();

        final List<MT10GWallpaperTransfer.Command> second = transfer.onChunkAcknowledged();
        assertEquals(1, second.size());
        assertEquals(MT10GCommands.ID_WALLPAPER_DATA, second.get(0).id);
        assertArrayEquals(Arrays.copyOfRange(image, 498, 996), second.get(0).payload);

        final List<MT10GWallpaperTransfer.Command> third = transfer.onChunkAcknowledged();
        assertArrayEquals(Arrays.copyOfRange(image, 996, 1000), third.get(0).payload);

        final List<MT10GWallpaperTransfer.Command> end = transfer.onChunkAcknowledged();
        assertEquals(1, end.size());
        assertEquals(MT10GCommands.ID_WALLPAPER_END, end.get(0).id);
        assertNull(end.get(0).payload);
    }

    @Test
    public void anImageThatIsAnExactMultipleOfTheChunkSizeSendsNoEmptyChunk() {
        final MT10GWallpaperTransfer transfer = new MT10GWallpaperTransfer(jpeg(996));
        transfer.begin();
        assertEquals(498, transfer.onChunkAcknowledged().get(0).payload.length);
        assertEquals(MT10GCommands.ID_WALLPAPER_END, transfer.onChunkAcknowledged().get(0).id);
    }

    @Test
    public void theChunksPutTogetherAreTheOriginalImage() {
        final byte[] image = jpeg(5000);
        final MT10GWallpaperTransfer transfer = new MT10GWallpaperTransfer(image);
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        List<MT10GWallpaperTransfer.Command> commands = transfer.begin();
        while (true) {
            for (final MT10GWallpaperTransfer.Command c : commands) {
                if (c.id == MT10GCommands.ID_WALLPAPER_DATA) {
                    received.write(c.payload, 0, c.payload.length);
                }
            }
            commands = transfer.onChunkAcknowledged();
            if (commands.get(0).id == MT10GCommands.ID_WALLPAPER_END) {
                break;
            }
        }
        assertArrayEquals(image, received.toByteArray());
    }

    @Test
    public void percentFollowsTheBytesSent() {
        final MT10GWallpaperTransfer transfer = new MT10GWallpaperTransfer(jpeg(1000));
        assertEquals(0, transfer.percent());
        transfer.begin();
        assertEquals(49, transfer.percent());
        transfer.onChunkAcknowledged();
        assertEquals(99, transfer.percent());
        transfer.onChunkAcknowledged();
        assertEquals(100, transfer.percent());
    }

    @Test
    public void itIsFinishedOnlyOnceTheWatchAcknowledgedTheEnd() {
        final MT10GWallpaperTransfer transfer = new MT10GWallpaperTransfer(jpeg(100));
        transfer.begin();
        transfer.onChunkAcknowledged(); // the end command goes out
        assertFalse(transfer.isFinished());
        transfer.onEndAcknowledged();
        assertTrue(transfer.isFinished());
    }

    @Test
    public void acknowledgementsAfterTheEndSendNothing() {
        final MT10GWallpaperTransfer transfer = new MT10GWallpaperTransfer(jpeg(100));
        transfer.begin();
        transfer.onChunkAcknowledged();
        assertTrue(transfer.onChunkAcknowledged().isEmpty());
    }

    @Test(expected = IllegalArgumentException.class)
    public void anEmptyImageIsRejected() {
        new MT10GWallpaperTransfer(new byte[0]);
    }

    @Test(expected = IllegalArgumentException.class)
    public void somethingThatIsNotAJpegIsRejected() {
        final byte[] png = jpeg(100);
        png[0] = (byte) 0x89;
        new MT10GWallpaperTransfer(png);
    }

    @Test(expected = IllegalArgumentException.class)
    public void anImageTooBigForTheWatchIsRejected() {
        new MT10GWallpaperTransfer(jpeg(MT10GWallpaperTransfer.MAX_BYTES + 1));
    }

    @Test
    public void theLargestAllowedImageIsAccepted() {
        new MT10GWallpaperTransfer(jpeg(MT10GWallpaperTransfer.MAX_BYTES));
    }

    @Test
    public void theBackgroundCropIsTheLargestCenteredSquare() {
        assertArrayEquals(new int[]{100, 0, 600}, MT10GWallpaperImage.centerSquare(800, 600));
        assertArrayEquals(new int[]{0, 100, 300}, MT10GWallpaperImage.centerSquare(300, 500));
        assertArrayEquals(new int[]{0, 0, 400}, MT10GWallpaperImage.centerSquare(400, 400));
    }
}
