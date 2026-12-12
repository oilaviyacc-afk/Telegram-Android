package org.telegram.anon;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AnonAllInOne {
    public static final String TAG = "AnonAllInOne";
    public static final int APP_ID = 37711715;
    public static final String APP_HASH = "53c2321cbf63ffd5a4fd95ebcc230ad7";

    private static final String PREFS_NAME = "anon_all_in_one_v2";
    private static final String KEY_BLOCKED_WORDS = "blocked_words";
    private static final String KEY_HIDDEN_CHATS = "hidden_chats";
    private static final String KEY_PIN_CODE = "vault_pin";
    private static final String KEY_STEALTH_MODE = "stealth_mode";
    private static final String KEY_HIDE_BADGES = "hide_badges";
    private static final String KEY_REDACT_MODE = "redact_mode";

    private static final Set<String> BLOCKED_WORDS = Collections.synchronizedSet(new HashSet<>());
    private static final Set<Long> HIDDEN_CHATS = Collections.synchronizedSet(new HashSet<>());
    private static final Map<String, String> EXACT_REPLACEMENTS = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Map<String, Pattern> REGEX_PATTERNS = Collections.synchronizedMap(new HashMap<>());
    private static final Map<String, String> REGEX_REPLACEMENTS = Collections.synchronizedMap(new HashMap<>());
    private static final List<String> ACTION_LOG = new CopyOnWriteArrayList<>();

    private static volatile Context appContext;
    private static volatile boolean initialized = false;
    private static volatile boolean unlockedVault = false;
    private static volatile boolean stealthMode = true;
    private static volatile boolean hideBadges = true;
    private static volatile boolean redactBlockedCompletely = false;
    private static volatile String vaultPin = "0000";

    public static synchronized void init(Context context) {
        if (context != null && appContext == null) {
            appContext = context.getApplicationContext();
        }
        if (initialized) {
            return;
        }
        initialized = true;

        loadPreferences(appContext);

        if (BLOCKED_WORDS.isEmpty()) {
            addBlockedWord("спам");
            addBlockedWord("скам");
            addBlockedWord("реклама");
            addBlockedWord("казино");
        }

        if (EXACT_REPLACEMENTS.isEmpty()) {
            setTextOverride("привет", "привет [anon]");
            setTextOverride("онлайн", "в сети");
            setTextOverride("печатает", "думает...");
        }

        addRegexOverride("\\+?\\d[\\d\\s\\-()]{7,}\\d", "[номер скрыт]");
        addRegexOverride("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}", "[почта скрыта]");

        recordEvent("INIT_COMPLETE: api_id=" + APP_ID);
    }

    private static void loadPreferences(Context ctx) {
        if (ctx == null) {
            return;
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        vaultPin = sp.getString(KEY_PIN_CODE, "0000");
        stealthMode = sp.getBoolean(KEY_STEALTH_MODE, true);
        hideBadges = sp.getBoolean(KEY_HIDE_BADGES, true);
        redactBlockedCompletely = sp.getBoolean(KEY_REDACT_MODE, false);

        Set<String> words = sp.getStringSet(KEY_BLOCKED_WORDS, null);
        if (words != null) {
            for (String w : words) {
                if (w != null && !w.trim().isEmpty()) {
                    BLOCKED_WORDS.add(w.trim().toLowerCase());
                }
            }
        }

        Set<String> chats = sp.getStringSet(KEY_HIDDEN_CHATS, null);
        if (chats != null) {
            for (String idStr : chats) {
                try {
                    HIDDEN_CHATS.add(Long.parseLong(idStr));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    private static void savePreferences() {
        Context ctx = appContext;
        if (ctx == null) {
            return;
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Set<String> chatStrings = new HashSet<>();
        for (Long id : HIDDEN_CHATS) {
            chatStrings.add(String.valueOf(id));
        }
        sp.edit()
                .putString(KEY_PIN_CODE, vaultPin)
                .putBoolean(KEY_STEALTH_MODE, stealthMode)
                .putBoolean(KEY_HIDE_BADGES, hideBadges)
                .putBoolean(KEY_REDACT_MODE, redactBlockedCompletely)
                .putStringSet(KEY_BLOCKED_WORDS, new HashSet<>(BLOCKED_WORDS))
                .putStringSet(KEY_HIDDEN_CHATS, chatStrings)
                .apply();
    }

    public static int getApiId() {
        return APP_ID;
    }

    public static String getApiHash() {
        return APP_HASH;
    }

    public static void setStealthMode(boolean enabled) {
        stealthMode = enabled;
        savePreferences();
        recordEvent("STEALTH_MODE=" + enabled);
    }

    public static boolean isStealthMode() {
        return stealthMode;
    }

    public static void setHideBadges(boolean enabled) {
        hideBadges = enabled;
        savePreferences();
        recordEvent("HIDE_BADGES=" + enabled);
    }

    public static boolean isHideBadges() {
        return hideBadges;
    }

    public static void setRedactBlockedCompletely(boolean enabled) {
        redactBlockedCompletely = enabled;
        savePreferences();
        recordEvent("REDACT_COMPLETELY=" + enabled);
    }

    public static boolean isRedactBlockedCompletely() {
        return redactBlockedCompletely;
    }

    public static void setVaultPin(String newPin) {
        if (newPin != null && newPin.length() >= 4) {
            vaultPin = newPin.trim();
            savePreferences();
            recordEvent("VAULT_PIN_UPDATED");
        }
    }

    public static boolean unlockVault(String pinAttempt) {
        if (pinAttempt != null && pinAttempt.trim().equals(vaultPin)) {
            unlockedVault = true;
            recordEvent("VAULT_UNLOCKED");
            return true;
        }
        recordEvent("VAULT_UNLOCK_FAILED");
        return false;
    }

    public static void lockVault() {
        unlockedVault = false;
        recordEvent("VAULT_LOCKED");
    }

    public static boolean isVaultUnlocked() {
        return unlockedVault;
    }

    public static void addBlockedWord(String word) {
        if (word != null && !word.trim().isEmpty()) {
            BLOCKED_WORDS.add(word.trim().toLowerCase());
            savePreferences();
            recordEvent("BLOCKED_WORD_ADDED:" + word.trim().toLowerCase());
        }
    }

    public static void removeBlockedWord(String word) {
        if (word != null) {
            BLOCKED_WORDS.remove(word.trim().toLowerCase());
            savePreferences();
            recordEvent("BLOCKED_WORD_REMOVED:" + word.trim().toLowerCase());
        }
    }

    public static List<String> getBlockedWords() {
        return new ArrayList<>(BLOCKED_WORDS);
    }

    public static boolean containsBlockedWord(String text) {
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

    public static void setTextOverride(String target, String replacement) {
        if (target != null && !target.isEmpty() && replacement != null) {
            EXACT_REPLACEMENTS.put(target, replacement);
            recordEvent("OVERRIDE_SET:" + target + "->" + replacement);
        }
    }

    public static void removeTextOverride(String target) {
        if (target != null) {
            EXACT_REPLACEMENTS.remove(target);
            recordEvent("OVERRIDE_REMOVED:" + target);
        }
    }

    public static void addRegexOverride(String regex, String replacement) {
        if (regex != null && !regex.isEmpty() && replacement != null) {
            try {
                Pattern compiled = Pattern.compile(regex);
                REGEX_PATTERNS.put(regex, compiled);
                REGEX_REPLACEMENTS.put(regex, replacement);
                recordEvent("REGEX_ADDED:" + regex);
            } catch (Exception e) {
                Log.w(TAG, "Invalid regex: " + regex, e);
            }
        }
    }

    public static String maskSensitiveData(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String out = input;
        for (Map.Entry<String, Pattern> entry : REGEX_PATTERNS.entrySet()) {
            String key = entry.getKey();
            Pattern p = entry.getValue();
            String rep = REGEX_REPLACEMENTS.get(key);
            if (p != null && rep != null) {
                Matcher m = p.matcher(out);
                out = m.replaceAll(rep);
            }
        }
        return out;
    }

    public static String processText(String text) {
        if (!initialized) {
            init(appContext);
        }
        if (text == null) {
            return "";
        }
        if (containsBlockedWord(text)) {
            recordEvent("TEXT_BLOCKED");
            return redactBlockedCompletely ? "" : "[скрыто фильтром]";
        }
        String result = text;
        for (Map.Entry<String, String> entry : EXACT_REPLACEMENTS.entrySet()) {
            if (result.contains(entry.getKey())) {
                result = result.replace(entry.getKey(), entry.getValue());
            }
        }
        if (stealthMode) {
            result = maskSensitiveData(result);
        }
        return result;
    }

    public static void hideChat(long dialogId) {
        HIDDEN_CHATS.add(dialogId);
        savePreferences();
        recordEvent("CHAT_HIDDEN:" + dialogId);
    }

    public static void unhideChat(long dialogId) {
        HIDDEN_CHATS.remove(dialogId);
        savePreferences();
        recordEvent("CHAT_UNHIDDEN:" + dialogId);
    }

    public static boolean isChatHidden(long dialogId) {
        if (!initialized) {
            init(appContext);
        }
        if (unlockedVault) {
            return false;
        }
        return HIDDEN_CHATS.contains(dialogId);
    }

    public static List<Long> getHiddenChats() {
        return new ArrayList<>(HIDDEN_CHATS);
    }

    public static int processUnreadCount(int originalCount) {
        if (hideBadges && !unlockedVault) {
            return 0;
        }
        return Math.max(0, originalCount);
    }

    public static String applyAlias(long userId, String fallbackName) {
        if (fallbackName == null) {
            return "";
        }
        if (userId == 0L) {
            return processText(fallbackName);
        }
        String alias = EXACT_REPLACEMENTS.get("id:" + userId);
        return alias != null ? alias : processText(fallbackName);
    }

    public static void setUserAlias(long userId, String aliasName) {
        if (aliasName != null && !aliasName.trim().isEmpty()) {
            EXACT_REPLACEMENTS.put("id:" + userId, aliasName.trim());
            recordEvent("ALIAS_SET:" + userId + "->" + aliasName.trim());
        }
    }

    public static void panic(Activity activity) {
        recordEvent("PANIC_TRIGGERED");
        unlockedVault = false;
        if (activity != null) {
            try {
                Intent homeIntent = new Intent(Intent.ACTION_MAIN);
                homeIntent.addCategory(Intent.CATEGORY_HOME);
                homeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                activity.startActivity(homeIntent);
            } catch (Exception e) {
                Log.w(TAG, "Failed to launch home intent", e);
            }
            try {
                activity.finishAffinity();
            } catch (Exception ignored) {
            }
        }
    }

    public static void panicAndClearRuntime(Activity activity) {
        recordEvent("PANIC_WIPE_RUNTIME");
        unlockedVault = false;
        EXACT_REPLACEMENTS.clear();
        REGEX_PATTERNS.clear();
        REGEX_REPLACEMENTS.clear();
        panic(activity);
    }

    private static void recordEvent(String event) {
        String entry = System.currentTimeMillis() + " | " + event;
        ACTION_LOG.add(entry);
        if (ACTION_LOG.size() > 200) {
            ACTION_LOG.remove(0);
        }
        Log.d(TAG, entry);
    }

    public static List<String> getRecentEvents() {
        return new ArrayList<>(ACTION_LOG);
    }

    public static String getDiagnosticSummary() {
        return "AnonAllInOne{apiId=" + APP_ID
                + ", stealth=" + stealthMode
                + ", hideBadges=" + hideBadges
                + ", redactAll=" + redactBlockedCompletely
                + ", vaultUnlocked=" + unlockedVault
                + ", blockedWords=" + BLOCKED_WORDS.size()
                + ", hiddenChats=" + HIDDEN_CHATS.size()
                + ", overrides=" + EXACT_REPLACEMENTS.size()
                + ", events=" + ACTION_LOG.size() + "}";
    }

    public static class AutoInitProvider extends ContentProvider {
        @Override
        public boolean onCreate() {
            Context ctx = getContext();
            if (ctx != null) {
                AnonAllInOne.init(ctx);
            }
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            return null;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            return null;
        }

        @Override
        public int delete(Uri uri, String selection, String[] selectionArgs) {
            return 0;
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            return 0;
        }
    }
}
