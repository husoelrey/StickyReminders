package dev.husoelrey.stickyreminders;

import android.app.Activity;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import java.util.Locale;

public class ActionProxyActivity extends Activity {

    private static final String TAG = "StickyReminders";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handleIntent(getIntent());
        finish();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String mode = intent.getStringExtra(GuardNotifier.EXTRA_MODE);
        if (GuardNotifier.MODE_OPEN_APP.equals(mode)) {
            String pkg = intent.getStringExtra(GuardNotifier.EXTRA_GROUP_PACKAGE);
            if (pkg != null) {
                launchPackage(pkg);
            }
            return;
        }
        String originKey = intent.getStringExtra(GuardNotifier.EXTRA_ORIGIN_KEY);
        if (originKey == null) {
            return;
        }
        StickyRecord rec = ReminderStore.get(this, originKey);
        if (GuardNotifier.MODE_OPEN.equals(mode)) {
            openOriginal(originKey, rec);
            return;
        }
        int actionIndex = intent.getIntExtra(GuardNotifier.EXTRA_ACTION_INDEX, 0);
        String actionTitle = intent.getStringExtra(GuardNotifier.EXTRA_ACTION_TITLE);
        executeActionAndResolve(originKey, rec, actionIndex, actionTitle);
    }

    private void openOriginal(String originKey, StickyRecord rec) {
        LiveCache.Payload live = LiveCache.get(originKey);
        if (live != null && live.contentIntent != null) {
            try {
                live.contentIntent.send();
                return;
            } catch (PendingIntent.CanceledException e) {
                Log.w(TAG, "Cached contentIntent expired for " + originKey);
            }
        }
        if (rec == null) {
            return;
        }
        if (Targets.PKG_TICKTICK.equals(rec.sourcePackage)) {
            if (launchTickTickDispatch(Targets.TICKTICK_ACT_CLICK, rec.sourceNotifId)) {
                return;
            }
        }
        launchPackage(rec.sourcePackage);
    }

    private void launchPackage(String pkg) {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Launch failed for " + pkg, t);
        }
    }

    private void executeActionAndResolve(
            String originKey, StickyRecord rec, int actionIndex, String actionTitle) {
        LiveCache.markResolving(originKey);
        try {
            LiveCache.Payload live = LiveCache.get(originKey);
            boolean sent = false;
            if (live != null && actionIndex >= 0 && actionIndex < live.actions.size()) {
                Notification.Action act = live.actions.get(actionIndex);
                if (act != null && act.actionIntent != null) {
                    try {
                        act.actionIntent.send();
                        sent = true;
                        Log.d(TAG, "Sent live PendingIntent for " + originKey + " idx=" + actionIndex);
                    } catch (PendingIntent.CanceledException e) {
                        Log.w(TAG, "Cached action PendingIntent expired for " + originKey);
                    }
                }
            }

            if (!sent && rec != null && Targets.PKG_TICKTICK.equals(rec.sourcePackage)) {
                String lower = actionTitle != null ? actionTitle.toLowerCase(Locale.US) : "";
                String dispatchAction = (lower.contains("snooze") || actionIndex == 1)
                        ? Targets.TICKTICK_ACT_SNOOZE
                        : Targets.TICKTICK_ACT_DONE;
                sent = launchTickTickDispatch(dispatchAction, rec.sourceNotifId);
                Log.d(TAG, "Post-reboot TickTick dispatch " + dispatchAction
                        + " id=" + rec.sourceNotifId + " ok=" + sent);
            }

            StickyRecord removed = ReminderStore.remove(this, originKey);
            LiveCache.remove(originKey);
            if (removed != null) {
                GuardNotifier.cancelGuard(this, removed);
            } else if (rec != null) {
                GuardNotifier.cancelGuard(this, rec);
            } else {
                GuardNotifier.cancelGuardById(this, Targets.guardNotifIdOf(originKey));
            }
        } finally {
            LiveCache.clearResolving(originKey);
        }
    }

    private boolean launchTickTickDispatch(String action, int taskId) {
        try {
            Intent i = new Intent(action);
            i.setComponent(new ComponentName(
                    Targets.PKG_TICKTICK, Targets.TICKTICK_DISPATCH_ACTIVITY));
            i.setPackage(Targets.PKG_TICKTICK);
            i.putExtra(Targets.TICKTICK_EXTRA_TASK_ID, (long) taskId);
            i.putExtra(Targets.TICKTICK_EXTRA_CANCEL_RING, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to launch TickTick dispatch " + action, t);
            return false;
        }
    }
}
