package com.team.mogolog;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageException;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.Exam;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Score;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/** liveFirebase=true 로만 실행. 기존 로그인 세션을 교체하지 않으며 자체 생성한 데이터만 정리한다. */
@RunWith(AndroidJUnit4.class)
public class PhotoUploadFirebaseIntegrationTest {
    @Test public void uploadAndDisplayServerPhotoFromHomeAndExamDetail() throws Exception {
        assumeTrue("Live Firebase requires opt-in", "true".equals(
                InstrumentationRegistry.getArguments().getString("liveFirebase")));
        FirebaseAuth auth = FirebaseAuth.getInstance();
        assumeTrue("Keep the existing user's login session", auth.getCurrentUser() == null);
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        FirebaseUser account = null;
        DocumentReference reference = null;
        DocumentReference scoreReference = null;
        StorageReference uploaded = null;
        ReviewDrafts drafts = null;
        String id = null;
        PhotoUploadStore.Entry entry = null;
        Note note = new Note();
        String photoUrl = null;
        FirebasePhotoUploadGateway gateway = new FirebasePhotoUploadGateway();
        try {
            account = await(auth.createUserWithEmailAndPassword(
                    "photo-check-" + UUID.randomUUID() + "@example.com", UUID.randomUUID() + "Aa1!")).getUser();
            assertNotNull(account);
            String examId = null;
            for (DocumentSnapshot document : await(FirebaseFirestore.getInstance().collection("exams").get(Source.SERVER))) {
                Exam exam = document.toObject(Exam.class);
                if (exam != null && exam.getName() != null && exam.getType() != null
                        && HomeData.dayNumber(exam.getDate()) != Long.MIN_VALUE
                        && exam.getSubjects() != null && exam.getSubjects().contains("수학")
                        && exam.getQuestionCounts() != null && exam.getQuestionCounts().get("수학") != null
                        && exam.getQuestionCounts().get("수학") >= 21) { examId = document.getId(); break; }
            }
            assertNotNull("A seeded exam with mathematics is needed", examId);
            note.setUid(account.getUid()); note.setExamId(examId);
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
            photoUrl = url;
            // 기기 원본 없이 서버 사진만으로 두 진입 경로를 검증한다.
            assertTrue(drafts.photoFile(id).delete());
            Score score = new Score();
            score.setUid(note.getUid()); score.setExamId(note.getExamId()); score.setSubject("수학");
            score.setElective("미적분"); score.setRawScore(80); score.setStatsIncluded(false);
            score.setWrongNumbers(Collections.singletonList(21));
            scoreReference = FirebaseFirestore.getInstance().collection("scores").document(
                    Score.makeId(note.getUid(), note.getExamId(), "수학"));
            await(scoreReference.set(score));
            String noteId = id;
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                scenario.onActivity(activity -> {
                    Fragment home = activity.getSupportFragmentManager().getPrimaryNavigationFragment();
                    HomeData data = new HomeData(note.getUid(), Collections.emptyList(), Collections.singletonList(score),
                            Collections.emptyList(), true, true, true, false);
                    QuestionDetailFragment.forItem(data, new HomeData.ReviewItem(score, 21, noteId, true))
                            .showNow(home.getChildFragmentManager(), QuestionDetailFragment.TAG);
                });
                awaitHomePhoto(scenario);
                scenario.recreate();
                awaitHomePhoto(scenario);
            }
            // 경로 필드가 없는 예전 URL 기록도 실제 시험 상세에서 열 수 있어야 한다.
            await(reference.update("photoStoragePath", FieldValue.delete()));
            Intent intent = new Intent(context, ExamDetailActivity.class)
                    .putExtra(FirestorePaths.EXTRA_EXAM_ID, note.getExamId());
            try (ActivityScenario<ExamDetailActivity> scenario = ActivityScenario.launch(intent)) {
                long deadline = SystemClock.uptimeMillis() + 20_000;
                boolean[] clicked = {false};
                do {
                    scenario.onActivity(activity -> {
                        RecyclerView list = activity.findViewById(R.id.exam_detail_question_recycler);
                        RecyclerView.ViewHolder item = list.findViewHolderForAdapterPosition(0);
                        if (item != null) { item.itemView.performClick(); clicked[0] = true; }
                    });
                    if (clicked[0]) break;
                    SystemClock.sleep(100);
                } while (SystemClock.uptimeMillis() < deadline);
                assertTrue("Exam question should be available", clicked[0]);
                boolean[] displayed = {false};
                do {
                    scenario.onActivity(activity -> {
                        Fragment question = activity.getSupportFragmentManager().findFragmentByTag(QuestionDetailFragment.TAG);
                        displayed[0] = question != null && remotePhotoVisible(question.getView());
                    });
                    if (displayed[0]) break;
                    SystemClock.sleep(100);
                } while (SystemClock.uptimeMillis() < deadline);
                assertTrue("Legacy server photo should appear in exam detail", displayed[0]);
            }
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
                try {
                    if (scoreReference != null) await(scoreReference.delete());
                    if (reference != null) await(reference.delete());
                }
                finally {
                    if (entry != null) {
                        RemotePhotoCache cache = new RemotePhotoCache(context, note);
                        cache.file(new RemotePhotoReference(entry.path, photoUrl)).delete();
                        cache.file(new RemotePhotoReference(null, photoUrl)).delete();
                    }
                    if (entry != null) entry.jpeg.delete();
                    if (drafts != null) drafts.photoFile(id).delete();
                    if (account != null) await(account.delete());
                    auth.signOut();
                }
            }
        }
    }

    private static void awaitHomePhoto(ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.uptimeMillis() + 20_000;
        do {
            boolean[] ready = {false};
            scenario.onActivity(activity -> {
                Fragment home = activity.getSupportFragmentManager().getPrimaryNavigationFragment();
                Fragment question = home.getChildFragmentManager().findFragmentByTag(QuestionDetailFragment.TAG);
                ready[0] = question != null && remotePhotoVisible(question.getView());
            });
            if (ready[0]) return;
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Server photo should appear from home without a local original");
    }

    private static boolean remotePhotoVisible(View root) {
        if (root == null) return false;
        ImageView image = root.findViewById(R.id.question_photo);
        if (!(image.getDrawable() instanceof BitmapDrawable)) return false;
        android.graphics.Bitmap photo = ((BitmapDrawable) image.getDrawable()).getBitmap();
        if (photo == null) return false;
        assertTrue(photo.getHeight() > photo.getWidth());
        assertEquals(View.GONE, root.findViewById(R.id.question_photo_upload).getVisibility());
        return image.getVisibility() == View.VISIBLE;
    }

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 45, TimeUnit.SECONDS);
    }
}
