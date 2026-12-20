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
package nodomain.freeyourgadget.gadgetbridge.devices.tcl.movetime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.DrawableRes
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.install.Compatibility
import nodomain.freeyourgadget.gadgetbridge.install.InstallHandlerV2
import nodomain.freeyourgadget.gadgetbridge.install.InstallItem
import nodomain.freeyourgadget.gadgetbridge.install.ParsedFiles
import nodomain.freeyourgadget.gadgetbridge.service.devices.tcl.movetime.MT10GWallpaperImage
import nodomain.freeyourgadget.gadgetbridge.service.devices.tcl.movetime.MT10GWallpaperTransfer
import nodomain.freeyourgadget.gadgetbridge.util.UriUtils.fileNameOf
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream

/**
 * Lets a picture (open it with Aurora, or share it) become the MT10G watch face background. The picture
 * is cropped to a centered square and scaled to 400 x 400; a JPEG that already has that size is sent as is.
 */
class MT10GWallpaperInstallHandler(
    private val context: Context,
    @DrawableRes private val icon: Int,
) : InstallHandlerV2 {

    override fun prepare(files: List<Uri>): ParsedFiles {
        if (files.size != 1) {
            return unsupported(files)
        }
        val uri = files[0]
        val prepared = try {
            toWatchPicture(uri)
        } catch (e: Exception) {
            LOG.warn("Cannot read {} as a picture", uri, e)
            null
        } ?: return unsupported(files)

        val item = MT10GWallpaperInstallItem(fileNameOf(context, uri), prepared.jpeg, icon, prepared.preview)
        return ParsedFiles.Supported(listOf(item), context.getString(R.string.mt10g_wallpaper_info))
    }

    override fun checkCompatibility(parsedFiles: ParsedFiles.Supported, device: GBDevice): Compatibility =
        Compatibility.Compatible()

    private fun unsupported(files: List<Uri>) = ParsedFiles.Unsupported(
        context.getString(R.string.install_files_not_supported, files.joinToString(", ") { fileNameOf(context, it) })
    )

    private class Prepared(val jpeg: ByteArray, val preview: Bitmap)

    private fun toWatchPicture(uri: Uri): Prepared? {
        val bytes = readLimited(uri) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) {
            return null
        }
        val size = MT10GWallpaperImage.SIZE

        if (bounds.outMimeType == "image/jpeg" && width == size && height == size
            && bytes.size <= MT10GWallpaperTransfer.MAX_BYTES
        ) {
            val preview = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            return Prepared(bytes, preview)
        }

        var sample = 1
        while (minOf(width, height) / (sample * 2) >= size) {
            sample *= 2
        }
        val source = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        val (x, y, side) = MT10GWallpaperImage.centerSquare(source.width, source.height)
        val square = Bitmap.createBitmap(source, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(square, size, size, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, MT10GWallpaperImage.JPEG_QUALITY, out)
        return Prepared(out.toByteArray(), scaled)
    }

    private fun readLimited(uri: Uri): ByteArray? {
        context.contentResolver.openInputStream(uri).use { input ->
            if (input == null) {
                return null
            }
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) {
                    break
                }
                out.write(buffer, 0, n)
                if (out.size() > MAX_SOURCE_BYTES) {
                    LOG.warn("Picture too big to prepare for the watch")
                    return null
                }
            }
            return out.toByteArray()
        }
    }

    companion object {
        private val LOG = LoggerFactory.getLogger(MT10GWallpaperInstallHandler::class.java)
        private const val MAX_SOURCE_BYTES = 32 * 1024 * 1024
    }
}

/** A watch face background ready to send: the 400 x 400 JPEG. */
class MT10GWallpaperInstallItem(
    name: String,
    val jpeg: ByteArray,
    @DrawableRes icon: Int,
    preview: Bitmap,
) : InstallItem(name, icon, jpeg.size.toLong(), null, preview)
