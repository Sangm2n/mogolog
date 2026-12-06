package com.team.mogolog;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageException;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;
import com.team.mogolog.model.Note;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** liveFirebase=true 로만 실행. 기존 로그인 세션을 교체하지 않으며 자체 생성한 데이터만 정리한다. */
@RunWith(AndroidJUnit4.class)
public class PhotoUploadFirebaseIntegrationTest {
    @Test public void uploadJpegAndMergePhotoMetadataOnRealFirebase() throws Exception {
        assumeTrue("Live Firebase requires opt-in", "true".equals(
                InstrumentationRegistry.getArguments().getString("liveFirebase")));
        FirebaseAuth auth = FirebaseAuth.getInstance();
        assumeTrue("Keep the existing user's login session", auth.getCurrentUser() == null);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        FirebaseUser account = null;
        DocumentReference reference = null;
        StorageReference uploaded = null;
        ReviewDrafts drafts = null;
        String id = null;
        PhotoUploadStore.Entry entry = null;
        FirebasePhotoUploadGateway gateway = new FirebasePhotoUploadGateway();
        try {
            account = await(auth.createUserWithEmailAndPassword(
                    "photo-check-" + UUID.randomUUID() + "@example.com", UUID.randomUUID() + "Aa1!")).getUser();
            assertNotNull(account);
            Note note = new Note();
            note.setUid(account.getUid()); note.setExamId("photo-check-" + UUID.randomUUID());
            note.setSubject("수학"); note.setQuestionNumber(21);
            id = Note.makeId(note.getUid(), note.getExamId(), note.getSubject(), 21);
            reference = FirebaseFirestore.getInstance().collection("notes").document(id);
            Map<String, Object> before = new HashMap<>();
            before.put("uid", note.getUid()); before.put("examId", note.getExamId());
            before.put("subject", note.getSubject()); before.put("questionNumber", 21);
            before.put("comment", "사진 업로드 통합 검증"); before.put("done", true);
            await(reference.set(before));
            drafts = new ReviewDrafts(context, note.getUid());
            String capture = drafts.createCapture(id);
            QuestionPhotoCaptureTest.writePhoto(context, drafts.captureUri(id, capture), 3200, 2000, 6);
            drafts.acceptCapture(id, capture).recycle();
            drafts.discardCapture(id, capture);
            PhotoUploadStore store = new PhotoUploadStore(context, note);
            entry = store.prepare();
            uploaded = FirebaseStorage.getInstance().getReference().child(entry.path);
            String url = await(gateway.upload(note, entry.jpeg, entry.path, percent -> {}));
            StorageMetadata metadata = await(uploaded.getMetadata());
            assertEquals("image/jpeg", metadata.getContentType());
            assertTrue(metadata.getSizeBytes() <= PhotoUploadStore.MAX_BYTES);
            await(gateway.savePhoto(note, entry.path, url));
            Map<String, Object> after = await(reference.get(Source.SERVER)).getData();
            assertNotNull(after);
            assertEquals(url, after.get("photoUrl"));
            assertEquals(entry.path, after.get("photoStoragePath"));
            assertEquals(before.get("comment"), after.get("comment"));
            assertEquals(Boolean.TRUE, after.get("done"));
            store.rememberUrl(entry, url);
            store.confirm(entry);
        } finally {
            gateway.close();
            try {
                if (uploaded != null) {
                    try { await(uploaded.delete()); }
                    catch (ExecutionException failure) {
                        if (!(failure.getCause() instanceof StorageException)
                                || ((StorageException) failure.getCause()).getErrorCode()
                                != StorageException.ERROR_OBJECT_NOT_FOUND) throw failure;
                    }
                }
            } finally {
                try { if (reference != null) await(reference.delete()); }
                finally {
                    if (entry != null) entry.jpeg.delete();
                    if (drafts != null) drafts.photoFile(id).delete();
                    if (account != null) await(account.delete());
                    auth.signOut();
                }
            }
        }
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 45, TimeUnit.SECONDS);
    }
}
