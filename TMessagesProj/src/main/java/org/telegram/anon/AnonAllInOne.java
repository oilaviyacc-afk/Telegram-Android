package org.telegram.anon;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class AnonAllInOne {
    public static final int APP_ID = 37711715;
    public static final String APP_HASH = "53c2321cbf63ffd5a4fd95ebcc230ad7";

    private static final String PREFS_NAME = "anon_all_in_one_prefs";
    private static final Map<String, String> TEXT_OVERRIDES = new HashMap<>();
    private static final Set<String> BLOCKED_WORDS = new HashSet<>();
    private static final Set<Long> HIDDEN_CHATS = new HashSet<>();
    private static boolean initialized = false;

    public static void init(Context context) {
        if (initialized) {
            return;
        }
        initialized = true;
        addBlockedWord("спам");
        addBlockedWord("скам");
        setOverride("привет", "привет [anon]");

        if (context != null) {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            Set<String> savedHidden = prefs.getStringSet("hidden_chats", null);
            if (savedHidden != null) {
                for (String idStr : savedHidden) {
                    try {
                        HIDDEN_CHATS.add(Long.parseLong(idStr));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
    }

    public static int getApiId() {
        return APP_ID;
    }

    public static String getApiHash() {
        return APP_HASH;
    }

    public static void setOverride(String from, String to) {
        if (from != null && to != null && !from.isEmpty()) {
            TEXT_OVERRIDES.put(from, to);
        }
    }

    public static void addBlockedWord(String word) {
        if (word != null && !word.trim().isEmpty()) {
            BLOCKED_WORDS.add(word.trim().toLowerCase());
        }
    }

    public static boolean isBlocked(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase();
        for (String bad : BLOCKED_WORDS) {
            if (lower.contains(bad)) {
                return true;
            }
        }
        return false;
    }

    public static String processText(String text) {
        if (text == null) {
            return "";
        }
        if (isBlocked(text)) {
            return "[скрыто фильтром]";
        }
        String result = text;
        for (Map.Entry<String, String> entry : TEXT_OVERRIDES.entrySet()) {
            if (result.contains(entry.getKey())) {
                result = result.replace(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    public static void hideChat(Context context, long dialogId) {
        HIDDEN_CHATS.add(dialogId);
        saveHiddenChats(context);
    }

    public static void unhideChat(Context context, long dialogId) {
        HIDDEN_CHATS.remove(dialogId);
        saveHiddenChats(context);
    }

    public static boolean isChatHidden(long dialogId) {
        return HIDDEN_CHATS.contains(dialogId);
    }

    private static void saveHiddenChats(Context context) {
        if (context == null) {
            return;
        }
        Set<String> raw = new HashSet<>();
        for (Long id : HIDDEN_CHATS) {
            raw.add(String.valueOf(id));
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putStringSet("hidden_chats", raw)
                .apply();
    }

    public static void panic(Activity activity) {
        if (activity == null) {
            return;
        }
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            activity.startActivity(homeIntent);
        } catch (Exception ignored) {
        }
        activity.finishAffinity();
    }
}
