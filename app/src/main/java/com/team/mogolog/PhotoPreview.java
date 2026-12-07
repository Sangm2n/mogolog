package com.team.mogolog;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.util.AtomicFile;

import java.io.FileInputStream;
import java.io.IOException;

/** 원본 JPEG는 보존하고 화면에 쓸 비트맵만 축소·방향 보정한다. */
final class PhotoPreview {
    static final int MAX_EDGE = 2048;

    private PhotoPreview() {}

    static Bitmap read(AtomicFile file) throws IOException {
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (FileInputStream input = file.openRead()) {
                BitmapFactory.decodeStream(input, null, options);
            }
            if (options.outWidth <= 0 || options.outHeight <= 0
                    || !"image/jpeg".equals(options.outMimeType)) {
                throw new IOException("Camera did not produce a JPEG image");
            }
            options.inSampleSize = 1;
            while (Math.ceil(Math.max(options.outWidth, options.outHeight)
                    / (double) options.inSampleSize) > MAX_EDGE) {
                options.inSampleSize *= 2;
            }
            options.inJustDecodeBounds = false;
            try (FileInputStream input = file.openRead()) {
                bitmap = BitmapFactory.decodeStream(input, null, options);
            }
            if (bitmap == null) throw new IOException("Cannot decode camera image");

            int orientation;
            try (FileInputStream input = file.openRead()) {
                orientation = new ExifInterface(input).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            }
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.setScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: matrix.setRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.setScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE:
                    matrix.setRotate(90); matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: matrix.setRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE:
                    matrix.setRotate(-90); matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: matrix.setRotate(-90); break;
                default: return bitmap;
            }
            Bitmap oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(),
                    bitmap.getHeight(), matrix, true);
            if (oriented != bitmap) bitmap.recycle();
            return oriented;
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            throw new IOException("Cannot prepare photo preview", failure);
        }
    }
}
