package com.team.mogolog;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.google.firebase.auth.FirebaseAuth;
import java.text.SimpleDateFormat;
import java.util.*;

public final class ExamReminder {
    static final String CHANNEL = "exam_reminders";
    static final String FIRE = "com.team.mogolog.EXAM_REMINDER";
    static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("exam_reminder", Context.MODE_PRIVATE);
    }
    public static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    public static void channel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "모의고사 전날 알림", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("다음 모의고사 전날 오전 9시 알림");
            c.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }
    public static boolean permitted(Context c) {
        channel(c);
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c,
                "android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return false;
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = c.getSystemService(NotificationManager.class).getNotificationChannel(CHANNEL);
            return ch != null && ch.getImportance() != NotificationManager.IMPORTANCE_NONE;
        }
        return true;
    }
    public static long time(String date) {
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA);
            format.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
            format.setLenient(false);
            Date parsed = format.parse(date);
            if (parsed == null || !format.format(parsed).equals(date)) return -1;
            Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul"));
            calendar.setTime(parsed);
            calendar.add(Calendar.DAY_OF_MONTH, -1);
            calendar.set(Calendar.HOUR_OF_DAY, 9);
            return calendar.getTimeInMillis();
        } catch (Exception e) { return -1; }
    }
    private static PendingIntent alarm(Context c, int flags) {
        return PendingIntent.getBroadcast(c, 701, new Intent(c, ExamReminderReceiver.class).setAction(FIRE),
                flags | PendingIntent.FLAG_IMMUTABLE);
    }
    public static void cancelAlarm(Context c) {
        PendingIntent pending = alarm(c, PendingIntent.FLAG_NO_CREATE);
        if (pending != null) {
            c.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
    }
    public static void disable(Context c) {
        cancelAlarm(c);
        prefs(c).edit().clear().apply();
        NotificationManagerCompat.from(c).cancel(701);
    }
    public static void schedule(Context c, String uid, String id, String name, String date) {
        cancelAlarm(c);
        prefs(c).edit().putBoolean("enabled", true).putString("uid", uid)
                .putString("examId", id).putString("name", name).putString("date", date).apply();
        restore(c);
    }
    public static void restore(Context c) {
        cancelAlarm(c);
        if (!enabled(c)) return;
        String owner = prefs(c).getString("uid", "");
        if (!owner.equals(FirebaseAuth.getInstance().getUid())) return;
        long trigger = time(prefs(c).getString("date", ""));
        if (trigger <= System.currentTimeMillis()) return;
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                trigger, alarm(c, PendingIntent.FLAG_UPDATE_CURRENT));
    }
    public static void show(Context c, boolean test) {
        if (!permitted(c)) return;
        if (!test && (!enabled(c) || !prefs(c).getString("uid", "").equals(FirebaseAuth.getInstance().getUid()))) return;
        if (!test) {
            long trigger = time(prefs(c).getString("date", ""));
            // Suppress stale delivery after the intended reminder day.
            if (trigger < 0 || System.currentTimeMillis() < trigger
                    || System.currentTimeMillis() >= trigger + 15L * 60 * 60 * 1000) return;
        }
        Intent open = new Intent(c, LoginActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent tap = PendingIntent.getActivity(c, 701, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String name = prefs(c).getString("name", "모의고사");
        NotificationCompat.Builder notification = new NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_exam_notification)
                .setContentTitle("[D-1] 내일은 모의고사 날이에요")
                .setContentText(name + " · " + dayText(prefs(c).getString("date", "")))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(
                        name + " · " + dayText(prefs(c).getString("date", ""))
                                + "\n틀린 문제 다시 보고, 신분증·필기구 챙기세요!"))
                .setContentIntent(tap).setAutoCancel(true);
        try { NotificationManagerCompat.from(c).notify(701, notification.build()); }
        catch (SecurityException ignored) { }
    }
    // "2027-03-23" → "3월 23일(화)"
    static String dayText(String date) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA);
            in.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
            SimpleDateFormat out = new SimpleDateFormat("M월 d일(E)", Locale.KOREA);
            out.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
            return out.format(in.parse(date));
        } catch (Exception e) {
            return "내일";
        }
    }
    private ExamReminder() { }
}
