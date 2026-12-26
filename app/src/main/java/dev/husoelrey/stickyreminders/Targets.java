package dev.husoelrey.stickyreminders;

import android.app.Notification;
import android.content.Context;
import android.service.notification.StatusBarNotification;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class Targets {

    static final String PKG_TICKTICK = "com.ticktick.task";
    static final String PKG_ALARMCLOCK = "com.alarmclock.xtreme.free";

    static final String TICKTICK_DISPATCH_ACTIVITY =
            "com.ticktick.task.reminder.AlertActionDispatchActivity";
    static final String TICKTICK_ACT_DONE = "single_done_action";
    static final String TICKTICK_ACT_SNOOZE = "snooze_dialog_action";
    static final String TICKTICK_ACT_CLICK = "old_click_action";
    static final String TICKTICK_EXTRA_TASK_ID = "reminder_task_id";
    static final String TICKTICK_EXTRA_CANCEL_RING = "extra_reminder_cancel_ringtone";

    private static final Set<String> TICKTICK_CHANNELS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "task_reminder_notification_channel",
                    "habit_reminder_notification_channel",
                    "countdown_reminder_notification_channel"
            )));

    private static final Set<String> ALARMCLOCK_CHANNELS = Collections.unmodifiableSet(
            new HashSet<>(Collections.singletonList(
                    "com.alarmclock.xtreme.REMINDERS_CHANNEL"
            )));

    private Targets() {
    }

    static boolean isMonitoredPackage(String pkg) {
        return PKG_TICKTICK.equals(pkg) || PKG_ALARMCLOCK.equals(pkg);
    }

    static boolean isTargetReminder(Context context, StatusBarNotification sbn) {
        if (sbn == null) {
            return false;
        }
        String pkg = sbn.getPackageName();
        Notification n = sbn.getNotification();
        if (n == null) {
            return false;
        }
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return false;
        }
        String channelId = n.getChannelId();
        if (channelId == null) {
            return false;
        }
        if (PKG_TICKTICK.equals(pkg)) {
            return ReminderStore.isTickTickEnabled(context) && TICKTICK_CHANNELS.contains(channelId);
        }
        if (PKG_ALARMCLOCK.equals(pkg)) {
            return ReminderStore.isAlarmClockEnabled(context) && ALARMCLOCK_CHANNELS.contains(channelId);
        }
        return false;
    }

    static String originKeyOf(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        String tag = sbn.getTag();
        int id = sbn.getId();
        if (PKG_TICKTICK.equals(pkg)) {
            return tag != null && !tag.isEmpty()
                    ? "ticktick:" + tag + ":" + id
                    : "ticktick:" + id;
        }
        if (PKG_ALARMCLOCK.equals(pkg)) {
            return tag != null && !tag.isEmpty()
                    ? "alarmclock:" + tag
                    : "alarmclock:" + id;
        }
        return pkg + ":" + (tag != null ? tag : "") + ":" + id;
    }

    static int guardNotifIdOf(String originKey) {
        int h = originKey.hashCode() & 0x3FFFFFFF;
        return 10000 + (h % 200000000);
    }

    static String displayName(String pkg) {
        if (PKG_TICKTICK.equals(pkg)) {
            return "TickTick";
        }
        if (PKG_ALARMCLOCK.equals(pkg)) {
            return "Alarm Clock Xtreme";
        }
        return pkg;
    }

    static int accentColor(String pkg) {
        if (PKG_TICKTICK.equals(pkg)) {
            return 0xFF4772FA;
        }
        if (PKG_ALARMCLOCK.equals(pkg)) {
            return 0xFF33BBFF;
        }
        return 0xFF1E3A5F;
    }
}
