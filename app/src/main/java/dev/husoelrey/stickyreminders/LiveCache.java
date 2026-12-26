package dev.husoelrey.stickyreminders;

import android.app.Notification;
import android.app.PendingIntent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class LiveCache {

    static final class Payload {
        final PendingIntent contentIntent;
        final List<Notification.Action> actions;

        Payload(PendingIntent contentIntent, List<Notification.Action> actions) {
            this.contentIntent = contentIntent;
            this.actions = actions != null
                    ? Collections.unmodifiableList(new ArrayList<>(actions))
                    : Collections.emptyList();
        }
    }

    private static final ConcurrentHashMap<String, Payload> PAYLOADS = new ConcurrentHashMap<>();
    private static final Set<String> RESOLVING = ConcurrentHashMap.newKeySet();

    private LiveCache() {
    }

    static void put(String originKey, Notification notification) {
        if (originKey == null || notification == null) {
            return;
        }
        List<Notification.Action> list = new ArrayList<>();
        if (notification.actions != null) {
            Collections.addAll(list, notification.actions);
        }
        PAYLOADS.put(originKey, new Payload(notification.contentIntent, list));
    }

    static Payload get(String originKey) {
        return originKey != null ? PAYLOADS.get(originKey) : null;
    }

    static void remove(String originKey) {
        if (originKey != null) {
            PAYLOADS.remove(originKey);
        }
    }

    static void markResolving(String originKey) {
        if (originKey != null) {
            RESOLVING.add(originKey);
        }
    }

    static void clearResolving(String originKey) {
        if (originKey != null) {
            RESOLVING.remove(originKey);
        }
    }

    static boolean isResolving(String originKey) {
        return originKey != null && RESOLVING.contains(originKey);
    }
}
