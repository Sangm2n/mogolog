package com.team.mogolog;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.NoteUpdates;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class QuestionPhotoUploadTest {
    @Test public void preparedJpegIsBoundedUprightAndOriginalIsUnchanged() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.seed(3200, 2000, ExifInterface.ORIENTATION_ROTATE_90);
            File original = fixture.original();
            ExifInterface sourceExif = new ExifInterface(original.getPath());
            sourceExif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "37/1,0/1,0/1");
            sourceExif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N");
            sourceExif.saveAttributes();
            long size = original.length();
            PhotoUploadStore.Entry entry = fixture.store.prepare();
            Bitmap jpeg = BitmapFactory.decodeFile(entry.jpeg.getPath());
            assertNotNull(jpeg);
            assertTrue(jpeg.getHeight() > jpeg.getWidth());
            assertTrue(Math.max(jpeg.getWidth(), jpeg.getHeight()) <= PhotoPreview.MAX_EDGE);
            assertTrue(entry.jpeg.length() > 0 && entry.jpeg.length() <= PhotoUploadStore.MAX_BYTES);
            jpeg.recycle();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(original.getPath(), bounds);
            assertEquals(3200, bounds.outWidth);
            assertEquals(2000, bounds.outHeight);
            assertEquals(size, original.length());
            assertEquals(ExifInterface.ORIENTATION_ROTATE_90, new ExifInterface(original.getPath())
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, 1));
            ExifInterface uploadedExif = new ExifInterface(entry.jpeg.getPath());
            int orientation = uploadedExif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0);
            assertTrue(orientation == ExifInterface.ORIENTATION_UNDEFINED
                    || orientation == ExifInterface.ORIENTATION_NORMAL);
            assertNull(uploadedExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE));
            assertEquals(entry.path, fixture.store.prepare().path);
            entry.jpeg.delete();
        }
    }

    @Test public void highDetailPhotoIsReducedUntilItMeetsByteLimit() throws Exception {
        try (Fixture fixture = new Fixture()) {
            int edge = 2048;
            int[] pixels = new int[edge * edge];
            java.util.Random noise = new java.util.Random(12345);
            for (int index = 0; index < pixels.length; index++) pixels[index] = 0xff000000 | noise.nextInt(0x1000000);
            Bitmap source = Bitmap.createBitmap(pixels, edge, edge, Bitmap.Config.ARGB_8888);
            assertTrue(fixture.drafts.savePhoto(fixture.id, source));
            source.recycle();
            PhotoUploadStore.Entry entry = fixture.store.prepare();
            assertTrue(entry.jpeg.length() <= PhotoUploadStore.MAX_BYTES);
            assertTrue(entry.jpeg.length() < fixture.original().length());
            Bitmap result = BitmapFactory.decodeFile(entry.jpeg.getPath());
            assertNotNull(result);
            assertTrue(result.getWidth() <= PhotoPreview.MAX_EDGE);
            result.recycle();
        }
    }

    @Test public void successRequiresMetadataAcknowledgmentAndPreservesCommentAndDone() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            main(() -> { fixture.model.upload(); fixture.model.upload(); });
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            assertEquals(1, fixture.gateway.transfers.size());
            main(() -> {
                fixture.gateway.progress.changed(80);
                fixture.gateway.progress.changed(10);
                fixture.gateway.progress.changed(200);
            });
            main(() -> assertEquals(99, fixture.model.state().getValue().progress));
            fixture.gateway.transfers.get(0).setResult("https://example.com/new.jpg");
            await(fixture, QuestionPhotoUploadModel.Phase.SAVING);
            awaitWrites(fixture, 1);
            main(() -> fixture.model.upload());
            assertEquals("https://example.com/old.jpg", fixture.gateway.server.get("photoUrl"));
            assertEquals(1, fixture.gateway.transfers.size());
            fixture.gateway.writes.get(0).setResult(null);
            await(fixture, QuestionPhotoUploadModel.Phase.SAVED);
            assertEquals("https://example.com/new.jpg", fixture.gateway.server.get("photoUrl"));
            assertEquals("기존 풀이", fixture.gateway.server.get("comment"));
            assertEquals(Boolean.TRUE, fixture.gateway.server.get("done"));
            assertTrue(fixture.original().isFile());
            assertTrue(fixture.store.inspect().saved);
        }
    }

    @Test public void failedTransferRetriesSamePathWithoutChangingServerNote() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            fixture.gateway.transfers.get(0).setException(new IOException("offline"));
            await(fixture, QuestionPhotoUploadModel.Phase.ERROR);
            assertEquals(0, fixture.gateway.writes.size());
            assertEquals("https://example.com/old.jpg", fixture.gateway.server.get("photoUrl"));
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            assertEquals(2, fixture.gateway.paths.size());
            assertEquals(fixture.gateway.paths.get(0), fixture.gateway.paths.get(1));
            assertTrue(fixture.original().isFile());
        }
    }

    @Test public void reopeningAfterMetadataFailureRetriesOnlyMetadata() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            fixture.gateway.transfers.get(0).setResult("https://example.com/uploaded.jpg");
            awaitWrites(fixture, 1);
            fixture.gateway.writes.get(0).setException(new IOException("permission denied"));
            await(fixture, QuestionPhotoUploadModel.Phase.ERROR);
            main(() -> fixture.model.onCleared());
            fixture.start();
            main(() -> fixture.model.upload());
            awaitWrites(fixture, 2);
            assertEquals(1, fixture.gateway.transfers.size());
            fixture.gateway.writes.get(1).setResult(null);
            await(fixture, QuestionPhotoUploadModel.Phase.SAVED);
            assertEquals("https://example.com/uploaded.jpg", fixture.gateway.server.get("photoUrl"));
        }
    }

    @Test public void accountChangeCancelsAndLateResultCannotWriteMetadata() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            main(() -> { fixture.gateway.uid = "other-user"; fixture.gateway.ownerChanged.run(); });
            await(fixture, QuestionPhotoUploadModel.Phase.ERROR);
            fixture.gateway.transfers.get(0).setResult("https://example.com/late.jpg");
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals(0, fixture.gateway.writes.size());
            assertTrue(fixture.gateway.cancels > 0);
            main(() -> assertFalse(fixture.model.state().getValue().canUpload));
            assertEquals("https://example.com/old.jpg", fixture.gateway.server.get("photoUrl"));
        }
    }

    @Test public void closingDuringTransferStopsFurtherWrites() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            main(() -> fixture.model.onCleared());
            fixture.gateway.transfers.get(0).setResult("https://example.com/late.jpg");
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals(0, fixture.gateway.writes.size());
            assertTrue(fixture.gateway.cancels > 0);
        }
    }

    @Test public void retakeCreatesNewPathAndDoesNotReusePreviousDownloadUrl() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            fixture.gateway.transfers.get(0).setResult("https://example.com/first.jpg");
            awaitWrites(fixture, 1);
            fixture.gateway.writes.get(0).setResult(null);
            await(fixture, QuestionPhotoUploadModel.Phase.SAVED);
            String first = fixture.store.inspect().path;
            fixture.seed(160, 120, 1);
            main(() -> fixture.model.refresh());
            await(fixture, QuestionPhotoUploadModel.Phase.READY);
            assertNull(fixture.store.inspect().url);
            main(() -> fixture.model.upload());
            await(fixture, QuestionPhotoUploadModel.Phase.UPLOADING);
            assertEquals(2, fixture.gateway.transfers.size());
            assertNotEquals(first, fixture.gateway.paths.get(1));
            assertEquals("https://example.com/first.jpg", fixture.gateway.server.get("photoUrl"));
        }
    }

    private static final class FakeGateway implements PhotoUploadGateway {
        String uid;
        Runnable ownerChanged;
        Progress progress;
        int cancels;
        final List<TaskCompletionSource<String>> transfers = new ArrayList<>();
        final List<TaskCompletionSource<Void>> writes = new ArrayList<>();
        final List<String> paths = new ArrayList<>();
        final Map<String, Object> server = new HashMap<>();
        FakeGateway(String uid) {
            this.uid = uid;
            server.put("photoUrl", "https://example.com/old.jpg");
            server.put("comment", "기존 풀이"); server.put("done", true);
        }
        @Override public String currentUid() { return uid; }
        @Override public Task<String> upload(Note note, File jpeg, String path, Progress progress) {
            assertTrue(jpeg.isFile());
            assertTrue(jpeg.length() <= PhotoUploadStore.MAX_BYTES);
            this.progress = progress; paths.add(path);
            TaskCompletionSource<String> result = new TaskCompletionSource<>();
            transfers.add(result); return result.getTask();
        }
        @Override public Task<Void> savePhoto(Note note, String path, String url) {
            Map<String, Object> fields = NoteUpdates.photo(note, path, url);
            TaskCompletionSource<Void> result = new TaskCompletionSource<>();
            result.getTask().addOnSuccessListener(ignored -> server.putAll(fields));
            writes.add(result); return result.getTask();
        }
        @Override public void cancel() { cancels++; }
        @Override public void watchOwner(Runnable changed) { ownerChanged = changed; }
    }

    private static final class Fixture implements AutoCloseable {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final Note note = new Note();
        final ReviewDrafts drafts;
        final String id;
        final PhotoUploadStore store;
        final FakeGateway gateway;
        QuestionPhotoUploadModel model;
        Fixture() throws Exception {
            note.setUid("photo-upload-" + UUID.randomUUID());
            note.setExamId("exam"); note.setSubject("수학"); note.setQuestionNumber(21);
            id = Note.makeId(note.getUid(), note.getExamId(), note.getSubject(), 21);
            drafts = new ReviewDrafts(context, note.getUid());
            store = new PhotoUploadStore(context, note);
            gateway = new FakeGateway(note.getUid());
            seed(120, 80, 1);
        }
        void seed(int width, int height, int orientation) throws Exception {
            String capture = drafts.createCapture(id);
            QuestionPhotoCaptureTest.writePhoto(context, drafts.captureUri(id, capture), width, height, orientation);
            drafts.acceptCapture(id, capture).recycle();
            drafts.discardCapture(id, capture);
        }
        File original() { return drafts.photoFile(id); }
        void start() {
            main(() -> {
                model = new QuestionPhotoUploadModel((Application) context.getApplicationContext(), gateway);
                model.initialize(note.getUid(), note.getExamId(), note.getSubject(), 21, null);
            });
            await(this, QuestionPhotoUploadModel.Phase.READY);
        }
        @Override public void close() throws Exception {
            if (model != null) main(() -> model.onCleared());
            PhotoUploadStore.Entry entry = store.inspect();
            if (entry != null) entry.jpeg.delete();
            original().delete();
            String key = UUID.nameUUIDFromBytes((note.getUid() + "\n" + id)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            context.getSharedPreferences("question_photo_uploads", Context.MODE_PRIVATE).edit()
                    .remove(key + ".hash").remove(key + ".path").remove(key + ".url")
                    .remove(key + ".saved").commit();
        }
    }

    private static void main(Runnable action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
    }
    private static void await(Fixture fixture, QuestionPhotoUploadModel.Phase phase) {
        waitFor(() -> fixture.model.state().getValue() != null && fixture.model.state().getValue().phase == phase);
    }
    private static void awaitWrites(Fixture fixture, int count) {
        waitFor(() -> fixture.gateway.writes.size() == count);
    }
    private interface Check { boolean ready(); }
    private static void waitFor(Check check) {
        long end = SystemClock.uptimeMillis() + 10_000;
        do {
            boolean[] ready = {false}; main(() -> ready[0] = check.ready());
            if (ready[0]) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < end);
        fail("Upload state did not settle");
    }
}
