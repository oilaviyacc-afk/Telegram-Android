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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class AnonAllInOne {
    public static final String TAG = "AnonAllInOne";
    public static final int APP_ID = 37711715;
    public static final String APP_HASH = "53c2321cbf63ffd5a4fd95ebcc230ad7";

    private static final String PREFS_NAME = "anon_all_in_one_v4";
    private static final String KEY_BLOCKED_WORDS = "blocked_words";
    private static final String KEY_BLOCKED_DOMAINS = "blocked_domains";
    private static final String KEY_HIDDEN_CHATS = "hidden_chats";
    private static final String KEY_PIN_CODE = "vault_pin";
    private static final String KEY_STEALTH_MODE = "stealth_mode";
    private static final String KEY_HIDE_BADGES = "hide_badges";
    private static final String KEY_HIDE_PREVIEWS = "hide_previews";
    private static final String KEY_REDACT_MODE = "redact_mode";
    private static final String KEY_DECOY_MODE = "decoy_mode";
    private static final String KEY_AUTO_REPLY_ENABLED = "auto_reply_enabled";
    private static final String KEY_AUTO_REPLY_TEXT = "auto_reply_text";
    private static final String KEY_AUTO_LOCK_MS = "auto_lock_ms";

    private static final Set<String> BLOCKED_WORDS = Collections.synchronizedSet(new HashSet<>());
    private static final Set<String> BLOCKED_DOMAINS = Collections.synchronizedSet(new HashSet<>());
    private static final Set<Long> HIDDEN_CHATS = Collections.synchronizedSet(new HashSet<>());
    private static final Map<String, String> EXACT_REPLACEMENTS = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Map<String, String> AUTO_REPLY_TRIGGERS = Collections.synchronizedMap(new LinkedHashMap<>());
    private static final Map<String, Pattern> REGEX_PATTERNS = Collections.synchronizedMap(new HashMap<>());
    private static final Map<String, String> REGEX_REPLACEMENTS = Collections.synchronizedMap(new HashMap<>());
    private static final Map<Long, String> CHAT_TITLES_OVERRIDE = Collections.synchronizedMap(new HashMap<>());
    private static final List<String> ACTION_LOG = new CopyOnWriteArrayList<>();

    private static final Pattern URL_PATTERN = Pattern.compile("(https?://|www\\.)[^\\s]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern MENTION_PATTERN = Pattern.compile("@[A-Za-z0-9_]{3,}");
    private static final Pattern SPOILER_PATTERN = Pattern.compile("\\|\\|(.+?)\\|\\|");
    private static final Pattern CARD_PATTERN = Pattern.compile("\\b(?:\\d[ -]*?){13,16}\\b");

    private static volatile Context appContext;
    private static volatile boolean initialized = false;
    private static volatile boolean unlockedVault = false;
    private static volatile long lastUnlockTimestamp = 0L;
    private static volatile long autoLockTimeoutMs = 60_000L;

    private static volatile boolean stealthMode = true;
    private static volatile boolean hideBadges = true;
    private static volatile boolean hidePreviews = true;
    private static volatile boolean redactBlockedCompletely = false;
    private static volatile boolean decoyMode = false;
    private static volatile boolean autoReplyEnabled = false;
    private static volatile String defaultAutoReply = "Сейчас занят, отвечу позже.";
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

        if (BLOCKED_DOMAINS.isEmpty()) {
            addBlockedDomain("grabify.link");
            addBlockedDomain("iplogger.org");
        }

        if (EXACT_REPLACEMENTS.isEmpty()) {
            setTextOverride("привет", "привет [anon]");
            setTextOverride("онлайн", "в сети");
            setTextOverride("печатает", "думает...");
        }

        if (AUTO_REPLY_TRIGGERS.isEmpty()) {
            setAutoReplyTrigger("когда будешь", "Скоро появлюсь.");
            setAutoReplyTrigger("срочно", "Увидел, напишу через минуту.");
        }

        addRegexOverride("\\+?\\d[\\d\\s\\-()]{7,}\\d", "[номер скрыт]");
        addRegexOverride("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}", "[почта скрыта]");
        addRegexOverride(CARD_PATTERN.pattern(), "[карта скрыта]");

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
        hidePreviews = sp.getBoolean(KEY_HIDE_PREVIEWS, true);
        redactBlockedCompletely = sp.getBoolean(KEY_REDACT_MODE, false);
        decoyMode = sp.getBoolean(KEY_DECOY_MODE, false);
        autoReplyEnabled = sp.getBoolean(KEY_AUTO_REPLY_ENABLED, false);
        defaultAutoReply = sp.getString(KEY_AUTO_REPLY_TEXT, "Сейчас занят, отвечу позже.");
        autoLockTimeoutMs = sp.getLong(KEY_AUTO_LOCK_MS, 60_000L);

        loadStringSetInto(sp.getStringSet(KEY_BLOCKED_WORDS, null), BLOCKED_WORDS, true);
        loadStringSetInto(sp.getStringSet(KEY_BLOCKED_DOMAINS, null), BLOCKED_DOMAINS, true);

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

    private static void loadStringSetInto(Set<String> source, Set<String> target, boolean lower) {
        if (source == null) {
            return;
        }
        for (String item : source) {
            if (item != null && !item.trim().isEmpty()) {
                String clean = item.trim();
                target.add(lower ? clean.toLowerCase(Locale.ROOT) : clean);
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
                .putBoolean(KEY_HIDE_PREVIEWS, hidePreviews)
                .putBoolean(KEY_REDACT_MODE, redactBlockedCompletely)
                .putBoolean(KEY_DECOY_MODE, decoyMode)
                .putBoolean(KEY_AUTO_REPLY_ENABLED, autoReplyEnabled)
                .putString(KEY_AUTO_REPLY_TEXT, defaultAutoReply)
                .putLong(KEY_AUTO_LOCK_MS, autoLockTimeoutMs)
                .putStringSet(KEY_BLOCKED_WORDS, new HashSet<>(BLOCKED_WORDS))
                .putStringSet(KEY_BLOCKED_DOMAINS, new HashSet<>(BLOCKED_DOMAINS))
                .putStringSet(KEY_HIDDEN_CHATS, chatStrings)
                .apply();
    }

    public static void applyPreset(String presetName) {
        if (presetName == null) {
            return;
        }
        String mode = presetName.trim().toUpperCase(Locale.ROOT);
        if ("STRICT".equals(mode)) {
            stealthMode = true;
            hideBadges = true;
            hidePreviews = true;
            redactBlockedCompletely = true;
            decoyMode = false;
        } else if ("BALANCED".equals(mode)) {
            stealthMode = true;
            hideBadges = true;
            hidePreviews = true;
            redactBlockedCompletely = false;
            decoyMode = false;
        } else if ("DECOY".equals(mode)) {
            stealthMode = true;
            hideBadges = true;
            hidePreviews = true;
            redactBlockedCompletely = true;
            decoyMode = true;
        } else if ("OFF".equals(mode)) {
            stealthMode = false;
            hideBadges = false;
            hidePreviews = false;
            redactBlockedCompletely = false;
            decoyMode = false;
        }
        savePreferences();
        recordEvent("PRESET_APPLIED:" + mode);
    }

    public static int getApiId() {
        return APP_ID;
    }

    public static String getApiHash() {
        return APP_HASH;
    }

    public static void setAutoReplyEnabled(boolean enabled) {
        autoReplyEnabled = enabled;
        savePreferences();
        recordEvent("AUTO_REPLY_ENABLED=" + enabled);
    }

    public static boolean isAutoReplyEnabled() {
        return autoReplyEnabled;
    }

    public static void setDefaultAutoReply(String replyText) {
        if (replyText != null && !replyText.trim().isEmpty()) {
            defaultAutoReply = replyText.trim();
            savePreferences();
            recordEvent("DEFAULT_AUTO_REPLY_SET");
        }
    }

    public static void setAutoReplyTrigger(String keyword, String reply) {
        if (keyword != null && !keyword.trim().isEmpty() && reply != null && !reply.trim().isEmpty()) {
            AUTO_REPLY_TRIGGERS.put(keyword.trim().toLowerCase(Locale.ROOT), reply.trim());
            recordEvent("AUTO_REPLY_TRIGGER:" + keyword.trim().toLowerCase(Locale.ROOT));
        }
    }

    public static String resolveAutoReply(String incomingMessage) {
        if (!autoReplyEnabled) {
            return null;
        }
        if (incomingMessage != null && !incomingMessage.isEmpty()) {
            String lower = incomingMessage.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> entry : AUTO_REPLY_TRIGGERS.entrySet()) {
                if (lower.contains(entry.getKey())) {
                    recordEvent("AUTO_REPLY_MATCHED:" + entry.getKey());
                    return entry.getValue();
                }
            }
        }
        recordEvent("AUTO_REPLY_DEFAULT");
        return defaultAutoReply;
    }

    public static String revealSpoilers(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return SPOILER_PATTERN.matcher(text).replaceAll("$1");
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

    public static void setHidePreviews(boolean enabled) {
        hidePreviews = enabled;
        savePreferences();
        recordEvent("HIDE_PREVIEWS=" + enabled);
    }

    public static boolean isHidePreviews() {
        return hidePreviews;
    }

    public static void setDecoyMode(boolean enabled) {
        decoyMode = enabled;
        savePreferences();
        recordEvent("DECOY_MODE=" + enabled);
    }

    public static boolean isDecoyMode() {
        return decoyMode;
    }

    public static void setRedactBlockedCompletely(boolean enabled) {
        redactBlockedCompletely = enabled;
        savePreferences();
        recordEvent("REDACT_COMPLETELY=" + enabled);
    }

    public static boolean isRedactBlockedCompletely() {
        return redactBlockedCompletely;
    }

    public static void setAutoLockTimeoutMs(long timeoutMs) {
        if (timeoutMs >= 0L) {
            autoLockTimeoutMs = timeoutMs;
            savePreferences();
            recordEvent("AUTO_LOCK_MS=" + timeoutMs);
        }
    }

    public static long getAutoLockTimeoutMs() {
        return autoLockTimeoutMs;
    }

    public static void touchActivity() {
        if (unlockedVault && autoLockTimeoutMs > 0L) {
            long now = System.currentTimeMillis();
            if (now - lastUnlockTimestamp > autoLockTimeoutMs) {
                lockVault();
                recordEvent("AUTO_LOCK_TRIGGERED");
            } else {
                lastUnlockTimestamp = now;
            }
        }
    }

    public static void setVaultPin(String newPin) {
        if (newPin != null && newPin.trim().length() >= 4) {
            vaultPin = newPin.trim();
            savePreferences();
            recordEvent("VAULT_PIN_UPDATED");
        }
    }

    public static boolean unlockVault(String pinAttempt) {
        if (pinAttempt != null && pinAttempt.trim().equals(vaultPin)) {
            unlockedVault = true;
            lastUnlockTimestamp = System.currentTimeMillis();
            recordEvent("VAULT_UNLOCKED");
            return true;
        }
        recordEvent("VAULT_UNLOCK_FAILED");
        return false;
    }

    public static void lockVault() {
        unlockedVault = false;
        lastUnlockTimestamp = 0L;
        recordEvent("VAULT_LOCKED");
    }

    public static boolean isVaultUnlocked() {
        touchActivity();
        return unlockedVault;
    }

    public static void addBlockedWord(String word) {
        if (word != null && !word.trim().isEmpty()) {
            BLOCKED_WORDS.add(word.trim().toLowerCase(Locale.ROOT));
            savePreferences();
            recordEvent("BLOCKED_WORD_ADDED:" + word.trim().toLowerCase(Locale.ROOT));
        }
    }

    public static void removeBlockedWord(String word) {
        if (word != null) {
            BLOCKED_WORDS.remove(word.trim().toLowerCase(Locale.ROOT));
            savePreferences();
            recordEvent("BLOCKED_WORD_REMOVED:" + word.trim().toLowerCase(Locale.ROOT));
        }
    }

    public static List<String> getBlockedWords() {
        return new ArrayList<>(BLOCKED_WORDS);
    }

    public static void addBlockedDomain(String domain) {
        if (domain != null && !domain.trim().isEmpty()) {
            String clean = domain.trim().toLowerCase(Locale.ROOT)
                    .replaceFirst("^https?://", "")
                    .replaceFirst("^www\\.", "");
            BLOCKED_DOMAINS.add(clean);
            savePreferences();
            recordEvent("BLOCKED_DOMAIN_ADDED:" + clean);
        }
    }

    public static void removeBlockedDomain(String domain) {
        if (domain != null) {
            BLOCKED_DOMAINS.remove(domain.trim().toLowerCase(Locale.ROOT));
            savePreferences();
            recordEvent("BLOCKED_DOMAIN_REMOVED:" + domain.trim().toLowerCase(Locale.ROOT));
        }
    }

    public static List<String> getBlockedDomains() {
        return new ArrayList<>(BLOCKED_DOMAINS);
    }

    public static boolean containsBlockedWord(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String bad : BLOCKED_WORDS) {
            if (lower.contains(bad)) {
                return true;
            }
        }
        return false;
    }

    public static boolean containsBlockedDomain(String text) {
        if (text == null || text.isEmpty() || BLOCKED_DOMAINS.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String domain : BLOCKED_DOMAINS) {
            if (lower.contains(domain)) {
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

    public static void setChatTitleOverride(long dialogId, String fakeTitle) {
        if (fakeTitle != null && !fakeTitle.trim().isEmpty()) {
            CHAT_TITLES_OVERRIDE.put(dialogId, fakeTitle.trim());
            recordEvent("CHAT_TITLE_OVERRIDE:" + dialogId);
        }
    }

    public static void clearChatTitleOverride(long dialogId) {
        CHAT_TITLES_OVERRIDE.remove(dialogId);
        recordEvent("CHAT_TITLE_OVERRIDE_CLEARED:" + dialogId);
    }

    public static String processChatTitle(long dialogId, String realTitle) {
        touchActivity();
        if (decoyMode) {
            return "Чат #" + Math.abs(dialogId % 1000);
        }
        if (!unlockedVault && CHAT_TITLES_OVERRIDE.containsKey(dialogId)) {
            return CHAT_TITLES_OVERRIDE.get(dialogId);
        }
        return processText(realTitle);
    }

    public static String processNotificationPreview(String sender, String body) {
        if (hidePreviews && !unlockedVault) {
            String safeSender = (sender == null || sender.isEmpty()) ? "Сообщение" : processText(sender);
            return safeSender + ": [новое сообщение скрыто]";
        }
        return processText(body);
    }

    public static String stripLinksAndMentions(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String noUrls = URL_PATTERN.matcher(text).replaceAll("[ссылка скрыта]");
        return MENTION_PATTERN.matcher(noUrls).replaceAll("@user");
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
        touchActivity();
        if (text == null) {
            return "";
        }
        if (decoyMode) {
            return "Обычное сообщение";
        }
        if (containsBlockedWord(text) || containsBlockedDomain(text)) {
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
        touchActivity();
        if (unlockedVault) {
            return false;
        }
        return HIDDEN_CHATS.contains(dialogId);
    }

    public static List<Long> getHiddenChats() {
        return new ArrayList<>(HIDDEN_CHATS);
    }

    public static int processUnreadCount(int originalCount) {
        touchActivity();
        if (hideBadges && !unlockedVault) {
            return 0;
        }
        return Math.max(0, originalCount);
    }

    public static String applyAlias(long userId, String fallbackName) {
        if (fallbackName == null) {
            return "";
        }
        if (decoyMode) {
            return "Контакт " + Math.abs(userId % 100);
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

    public static String exportRulesCompact() {
        StringBuilder sb = new StringBuilder();
        sb.append("words=").append(String.join(",", BLOCKED_WORDS));
        sb.append(";domains=").append(String.join(",", BLOCKED_DOMAINS));
        sb.append(";stealth=").append(stealthMode);
        sb.append(";decoy=").append(decoyMode);
        sb.append(";autoReply=").append(autoReplyEnabled);
        return sb.toString();
    }

    public static void importRulesCompact(String packed) {
        if (packed == null || packed.trim().isEmpty()) {
            return;
        }
        String[] parts = packed.split(";");
        for (String part : parts) {
            if (part.startsWith("words=")) {
                String raw = part.substring("words=".length());
                for (String w : raw.split(",")) {
                    addBlockedWord(w);
                }
            } else if (part.startsWith("domains=")) {
                String raw = part.substring("domains=".length());
                for (String d : raw.split(",")) {
                    addBlockedDomain(d);
                }
            } else if (part.startsWith("stealth=")) {
                setStealthMode(Boolean.parseBoolean(part.substring("stealth=".length())));
            } else if (part.startsWith("decoy=")) {
                setDecoyMode(Boolean.parseBoolean(part.substring("decoy=".length())));
            } else if (part.startsWith("autoReply=")) {
                setAutoReplyEnabled(Boolean.parseBoolean(part.substring("autoReply=".length())));
            }
        }
        recordEvent("RULES_IMPORTED");
    }

    public static String runSelfCheck() {
        init(appContext);
        boolean prevDecoy = decoyMode;
        decoyMode = false;
        String t1 = processText("привет, мой номер +998 90 123 45 67");
        String t2 = processText("тут чистый спам внутри");
        String t3 = revealSpoilers("секрет ||скрытый текст||");
        hideChat(999111L);
        boolean hiddenCheck = isChatHidden(999111L);
        unhideChat(999111L);
        decoyMode = prevDecoy;

        String summary = "SELF_CHECK_OK | t1=" + t1
                + " | t2=" + t2
                + " | t3=" + t3
                + " | hidden=" + hiddenCheck;
        recordEvent(summary);
        return summary;
    }

    public static void panic(Activity activity) {
        recordEvent("PANIC_TRIGGERED");
        unlockedVault = false;
        lastUnlockTimestamp = 0L;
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
        lastUnlockTimestamp = 0L;
        decoyMode = false;
        EXACT_REPLACEMENTS.clear();
        REGEX_PATTERNS.clear();
        REGEX_REPLACEMENTS.clear();
        CHAT_TITLES_OVERRIDE.clear();
        panic(activity);
    }

    private static void recordEvent(String event) {
        String entry = System.currentTimeMillis() + " | " + event;
        ACTION_LOG.add(entry);
        if (ACTION_LOG.size() > 250) {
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
                + ", decoy=" + decoyMode
                + ", autoReply=" + autoReplyEnabled
                + ", hideBadges=" + hideBadges
                + ", hidePreviews=" + hidePreviews
                + ", redactAll=" + redactBlockedCompletely
                + ", vaultUnlocked=" + isVaultUnlocked()
                + ", blockedWords=" + BLOCKED_WORDS.size()
                + ", blockedDomains=" + BLOCKED_DOMAINS.size()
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
