package dev.husoelrey.stickyreminders;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class StickyRecord {

    final String originKey;
    final int guardNotifId;
    final String sourcePackage;
    final int sourceNotifId;
    final String sourceTag;
    final String channelId;
    final String title;
    final String text;
    final String bigText;
    final String subText;
    final long whenMs;
    final List<String> actionTitles;
    final boolean guardActive;
    final long createdAtMs;

    StickyRecord(
            String originKey,
            int guardNotifId,
            String sourcePackage,
            int sourceNotifId,
            String sourceTag,
            String channelId,
            String title,
            String text,
            String bigText,
            String subText,
            long whenMs,
            List<String> actionTitles,
            boolean guardActive,
            long createdAtMs) {
        this.originKey = originKey;
        this.guardNotifId = guardNotifId;
        this.sourcePackage = sourcePackage;
        this.sourceNotifId = sourceNotifId;
        this.sourceTag = sourceTag;
        this.channelId = channelId;
        this.title = title != null ? title : "";
        this.text = text != null ? text : "";
        this.bigText = bigText;
        this.subText = subText;
        this.whenMs = whenMs;
        this.actionTitles = actionTitles != null
                ? new ArrayList<>(actionTitles)
                : new ArrayList<>();
        this.guardActive = guardActive;
        this.createdAtMs = createdAtMs;
    }

    StickyRecord withGuardActive(boolean active) {
        if (this.guardActive == active) {
            return this;
        }
        return new StickyRecord(
                originKey, guardNotifId, sourcePackage, sourceNotifId, sourceTag,
                channelId, title, text, bigText, subText, whenMs, actionTitles,
                active, createdAtMs);
    }

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("originKey", originKey);
        o.put("guardNotifId", guardNotifId);
        o.put("sourcePackage", sourcePackage);
        o.put("sourceNotifId", sourceNotifId);
        if (sourceTag != null) {
            o.put("sourceTag", sourceTag);
        }
        o.put("channelId", channelId);
        o.put("title", title);
        o.put("text", text);
        if (bigText != null) {
            o.put("bigText", bigText);
        }
        if (subText != null) {
            o.put("subText", subText);
        }
        o.put("whenMs", whenMs);
        JSONArray arr = new JSONArray();
        for (String a : actionTitles) {
            arr.put(a);
        }
        o.put("actionTitles", arr);
        o.put("guardActive", guardActive);
        o.put("createdAtMs", createdAtMs);
        return o;
    }

    static StickyRecord fromJson(JSONObject o) throws JSONException {
        List<String> actions = new ArrayList<>();
        JSONArray arr = o.optJSONArray("actionTitles");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                actions.add(arr.optString(i, ""));
            }
        }
        return new StickyRecord(
                o.getString("originKey"),
                o.getInt("guardNotifId"),
                o.getString("sourcePackage"),
                o.getInt("sourceNotifId"),
                o.has("sourceTag") ? o.optString("sourceTag", null) : null,
                o.optString("channelId", ""),
                o.optString("title", ""),
                o.optString("text", ""),
                o.has("bigText") ? o.optString("bigText", null) : null,
                o.has("subText") ? o.optString("subText", null) : null,
                o.optLong("whenMs", 0L),
                actions,
                o.optBoolean("guardActive", false),
                o.optLong("createdAtMs", System.currentTimeMillis())
        );
    }
}
