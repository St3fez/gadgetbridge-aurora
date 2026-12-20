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

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import androidx.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;

/**
 * Paints the date and the weather ({@link MT10GFaceOverlay.Info}) on the 400 x 400 background picture.
 * <p>
 * The default layout ({@link MT10GFaceOverlay.Layout#PLATES}) is made for the large digital face (look
 * "3:0"): the firmware draws the big time in the middle and an arc at the rim, which leaves a free band above
 * the digits for the date and one below them for the weather. Each text sits on a dark rounded plate so it
 * stays readable over any picture. The elegant face gets quiet printed-style text, and faces that fill the
 * dial themselves get nothing.
 */
public final class MT10GFaceComposer {
    private static final Logger LOG = LoggerFactory.getLogger(MT10GFaceComposer.class);

    private static final int SIZE = MT10GWallpaperImage.SIZE;
    private static final float CENTER = SIZE / 2f;
    /** Vertical centres of the two plates, in the 400 pixel picture. */
    private static final float DATE_Y = 96f;
    private static final float WEATHER_Y = 314f;
    /** The elegant layout: the date above the hands' pivot, the weather below it. */
    private static final float ELEGANT_DATE_Y = 128f;
    private static final float ELEGANT_WEATHER_Y = 288f;
    private static final int CHAMPAGNE = Color.rgb(0xF2, 0xE8, 0xD0);
    /** The phone's battery: a capsule under the weather plate, or a quiet line under the elegant weather. */
    private static final float BATTERY_Y = 372f;
    private static final float ELEGANT_BATTERY_Y = 326f;
    private static final int LOW_BATTERY = 15;
    private static final int AMBER = Color.rgb(0xFF, 0xB7, 0x4D);

    private static final int PLATE = Color.argb(150, 0, 0, 0);
    private static final int TEXT = Color.WHITE;
    private static final int SUN = Color.rgb(0xFF, 0xC9, 0x3C);
    private static final int CLOUD = Color.rgb(0xD7, 0xDE, 0xE8);
    private static final int CLOUD_DARK = Color.rgb(0x8E, 0x9A, 0xAB);
    private static final int RAIN = Color.rgb(0x4F, 0xC3, 0xF7);

    private MT10GFaceComposer() {
    }

    /**
     * The base picture with the overlay painted on it, as a JPEG the watch accepts, or null when the base
     * cannot be read or the result would be too big.
     */
    @Nullable
    public static byte[] compose(final byte[] baseJpeg, final MT10GFaceOverlay.Info info,
                                 final MT10GFaceOverlay.Layout layout) {
        try {
            final Bitmap base = BitmapFactory.decodeByteArray(baseJpeg, 0, baseJpeg.length);
            if (base == null) {
                return null;
            }
            final Bitmap canvasBitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
            final Canvas canvas = new Canvas(canvasBitmap);
            if (base.getWidth() == SIZE && base.getHeight() == SIZE) {
                canvas.drawBitmap(base, 0f, 0f, null);
            } else {
                canvas.drawBitmap(Bitmap.createScaledBitmap(base, SIZE, SIZE, true), 0f, 0f, null);
            }
            paint(canvas, info, layout);

            for (final int quality : new int[]{MT10GWallpaperImage.JPEG_QUALITY, 60, 45}) {
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                canvasBitmap.compress(Bitmap.CompressFormat.JPEG, quality, out);
                if (out.size() <= MT10GWallpaperTransfer.MAX_BYTES) {
                    return out.toByteArray();
                }
            }
            return null;
        } catch (final RuntimeException | OutOfMemoryError e) {
            LOG.warn("Could not paint the date and weather on the picture", e);
            return null;
        }
    }

    private static void paint(final Canvas canvas, final MT10GFaceOverlay.Info info, final MT10GFaceOverlay.Layout layout) {
        switch (layout) {
            case NONE:
                return;
            case ELEGANT:
                drawElegant(canvas, info);
                return;
            default:
                drawDate(canvas, info.date);
                if (info.hasWeather() && info.sky != null) {
                    drawWeather(canvas, info.sky, info.temperature);
                }
                if (info.hasBattery()) {
                    drawBattery(canvas, info);
                }
        }
    }

    /**
     * The charge: a small dark capsule under the weather with a tiny watch (or phone) that fills up and the
     * percentage. Low levels turn amber (never red).
     */
    private static void drawBattery(final Canvas canvas, final MT10GFaceOverlay.Info info) {
        final Paint text = textPaint(26f);
        final String label = MT10GFaceOverlay.batteryText(info.battery);
        final float glyphW = glyphWidth(info.batterySource);
        final float gap = 9f;
        final float total = glyphW + gap + text.measureText(label);
        final float left = CENTER - total / 2f;
        final int color = info.battery <= LOW_BATTERY ? AMBER : TEXT;
        text.setColor(color);
        drawPlate(canvas, left - 16f, BATTERY_Y - 17f, left + total + 16f, BATTERY_Y + 17f);
        drawBatteryGlyph(canvas, left, BATTERY_Y, info.battery, color, info.batterySource);
        canvas.drawText(label, left + glyphW + gap, BATTERY_Y - (text.ascent() + text.descent()) / 2f, text);
    }

