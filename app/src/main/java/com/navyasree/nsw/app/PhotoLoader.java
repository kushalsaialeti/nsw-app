package com.navyasree.nsw.app;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;

import androidx.exifinterface.media.ExifInterface;

import java.io.IOException;
import java.io.InputStream;

/** Opens any photo Android can decode (JPEG, PNG, WebP, HEIC/HEIF, AVIF, BMP,
 *  GIF, DNG on most phones), turned the right way up and shrunk so the long
 *  side is at most {@link #MAX_SIDE} pixels. That is plenty for a 50 cm
 *  design and keeps memory low on a 6 GB phone. */
final class PhotoLoader {
    static final int MAX_SIDE = 2400;

    private PhotoLoader() {}

    static Bitmap load(Context ctx, Uri uri) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.Source src = ImageDecoder.createSource(cr, uri);
            // ImageDecoder applies EXIF rotation itself
            return ImageDecoder.decodeBitmap(src, (decoder, info, s) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                int longSide = Math.max(w, h);
                if (longSide > MAX_SIDE) {
                    float f = (float) MAX_SIDE / longSide;
                    decoder.setTargetSize(Math.max(1, Math.round(w * f)), Math.max(1, Math.round(h * f)));
                }
            });
        }
        // Android 8.x: BitmapFactory + manual EXIF rotation
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = cr.openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bm;
        try (InputStream in = cr.openInputStream(uri)) { bm = BitmapFactory.decodeStream(in, null, o2); }
        if (bm == null) throw new IOException("This picture format can't be opened");
        int rot = 0;
        try (InputStream in = cr.openInputStream(uri)) {
            if (in != null) rot = new ExifInterface(in).getRotationDegrees();
        } catch (Exception ignored) { }
        if (Math.max(bm.getWidth(), bm.getHeight()) > MAX_SIDE) {
            float f = (float) MAX_SIDE / Math.max(bm.getWidth(), bm.getHeight());
            bm = Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * f), Math.round(bm.getHeight() * f), true);
        }
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
        }
        return bm;
    }

    /** A short name from the file name, for the design label. */
    static String displayName(Context ctx, Uri uri) {
        String name = null;
        try (android.database.Cursor c = ctx.getContentResolver().query(uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        if (name == null) name = "design";
        name = name.replaceAll("\\.[^.]+$", "");
        return Files.safeName(name);
    }
}
