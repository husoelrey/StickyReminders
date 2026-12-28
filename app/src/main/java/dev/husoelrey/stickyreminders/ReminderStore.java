package dev.husoelrey.stickyreminders;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ReminderStore {

    private static final String TAG = "StickyReminders";
    private static final String FILE_NAME = "sticky_reminders.json";
    private static final String PREFS_NAME = "sticky_prefs";
    private static final String KEY_TICKTICK = "enabled_ticktick";
    private static final String KEY_ALARMCLOCK = "enabled_alarmclock";
    private static final String KEY_AUTO_TAKEOVER = "auto_takeover";

    private static final Object LOCK = new Object();
    private static Map<String, StickyRecord> cache;

    private ReminderStore() {
    }

    private static Context storageContext(Context context) {
        return context.getApplicationContext().createDeviceProtectedStorageContext();
    }

    private static SharedPreferences prefs(Context context) {
        return storageContext(context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static boolean isTickTickEnabled(Context context) {
        return prefs(context).getBoolean(KEY_TICKTICK, true);
    }

    static void setTickTickEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_TICKTICK, enabled).apply();
    }

    static boolean isAlarmClockEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ALARMCLOCK, true);
    }

    static void setAlarmClockEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ALARMCLOCK, enabled).apply();
    }

    static boolean isAutoTakeoverEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_TAKEOVER, true);
    }

    static void setAutoTakeoverEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AUTO_TAKEOVER, enabled).apply();
    }

    private static File storeFile(Context context) {
        return new File(storageContext(context).getFilesDir(), FILE_NAME);
    }

    private static Map<String, StickyRecord> ensureLoadedLocked(Context context) {
        if (cache != null) {
            return cache;
        }
        cache = new LinkedHashMap<>();
        File file = storeFile(context);
        if (!file.exists()) {
            return cache;
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) > 0) {
                baos.write(buf, 0, n);
            }
            String json = baos.toString(StandardCharsets.UTF_8.name());
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) {
                    StickyRecord rec = StickyRecord.fromJson(o);
                    cache.put(rec.originKey, rec);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to load store", t);
        }
        return cache;
    }

    private static void saveLocked(Context context) {
        File file = storeFile(context);
        File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
        try {
            JSONArray arr = new JSONArray();
            if (cache != null) {
                for (StickyRecord r : cache.values()) {
                    arr.put(r.toJson());
                }
            }
            byte[] bytes = arr.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
            }
            if (!tmp.renameTo(file)) {
                // Fallback direct write
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(bytes);
                    fos.flush();
                    fos.getFD().sync();
                }
                tmp.delete();
            }
        } catch (Throwable t) {
            Log.e(TAG, "Failed to save store", t);
        }
    }

    static List<StickyRecord> getAll(Context context) {
        synchronized (LOCK) {
            return new ArrayList<>(ensureLoadedLocked(context).values());
        }
    }

    static StickyRecord get(Context context, String originKey) {
        synchronized (LOCK) {
            return ensureLoadedLocked(context).get(originKey);
        }
    }

    static StickyRecord findByGuardId(Context context, int guardNotifId) {
        synchronized (LOCK) {
            for (StickyRecord r : ensureLoadedLocked(context).values()) {
                if (r.guardNotifId == guardNotifId) {
                    return r;
                }
            }
            return null;
        }
    }

    static void upsert(Context context, StickyRecord record) {
        synchronized (LOCK) {
            ensureLoadedLocked(context).put(record.originKey, record);
            saveLocked(context);
        }
    }

    static StickyRecord setGuardActive(Context context, String originKey, boolean active) {
        synchronized (LOCK) {
            Map<String, StickyRecord> map = ensureLoadedLocked(context);
            StickyRecord existing = map.get(originKey);
            if (existing == null) {
                return null;
            }
            StickyRecord updated = existing.withGuardActive(active);
            map.put(originKey, updated);
            saveLocked(context);
            return updated;
        }
    }

    static StickyRecord remove(Context context, String originKey) {
        synchronized (LOCK) {
            Map<String, StickyRecord> map = ensureLoadedLocked(context);
            StickyRecord removed = map.remove(originKey);
            if (removed != null) {
                saveLocked(context);
            }
            return removed;
        }
    }
}