    private static float glyphWidth(final MT10GFaceOverlay.BatterySource source) {
        return source == MT10GFaceOverlay.BatterySource.PHONE ? 12f : 16f;
    }

    private static void drawBatteryGlyph(final Canvas canvas, final float left, final float cy, final int battery,
                                         final int color, final MT10GFaceOverlay.BatterySource source) {
        if (source == MT10GFaceOverlay.BatterySource.PHONE) {
            drawPhoneGlyph(canvas, left, cy, battery, color);
        } else {
            drawWatchGlyph(canvas, left, cy, battery, color);
        }
    }

    /** A 12 x 20 pixel phone outline, filled from the bottom as far as the charge. */
    private static void drawPhoneGlyph(final Canvas canvas, final float left, final float cy, final int battery, final int color) {
        final float top = cy - 10f;
        final Paint outline = stroke(color, 2f);
        canvas.drawRoundRect(new RectF(left, top, left + 12f, top + 20f), 3f, 3f, outline);
        final float inner = 14f * Math.max(0, Math.min(100, battery)) / 100f;
        if (inner > 0f) {
            canvas.drawRect(new RectF(left + 3f, top + 17f - inner, left + 9f, top + 17f), fill(color));
        }
    }

    /** A 16 x 16 pixel watch (a rounded square with a strap above and below), filled from the bottom as far as the charge. */
    private static void drawWatchGlyph(final Canvas canvas, final float left, final float cy, final int battery, final int color) {
        final Paint outline = stroke(color, 2f);
        canvas.drawRoundRect(new RectF(left, cy - 7f, left + 16f, cy + 7f), 4f, 4f, outline);
        canvas.drawLine(left + 5f, cy - 10f, left + 11f, cy - 10f, outline);
        canvas.drawLine(left + 5f, cy + 10f, left + 11f, cy + 10f, outline);
        final float inner = 8f * Math.max(0, Math.min(100, battery)) / 100f;
        if (inner > 0f) {
            canvas.drawRect(new RectF(left + 4f, cy + 4f - inner, left + 12f, cy + 4f), fill(color));
        }
    }

    /**
     * The elegant face is just dots and two hands, so the text goes straight on the dial like printed
     * lettering: the date spaced out above the hands' pivot, the weather below it, both with a soft shadow.
     */
    private static void drawElegant(final Canvas canvas, final MT10GFaceOverlay.Info info) {
        final Paint date = quietPaint(23f);
        date.setLetterSpacing(0.2f);
        final float dateWidth = date.measureText(info.date);
        canvas.drawText(info.date, CENTER - dateWidth / 2f, ELEGANT_DATE_Y - (date.ascent() + date.descent()) / 2f, date);
        if (info.hasWeather() && info.sky != null) {
            final Paint temp = quietPaint(36f);
            final float icon = 38f;
            final float gap = 10f;
            final float total = icon + gap + temp.measureText(info.temperature);
            final float left = CENTER - total / 2f;
            drawIcon(canvas, info.sky, left + icon / 2f, ELEGANT_WEATHER_Y, icon);
            canvas.drawText(info.temperature, left + icon + gap,
                    ELEGANT_WEATHER_Y - (temp.ascent() + temp.descent()) / 2f, temp);
        }
        if (info.hasBattery()) {
            final Paint level = quietPaint(21f);
            final String label = MT10GFaceOverlay.batteryText(info.battery);
            final float glyphW = glyphWidth(info.batterySource);
            final float gap = 9f;
            final float total = glyphW + gap + level.measureText(label);
            final float left = CENTER - total / 2f;
            level.setColor(info.battery <= LOW_BATTERY ? AMBER : CHAMPAGNE);
            drawBatteryGlyph(canvas, left, ELEGANT_BATTERY_Y, info.battery, level.getColor(), info.batterySource);
            canvas.drawText(label, left + glyphW + gap, ELEGANT_BATTERY_Y - (level.ascent() + level.descent()) / 2f, level);
        }
    }

