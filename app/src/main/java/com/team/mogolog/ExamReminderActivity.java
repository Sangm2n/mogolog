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
    private final ActivityResultLauncher<String> permission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), allowed -> {
                if (allowed) reserve();
                else status.setText("알림 권한이 허용되지 않았습니다. 시스템 알림 설정에서 허용해주세요.");
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(pad + safe.left, pad + safe.top, pad + safe.right, pad + safe.bottom);
            return insets;
        });
        setContentView(root);
        Button back = new Button(this); back.setText("‹ 홈으로"); root.addView(back);
        back.setOnClickListener(v -> finish());
        TextView title = new TextView(this); title.setText("다음 모의고사 알림"); title.setTextSize(22); root.addView(title);
        TextView description = new TextView(this);
        description.setText("가장 가까운 시험 1건을 전날 오전 9시(한국 시간)에 알려드립니다.\n절전 상태 등에 따라 실제 도착은 늦어질 수 있습니다.\n시험 일정 변경 후에는 다시 예약해주세요."); root.addView(description);
        status = new TextView(this); status.setPadding(0,pad,0,pad); root.addView(status);
        enable = new Button(this); enable.setText("다음 시험 알림 예약·갱신"); root.addView(enable);
        enable.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(this,
                    Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.POST_NOTIFICATIONS);
            else reserve();
        });
        Button disable = new Button(this); disable.setText("예약 취소"); root.addView(disable);
        disable.setOnClickListener(v -> {
            if (loading) return;
            ExamReminder.disable(this); display();
        });
        Button settings = new Button(this); settings.setText("시스템 알림 설정"); root.addView(settings);
        settings.setOnClickListener(v -> {
            Intent intent = Build.VERSION.SDK_INT >= 26
                    ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        Button test = new Button(this); test.setText("지금 테스트 알림 보내기"); root.addView(test);
        test.setOnClickListener(v -> {
            if (!ExamReminder.permitted(this)) { status.setText("알림 권한과 시스템 알림 설정을 먼저 확인해주세요."); return; }
            ExamReminder.show(this, true);
            Toast.makeText(this,"상단 알림창을 내려 확인해주세요.",Toast.LENGTH_LONG).show();
        });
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
        if (!ExamReminder.permitted(this)) { status.setText("시스템 설정에서 앱과 알림 채널을 허용해주세요."); return; }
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
                long at = ExamReminder.time(doc.getString("date"));
                long examDay = at < 0 ? -1 : at + 15L * 60 * 60 * 1000;
                if (examDay > System.currentTimeMillis() && at < earliest) { earliest = at; next = doc; }
            }
            if (next == null) { ExamReminder.disable(this); status.setText("등록된 다음 시험이 없습니다."); return; }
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
