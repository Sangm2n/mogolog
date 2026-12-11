package com.team.mogolog;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ExamReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (ExamReminder.FIRE.equals(intent.getAction())) ExamReminder.show(context, false);
        else ExamReminder.restore(context);
    }
}