    private static Paint quietPaint(final float size) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(CHAMPAGNE);
        paint.setTextSize(size);
        paint.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setShadowLayer(4f, 0f, 1.5f, Color.argb(210, 0, 0, 0));
        return paint;
    }

    private static Paint textPaint(final float size) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(TEXT);
        paint.setTextSize(size);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.LEFT);
        return paint;
    }

    private static void drawPlate(final Canvas canvas, final float left, final float top, final float right, final float bottom) {
        final Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG);
        plate.setColor(PLATE);
        canvas.drawRoundRect(new RectF(left, top, right, bottom), 26f, 26f, plate);
    }

    private static void drawDate(final Canvas canvas, final String date) {
        final Paint paint = textPaint(36f);
        paint.setLetterSpacing(0.06f);
        final float width = paint.measureText(date);
        final float baseline = DATE_Y - (paint.ascent() + paint.descent()) / 2f;
        drawPlate(canvas, CENTER - width / 2f - 22f, DATE_Y - 32f, CENTER + width / 2f + 22f, DATE_Y + 32f);
        canvas.drawText(date, CENTER - width / 2f, baseline, paint);
    }

    private static void drawWeather(final Canvas canvas, final MT10GFaceOverlay.Sky sky, final String temperature) {
        final float icon = 56f;
        final float gap = 14f;
        final Paint paint = textPaint(62f);
        final float textWidth = paint.measureText(temperature);
        final float total = icon + gap + textWidth;
        final float left = CENTER - total / 2f;
        final float baseline = WEATHER_Y - (paint.ascent() + paint.descent()) / 2f;
        drawPlate(canvas, left - 24f, WEATHER_Y - 40f, left + total + 24f, WEATHER_Y + 40f);
        drawIcon(canvas, sky, left + icon / 2f, WEATHER_Y, icon);
        canvas.drawText(temperature, left + icon + gap, baseline, paint);
    }

    // ---- weather icons, drawn with shapes so no image resources are needed -----------------------

    private static Paint fill(final int color) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        return paint;
    }

    private static Paint stroke(final int color, final float width) {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        return paint;
    }

    /** {@code size} is the side of the square the icon fits in; (cx, cy) is its centre. */
    private static void drawIcon(final Canvas canvas, final MT10GFaceOverlay.Sky sky, final float cx, final float cy, final float size) {
        switch (sky) {
            case CLEAR:
                drawSun(canvas, cx, cy, size * 0.5f);
                break;
            case PARTLY:
                drawSun(canvas, cx - size * 0.16f, cy - size * 0.16f, size * 0.38f);
                drawCloud(canvas, cx + size * 0.06f, cy + size * 0.1f, size * 0.85f, CLOUD);
                break;
            case CLOUDY:
                drawCloud(canvas, cx, cy, size, CLOUD);
                break;
            case FOG:
                for (int i = -1; i <= 1; i++) {
                    final float y = cy + i * size * 0.22f;
                    canvas.drawLine(cx - size * 0.42f, y, cx + size * 0.42f, y, stroke(CLOUD, size * 0.1f));
                }
                break;
            case RAIN:
                drawCloud(canvas, cx, cy - size * 0.1f, size * 0.92f, CLOUD_DARK);
                for (int i = -1; i <= 1; i++) {
                    final float x = cx + i * size * 0.24f;
                    canvas.drawLine(x, cy + size * 0.22f, x - size * 0.08f, cy + size * 0.46f, stroke(RAIN, size * 0.09f));
                }
                break;
            case STORM:
                drawCloud(canvas, cx, cy - size * 0.1f, size * 0.92f, CLOUD_DARK);
                drawBolt(canvas, cx, cy + size * 0.2f, size * 0.5f);
                break;
            case SNOW:
                drawCloud(canvas, cx, cy - size * 0.1f, size * 0.92f, CLOUD);
                for (int i = -1; i <= 1; i++) {
                    canvas.drawCircle(cx + i * size * 0.24f, cy + size * 0.36f, size * 0.06f, fill(Color.WHITE));
                }
                break;
            default:
                drawCloud(canvas, cx, cy, size, CLOUD);
        }
    }

    private static void drawSun(final Canvas canvas, final float cx, final float cy, final float size) {
        final float radius = size * 0.28f;
        canvas.drawCircle(cx, cy, radius, fill(SUN));
        final Paint ray = stroke(SUN, size * 0.07f);
        for (int i = 0; i < 8; i++) {
            final double angle = i * Math.PI / 4;
            final float from = radius + size * 0.1f;
            final float to = radius + size * 0.24f;
            canvas.drawLine(cx + (float) Math.cos(angle) * from, cy + (float) Math.sin(angle) * from,
                    cx + (float) Math.cos(angle) * to, cy + (float) Math.sin(angle) * to, ray);
        }
    }

    private static void drawCloud(final Canvas canvas, final float cx, final float cy, final float size, final int color) {
        final Paint paint = fill(color);
        canvas.drawCircle(cx - size * 0.2f, cy + size * 0.02f, size * 0.22f, paint);
        canvas.drawCircle(cx + size * 0.06f, cy - size * 0.1f, size * 0.28f, paint);
        canvas.drawCircle(cx + size * 0.3f, cy + size * 0.06f, size * 0.2f, paint);
        canvas.drawRoundRect(new RectF(cx - size * 0.42f, cy + size * 0.02f, cx + size * 0.5f, cy + size * 0.26f),
                size * 0.12f, size * 0.12f, paint);
    }

    private static void drawBolt(final Canvas canvas, final float cx, final float cy, final float size) {
        final Path bolt = new Path();
        bolt.moveTo(cx + size * 0.1f, cy - size * 0.5f);
        bolt.lineTo(cx - size * 0.3f, cy + size * 0.05f);
        bolt.lineTo(cx - size * 0.02f, cy + size * 0.05f);
        bolt.lineTo(cx - size * 0.14f, cy + size * 0.5f);
        bolt.lineTo(cx + size * 0.32f, cy - size * 0.12f);
        bolt.lineTo(cx + size * 0.04f, cy - size * 0.12f);
        bolt.close();
        canvas.drawPath(bolt, fill(SUN));
    }
}
