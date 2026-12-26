package dev.husoelrey.stickyreminders;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class GuardNotifier {

    private static final String TAG = "StickyReminders";

    static final String EXTRA_ORIGIN_KEY = "origin_key";
    static final String EXTRA_GROUP_PACKAGE = "group_package";
    static final String EXTRA_ACTION_INDEX = "action_index";
    static final String EXTRA_ACTION_TITLE = "action_title";
    static final String EXTRA_MODE = "mode";
    static final String MODE_OPEN = "open";
    static final String MODE_OPEN_APP = "open_app";
    static final String MODE_ACTION = "action";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, Runnable> PENDING_REPOSTS = new HashMap<>();
    private static final long MIN_REPOST_SPACING_MS = 250L;
    private static long nextAllowedPostUptimeMs = 0L;

    private GuardNotifier() {
    }

    static void ensureChannel(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        createAppChannel(nm, Targets.CHANNEL_TICKTICK, "TickTick",
                "Persistent reminders from TickTick.");
        createAppChannel(nm, Targets.CHANNEL_ALARMCLOCK, "Alarm Clock Xtreme",
                "Persistent reminders from Alarm Clock Xtreme.");
        for (String oldId : new String[]{
                Targets.CHANNEL_LEGACY, Targets.CHANNEL_LEGACY_TT, Targets.CHANNEL_LEGACY_AC}) {
            try {
                nm.deleteNotificationChannel(oldId);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void createAppChannel(
            NotificationManager nm, String id, String name, String desc) {
        // Keep IMPORTANCE_HIGH with default sound on the channel so ColorOS/Realme UI sets
        // mShowIcon=true in the status bar; individual notifications are muted via setSilent(true).
        NotificationChannel ch = new NotificationChannel(
                id, name, NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription(desc);
        ch.enableLights(true);
        ch.setShowBadge(true);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }

    static void postGuard(Context context, StickyRecord rec) {
        if (rec == null || !rec.guardActive || LiveCache.isResolving(rec.originKey)) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        ensureChannel(appCtx);
        NotificationManager nm = appCtx.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }

        String channelId = Targets.channelIdFor(rec.sourcePackage);
        String groupKey = Targets.groupKeyFor(rec.sourcePackage);
        Icon appIcon = IconCache.getSmallIcon(appCtx, rec.sourcePackage);

        String displayTitle = rec.title.isEmpty() ? Targets.displayName(rec.sourcePackage) : rec.title;
        long displayWhen = rec.whenMs > 0L ? rec.whenMs : rec.createdAtMs;

        // Public version lets Android/ColorOS show reminder details on the lock screen even when
        // global "Hide sensitive notification content" is enabled for banks/messaging apps.
        Notification.Builder pubBuilder = new Notification.Builder(appCtx, channelId)
                .setSmallIcon(appIcon)
                .setColor(Targets.accentColor(rec.sourcePackage))
                .setSubText(Targets.displayName(rec.sourcePackage))
                .setContentTitle(displayTitle)
                .setContentText(rec.text)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (rec.bigText != null && !rec.bigText.isEmpty()) {
            pubBuilder.setStyle(new Notification.BigTextStyle().bigText(rec.bigText));
        } else if (!rec.text.isEmpty()) {
            pubBuilder.setStyle(new Notification.BigTextStyle().bigText(rec.text));
        }
        if (displayWhen > 0L) {
            pubBuilder.setWhen(displayWhen).setShowWhen(true);
        }

        Notification.Builder b = new Notification.Builder(appCtx, channelId)
                .setSmallIcon(appIcon)
                .setColor(Targets.accentColor(rec.sourcePackage))
                .setSubText(Targets.displayName(rec.sourcePackage))
                .setContentTitle(displayTitle)
                .setContentText(rec.text)
                .setGroup(groupKey)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setPublicVersion(pubBuilder.build())
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true);

        if (rec.bigText != null && !rec.bigText.isEmpty()) {
            b.setStyle(new Notification.BigTextStyle().bigText(rec.bigText));
        } else if (!rec.text.isEmpty()) {
            b.setStyle(new Notification.BigTextStyle().bigText(rec.text));
        }

        if (displayWhen > 0L) {
            b.setWhen(displayWhen).setShowWhen(true);
        }

        // Body tap opens the original reminder/app without clearing the sticky guard.
        Intent openIntent = new Intent(appCtx, ActionProxyActivity.class);
        openIntent.setAction("dev.husoelrey.stickyreminders.OPEN." + rec.guardNotifId);
        openIntent.putExtra(EXTRA_ORIGIN_KEY, rec.originKey);
        openIntent.putExtra(EXTRA_MODE, MODE_OPEN);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                appCtx,
                rec.guardNotifId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setContentIntent(openPi);

        // Backup deleteIntent: even if NotificationListenerService is rebinding, swipe re-posts.
        Intent delIntent = new Intent(appCtx, RePostReceiver.class);
        delIntent.setAction("dev.husoelrey.stickyreminders.REPOST." + rec.guardNotifId);
        delIntent.putExtra(EXTRA_ORIGIN_KEY, rec.originKey);
        PendingIntent delPi = PendingIntent.getBroadcast(
                appCtx,
                rec.guardNotifId,
                delIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        b.setDeleteIntent(delPi);

        // Action buttons: TickTick (Complete / Snooze) or Alarm Clock Xtreme (Done).
        List<String> titles = resolveActionTitles(rec);
        for (int i = 0; i < titles.size(); i++) {
            String actionTitle = titles.get(i);
            PendingIntent actionPi = buildActionPendingIntent(appCtx, rec, i, actionTitle);
            Notification.Action action = new Notification.Action.Builder(
                    (Icon) null, actionTitle, actionPi).build();
            b.addAction(action);
        }

        Notification notification = b.build();
        notification.flags |= Notification.FLAG_NO_CLEAR | Notification.FLAG_ONGOING_EVENT;
        try {
            nm.notify(rec.guardNotifId, notification);
            updateGroupSummary(appCtx, rec.sourcePackage);
            Log.d(TAG, "Posted guard notif id=" + rec.guardNotifId
                    + " group=" + groupKey + " key=" + rec.originKey);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to post guard notif key=" + rec.originKey, t);
        }
    }

    static void updateGroupSummary(Context context, String sourcePackage) {
        if (!Targets.isMonitoredPackage(sourcePackage)) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        NotificationManager nm = appCtx.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }

        List<StickyRecord> activeInGroup = new ArrayList<>();
        for (StickyRecord r : ReminderStore.getAll(appCtx)) {
            if (sourcePackage.equals(r.sourcePackage)
                    && r.guardActive
                    && !LiveCache.isResolving(r.originKey)) {
                activeInGroup.add(r);
            }
        }

        int summaryId = Targets.summaryIdFor(sourcePackage);
        if (activeInGroup.isEmpty()) {
            nm.cancel(summaryId);
            return;
        }

        ensureChannel(appCtx);
        String channelId = Targets.channelIdFor(sourcePackage);
        String groupKey = Targets.groupKeyFor(sourcePackage);
        String appName = Targets.displayName(sourcePackage);
        Icon appIcon = IconCache.getSmallIcon(appCtx, sourcePackage);

        long latestWhen = 0L;
        for (StickyRecord r : activeInGroup) {
            long w = r.whenMs > 0L ? r.whenMs : r.createdAtMs;
            if (w > latestWhen) {
                latestWhen = w;
            }
        }

        Intent openAppIntent = new Intent(appCtx, ActionProxyActivity.class);
        openAppIntent.setAction("dev.husoelrey.stickyreminders.OPEN_APP." + summaryId);
        openAppIntent.putExtra(EXTRA_MODE, MODE_OPEN_APP);
        openAppIntent.putExtra(EXTRA_GROUP_PACKAGE, sourcePackage);
        openAppIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openAppPi = PendingIntent.getActivity(
                appCtx,
                summaryId,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent delGroupIntent = new Intent(appCtx, RePostReceiver.class);
        delGroupIntent.setAction("dev.husoelrey.stickyreminders.REPOST_GROUP." + summaryId);
        delGroupIntent.putExtra(EXTRA_GROUP_PACKAGE, sourcePackage);
        PendingIntent delGroupPi = PendingIntent.getBroadcast(
                appCtx,
                summaryId,
                delGroupIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String summaryContentText = activeInGroup.size() == 1
                ? (!activeInGroup.get(0).title.isEmpty()
                        ? activeInGroup.get(0).title
                        : activeInGroup.get(0).text)
                : activeInGroup.size() + " active reminders";

        Notification.Builder pubSummary = new Notification.Builder(appCtx, channelId)
                .setSmallIcon(appIcon)
                .setColor(Targets.accentColor(sourcePackage))
                .setSubText(appName)
                .setContentTitle(appName)
                .setContentText(summaryContentText)
                .setStyle(buildInboxStyle(appName, activeInGroup))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (latestWhen > 0L) {
            pubSummary.setWhen(latestWhen).setShowWhen(true);
        }

        Notification.Builder sb = new Notification.Builder(appCtx, channelId)
                .setSmallIcon(appIcon)
                .setColor(Targets.accentColor(sourcePackage))
                .setSubText(appName)
                .setContentTitle(appName)
                .setContentText(summaryContentText)
                .setStyle(buildInboxStyle(appName, activeInGroup))
                .setGroup(groupKey)
                .setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setPublicVersion(pubSummary.build())
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppPi)
                .setDeleteIntent(delGroupPi);
        if (latestWhen > 0L) {
            sb.setWhen(latestWhen).setShowWhen(true);
        }
        Notification summary = sb.build();
        summary.flags |= Notification.FLAG_NO_CLEAR | Notification.FLAG_ONGOING_EVENT;
        try {
            nm.notify(summaryId, summary);
        } catch (Throwable t) {
            Log.e(TAG, "Failed to post group summary for " + sourcePackage, t);
        }
    }

    private static Notification.InboxStyle buildInboxStyle(
            String appName, List<StickyRecord> activeInGroup) {
        Notification.InboxStyle inbox = new Notification.InboxStyle()
                .setBigContentTitle(appName)
                .setSummaryText(activeInGroup.size() == 1
                        ? "1 active reminder"
                        : activeInGroup.size() + " active reminders");
        for (StickyRecord r : activeInGroup) {
            String line = !r.title.isEmpty() ? r.title : r.text;
            if (!line.isEmpty()) {
                inbox.addLine(line);
            }
        }
        return inbox;
    }

    private static List<String> resolveActionTitles(StickyRecord rec) {
        if (rec.actionTitles != null && !rec.actionTitles.isEmpty()) {
            List<String> nonEmpty = new ArrayList<>();
            for (String s : rec.actionTitles) {
                if (s != null && !s.trim().isEmpty()) {
                    nonEmpty.add(s);
                }
            }
            if (!nonEmpty.isEmpty()) {
                return nonEmpty;
            }
        }
        if (Targets.PKG_TICKTICK.equals(rec.sourcePackage)) {
            return Arrays.asList("Complete", "Snooze");
        }
        if (Targets.PKG_ALARMCLOCK.equals(rec.sourcePackage)) {
            return Collections.singletonList("Done");
        }
        return Collections.singletonList("Done");
    }

    private static PendingIntent buildActionPendingIntent(
            Context appCtx, StickyRecord rec, int index, String title) {
        int reqCode = (rec.guardNotifId * 31 + index + 1) & 0x7FFFFFFF;
        if (Targets.PKG_ALARMCLOCK.equals(rec.sourcePackage)) {
            // Alarm Clock Xtreme's Done is a BroadcastIntent; handle silently in background.
            Intent i = new Intent(appCtx, ActionProxyReceiver.class);
            i.setAction("dev.husoelrey.stickyreminders.ACTION." + rec.guardNotifId + "." + index);
            i.putExtra(EXTRA_ORIGIN_KEY, rec.originKey);
            i.putExtra(EXTRA_ACTION_INDEX, index);
            i.putExtra(EXTRA_ACTION_TITLE, title);
            return PendingIntent.getBroadcast(
                    appCtx, reqCode, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }
        // TickTick actions (Complete / Snooze) may start an Activity (Snooze dialog or
        // post-reboot AlertActionDispatchActivity); trampoline via NoDisplay Activity for BAL.
        Intent i = new Intent(appCtx, ActionProxyActivity.class);
        i.setAction("dev.husoelrey.stickyreminders.ACTION." + rec.guardNotifId + "." + index);
        i.putExtra(EXTRA_ORIGIN_KEY, rec.originKey);
        i.putExtra(EXTRA_ACTION_INDEX, index);
        i.putExtra(EXTRA_ACTION_TITLE, title);
        i.putExtra(EXTRA_MODE, MODE_ACTION);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                appCtx, reqCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void cancelGuard(Context context, StickyRecord rec) {
        if (rec == null) {
            return;
        }
        cancelScheduledRepost(rec.originKey);
        cancelGuardById(context, rec.guardNotifId);
        updateGroupSummary(context, rec.sourcePackage);
    }

    static void cancelGuardById(Context context, int guardNotifId) {
        NotificationManager nm = context.getApplicationContext()
                .getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.cancel(guardNotifId);
        }
    }

    static void cancelScheduledRepost(String originKey) {
        synchronized (PENDING_REPOSTS) {
            Runnable existing = PENDING_REPOSTS.remove(originKey);
            if (existing != null) {
                MAIN.removeCallbacks(existing);
            }
        }
    }

    static void scheduleRepost(Context context, String originKey, long delayMs) {
        Context appCtx = context.getApplicationContext();
        synchronized (PENDING_REPOSTS) {
            Runnable existing = PENDING_REPOSTS.remove(originKey);
            if (existing != null) {
                MAIN.removeCallbacks(existing);
            }
            long now = SystemClock.uptimeMillis();
            long targetUptime = Math.max(now + delayMs, nextAllowedPostUptimeMs);
            nextAllowedPostUptimeMs = targetUptime + MIN_REPOST_SPACING_MS;
            long actualDelay = Math.max(0L, targetUptime - now);
            Runnable task = () -> {
                synchronized (PENDING_REPOSTS) {
                    PENDING_REPOSTS.remove(originKey);
                }
                if (LiveCache.isResolving(originKey)) {
                    return;
                }
                StickyRecord current = ReminderStore.get(appCtx, originKey);
                if (current != null && current.guardActive) {
                    postGuard(appCtx, current);
                }
            };
            PENDING_REPOSTS.put(originKey, task);
            MAIN.postDelayed(task, actualDelay);
        }
    }

    static void scheduleGroupRepost(Context context, String sourcePackage, long delayMs) {
        if (!Targets.isMonitoredPackage(sourcePackage)) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        boolean any = false;
        for (StickyRecord r : ReminderStore.getAll(appCtx)) {
            if (sourcePackage.equals(r.sourcePackage)
                    && r.guardActive
                    && !LiveCache.isResolving(r.originKey)) {
                scheduleRepost(appCtx, r.originKey, delayMs);
                any = true;
            }
        }
        if (!any) {
            updateGroupSummary(appCtx, sourcePackage);
        }
    }

    static void restoreAllOnBoot(Context context) {
        restoreAll(context, false);
    }

    static void restoreAll(Context context, boolean includeLive) {
        Context appCtx = context.getApplicationContext();
        ensureChannel(appCtx);
        List<StickyRecord> all = ReminderStore.getAll(appCtx);
        for (StickyRecord r : all) {
            if (Targets.PKG_TICKTICK.equals(r.sourcePackage)
                    && !ReminderStore.isTickTickEnabled(appCtx)) {
                continue;
            }
            if (Targets.PKG_ALARMCLOCK.equals(r.sourcePackage)
                    && !ReminderStore.isAlarmClockEnabled(appCtx)) {
                continue;
            }
            if (!includeLive && !r.guardActive && LiveCache.get(r.originKey) != null) {
                continue;
            }
            StickyRecord active = ReminderStore.setGuardActive(appCtx, r.originKey, true);
            if (active != null) {
                scheduleRepost(appCtx, active.originKey, 0L);
            }
        }
    }
}
