package com.team.mogolog;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.content.Intent;
import android.os.SystemClock;
import android.widget.TextView;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.team.mogolog.model.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Opt in with -Pandroid.testInstrumentationRunnerArguments.liveFirebase=true.
 * Uses a disposable Auth account, reads existing exams, and deletes only its own fixtures.
 */
@RunWith(AndroidJUnit4.class)
public class HomeFirebaseIntegrationTest {
    private final List<DocumentReference> created = new ArrayList<>();

    @Test public void actualAccountScoresNotesAndReturningHomeStayInSync() throws Exception {
        assumeTrue("Live Firebase test requires explicit opt-in", "true".equals(
                InstrumentationRegistry.getArguments().getString("liveFirebase")));
        FirebaseAuth auth = FirebaseAuth.getInstance();
        assertNull("Use a clean test device; do not replace an existing user's session", auth.getCurrentUser());
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        FirebaseUser account = null;
        String password = UUID.randomUUID().toString() + "Aa1!";
        String email = "home-check-" + UUID.randomUUID() + "@example.com";
        try {
            account = await(auth.createUserWithEmailAndPassword(email, password)).getUser();
            assertNotNull(account);
            progress("Temporary Firebase account created");
            String uid = account.getUid();
            User user = new User();
            user.setNickname("홈통합검증");
            put(db.collection("users").document(uid), user);
            List<Exam> all = new ArrayList<>();
            for (DocumentSnapshot doc : await(db.collection("exams").get(Source.SERVER))) {
                Exam exam = doc.toObject(Exam.class);
                if (exam != null) { exam.setId(doc.getId()); all.add(exam); }
            }
            List<Exam> past = new ArrayList<>();
            for (Exam exam : all) {
                long day = HomeData.dayNumber(exam.getDate());
                if (day != Long.MIN_VALUE && day <= HomeData.today()
                        && exam.getSubjects() != null && exam.getSubjects().contains("영어")) past.add(exam);
            }
            past.sort(Comparator.comparing(Exam::getDate).thenComparing(Exam::getId));
            assertTrue("At least six existing past exams with English are needed", past.size() >= 6);
            List<Exam> selected = past.subList(past.size() - 6, past.size());
            for (int index = 0; index < selected.size(); index++) {
                Score score = new Score();
                score.setUid(uid); score.setExamId(selected.get(index).getId());
                score.setSubject("영어"); score.setRawScore(70 + index);
                score.setWrongNumbers(Arrays.asList(1, 2)); score.setStatsIncluded(false);
                put(db.collection("scores").document(Score.makeId(uid, score.getExamId(), "영어")), score);
            }
            Exam latest = selected.get(5);
            DocumentReference noteRef = db.collection("notes").document(Note.makeId(uid, latest.getId(), "영어", 1));
            created.add(noteRef);
            DocumentReference selectionRef = db.collection("selections").document(uid + "_" + latest.getId());
            created.add(selectionRef);
            progress("Existing exams read; six score fixtures saved");
            try (ActivityScenario<MainActivity> main = ActivityScenario.launch(MainActivity.class)) {
                waitHome(main);
                progress("Home rendered actual account data");
                main.onActivity(activity -> {
                    assertEquals(latest.getName(), text(activity, R.id.home_recent_exam_name));
                    assertEquals("75", text(activity, R.id.home_english_score));
                    assertEquals(activity.getString(R.string.home_review_count, 12), text(activity, R.id.home_unreviewed_count));
                    Exam next = model(activity).current().nextExam(HomeData.today());
                    assertEquals(next == null ? activity.getString(R.string.home_no_next_exam) : next.getName(),
                            text(activity, R.id.home_next_exam_name));
                    activity.<android.widget.RadioGroup>findViewById(R.id.home_trend_subjects).check(R.id.home_trend_english);
                    String chart = activity.findViewById(R.id.home_score_trend_chart).getContentDescription().toString();
                    assertFalse(chart.contains("70점"));
                    assertTrue(chart.contains("71점"));
                    assertTrue(chart.contains("75점"));
                    ((BottomNavigationView) activity.findViewById(R.id.bottom_navigation)).setSelectedItemId(R.id.nav_records);
                });
                Intent inputIntent = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), ExamInputActivity.class)
                        .putExtra(FirestorePaths.EXTRA_EXAM_ID, latest.getId());
                android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
                android.app.Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                        ExamInputActivity.class.getName(), null, false);
                main.onActivity(activity -> activity.startActivity(inputIntent));
                ExamInputActivity input = (ExamInputActivity) monitor.waitForActivityWithTimeout(30_000);
                assertNotNull("Score input must open from the existing main task", input);
                try {
                    waitUntil(() -> {
                        boolean[] ready = {false};
                        onInput(input, activity -> {
                            if (activity.binding.subjectEnglish.isEnabled()
                                    && activity.binding.subjectEnglish.getVisibility() == android.view.View.VISIBLE
                                    && latest.getName().contentEquals(activity.binding.examInputExamName.getText())) {
                                activity.binding.subjectEnglish.performClick();
                                ready[0] = "75".contentEquals(activity.binding.examInputRawScore.getText());
                            }
                        });
                        return ready[0];
                    });
                    onInput(input, activity -> {
                        activity.binding.examInputRawScore.setText("93");
                        activity.binding.examInputSave.performClick();
                    });
                    DocumentReference scoreRef = db.collection("scores").document(Score.makeId(uid, latest.getId(), "영어"));
                    waitUntil(() -> Long.valueOf(93).equals(await(scoreRef.get(Source.SERVER)).getLong("rawScore")));
                    progress("Score entry acknowledged by server");
                } finally {
                    instrumentation.removeMonitor(monitor);
                }
                main.onActivity(activity -> ((BottomNavigationView) activity.findViewById(R.id.bottom_navigation)).setSelectedItemId(R.id.nav_home));
                waitHome(main);
                progress("Returning home refreshed the score");
                main.onActivity(activity -> {
                    assertEquals("93", text(activity, R.id.home_english_score));
                    HomeFragment home = (HomeFragment) activity.getSupportFragmentManager().getPrimaryNavigationFragment();
                    HomeData data = model(activity).current();
                    HomeData.ReviewItem item = data.reviewItems(id -> null).stream()
                            .filter(row -> row.score.getExamId().equals(latest.getId()) && row.number == 1).findFirst().get();
                    QuestionDetailFragment.forItem(data, item).showNow(home.getChildFragmentManager(), QuestionDetailFragment.TAG);
                });
                waitUntil(() -> {
                    boolean[] ready = {false};
                    main.onActivity(activity -> ready[0] = question(activity).requireView().findViewById(R.id.question_comment).isEnabled());
                    return ready[0];
                });
                main.onActivity(activity -> {
                    android.view.View view = question(activity).requireView();
                    ((TextView) view.findViewById(R.id.question_comment)).setText("실제 계정 통합 검증 풀이");
                    ((androidx.appcompat.widget.SwitchCompat) view.findViewById(R.id.question_review_done)).setChecked(true);
                    view.findViewById(R.id.question_note_save).performClick();
                });
                waitUntil(() -> Boolean.TRUE.equals(await(noteRef.get(Source.SERVER)).getBoolean("done")));
                progress("Review note acknowledged by server");
                waitUntil(() -> {
                    boolean[] saved = {false};
                    main.onActivity(activity -> saved[0] = activity.getString(R.string.question_note_saved).contentEquals(
                            ((TextView) question(activity).requireView().findViewById(R.id.question_note_status)).getText()));
                    return saved[0];
                });
                main.onActivity(activity -> {
                    assertEquals(activity.getString(R.string.home_review_count, 11), text(activity, R.id.home_unreviewed_count));
                    assertEquals(activity.getString(R.string.home_review_percent, 8), text(activity, R.id.home_review_progress_value));
                    question(activity).dismissNow();
                });
                auth.signOut();
                await(auth.signInWithEmailAndPassword(email, password));
                waitHome(main);
                progress("Re-login loaded persisted score and review note");
                main.onActivity(activity -> {
                    assertEquals("93", text(activity, R.id.home_english_score));
                    assertEquals(activity.getString(R.string.home_review_count, 11), text(activity, R.id.home_unreviewed_count));
                    assertEquals("실제 계정 통합 검증 풀이", model(activity).current().note(noteRef.getId()).getComment());
                });
            }
        } finally {
            // Attempt every cleanup even if an earlier deletion fails.
            List<Exception> failures = new ArrayList<>();
            for (DocumentReference reference : created) {
                try { await(reference.delete()); } catch (Exception failure) { failures.add(failure); }
            }
            if (account != null) {
                try { await(account.delete()); } catch (Exception failure) { failures.add(failure); }
            }
            auth.signOut();
            if (!failures.isEmpty()) throw new AssertionError("Test fixture cleanup failed", failures.get(0));
            progress("Temporary data and account deleted");
        }
    }

    private void put(DocumentReference ref, Object data) throws Exception { created.add(ref); await(ref.set(data)); }
    private static void onInput(ExamInputActivity activity, java.util.function.Consumer<ExamInputActivity> action) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> action.accept(activity));
    }
    private static void progress(String message) {
        android.os.Bundle result = new android.os.Bundle();
        result.putString("stream", message + "\n");
        InstrumentationRegistry.getInstrumentation().sendStatus(2, result);
    }
    private static <T> T await(Task<T> task) throws Exception { return Tasks.await(task, 40, TimeUnit.SECONDS); }
    private static HomeDataModel model(MainActivity activity) {
        return new ViewModelProvider(activity.getSupportFragmentManager().findFragmentByTag("tab_home")).get(HomeDataModel.class);
    }
    private static QuestionDetailFragment question(MainActivity activity) {
        return (QuestionDetailFragment) activity.getSupportFragmentManager().findFragmentByTag("tab_home")
                .getChildFragmentManager().findFragmentByTag(QuestionDetailFragment.TAG);
    }
    private static String text(MainActivity activity, int id) { return ((TextView) activity.findViewById(id)).getText().toString(); }
    private static void waitHome(ActivityScenario<MainActivity> scenario) throws Exception {
        waitUntil(() -> {
            boolean[] ready = {false};
            scenario.onActivity(activity -> {
                HomeData data = model(activity).current();
                ready[0] = !data.loading && data.owner != null
                        && data.owner.equals(FirebaseAuth.getInstance().getUid())
                        && data.examsAvailable && data.scoresAvailable && data.notesAvailable
                        && !data.datedScores(null).isEmpty()
                        && data.exam(data.datedScores(null).get(data.datedScores(null).size() - 1).getExamId()).getName()
                            .equals(text(activity, R.id.home_recent_exam_name));
            });
            return ready[0];
        });
    }
    private interface Check { boolean ready() throws Exception; }
    private static void waitUntil(Check check) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 45_000;
        do { if (check.ready()) return; SystemClock.sleep(100); } while (SystemClock.uptimeMillis() < deadline);
        fail("Timed out waiting for Firebase/UI state");
    }
}
