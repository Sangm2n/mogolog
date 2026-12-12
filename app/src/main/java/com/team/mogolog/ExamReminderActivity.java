package com.team.mogolog;

import android.Manifest;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.DocumentSnapshot;
import com.team.mogolog.model.FirestorePaths;

public class ExamReminderActivity extends AppCompatActivity {
    private TextView status;
    private Button enable;
    private boolean loading;
    private boolean reserveAfterPermission; // 예약 버튼에서 권한을 물었으면 허용 후 바로 예약
    private final ActivityResultLauncher<String> permission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), allowed -> {
                if (allowed && reserveAfterPermission) reserve();
                else if (allowed) display();
                else status.setText("알림 권한이 허용되지 않았습니다. 예약 버튼을 누르면 알림 설정 화면으로 이동합니다.");
                reserveAfterPermission = false;
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        // 화면은 activity_exam_reminder.xml (앱 공통 디자인)
        setContentView(R.layout.activity_exam_reminder);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        TextView back = findViewById(R.id.reminder_back);
        back.setOnClickListener(v -> finish());
        status = findViewById(R.id.reminder_status);
        enable = findViewById(R.id.reminder_enable);
        enable.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(this,
                    Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                reserveAfterPermission = true;
                permission.launch(Manifest.permission.POST_NOTIFICATIONS);
            } else reserve();
        });
        Button disable = findViewById(R.id.reminder_disable);
        disable.setOnClickListener(v -> {
            if (loading) return;
            ExamReminder.disable(this); display();
        });
        Button test = findViewById(R.id.reminder_test);
        test.setOnClickListener(v -> {
            if (!ExamReminder.permitted(this)) { status.setText("알림 권한과 시스템 알림 설정을 먼저 확인해주세요."); return; }
            ExamReminder.show(this, true);
            Toast.makeText(this,"상단 알림창을 내려 확인해주세요.",Toast.LENGTH_LONG).show();
        });
        askPermissionOnEnter(state);
    }
    // 화면에 처음 들어왔을 때 알림 권한이 없으면 바로 허용 창 띄우기 (화면 회전 때는 다시 안 물음)
    private void askPermissionOnEnter(Bundle state) {
        if (state != null || Build.VERSION.SDK_INT < 33) return;
        if (androidx.core.content.ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        reserveAfterPermission = false;
        permission.launch(Manifest.permission.POST_NOTIFICATIONS);
    }
    // 알림이 꺼져 있을 때 이 앱의 알림 설정 화면 열기
    private void openNotificationSettings() {
        Intent intent = Build.VERSION.SDK_INT >= 26
                ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName()));
        startActivity(intent);
    }
    @Override protected void onResume() { super.onResume(); if (!loading) display(); }
    private void display() {
        if (ExamReminder.enabled(this)) {
            String date = ExamReminder.prefs(this).getString("date", "");
            String name = ExamReminder.prefs(this).getString("name", "");
            status.setText((ExamReminder.time(date) > System.currentTimeMillis() ? "예약됨: " : "지난 예약: ")
                    + name + "\n시험일: " + date + "\n알림 권한: " + (ExamReminder.permitted(this) ? "허용" : "차단"));
        } else status.setText("예약된 시험 알림이 없습니다.");
    }
    private void reserve() {
        if (loading) return;
        if (!ExamReminder.permitted(this)) {
            status.setText("알림이 꺼져 있어 알림 설정 화면을 열었어요. 알림을 허용한 뒤 다시 예약해주세요.");
            openNotificationSettings();
            return;
        }
        final String uid = FirebaseAuth.getInstance().getUid();
        if (uid == null) { status.setText("먼저 로그인해주세요."); return; }
        loading = true; enable.setEnabled(false); status.setText("시험 목록을 확인하고 있습니다.");
        FirebaseFirestore.getInstance().collection(FirestorePaths.EXAMS).get().addOnCompleteListener(this, task -> {
            loading = false; enable.setEnabled(true);
            if (!uid.equals(FirebaseAuth.getInstance().getUid())) { status.setText("로그인 상태가 변경되었습니다."); return; }
            if (!task.isSuccessful()) { status.setText("시험 조회 실패: " + task.getException()); return; }
            DocumentSnapshot next = null;
            long earliest = Long.MAX_VALUE;
            // Nearest upcoming exam, including one whose reminder time has already passed.
            for (DocumentSnapshot doc : task.getResult()) {
                // 평가원·교육청 시험만 (사설 모의고사는 제외)
                String type = doc.getString("type");
                if (!"평가원".equals(type) && !"교육청".equals(type)) continue;
                long at = ExamReminder.time(doc.getString("date"));
                long examDay = at < 0 ? -1 : at + 15L * 60 * 60 * 1000;
                if (examDay > System.currentTimeMillis() && at < earliest) { earliest = at; next = doc; }
            }
            if (next == null) { ExamReminder.disable(this); status.setText("예정된 평가원·교육청 모의고사가 없습니다."); return; }
            if (earliest <= System.currentTimeMillis()) {
                ExamReminder.disable(this);
                status.setText("가장 가까운 시험은 이미 전날 오전 9시가 지났습니다. 해당 시험의 알림은 예약하지 않았습니다."); return;
            }
            String name = next.getString("name");
            ExamReminder.schedule(this, uid, next.getId(), name == null ? next.getId() : name, next.getString("date"));
            display();
        });
    }
}
