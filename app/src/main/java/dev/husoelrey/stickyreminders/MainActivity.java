package dev.husoelrey.stickyreminders;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity {

    private TextView listenerStatus;
    private TextView notifPermStatus;
    private TextView batteryStatus;
    private TextView trackedHeader;
    private LinearLayout trackedContainer;
    private boolean expanded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        GuardNotifier.ensureChannel(this);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshState();
    }

    private void buildUi() {
        float d = getResources().getDisplayMetrics().density;
        int p16 = Math.round(16 * d);
        int p12 = Math.round(12 * d);
        int p8 = Math.round(8 * d);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p16, p16, p16, p16);
        scroll.addView(root);

        TextView heading = new TextView(this);
        heading.setText("Sticky Reminders");
        heading.setTextSize(22f);
        root.addView(heading);

        TextView subtitle = new TextView(this);
        subtitle.setText("Keeps reminder notifications pinned across swipes, app stops, and reboots until Complete, Snooze, or Done.");
        subtitle.setPadding(0, p8, 0, p16);
        subtitle.setAlpha(0.75f);
        root.addView(subtitle);

        // Status rows
        listenerStatus = addClickableRow(root, p12, () ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        notifPermStatus = addClickableRow(root, p12, () ->
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100));
        batteryStatus = addClickableRow(root, p12, () -> {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            try {
                startActivity(i);
            } catch (Throwable ignored) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });

        // App toggles
        addToggle(root, p12, "TickTick", ReminderStore.isTickTickEnabled(this), enabled ->
                ReminderStore.setTickTickEnabled(this, enabled));
        addToggle(root, p12, "Alarm Clock Xtreme", ReminderStore.isAlarmClockEnabled(this), enabled ->
                ReminderStore.setAlarmClockEnabled(this, enabled));
        addToggle(root, p12, "Auto-takeover (4s delay)", ReminderStore.isAutoTakeoverEnabled(this), enabled ->
                ReminderStore.setAutoTakeoverEnabled(this, enabled));

        // Collapsible tracked list (progressive disclosure)
        trackedHeader = new TextView(this);
        trackedHeader.setTextSize(16f);
        trackedHeader.setPadding(0, p16, 0, p8);
        trackedHeader.setOnClickListener(v -> {
            expanded = !expanded;
            refreshState();
        });
        root.addView(trackedHeader);

        trackedContainer = new LinearLayout(this);
        trackedContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(trackedContainer);

        Button restoreBtn = new Button(this);
        restoreBtn.setText("Restore Active Guards Now");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = p16;
        restoreBtn.setLayoutParams(lp);
        restoreBtn.setOnClickListener(v -> {
            GuardNotifier.restoreAllOnBoot(this);
            Toast.makeText(this, "Restored active guarded reminders", Toast.LENGTH_SHORT).show();
            refreshState();
        });
        root.addView(restoreBtn);

        setContentView(scroll);
    }

    private TextView addClickableRow(LinearLayout parent, int pad, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setTextSize(15f);
        tv.setPadding(0, pad, 0, pad);
        tv.setOnClickListener(v -> onClick.run());
        parent.addView(tv);
        return tv;
    }

    private interface BoolConsumer {
        void accept(boolean value);
    }

    private void addToggle(
            LinearLayout parent, int pad, String label, boolean initial, BoolConsumer onChanged) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, pad, 0, pad);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(16f);
        tv.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tv);

        Switch sw = new Switch(this);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((btn, checked) -> onChanged.accept(checked));
        row.addView(sw);

        parent.addView(row);
    }

    private void refreshState() {
        boolean listenerOk = isNotificationListenerEnabled();
        listenerStatus.setText("Notification access: " + (listenerOk ? "Active" : "Tap to enable"));

        boolean postOk = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        notifPermStatus.setText("Notifications: " + (postOk ? "Allowed" : "Tap to allow"));

        PowerManager pm = getSystemService(PowerManager.class);
        boolean batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        batteryStatus.setText("Battery optimization: " + (batteryOk ? "Unrestricted" : "Tap to allow"));

        List<StickyRecord> records = ReminderStore.getAll(this);
        trackedHeader.setText((expanded ? "▼ " : "▶ ") + "Tracked reminders (" + records.size() + ")");
        trackedContainer.setVisibility(expanded ? View.VISIBLE : View.GONE);
        trackedContainer.removeAllViews();
        if (expanded) {
            int p6 = Math.round(6 * getResources().getDisplayMetrics().density);
            if (records.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("No active reminders tracked.");
                empty.setAlpha(0.65f);
                empty.setPadding(0, p6, 0, p6);
                trackedContainer.addView(empty);
            } else {
                for (StickyRecord r : records) {
                    TextView item = new TextView(this);
                    String state = r.guardActive ? "Guarded" : "Live";
                    String title = r.title.isEmpty() ? r.text : r.title;
                    item.setText("[" + Targets.displayName(r.sourcePackage) + " · " + state + "] " + title);
                    item.setPadding(0, p6, 0, p6);
                    trackedContainer.addView(item);
                }
            }
        }
    }

    private boolean isNotificationListenerEnabled() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat == null || flat.isEmpty()) {
            return false;
        }
        String cn = new ComponentName(this, StickyListenerService.class).flattenToString();
        return flat.contains(cn);
    }
}
