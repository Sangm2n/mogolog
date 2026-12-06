package com.team.mogolog;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;

import androidx.core.content.FileProvider;
import androidx.lifecycle.SavedStateHandle;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class QuestionPhotoCaptureTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void fullResolutionJpegIsPreservedWhilePreviewIsSampledAndRotated() throws Exception {
        ReviewDrafts drafts = new ReviewDrafts(context, UUID.randomUUID().toString());
        String note = "exam_math_21";
        String capture = drafts.createCapture(note);
        Uri uri = drafts.captureUri(note, capture);
        assertEquals("content", uri.getScheme());
        assertEquals(context.getPackageName() + ".question-photos", uri.getAuthority());
        writePhoto(context, uri, 3200, 2000, ExifInterface.ORIENTATION_ROTATE_90);
        byte[] original;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            original = bytes(input);
        }
        Bitmap preview = drafts.acceptCapture(note, capture);
        assertEquals(1000, preview.getWidth());
        assertEquals(1600, preview.getHeight());
        preview.recycle();
        File saved = savedPhoto(capture);
        try (InputStream input = new FileInputStream(saved)) {
            assertArrayEquals(original, bytes(input));
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(saved.getPath(), bounds);
        assertEquals(3200, bounds.outWidth);
        assertEquals(2000, bounds.outHeight);
        // 외부 카메라에는 임시 촬영 폴더만 공유한다.
        try {
            FileProvider.getUriForFile(context, uri.getAuthority(), saved);
            fail("Saved private photos must not be shared by the provider");
        } catch (IllegalArgumentException expected) { }
        drafts.discardCapture(note, capture);
        assertFalse(new File(context.getCacheDir(), "question_captures/" + capture).exists());
        assertTrue(saved.delete());
    }

    @Test public void previewHonorsAllEightExifOrientations() throws Exception {
        ReviewDrafts drafts = new ReviewDrafts(context, UUID.randomUUID().toString());
        String note = "exam_math_21";
        int r = Color.RED, g = Color.GREEN, b = Color.BLUE, y = Color.YELLOW;
        int[][] expected = {{r,g,b,y}, {g,r,y,b}, {y,b,g,r}, {b,y,r,g},
                {r,b,g,y}, {b,r,y,g}, {y,g,b,r}, {g,y,r,b}};
        for (int orientation = 1; orientation <= 8; orientation++) {
            String capture = drafts.createCapture(note);
            writePhoto(context, drafts.captureUri(note, capture), 120, 80, orientation);
            Bitmap photo = drafts.acceptCapture(note, capture);
            assertEquals(orientation < 5 ? 120 : 80, photo.getWidth());
            assertEquals(orientation < 5 ? 80 : 120, photo.getHeight());
            for (int corner = 0; corner < 4; corner++) {
                int pixel = photo.getPixel(photo.getWidth() * (corner % 2 == 0 ? 1 : 3) / 4,
                        photo.getHeight() * (corner < 2 ? 1 : 3) / 4);
                assertColor(expected[orientation - 1][corner], pixel);
            }
            photo.recycle();
            drafts.discardCapture(note, capture);
            assertTrue(savedPhoto(capture).delete());
        }
    }

    @Test public void canceledAndInvalidRetakesPreservePhotoCommentAndCompletion() throws Exception {
        ReviewDrafts drafts = new ReviewDrafts(context, UUID.randomUUID().toString());
        String note = "exam_math_21";
        String first = drafts.createCapture(note);
        writePhoto(context, drafts.captureUri(note, first), 120, 80, 1);
        drafts.acceptCapture(note, first).recycle();
        drafts.discardCapture(note, first);
        drafts.saveComment(note, "기존 풀이");
        drafts.saveDone(note, true);
        byte[] before;
        try (InputStream input = new FileInputStream(savedPhoto(first))) { before = bytes(input); }

        String canceled = drafts.createCapture(note);
        writePhoto(context, drafts.captureUri(note, canceled), 80, 120, 1);
        drafts.discardCapture(note, canceled);
        for (byte[] invalid : new byte[][]{new byte[0], new byte[]{1, 2, 3}}) {
            String capture = drafts.createCapture(note);
            try (OutputStream output = context.getContentResolver()
                    .openOutputStream(drafts.captureUri(note, capture))) { output.write(invalid); }
            try {
                drafts.acceptCapture(note, capture);
                fail("Invalid camera output must be rejected");
            } catch (IOException expected) { }
            drafts.discardCapture(note, capture);
        }
        try (InputStream input = new FileInputStream(savedPhoto(first))) {
            assertArrayEquals(before, bytes(input));
        }
        assertEquals("기존 풀이", drafts.comment(note, ""));
        assertEquals(Boolean.TRUE, drafts.done(note));
        drafts.clearEdits(note);
        assertTrue(savedPhoto(first).delete());
    }

    @Test public void captureTokensCannotBeUsedForOtherAccountsOrQuestions() throws Exception {
        ReviewDrafts drafts = new ReviewDrafts(context, UUID.randomUUID().toString());
        ReviewDrafts other = new ReviewDrafts(context, UUID.randomUUID().toString());
        String capture = drafts.createCapture("note");
        try {
            other.captureUri("note", capture);
            fail("Other accounts cannot use the capture token");
        } catch (IllegalArgumentException expected) { }
        try {
            drafts.captureUri("other-note", capture);
            fail("Other questions cannot use the capture token");
        } catch (IllegalArgumentException expected) { }
        try {
            drafts.captureUri("note", capture + "/../photo.jpg");
            fail("Subpaths cannot be used as capture tokens");
        } catch (IllegalArgumentException expected) { }
        drafts.discardCapture("note", capture);
    }

    @Test public void pendingCaptureRestoresFromSavedStateAndRejectsDuplicateLaunches() throws Exception {
        Application app = (Application) context.getApplicationContext();
        SavedStateHandle originalState = new SavedStateHandle();
        HomeDataModel[] home = new HomeDataModel[1];
        QuestionPhotoModel[] original = new QuestionPhotoModel[1];
        QuestionPhotoModel[] restored = new QuestionPhotoModel[1];
        String note = "photo-test-" + UUID.randomUUID();
        Uri[] uri = new Uri[1];
        Map<String, Object> savedValues = new HashMap<>();
        main(() -> {
            home[0] = new HomeDataModel(app);
            home[0].toggleDemo();
            original[0] = new QuestionPhotoModel(app, originalState);
            original[0].initialize(home[0].owner(), note, home[0]);
        });
        try {
            awaitReady(original[0]);
            main(() -> {
                uri[0] = original[0].beginCapture();
                assertNotNull(uri[0]);
                assertNull(original[0].beginCapture());
                for (String key : originalState.keys()) savedValues.put(key, originalState.get(key));
                restored[0] = new QuestionPhotoModel(app, new SavedStateHandle(savedValues));
                restored[0].initialize(home[0].owner(), note, home[0]);
            });
            awaitReady(restored[0]);
            main(() -> assertTrue(restored[0].state().getValue().capturing));
            writePhoto(context, uri[0], 120, 80, ExifInterface.ORIENTATION_ROTATE_90);
            main(() -> restored[0].finishCapture(true));
            awaitReady(restored[0]);
            main(() -> {
                QuestionPhotoModel.State state = restored[0].state().getValue();
                assertNotNull(state.photo);
                assertEquals(80, state.photo.getWidth());
                assertEquals(120, state.photo.getHeight());
                assertFalse(state.capturing);
                assertEquals(0, state.message);
            });
            String capture = uri[0].getLastPathSegment();
            assertTrue(savedPhoto(capture).delete());
        } finally {
            main(() -> {
                original[0].onCleared();
                if (restored[0] != null) restored[0].onCleared();
                home[0].onCleared();
            });
        }
    }

    @Test public void returningAfterAccountChangeDiscardsCapture() throws Exception {
        Application app = (Application) context.getApplicationContext();
        HomeDataModel[] home = new HomeDataModel[1];
        QuestionPhotoModel[] model = new QuestionPhotoModel[1];
        Uri[] uri = new Uri[1];
        String note = "photo-test-" + UUID.randomUUID();
        main(() -> {
            home[0] = new HomeDataModel(app);
            home[0].toggleDemo();
            model[0] = new QuestionPhotoModel(app, new SavedStateHandle());
            model[0].initialize(home[0].owner(), note, home[0]);
        });
        try {
            awaitReady(model[0]);
            main(() -> uri[0] = model[0].beginCapture());
            writePhoto(context, uri[0], 120, 80, 1);
            main(() -> {
                home[0].toggleDemo();
                model[0].finishCapture(true);
                assertNull(model[0].state().getValue().photo);
                assertFalse(model[0].state().getValue().capturing);
            });
            assertFalse(savedPhoto(uri[0].getLastPathSegment()).exists());
            assertFalse(new File(context.getCacheDir(),
                    "question_captures/" + uri[0].getLastPathSegment()).exists());
        } finally {
            main(() -> { model[0].onCleared(); home[0].onCleared(); });
        }
    }

    static void writePhoto(Context context, Uri uri, int width, int height, int orientation)
            throws IOException {
        Bitmap source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(source);
        Paint paint = new Paint();
        int[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        for (int corner = 0; corner < 4; corner++) {
            paint.setColor(colors[corner]);
            int left = corner % 2 * width / 2, top = corner / 2 * height / 2;
            canvas.drawRect(left, top, left + width / 2, top + height / 2, paint);
        }
        try (OutputStream output = context.getContentResolver().openOutputStream(uri)) {
            assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 95, output));
        } finally { source.recycle(); }
        try (ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "rw")) {
            ExifInterface exif = new ExifInterface(descriptor.getFileDescriptor());
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(orientation));
            exif.saveAttributes();
        }
    }

    private File savedPhoto(String capture) {
        return new File(context.getNoBackupFilesDir(),
                "question_review_photos/" + capture.substring(0, capture.indexOf('_')) + ".jpg");
    }

    private static byte[] bytes(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        return output.toByteArray();
    }

    private static void assertColor(int expected, int actual) {
        assertTrue(Math.abs(Color.red(expected) - Color.red(actual)) < 20);
        assertTrue(Math.abs(Color.green(expected) - Color.green(actual)) < 20);
        assertTrue(Math.abs(Color.blue(expected) - Color.blue(actual)) < 20);
    }

    private static void main(Runnable action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
    }

    private static void awaitReady(QuestionPhotoModel model) {
        long deadline = SystemClock.uptimeMillis() + 10_000;
        do {
            boolean[] ready = {false};
            main(() -> ready[0] = model.state().getValue() != null && !model.state().getValue().busy);
            if (ready[0]) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Photo processing did not finish");
    }
}
