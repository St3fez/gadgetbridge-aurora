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

/** Geometry of the MT10G watch face background: a 400 x 400 picture. */
public final class MT10GWallpaperImage {
    public static final int SIZE = 400;
    /** The official app uses quality 75 for firmware older than "14J" (this watch's is 10B), newer ones 100. */
    public static final int JPEG_QUALITY = 75;

    private MT10GWallpaperImage() {
    }

    /** The largest centered square of a width x height picture, as {x, y, side}. */
    public static int[] centerSquare(final int width, final int height) {
        final int side = Math.min(width, height);
        return new int[]{(width - side) / 2, (height - side) / 2, side};
    }
}
