package dev.husoelrey.stickyreminders;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class ActionProxyReceiver extends BroadcastReceiver {

    private static final String TAG = "StickyReminders";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String originKey = intent.getStringExtra(GuardNotifier.EXTRA_ORIGIN_KEY);
        int actionIndex = intent.getIntExtra(GuardNotifier.EXTRA_ACTION_INDEX, 0);
        if (originKey == null) {
            return;
        }
        LiveCache.markResolving(originKey);
        try {
            LiveCache.Payload live = LiveCache.get(originKey);
            if (live != null && actionIndex >= 0 && actionIndex < live.actions.size()) {
                Notification.Action act = live.actions.get(actionIndex);
                if (act != null && act.actionIntent != null) {
                    try {
                        act.actionIntent.send();
                        Log.d(TAG, "Sent live broadcast PendingIntent for " + originKey);
                    } catch (PendingIntent.CanceledException e) {
                        Log.w(TAG, "Cached broadcast PendingIntent expired for " + originKey);
                    }
                }
            }
            StickyRecord removed = ReminderStore.remove(context, originKey);
            LiveCache.remove(originKey);
            if (removed != null) {
                GuardNotifier.cancelGuard(context, removed);
            } else {
                GuardNotifier.cancelGuardById(context, Targets.guardNotifIdOf(originKey));
            }
        } finally {
            LiveCache.clearResolving(originKey);
        }
    }
}
