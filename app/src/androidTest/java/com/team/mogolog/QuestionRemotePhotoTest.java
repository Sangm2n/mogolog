package com.team.mogolog;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.StoragePaths;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class QuestionRemotePhotoTest {
    @Test public void localPhotoIsNotCreatedByDownloadAndCacheAvoidsRepeatTransfer() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            fixture.gateway.reads.get(0).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 1);
            fixture.gateway.downloads.get(0).setResult(jpeg(Color.BLUE));
            await(() -> !fixture.state().busy && fixture.state().photo != null);
            assertFalse(new ReviewDrafts(fixture.context, fixture.note.getUid()).photoFile(fixture.id).exists());
            fixture.stop(); fixture.start();
            fixture.gateway.reads.get(1).setResult(fixture.reference);
            await(() -> !fixture.state().busy && fixture.state().photo != null);
            assertEquals(1, fixture.gateway.downloads.size());
        }
    }

    @Test public void failureRetriesFreshMetadataAndCorruptImagesAreRejected() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            fixture.gateway.reads.get(0).setException(new IOException("offline"));
            await(() -> !fixture.state().busy);
            main(() -> assertEquals(R.string.question_photo_remote_failed, fixture.state().message));
            main(() -> fixture.model.retry());
            fixture.gateway.reads.get(1).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 1);
            fixture.gateway.downloads.get(0).setResult(new byte[]{1, 2, 3});
            await(() -> !fixture.state().busy);
            main(() -> { assertNull(fixture.state().photo); fixture.model.retry(); });
            fixture.gateway.reads.get(2).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 2);
            fixture.gateway.downloads.get(1).setResult(jpeg(Color.GREEN));
            await(() -> !fixture.state().busy && fixture.state().photo != null);
        }
    }

    @Test public void lateRetryResponseCannotReplaceTheLatestPhoto() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            fixture.gateway.reads.get(0).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 1);
            main(() -> fixture.model.retry());
            fixture.gateway.reads.get(1).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 2);
            fixture.gateway.downloads.get(1).setResult(jpeg(Color.GREEN));
            await(() -> !fixture.state().busy && fixture.state().photo != null);
            fixture.gateway.downloads.get(0).setResult(jpeg(Color.RED));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            main(() -> assertTrue(Color.green(fixture.state().photo.getPixel(5, 5)) > 200));
        }
    }

    @Test public void accountChangeClearsDisplayedPhotoAndIgnoresLateDownloads() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start();
            fixture.gateway.reads.get(0).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 1);
            fixture.gateway.downloads.get(0).setResult(jpeg(Color.BLUE));
            await(() -> !fixture.state().busy && fixture.state().photo != null);
            main(() -> fixture.model.retry());
            fixture.gateway.reads.get(1).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 2);
            main(() -> { fixture.gateway.uid = "other"; fixture.gateway.ownerChanged.run(); });
            await(() -> !fixture.state().busy && fixture.state().photo == null);
            fixture.gateway.downloads.get(1).setResult(jpeg(Color.RED));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            main(() -> assertNull(fixture.state().photo));
        }
    }

    @Test public void emptyPhotoAndWrongQuestionPathsDoNotStartADownload() {
        try (Fixture fixture = new Fixture()) {
            fixture.start(); fixture.gateway.reads.get(0).setResult(null);
            await(() -> !fixture.state().busy);
            main(() -> { assertNull(fixture.state().photo); assertEquals(0, fixture.state().message); fixture.model.retry(); });
            fixture.gateway.reads.get(1).setResult(new RemotePhotoReference(
                    StoragePaths.newNotePhotoPath("other", "exam", "수학", 21), null));
            await(() -> !fixture.state().busy);
            assertEquals(0, fixture.gateway.downloads.size());
        }
    }

    @Test public void closingPreventsLateResultAndCacheIsScopedToOwnerAndReference() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.start(); fixture.gateway.reads.get(0).setResult(fixture.reference);
            await(() -> fixture.gateway.downloads.size() == 1);
            fixture.stop(); fixture.gateway.downloads.get(0).setResult(jpeg(Color.RED));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertFalse(fixture.cache.file(fixture.reference).exists());
            Note other = new Note(); other.setUid("other"); other.setExamId("exam"); other.setSubject("수학"); other.setQuestionNumber(21);
            assertNotEquals(fixture.cache.file(fixture.reference), new RemotePhotoCache(fixture.context, other).file(fixture.reference));
            assertNotEquals(fixture.cache.file(fixture.reference), fixture.cache.file(new RemotePhotoReference(null, "https://example.com/other.jpg")));
        }
    }

    private static byte[] jpeg(int color) {
        Bitmap bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888); bitmap.eraseColor(color);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bytes); bitmap.recycle(); return bytes.toByteArray();
    }

    private static final class FakeGateway implements PhotoDownloadGateway {
        String uid; Runnable ownerChanged;
        final List<TaskCompletionSource<RemotePhotoReference>> reads = new ArrayList<>();
        final List<TaskCompletionSource<byte[]>> downloads = new ArrayList<>();
        FakeGateway(String uid) { this.uid = uid; }
        @Override public String currentUid() { return uid; }
        @Override public Task<RemotePhotoReference> read(Note note) {
            TaskCompletionSource<RemotePhotoReference> result = new TaskCompletionSource<>(); reads.add(result); return result.getTask();
        }
        @Override public Task<byte[]> download(Note note, RemotePhotoReference reference) {
            TaskCompletionSource<byte[]> result = new TaskCompletionSource<>(); downloads.add(result); return result.getTask();
        }
        @Override public void watchOwner(Runnable changed) { ownerChanged = changed; }
    }

    private static final class Fixture implements AutoCloseable {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        final Note note = new Note(); final String id; final FakeGateway gateway;
        final RemotePhotoReference reference; final RemotePhotoCache cache;
        QuestionRemotePhotoModel model; boolean stopped;
        Fixture() {
            note.setUid("remote-test-" + UUID.randomUUID()); note.setExamId("exam"); note.setSubject("수학"); note.setQuestionNumber(21);
            id = Note.makeId(note.getUid(), "exam", "수학", 21); gateway = new FakeGateway(note.getUid());
            reference = new RemotePhotoReference(StoragePaths.newNotePhotoPath(note.getUid(), "exam", "수학", 21), null);
            cache = new RemotePhotoCache(context, note);
        }
        void start() {
            stopped = false;
            main(() -> {
                model = new QuestionRemotePhotoModel((Application) context.getApplicationContext(), gateway);
                model.initialize(note.getUid(), "exam", "수학", 21, null);
            });
        }
        QuestionRemotePhotoModel.State state() { return model.state().getValue(); }
        void stop() { if (!stopped) { main(() -> model.onCleared()); stopped = true; } }
        @Override public void close() { stop(); cache.file(reference).delete(); }
    }

    private static void main(Runnable action) { InstrumentationRegistry.getInstrumentation().runOnMainSync(action); }
    private interface Check { boolean ready(); }
    private static void await(Check check) {
        long end = SystemClock.uptimeMillis() + 10_000;
        do {
            boolean[] ready = {false}; main(() -> ready[0] = check.ready());
            if (ready[0]) return; SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < end);
        fail("Remote photo state did not settle");
    }
}
