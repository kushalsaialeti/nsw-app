package com.navyasree.nsw.app;

import android.graphics.Bitmap;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.SegmentationMask;
import com.google.mlkit.vision.segmentation.Segmenter;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Finds the people in a photo with ML Kit's selfie segmenter. The model is
 *  bundled in the APK, so this works in flight mode. The engine then snaps
 *  the rough mask to the real edges. */
final class PersonMask {
    private PersonMask() {}

    private static final int SEG_SIDE = 1024;

    /** @return mask (0..255) with the bitmap's size, or null if nobody was found */
    static byte[] find(Bitmap photo) throws Exception {
        int w = photo.getWidth(), h = photo.getHeight();
        float f = Math.min(1f, (float) SEG_SIDE / Math.max(w, h));
        Bitmap small = f < 1f ? Bitmap.createScaledBitmap(photo, Math.round(w * f), Math.round(h * f), true) : photo;
        SelfieSegmenterOptions opts = new SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build();
        Segmenter seg = Segmentation.getClient(opts);
        try {
            SegmentationMask m = Tasks.await(seg.process(InputImage.fromBitmap(small, 0)));
            int mw = m.getWidth(), mh = m.getHeight();
            ByteBuffer buf = m.getBuffer();
            buf.rewind();
            FloatBuffer fb = buf.order(ByteOrder.nativeOrder()).asFloatBuffer();
            float[] conf = new float[mw * mh];
            fb.get(conf);
            // bilinear upscale to the photo size
            byte[] out = new byte[w * h];
            long sum = 0;
            for (int y = 0; y < h; y++) {
                float sy = (y + 0.5f) * mh / h - 0.5f;
                int y0 = Math.max(0, (int) Math.floor(sy)), y1 = Math.min(mh - 1, y0 + 1);
                float ty = Math.max(0f, Math.min(1f, sy - y0));
                for (int x = 0; x < w; x++) {
                    float sx = (x + 0.5f) * mw / w - 0.5f;
                    int x0 = Math.max(0, (int) Math.floor(sx)), x1 = Math.min(mw - 1, x0 + 1);
                    float tx = Math.max(0f, Math.min(1f, sx - x0));
                    float a = conf[y0 * mw + x0] * (1 - tx) + conf[y0 * mw + x1] * tx;
                    float b = conf[y1 * mw + x0] * (1 - tx) + conf[y1 * mw + x1] * tx;
                    int v = Math.round((a * (1 - ty) + b * ty) * 255f);
                    out[y * w + x] = (byte) Math.max(0, Math.min(255, v));
                    sum += Math.max(0, Math.min(255, v));
                }
            }
            // less than 3% of the picture is "person": treat as no person found
            if (sum < 255L * w * h * 3 / 100) return null;
            return out;
        } finally {
            seg.close();
            if (small != photo) small.recycle();
        }
    }
}
