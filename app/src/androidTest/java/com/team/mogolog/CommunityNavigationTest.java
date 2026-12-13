package com.team.mogolog;

import static org.junit.Assert.*;

import android.os.SystemClock;
import android.view.View;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.team.mogolog.model.Exam;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.*;

/** Exercises real widgets and Fragment lifecycles with a controlled exam fetch; no data writes. */
@RunWith(AndroidJUnit4.class)
public class CommunityNavigationTest {
    public static class FixtureCommunityFragment extends CommunityFragment {
        static Task<List<Exam>> response;
        @Override protected Task<List<Exam>> fetchExams() { return response; }
    }

    @Test public void pendingRequestUsesLatestQuestionAndReusesExistingTab() {
        TaskCompletionSource<List<Exam>> pending = new TaskCompletionSource<>();
        FixtureCommunityFragment.response = pending.getTask();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                addCommunity(activity);
                assertTrue(activity.openQuestionCommunity("exam", "수학", "미적분", 23));
                assertTrue(activity.openQuestionCommunity("exam", "국어", "언어와매체", 35));
            });
            pending.setResult(exams());
            awaitSelection(scenario, "국어", "언어와매체", 35);
            Fragment[] first = new Fragment[1];
            scenario.onActivity(activity -> {
                first[0] = activity.getSupportFragmentManager().findFragmentByTag("tab_community");
                assertTrue(activity.openQuestionCommunity("exam", "수학", "미적분", 22));
            });
            awaitSelection(scenario, "수학", "공통 문항", 22);
            scenario.onActivity(activity -> {
                assertSame(first[0], activity.getSupportFragmentManager().findFragmentByTag("tab_community"));
                assertEquals(R.id.nav_community, ((BottomNavigationView) activity.findViewById(R.id.bottom_navigation)).getSelectedItemId());
            });
        }
    }

    @Test public void selectedQuestionSurvivesRecreationReloadAndSwitchingTabs() {
        FixtureCommunityFragment.response = Tasks.forResult(exams());
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                addCommunity(activity);
                activity.openQuestionCommunity("exam", "수학", "기하", 30);
            });
            awaitSelection(scenario, "수학", "기하", 30);
            scenario.recreate();
            awaitSelection(scenario, "수학", "기하", 30);
            scenario.onActivity(activity -> activity.findViewById(R.id.buttonCommunityReload).performClick());
            awaitSelection(scenario, "수학", "기하", 30);
            scenario.onActivity(activity -> {
                BottomNavigationView tabs = activity.findViewById(R.id.bottom_navigation);
                tabs.setSelectedItemId(R.id.nav_home);
                tabs.setSelectedItemId(R.id.nav_community);
            });
            awaitSelection(scenario, "수학", "기하", 30);
        }
    }

    @Test public void missingTargetNeverFallsBackToAnotherExamAndCanBeRetried() {
        FixtureCommunityFragment.response = Tasks.forResult(exams());
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                addCommunity(activity);
                assertFalse(activity.openQuestionCommunity("exam", "수학", null, 23));
                assertTrue(activity.openQuestionCommunity("deleted-exam", "영어", null, 1));
            });
            awaitUnavailable(scenario);
            scenario.recreate();
            awaitUnavailable(scenario);
            scenario.onActivity(activity -> activity.findViewById(R.id.buttonCommunityReload).performClick());
            awaitUnavailable(scenario);
            scenario.onActivity(activity -> activity.openQuestionCommunity("exam", "영어", null, 45));
            awaitSelection(scenario, "영어", "공통", 45);
        }
    }

    @Test public void searchAndPersonalListWorkAlongsideExamWideChat() {
        FixtureCommunityFragment.response = Tasks.forResult(exams());
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                addCommunity(activity);
                activity.openQuestionCommunity("exam", "수학", "기하", 30);
            });
            awaitSelection(scenario, "수학", "기하", 30);
            scenario.onActivity(activity -> {
                ((TextView) activity.findViewById(R.id.communityNumberSearch)).setText("14");
                activity.findViewById(R.id.communitySearchSubmit).performClick();
            });
            awaitSelection(scenario, "수학", "공통 문항", 14);
            scenario.onActivity(activity -> {
                CommunityFragment fragment = (CommunityFragment) activity.getSupportFragmentManager()
                        .findFragmentByTag("tab_community");
                activity.findViewById(R.id.communityMyQuestions).performClick();
                MyQuestionsDialog dialog = (MyQuestionsDialog) fragment.getChildFragmentManager()
                        .findFragmentByTag("my_questions");
                assertTrue(dialog.requireDialog().isShowing());
                dialog.dismissNow();
                activity.findViewById(R.id.communityTabChat).performClick();
                assertEquals(View.GONE, activity.findViewById(R.id.spinnerCommunitySubject).getVisibility());
                assertEquals(View.GONE, activity.findViewById(R.id.layoutCommunityElective).getVisibility());
                TextView summary = activity.findViewById(R.id.communityScopeSummary);
                assertTrue(summary.getText().toString().contains("대상 시험 · 전체 채팅"));
                TextView input = activity.findViewById(R.id.communityChatInput);
                input.setText("임시 메시지");
                activity.findViewById(R.id.communityTabQuestions).performClick();
                activity.findViewById(R.id.communityScopeSummary).performClick();
            });
            await(scenario, activity -> activity.findViewById(R.id.spinnerCommunitySubject).isShown());
            scenario.onActivity(activity -> {
                ((Spinner) activity.findViewById(R.id.spinnerCommunitySubject)).setSelection(2);
            });
            await(scenario, activity -> ((TextView) activity.findViewById(R.id.communityScopeSummary))
                    .getText().toString().contains("영어"));
            scenario.onActivity(activity -> {
                activity.findViewById(R.id.communityTabChat).performClick();
                TextView input = activity.findViewById(R.id.communityChatInput);
                assertEquals("임시 메시지", input.getText().toString());
            });
        }
    }

    private static void addCommunity(MainActivity activity) {
        Fragment fixture = new FixtureCommunityFragment();
        activity.getSupportFragmentManager().beginTransaction()
                .add(R.id.fragment_container, fixture, "tab_community").hide(fixture)
                .setMaxLifecycle(fixture, Lifecycle.State.CREATED).commitNow();
    }

    private static void awaitSelection(ActivityScenario<MainActivity> scenario, String subject, String elective, int question) {
        await(scenario, activity -> {
            Spinner subjects = activity.findViewById(R.id.spinnerCommunitySubject);
            Spinner electives = activity.findViewById(R.id.spinnerCommunityElective);
            Spinner numbers = activity.findViewById(R.id.spinnerCommunityQuestion);
            if (subjects == null || numbers == null || !subject.equals(subjects.getSelectedItem())
                    || !elective.equals(electives.getSelectedItem()) || !(question + "번").equals(numbers.getSelectedItem())) return false;
            TextView summary = activity.findViewById(R.id.textCommunitySelection);
            return summary.getText().toString().endsWith(question + "번")
                    && activity.findViewById(R.id.buttonCommunityWrite).isEnabled();
        });
    }

    private static void awaitUnavailable(ActivityScenario<MainActivity> scenario) {
        await(scenario, activity -> {
            TextView selection = activity.findViewById(R.id.textCommunitySelection);
            return selection != null && activity.getString(R.string.community_target_unavailable).contentEquals(selection.getText())
                    && !activity.findViewById(R.id.buttonCommunityWrite).isEnabled();
        });
    }

    private interface Check { boolean matches(MainActivity activity); }
    private static void await(ActivityScenario<MainActivity> scenario, Check check) {
        long deadline = SystemClock.uptimeMillis() + 15_000;
        do {
            boolean[] ready = {false};
            scenario.onActivity(activity -> ready[0] = check.matches(activity));
            if (ready[0]) return;
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Community selectors did not match the requested question");
    }

    private static List<Exam> exams() {
        Exam target = new Exam();
        target.setId("exam"); target.setName("대상 시험"); target.setDate("2026-06-04");
        target.setSubjects(Arrays.asList("국어", "수학", "영어"));
        Map<String, Integer> counts = new HashMap<>();
        counts.put("국어", 45); counts.put("수학", 30); counts.put("영어", 45);
        target.setQuestionCounts(counts);
        Exam first = new Exam();
        first.setId("another"); first.setName("다른 시험"); first.setDate("2026-11-19");
        first.setSubjects(target.getSubjects()); first.setQuestionCounts(counts);
        return Arrays.asList(first, target);
    }
}
