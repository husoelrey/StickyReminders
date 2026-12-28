package dev.husoelrey.stickyreminders;

import android.app.Notification;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class StickyListenerService extends NotificationListenerService {

    private static final String TAG = "StickyReminders";
    private static final long TAKEOVER_DELAY_MS = 4000L;
    private static final long TAKEOVER_MARKER_TTL_MS = 2000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Runnable> pendingTakeovers = new HashMap<>();
    private final Set<String> activeTakeoverKeys = new HashSet<>();

    @Override
    public void onDestroy() {
        synchronized (pendingTakeovers) {
            pendingTakeovers.clear();
        }
        synchronized (activeTakeoverKeys) {
            activeTakeoverKeys.clear();
        }
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        Log.i(TAG, "NotificationListener connected");
        GuardNotifier.ensureChannel(this);
        reconcileActiveNotifications();
    }

    private boolean isPackageEnabled(String pkg) {
        if (Targets.PKG_TICKTICK.equals(pkg)) {
            return ReminderStore.isTickTickEnabled(this);
        }
        if (Targets.PKG_ALARMCLOCK.equals(pkg)) {
            return ReminderStore.isAlarmClockEnabled(this);
        }
        return false;
    }

    private void reconcileActiveNotifications() {
        StatusBarNotification[] active;
        try {
            active = getActiveNotifications();
        } catch (Throwable t) {
            Log.w(TAG, "Could not fetch active notifications", t);
            return;
        }
        Set<String> liveOriginKeys = new HashSet<>();
        Set<Integer> liveGuardIds = new HashSet<>();
        if (active != null) {
            for (StatusBarNotification sbn : active) {
                if (getPackageName().equals(sbn.getPackageName())) {
                    liveGuardIds.add(sbn.getId());
                } else if (Targets.isTargetReminder(this, sbn)) {
                    StickyRecord rec = captureFromSbn(sbn);
                    liveOriginKeys.add(rec.originKey);
                    if (ReminderStore.isAutoTakeoverEnabled(this)
                            && isPackageEnabled(sbn.getPackageName())) {
                        scheduleTakeover(rec.originKey, sbn.getKey(), TAKEOVER_DELAY_MS);
                    } else if (liveGuardIds.contains(rec.guardNotifId)) {
                        // Original notification is live; remove any duplicate guard copy.
                        GuardNotifier.cancelGuard(this, rec);
                    }
                }
            }
        }

        // Restore or refresh any stored unresolved reminders whose original notification is absent.
        for (StickyRecord r : ReminderStore.getAll(this)) {
            if (liveOriginKeys.contains(r.originKey)) {
                continue;
            }
            if (!isPackageEnabled(r.sourcePackage)) {
                continue;
            }
            StickyRecord activeRec = ReminderStore.setGuardActive(this, r.originKey, true);
            if (activeRec != null) {
                GuardNotifier.scheduleRepost(this, activeRec.originKey, 0L);
            }
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || getPackageName().equals(sbn.getPackageName())) {
            return;
        }
        if (!Targets.isTargetReminder(this, sbn)) {
            return;
        }
        StickyRecord rec = captureFromSbn(sbn);
        // Cancel any previous guard mirror for the same reminder so there is no duplicate.
        GuardNotifier.cancelGuard(this, rec);
        if (ReminderStore.isAutoTakeoverEnabled(this)
                && isPackageEnabled(sbn.getPackageName())) {
            scheduleTakeover(rec.originKey, sbn.getKey(), TAKEOVER_DELAY_MS);
        } else {
            cancelPendingTakeover(rec.originKey);
        }
        Log.d(TAG, "Captured reminder key=" + rec.originKey + " title=" + rec.title);
    }

    private void scheduleTakeover(String originKey, String sbnKey, long delayMs) {
        Runnable task = () -> {
            synchronized (pendingTakeovers) {
                pendingTakeovers.remove(originKey);
            }
            performTakeover(originKey, sbnKey);
        };
        synchronized (pendingTakeovers) {
            Runnable existing = pendingTakeovers.put(originKey, task);
            if (existing != null) {
                handler.removeCallbacks(existing);
            }
        }
        handler.postDelayed(task, delayMs);
    }

    private void cancelPendingTakeover(String originKey) {
        Runnable existing;
        synchronized (pendingTakeovers) {
            existing = pendingTakeovers.remove(originKey);
        }
        if (existing != null) {
            handler.removeCallbacks(existing);
        }
    }

    private void performTakeover(String originKey, String sbnKey) {
        if (!ReminderStore.isAutoTakeoverEnabled(this) || LiveCache.isResolving(originKey)) {
            return;
        }
        StickyRecord current = ReminderStore.get(this, originKey);
        if (current == null || !isPackageEnabled(current.sourcePackage)) {
            return;
        }
        StickyRecord active = ReminderStore.setGuardActive(this, originKey, true);
        if (active == null) {
            return;
        }
        GuardNotifier.postGuard(this, active);
        synchronized (activeTakeoverKeys) {
            activeTakeoverKeys.add(originKey);
        }
        handler.postDelayed(() -> {
            synchronized (activeTakeoverKeys) {
                activeTakeoverKeys.remove(originKey);
            }
        }, TAKEOVER_MARKER_TTL_MS);
        try {
            cancelNotification(sbnKey);
            Log.d(TAG, "Auto-takeover completed for " + originKey);
        } catch (Throwable t) {
            synchronized (activeTakeoverKeys) {
                activeTakeoverKeys.remove(originKey);
            }
            Log.w(TAG, "Failed to cancel source notification during takeover: " + originKey, t);
        }
    }

    @Override
    public void onNotificationRemoved(
            StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        if (sbn == null) {
            return;
        }
        String pkg = sbn.getPackageName();

        // Case 1: User swiped or cleared OUR guard notification (or group summary).
        if (getPackageName().equals(pkg)) {
            int notifId = sbn.getId();
            if (Targets.isSummaryId(notifId)) {
                String groupPkg = Targets.packageForSummaryId(notifId);
                if (groupPkg != null) {
                    Log.d(TAG, "Guard group summary removed (reason=" + reason + "), refreshing "
                            + groupPkg);
                    GuardNotifier.scheduleGroupRepost(this, groupPkg, 250L);
                }
                return;
            }
            StickyRecord rec = ReminderStore.findByGuardId(this, notifId);
            if (rec != null && rec.guardActive && !LiveCache.isResolving(rec.originKey)) {
                Log.d(TAG, "Guard notif removed (reason=" + reason + "), re-posting "
                        + rec.originKey);
                GuardNotifier.scheduleRepost(this, rec.originKey, 250L);
            }
            return;
        }

        // Case 2: Target app's original reminder notification was removed.
        if (!Targets.isMonitoredPackage(pkg)) {
            return;
        }
        String originKey = Targets.originKeyOf(sbn);
        cancelPendingTakeover(originKey);
        StickyRecord rec = ReminderStore.get(this, originKey);
        if (rec == null) {
            return;
        }

        boolean wasOwnTakeover;
        synchronized (activeTakeoverKeys) {
            wasOwnTakeover = activeTakeoverKeys.remove(originKey);
        }
        if (wasOwnTakeover || (reason == REASON_LISTENER_CANCEL && rec.guardActive)) {
            Log.d(TAG, "Ignoring own takeover cancel (reason=" + reason + "): " + originKey);
            return;
        }

        if (reason == REASON_APP_CANCEL) {
            // Target app explicitly canceled this reminder (Complete / Snooze / Done or in-app).
            Log.d(TAG, "Target app canceled reminder (REASON_APP_CANCEL): " + originKey);
            ReminderStore.remove(this, originKey);
            LiveCache.remove(originKey);
            GuardNotifier.cancelGuard(this, rec);
            return;
        }

        // Any other removal (swipe REASON_CANCEL, Clear All REASON_CANCEL_ALL,
        // app stop/package change, timeout, etc.) -> take over with persistent guard!
        if (!isPackageEnabled(pkg)) {
            return;
        }
        Log.d(TAG, "Target reminder removed (reason=" + reason + "), activating guard: "
                + originKey);
        ReminderStore.setGuardActive(this, originKey, true);
        GuardNotifier.scheduleRepost(this, originKey, 250L);
    }

    private StickyRecord captureFromSbn(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        IconCache.captureFromNotification(this, sbn.getPackageName(), n);
        Bundle extras = n.extras != null ? n.extras : Bundle.EMPTY;
        String title = charSeqToString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = charSeqToString(extras.getCharSequence(Notification.EXTRA_TEXT));
        String bigText = charSeqToString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String subText = charSeqToString(extras.getCharSequence(Notification.EXTRA_SUB_TEXT));

        List<String> actionTitles = new ArrayList<>();
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                if (a != null && a.title != null) {
                    actionTitles.add(a.title.toString());
                }
            }
        }

        String originKey = Targets.originKeyOf(sbn);
        int guardId = Targets.guardNotifIdOf(originKey);
        StickyRecord existing = ReminderStore.get(this, originKey);
        long created = existing != null ? existing.createdAtMs : System.currentTimeMillis();

        StickyRecord rec = new StickyRecord(
                originKey,
                guardId,
                sbn.getPackageName(),
                sbn.getId(),
                sbn.getTag(),
                n.getChannelId(),
                title,
                text,
                bigText.isEmpty() ? null : bigText,
                subText.isEmpty() ? null : subText,
                n.when > 0L ? n.when : sbn.getPostTime(),
                actionTitles,
                false,
                created);

        LiveCache.put(originKey, n);
        ReminderStore.upsert(this, rec);
        return rec;
    }

    private static String charSeqToString(CharSequence cs) {
        return cs != null ? cs.toString() : "";
    }
}
