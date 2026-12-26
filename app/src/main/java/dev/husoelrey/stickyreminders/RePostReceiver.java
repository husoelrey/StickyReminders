package dev.husoelrey.stickyreminders;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class RePostReceiver extends BroadcastReceiver {

    private static final String TAG = "StickyReminders";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String originKey = intent.getStringExtra(GuardNotifier.EXTRA_ORIGIN_KEY);
        if (originKey == null || LiveCache.isResolving(originKey)) {
            return;
        }
        StickyRecord rec = ReminderStore.get(context, originKey);
        if (rec != null && rec.guardActive) {
            Log.d(TAG, "deleteIntent re-post triggered for " + originKey);
            GuardNotifier.scheduleRepost(context, originKey, 250L);
        }
    }
}
