package com.team.mogolog;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.team.mogolog.model.Note;
import com.team.mogolog.model.Score;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** 외부 카메라 결과만 제어하고 실제 버튼, TakePicture 계약과 Fragment 수명을 검증한다. */
@RunWith(AndroidJUnit4.class)
public class QuestionCameraContractTest {
    @Test public void fullPhotoSurvivesRecreationAndFailedRetakesKeepIt() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(), android.Manifest.permission.CAMERA);
        AtomicInteger mode = new AtomicInteger();
        AtomicInteger launches = new AtomicInteger();
        AtomicReference<Uri> output = new AtomicReference<>();
        AtomicReference<Uri> first = new AtomicReference<>();
        Instrumentation.ActivityMonitor camera = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!MediaStore.ACTION_IMAGE_CAPTURE.equals(intent.getAction())) return null;
                launches.incrementAndGet();
                Uri uri = intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
                assertNotNull(uri);
                assertEquals("content", uri.getScheme());
                output.set(uri);
                if (mode.get() == 2) throw new ActivityNotFoundException();
                if (mode.get() == 3) throw new SecurityException();
                try {
                    QuestionPhotoCaptureTest.writePhoto(context, uri,
                            mode.get() == 0 ? 120 : 80, mode.get() == 0 ? 80 : 120, 1);
                } catch (IOException failure) { throw new AssertionError(failure); }
                return new Instrumentation.ActivityResult(
                        mode.get() == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, null);
            }
        };
        instrumentation.addMonitor(camera);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                Fragment home = activity.getSupportFragmentManager().getPrimaryNavigationFragment();
                HomeDataModel data = new ViewModelProvider(home).get(HomeDataModel.class);
                if (!data.isDemo()) data.toggleDemo();
                Score score = new Score();
                score.setUid(data.owner());
                score.setExamId("camera-test-" + UUID.randomUUID());
                score.setSubject("수학");
                String id = Note.makeId(data.owner(), score.getExamId(), "수학", 21);
                QuestionDetailFragment.forItem(data.current(), new HomeData.ReviewItem(score, 21, id, false))
                        .showNow(home.getChildFragmentManager(), QuestionDetailFragment.TAG);
            });
            awaitReady(scenario);
            scenario.onActivity(activity -> question(activity).requireView()
                    .findViewById(R.id.question_capture_photo).performClick());
            awaitReady(scenario);
            assertEquals(1, launches.get());
            first.set(output.get());
            assertPhoto(scenario);

            scenario.recreate();
            awaitReady(scenario);
            assertPhoto(scenario);
            assertEquals(1, launches.get());

            for (int resultMode = 1; resultMode <= 3; resultMode++) {
                mode.set(resultMode);
                scenario.onActivity(activity -> question(activity).requireView()
                        .findViewById(R.id.question_capture_photo).performClick());
                awaitReady(scenario);
                assertPhoto(scenario);
                assertFalse(new File(context.getCacheDir(),
                        "question_captures/" + output.get().getLastPathSegment()).exists());
                final int error = resultMode == 2 ? R.string.question_camera_unavailable
                        : resultMode == 3 ? R.string.question_camera_denied : 0;
                scenario.onActivity(activity -> {
                    TextView status = question(activity).requireView().findViewById(R.id.question_photo_status);
                    if (error != 0) assertEquals(activity.getString(error), status.getText().toString());
                });
            }
        } finally {
            instrumentation.removeMonitor(camera);
            if (first.get() != null) {
                String token = first.get().getLastPathSegment();
                new File(context.getNoBackupFilesDir(),
                        "question_review_photos/" + token.substring(0, token.indexOf('_')) + ".jpg").delete();
            }
        }
    }

    private static QuestionDetailFragment question(MainActivity activity) {
        Fragment home = activity.getSupportFragmentManager().getPrimaryNavigationFragment();
        return (QuestionDetailFragment) home.getChildFragmentManager().findFragmentByTag(QuestionDetailFragment.TAG);
    }

    private static void assertPhoto(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(activity -> {
            ImageView image = question(activity).requireView().findViewById(R.id.question_photo);
            assertNotNull(image.getDrawable());
            BitmapDrawable drawable = (BitmapDrawable) image.getDrawable();
            assertEquals(120, drawable.getBitmap().getWidth());
            assertEquals(80, drawable.getBitmap().getHeight());
            android.view.View upload = question(activity).requireView().findViewById(R.id.question_photo_upload);
            assertEquals(android.view.View.VISIBLE, upload.getVisibility());
            assertFalse("Demo photos must never upload to Firebase", upload.isEnabled());
        });
    }

    private static void awaitReady(ActivityScenario<MainActivity> scenario) {
        long deadline = SystemClock.uptimeMillis() + 10_000;
        do {
            boolean[] ready = {false};
            scenario.onActivity(activity -> {
                QuestionDetailFragment question = question(activity);
                ready[0] = question != null && question.getView() != null && question.requireView()
                        .findViewById(R.id.question_capture_photo).isEnabled();
            });
            if (ready[0]) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Photo controls did not become ready");
    }
}
