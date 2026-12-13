package com.team.mogolog;

import static org.junit.Assert.*;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.team.mogolog.model.Note;
import com.team.mogolog.model.Score;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** 각 테스트 실행 전에 테스트 기기의 CAMERA 권한과 user-set/user-fixed 플래그를 초기화한다. */
@RunWith(AndroidJUnit4.class)
public class QuestionCameraPermissionTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context context = instrumentation.getTargetContext();

    @Test public void firstEntryAllowDoesNotStartCameraAndRotationDoesNotAskAgain() {
        try (Fixture fixture = new Fixture()) {
            clickSystemPermission("permission_allow_foreground_only_button");
            await(() -> ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED);
            fixture.awaitReady();
            assertEquals(0, fixture.cameras.get());
            fixture.scenario.recreate();
            fixture.awaitReady();
            assertNoPermissionPrompt();
            fixture.click(R.id.question_capture_photo);
            await(() -> fixture.cameras.get() == 1);
        }
    }

    @Test public void denialKeepsCommentsEditableAndOffersRetryAndSettings() {
        try (Fixture fixture = new Fixture()) {
            clickSystemPermission("permission_deny_button");
            fixture.awaitReady();
            fixture.scenario.onActivity(activity -> {
                View root = fixture.question(activity).requireView();
                assertTrue(root.findViewById(R.id.question_comment).isEnabled());
                assertEquals(View.VISIBLE, root.findViewById(R.id.question_camera_permission_status).getVisibility());
            });
            assertEquals(0, fixture.cameras.get());
            fixture.scenario.recreate();
            fixture.awaitReady();
            assertNoPermissionPrompt();
            fixture.click(R.id.question_capture_photo);
            clickNode("android:id/button1"); // 사용 이유 안내 후 재요청
            clickSystemPermission("permission_deny_button");
            fixture.awaitReady();
            fixture.scenario.onActivity(activity -> {
                View root = fixture.question(activity).requireView();
                assertTrue(root.findViewById(R.id.question_comment).isEnabled());
                assertEquals(View.VISIBLE, root.findViewById(R.id.question_camera_settings).getVisibility());
            });
            fixture.click(R.id.question_camera_settings);
            await(() -> fixture.settings.get() == 1);
            assertEquals(0, fixture.cameras.get());
        }
    }

    private final class Fixture implements AutoCloseable {
        final AtomicInteger cameras = new AtomicInteger();
        final AtomicInteger settings = new AtomicInteger();
        final Instrumentation.ActivityMonitor monitor;
        final ActivityScenario<MainActivity> scenario;

        Fixture() {
            org.junit.Assume.assumeTrue("Run each permission UI method on a reset test device with cameraPermissionUi=true",
                    "true".equals(InstrumentationRegistry.getArguments().getString("cameraPermissionUi")));
            assertEquals("Reset CAMERA permission before running this method", PackageManager.PERMISSION_DENIED,
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA));
            context.getSharedPreferences(QuestionDetailFragment.CAMERA_PERMISSION_PREFS, Context.MODE_PRIVATE).edit().clear().commit();
            UiAutomation automation = instrumentation.getUiAutomation();
            AccessibilityServiceInfo info = automation.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            automation.setServiceInfo(info);
            monitor = new Instrumentation.ActivityMonitor() {
                @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                    if (MediaStore.ACTION_IMAGE_CAPTURE.equals(intent.getAction())) {
                        assertEquals(PackageManager.PERMISSION_GRANTED,
                                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA));
                        cameras.incrementAndGet();
                        return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
                    }
                    if (Settings.ACTION_APPLICATION_DETAILS_SETTINGS.equals(intent.getAction())) {
                        assertEquals("package:" + context.getPackageName(), intent.getDataString());
                        settings.incrementAndGet();
                        return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
                    }
                    return null;
                }
            };
            instrumentation.addMonitor(monitor);
            scenario = ActivityScenario.launch(MainActivity.class);
            scenario.onActivity(activity -> {
                Fragment home = activity.getSupportFragmentManager().getPrimaryNavigationFragment();
                HomeDataModel model = new ViewModelProvider(home).get(HomeDataModel.class);
                if (!model.isDemo()) model.toggleDemo();
                Score score = new Score(); score.setUid(model.owner());
                score.setExamId("permission-test-" + UUID.randomUUID()); score.setSubject("수학");
                String id = Note.makeId(model.owner(), score.getExamId(), "수학", 21);
                QuestionDetailFragment.forItem(model.current(), new HomeData.ReviewItem(score, 21, id, false))
                        .showNow(home.getChildFragmentManager(), QuestionDetailFragment.TAG);
            });
        }

        QuestionDetailFragment question(MainActivity activity) {
            Fragment home = activity.getSupportFragmentManager().getPrimaryNavigationFragment();
            return (QuestionDetailFragment) home.getChildFragmentManager().findFragmentByTag(QuestionDetailFragment.TAG);
        }

        void click(int id) { scenario.onActivity(activity -> question(activity).requireView().findViewById(id).performClick()); }

        void awaitReady() {
            await(() -> {
                boolean[] ready = {false};
                scenario.onActivity(activity -> {
                    QuestionDetailFragment question = question(activity);
                    ready[0] = question != null && question.getView() != null
                            && question.requireDialog().getWindow().getDecorView().hasWindowFocus()
                            && question.requireView().findViewById(R.id.question_capture_photo).isEnabled();
                });
                return ready[0];
            });
        }

        @Override public void close() { scenario.close(); instrumentation.removeMonitor(monitor); }
    }

    private void clickSystemPermission(String button) {
        await(() -> clickIfFound("com.android.permissioncontroller:id/" + button)
                || clickIfFound("com.google.android.permissioncontroller:id/" + button)
                || (button.equals("permission_deny_button")
                && (clickIfFound("com.android.permissioncontroller:id/permission_deny_and_dont_ask_again_button")
                || clickIfFound("com.google.android.permissioncontroller:id/permission_deny_and_dont_ask_again_button"))));
    }

    private void clickNode(String id) { await(() -> clickIfFound(id)); }

    private boolean clickIfFound(String id) {
        AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
        if (root == null) return false;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(id)) {
            if (node.isEnabled() && node.isVisibleToUser()) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    private void assertNoPermissionPrompt() {
        AccessibilityNodeInfo root = instrumentation.getUiAutomation().getRootInActiveWindow();
        assertNotNull(root);
        assertTrue(root.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/permission_deny_button").isEmpty());
        assertTrue(root.findAccessibilityNodeInfosByViewId("com.google.android.permissioncontroller:id/permission_deny_button").isEmpty());
    }

    private interface Check { boolean ready(); }
    private static void await(Check check) {
        long deadline = SystemClock.uptimeMillis() + 15_000;
        do {
            if (check.ready()) return;
            SystemClock.sleep(100);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Camera permission UI did not reach the expected state");
    }
}
