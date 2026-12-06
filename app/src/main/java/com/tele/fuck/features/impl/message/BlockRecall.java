package com.tele.fuck.features.impl.message;

import android.content.Context;
import android.graphics.Typeface;
import android.text.style.ForegroundColorSpan;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.text.SpannableString;
import android.graphics.Paint;
import android.graphics.Canvas;
import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;
import com.tele.fuck.core.Prefs;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 防撤回消息（阻止本地删除 + 记录落盘）。
 *
 * <p>目标：别人撤回消息后，消息在本机仍然可见；被拦下的 mid 同时记在内存与本地文件里，
 * 供「防撤回记录」使用；记录按账号落到 {@code TeleFuckData/blockrecall-a<账号>.tsv}，重启不丢，
 * 但仍然不会恢复服务器已删除的内容（重新登录/清数据后无法找回）。</p>
 *
 * <p>锚点（Telegram 13.4.4，全部在 {@code org/telegram/messenger/MessagesController.java}）：</p>
 * <ol>
 *   <li>{@code MessagesController#processUpdateArray(ArrayList, ArrayList, ArrayList, boolean, int)}
 *       （16554 行）——之前把三类删除更新从 {@code args[0]} 里摘掉：
 *       {@code TL_updateDeleteMessages}（16975 行 / {@code org.telegram.tgnet.tl.TL_update$...}）、
 *       {@code TL_updateDeleteChannelMessages}（17502 行）、
 *       {@code TL_updateChannelAvailableMessages}（17707 行）；</li>
 *   <li>{@code MessagesController#deleteMessagesByPush(long, ArrayList, long)}（15716 行）——
 *       void 方法，直接跳过（这条路径会置 {@code obj.deleted = true} 并删存储/更新会话）；</li>
 *   <li>{@code MessagesController#checkDeletingTask(boolean)}（6332 行）——之前把
 *       {@code currentDeletingTaskMids}（346 行）置 null 并记录内容，让删除循环拿不到待删列表；</li>
 *   <li>{@code MessagesController#processLoadedDeleteTask(int, LongSparseArray, LongSparseArray)}
 *       （6381 行）——之前把任务表 {@code args[1]} 改为 null 并记录，
 *       媒体清理任务 {@code args[2]}（{@code currentDeletingTaskMediaMids}）保持原样。</li>
 * </ol>
 *
 * <p>取舍与已知限制（务必和「完整版」区分开）：</p>
 * <ul>
 *   <li>没有规则引擎（白名单/机器人/收藏夹…），所以 {@code enc_tasks_v4} 里的
 *       <b>所有非媒体定时删除任务</b>都会被拦 —— 自毁计时消息（TTL）也会留在本机；
 *       媒体清理任务（media=1，自毁图片/视频清空）不受影响；</li>
 *   <li>{@code TL_updateDeleteScheduledMessages}（17001 行，删的是「已排期消息」列表）
 *       与参考实现一样没有拦；</li>
 *   <li>服务器与其它设备仍认为消息已删除：重新登录、清数据、重装后无法恢复；</li>
 *   <li>摘掉带 pts 的更新不补 pts，理论上可能触发 {@code getDifference} 重新拉取；
 *       只在本地内存留痕，不做 pts 补偿；</li>
 *   <li>记录落盘只用于「哪些 mid 被拦过」这一事实；消息本体不复制（它仍在 Telegram 自己的库里）。</li>
 * </ul>
 */
public final class BlockRecall extends Feature {

    public static final String ID = "blockRecallMessage";

    private static final String MESSAGES_CONTROLLER = "org.telegram.messenger.MessagesController";

    private static final String UPDATE_DELETE = "org.telegram.tgnet.tl.TL_update$TL_updateDeleteMessages";
    private static final String UPDATE_DELETE_CHANNEL = "org.telegram.tgnet.tl.TL_update$TL_updateDeleteChannelMessages";
    private static final String UPDATE_AVAILABLE = "org.telegram.tgnet.tl.TL_update$TL_updateChannelAvailableMessages";

    /** account:dialogId → 被拦下的消息 id（本进程 + 本地文件）。 */
    private static final Map<String, java.util.LinkedHashSet<Integer>> BLOCKED = new ConcurrentHashMap<>();
    /** account:dialogId → 被拦下的「清空到某条」水位。 */
    private static final Map<String, Integer> CLEARED_TO = new ConcurrentHashMap<>();

    public BlockRecall() {
        super(ID, "防撤回消息",
                "消息被对方撤回后仍保留，并淡化显示 + 右下角标红「已删除」（重启不丢；自毁计时消息也会保留）",
                true, GROUP_MESSAGE);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;
        count += anchor(() -> installProcessUpdateArray(hooks));
        count += anchor(() -> installDeleteMessagesByPush(hooks));
        count += anchor(() -> installCheckDeletingTask(hooks));
        count += anchor(() -> installProcessLoadedDeleteTask(hooks));
        count += anchor(() -> installCellMark(hooks));
        return count;
    }

    private interface Anchor {
        int run() throws Throwable;
    }

    private int anchor(Anchor action) {
        try {
            return action.run();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // 锚点 1：收包时摘掉删除更新
    // ------------------------------------------------------------------

    private int installProcessUpdateArray(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MESSAGES_CONTROLLER, "processUpdateArray", 5);
        hooks.hook(method, "tf." + ID + ".updates", chain -> {
            if (hooks.on(ID) && chain.getArg(0) instanceof List) {
                filterDeleteUpdates(hooks, chain.getThisObject(), (List<?>) chain.getArg(0));
            }
            return chain.proceed();
        });
        return 1;
    }

    private void filterDeleteUpdates(Hooks hooks, Object controller, List<?> updates) {
        int account = hooks.getInt(controller, "currentAccount", 0);
        try {
            for (int i = 0; i < updates.size(); i++) {
                Object update = updates.get(i);
                if (update == null) {
                    continue;
                }
                String type = update.getClass().getName();
                if (UPDATE_DELETE.equals(type)) {
                    remember(account, 0L, intList(hooks.get(update, "messages")));
                } else if (UPDATE_DELETE_CHANNEL.equals(type)) {
                    remember(account, -asLong(hooks.get(update, "channel_id")),
                            intList(hooks.get(update, "messages")));
                } else if (UPDATE_AVAILABLE.equals(type)) {
                    long dialogId = -asLong(hooks.get(update, "channel_id"));
                    Object minId = hooks.get(update, "available_min_id");
                    if (minId instanceof Number) {
                        rememberCleared(account, dialogId, ((Number) minId).intValue());
                    }
                } else {
                    continue;
                }
                updates.remove(i);
                i--;
            }
        } catch (Throwable ignored) {
            // 列表不可变等异常：本次不摘（等价原生），不影响其它更新
        }
    }

    // ------------------------------------------------------------------
    // 锚点 2：推送发起的删除
    // ------------------------------------------------------------------

    private int installDeleteMessagesByPush(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MESSAGES_CONTROLLER, "deleteMessagesByPush", 3);
        hooks.hook(method, "tf." + ID + ".byPush", chain -> {
            if (hooks.on(ID)) {
                long dialogId = asLong(chain.getArg(0));
                long channelId = asLong(chain.getArg(2));
                remember(hooks.getInt(chain.getThisObject(), "currentAccount", 0),
                        channelId != 0 ? -channelId : dialogId,
                        intList(chain.getArg(1)));
                return null; // void：整段跳过，不置 deleted、不删存储、不动会话列表
            }
            return chain.proceed();
        });
        return 1;
    }

    // ------------------------------------------------------------------
    // 锚点 3：Telegram 自己的删除任务循环
    // ------------------------------------------------------------------

    private int installCheckDeletingTask(Hooks hooks) throws Throwable {
        Method method = hooks.method(MESSAGES_CONTROLLER, "checkDeletingTask", boolean.class);
        hooks.hook(method, "tf." + ID + ".deleteTask", chain -> {
            if (hooks.on(ID)) {
                Object controller = chain.getThisObject();
                boolean runnable = Boolean.TRUE.equals(chain.getArg(0));
                int taskTime = hooks.getInt(controller, "currentDeletingTaskTime", 0);
                boolean due = runnable || (taskTime != 0 && taskTime <= serverTime(hooks, controller));
                Object task = hooks.get(controller, "currentDeletingTaskMids");
                if (due && task != null) {
                    recordTask(hooks, controller, task);
                    // 置空后 6335 行的条件不成立：不删消息，等媒体任务（若有）自己走完
                    hooks.set(controller, "currentDeletingTaskMids", null);
                }
            }
            return chain.proceed();
        });
        return 1;
    }

    private int installProcessLoadedDeleteTask(Hooks hooks) throws Throwable {
        Method method = hooks.anyMethod(MESSAGES_CONTROLLER, "processLoadedDeleteTask", 3);
        hooks.hook(method, "tf." + ID + ".loadedTask", chain -> {
            if (!hooks.on(ID)) {
                return chain.proceed();
            }
            Object controller = chain.getThisObject();
            Object task = chain.getArg(1);
            if (task == null) {
                return chain.proceed();
            }
            recordTask(hooks, controller, task);
            // 不把任务交给 6386 行的 currentDeletingTaskMids；媒体任务 args[2] 原样保留
            return chain.proceed(new Object[]{chain.getArg(0), null, chain.getArg(2)});
        });
        return 1;
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private static int serverTime(Hooks hooks, Object controller) {
        Object connectionsManager = hooks.call(controller, "getConnectionsManager");
        Object time = hooks.call(connectionsManager, "getCurrentTime");
        if (time instanceof Number && ((Number) time).intValue() != 0) {
            return ((Number) time).intValue();
        }
        return (int) (System.currentTimeMillis() / 1000L);
    }

    private void recordTask(Hooks hooks, Object controller, Object task) {
        int account = hooks.getInt(controller, "currentAccount", 0);
        Object sizeObj = hooks.call(task, "size");
        int size = sizeObj instanceof Number ? ((Number) sizeObj).intValue() : 0;
        for (int i = 0; i < size; i++) {
            Object key = hooks.call(task, "keyAt", Integer.valueOf(i));
            Object value = hooks.call(task, "valueAt", Integer.valueOf(i));
            remember(account, asLong(key), intList(value));
        }
    }

    private static List<Integer> intList(Object value) {
        if (!(value instanceof List)) {
            return Collections.emptyList();
        }
        List<?> raw = (List<?>) value;
        ArrayList<Integer> ids = new ArrayList<>(raw.size());
        for (Object item : raw) {
            if (item instanceof Number) {
                ids.add(Integer.valueOf(((Number) item).intValue()));
            }
        }
        return ids;
    }

    private static long asLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static String key(int account, long dialogId) {
        return account + ":" + dialogId;
    }

    private static void remember(int account, long dialogId, List<Integer> ids) {
        if (ids.isEmpty()) {
            return;
        }
        ensureLoaded();
        String key = key(account, dialogId);
        java.util.LinkedHashSet<Integer> recorded = BLOCKED.get(key);
        if (recorded == null) {
            recorded = new java.util.LinkedHashSet<>();
            java.util.LinkedHashSet<Integer> previous = BLOCKED.putIfAbsent(key, recorded);
            if (previous != null) {
                recorded = previous;
            }
        }
        ArrayList<Integer> added = new ArrayList<>();
        synchronized (recorded) {
            for (Integer id : ids) {
                if (id != null && recorded.add(id)) {
                    added.add(id);
                }
            }
        }
        if (!added.isEmpty()) {
            persistBlocked(account, dialogId, added);
        }
    }

    private static void rememberCleared(int account, long dialogId, int availableMinId) {
        ensureLoaded();
        String key = key(account, dialogId);
        Integer previous = CLEARED_TO.get(key);
        if (previous == null || previous.intValue() < availableMinId) {
            CLEARED_TO.put(key, Integer.valueOf(availableMinId));
            persistCleared(account, dialogId, availableMinId);
        }
    }

            // ------------------------------------------------------------------
    // 锚点 5：被撤回消息的视觉标记（整条淡化 + 右下角红色「已删除」）
    // ------------------------------------------------------------------

    private static final String CHAT_MESSAGE_CELL = "org.telegram.ui.Cells.ChatMessageCell";
    private static final String THEME = "org.telegram.ui.ActionBar.Theme";
    private static final String MARK_TEXT = "已删除";

    private static volatile Paint scrimPaint;
    private static volatile Paint textPaint;
    private static volatile float density = -1f;
    private static volatile boolean darkTheme;

    private int installCellMark(Hooks hooks) throws Throwable {
        // 「已删除」照参考实现（TAuxiliary 的 C1100）的做法：把红色文字直接拼进
        // currentTimeString，并加宽 timeWidth / timeTextWidth，让宿主自己排版——
        // 位置、字号、与浏览量/时间的先后顺序都和原生时间行完全一致。
        Method measureTime = hooks.anyMethod(CHAT_MESSAGE_CELL, "measureTime", 1);
        hooks.hook(measureTime, "tf." + ID + ".time", chain -> {
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                try {
                    markTimeString(hooks, chain.getThisObject(), chain.getArg(0));
                } catch (Throwable ignored) {
                    // 加标记失败不影响聊天
                }
            }
            return result;
        });

        // 淡化：在气泡范围蒙一层很轻的色调（深浅主题各自取色），不改布局
        Method onDraw = hooks.anyMethod(CHAT_MESSAGE_CELL, "onDraw", 1);
        hooks.hook(onDraw, "tf." + ID + ".fade", chain -> {
            Object result = chain.proceed();
            if (hooks.on(ID)) {
                try {
                    drawFade(hooks, chain.getThisObject(), chain.getArg(0));
                } catch (Throwable ignored) {
                    // 淡化失败不影响聊天
                }
            }
            return result;
        });
        return 2;
    }

    /** 参考实现：把红色「已删除」拼进时间串，并加宽时间区以容纳它。 */
    private static void markTimeString(Hooks hooks, Object cell, Object message) throws Throwable {
        if (cell == null || message == null) {
            return;
        }
        Object current = hooks.get(cell, "currentTimeString");
        if (!(current instanceof CharSequence)) {
            return;
        }
        if (current.toString().startsWith(MARK_TEXT)) {
            return; // 已经加过，避免重复测量时越加越长
        }
        Object idValue = hooks.call(message, "getId");
        Object dialogValue = hooks.call(message, "getDialogId");
        if (!(idValue instanceof Number) || !(dialogValue instanceof Number)) {
            return;
        }
        int account = hooks.getInt(cell, "currentAccount", 0);
        if (!isBlocked(account, ((Number) dialogValue).longValue(), ((Number) idValue).intValue())) {
            return;
        }
        String prefixText = MARK_TEXT + " ";
        SpannableString prefix = new SpannableString(prefixText);
        prefix.setSpan(new ForegroundColorSpan(markColor(hooks)), 0, prefixText.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        SpannableStringBuilder builder = new SpannableStringBuilder();
        builder.append(prefix).append((CharSequence) current);
        hooks.set(cell, "currentTimeString", builder);

        float prefixWidth = 0f;
        try {
            Object paint = hooks.getStatic(THEME, "chat_timePaint");
            Object measured = hooks.call(paint, "measureText", prefixText);
            if (measured instanceof Number) {
                prefixWidth = ((Number) measured).floatValue();
            }
        } catch (Throwable ignored) {
            // 量不到就不加宽
        }
        int extra = (int) Math.ceil(prefixWidth);
        if (extra > 0) {
            hooks.set(cell, "timeTextWidth",
                    Integer.valueOf(hooks.getInt(cell, "timeTextWidth", 0) + extra));
            hooks.set(cell, "timeWidth",
                    Integer.valueOf(hooks.getInt(cell, "timeWidth", 0) + extra));
        }
    }

    /** 标记颜色跟随主题红色（Theme.key_text_RedRegular），拿不到用暗红兜底。 */
    private static int markColor(Hooks hooks) {
        try {
            Object key = hooks.getStatic(THEME, "key_text_RedRegular");
            if (key instanceof Number) {
                Object color = hooks.callStatic(THEME, "getColor", key);
                if (color instanceof Number) {
                    return ((Number) color).intValue();
                }
            }
        } catch (Throwable ignored) {
            // 用兜底色
        }
        return 0xFFCC0000;
    }

    /** 淡化：只在气泡范围蒙一层很轻的色调。 */
    private static void drawFade(Hooks hooks, Object cell, Object canvasArg) {
        if (cell == null || !(canvasArg instanceof Canvas)) {
            return;
        }
        Object message = hooks.call(cell, "getMessageObject");
        if (message == null) {
            return;
        }
        Object idValue = hooks.call(message, "getId");
        Object dialogValue = hooks.call(message, "getDialogId");
        if (!(idValue instanceof Number) || !(dialogValue instanceof Number)) {
            return;
        }
        int account = hooks.getInt(cell, "currentAccount", 0);
        if (!isBlocked(account, ((Number) dialogValue).longValue(), ((Number) idValue).intValue())) {
            return;
        }
        Object drawable = hooks.get(cell, "currentBackgroundDrawable");
        Object bounds = drawable == null ? null : hooks.call(drawable, "getBounds");
        if (bounds == null) {
            return;
        }
        int left = hooks.getInt(bounds, "left", 0);
        int top = hooks.getInt(bounds, "top", 0);
        int right = hooks.getInt(bounds, "right", 0);
        int bottom = hooks.getInt(bounds, "bottom", 0);
        if (right <= left || bottom <= top) {
            return;
        }
        float dp = density(hooks, cell);
        Paint tint = scrimPaint();
        tint.setColor(isDarkTheme(hooks) ? 0x14FFFFFF : 0x14000000);
        ((Canvas) canvasArg).drawRoundRect(left, top, right, bottom, 10 * dp, 10 * dp, tint);
    }

    /** 宿主时间的字号（Theme.chat_timePaint.getTextSize()），拿不到就按 13sp 估算。 */
    private static float timeTextSize(Hooks hooks, float dp) {
        try {
            Object paint = hooks.getStatic(THEME, "chat_timePaint");
            Object size = hooks.call(paint, "getTextSize");
            if (size instanceof Number && ((Number) size).floatValue() > 0) {
                return ((Number) size).floatValue();
            }
        } catch (Throwable ignored) {
            // 取不到就用估算值
        }
        return 13 * dp;
    }

    private static float floatOf(Object value, float fallback) {
        return value instanceof Number ? ((Number) value).floatValue() : fallback;
    }

    private static float density(Hooks hooks, Object cell) {
        float local = density;
        if (local > 0) {
            return local;
        }
        try {
            Object context = hooks.call(cell, "getContext");
            Object resources = hooks.call(context, "getResources");
            Object metrics = hooks.call(resources, "getDisplayMetrics");
            Object value = hooks.get(metrics, "density");
            if (value instanceof Number && ((Number) value).floatValue() > 0) {
                local = ((Number) value).floatValue();
            }
        } catch (Throwable ignored) {
            // 取不到就按 3 倍屏估算
        }
        if (local <= 0) {
            local = 3f;
        }
        density = local;
        return local;
    }


    private static Paint scrimPaint() {
        Paint local = scrimPaint;
        if (local == null) {
            local = new Paint(Paint.ANTI_ALIAS_FLAG);
            scrimPaint = local;
        }
        return local;
    }

    private static Paint textPaint(float dp) {
        Paint local = textPaint;
        if (local == null) {
            local = new Paint(Paint.ANTI_ALIAS_FLAG);
            local.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint = local;
        }
        // 字号在 drawMark 里按宿主时间字号设置（timeTextSize），这里只保证红色
        local.setColor(0xFFE53935);
        return local;
    }

    private static boolean isDarkTheme(Hooks hooks) {
        try {
            Object dark = hooks.callStatic(THEME, "isCurrentThemeDark");
            if (dark instanceof Boolean) {
                darkTheme = (Boolean) dark;
            }
        } catch (Throwable ignored) {
            // 取不到沿用上次的值
        }
        return darkTheme;
    }
// ------------------------------------------------------------------
    // 本地持久化：被拦下的消息清单（重启不丢）
    // ------------------------------------------------------------------

    /**
     * 落盘文件：{@code Android/data/<宿主包名>/files/TeleFuckData/blockrecall-a<账号>.tsv}。
     *
     * <p>格式（一行一条，TAB 分隔）：</p>
     * <pre>
     * B   &lt;dialogId&gt;   &lt;mid,mid,...&gt;   被拦下的撤回消息
     * C   &lt;dialogId&gt;   &lt;minId&gt;        频道「清空到」水位
     * </pre>
     *
     * <p>消息本体**不需要**复制：撤回更新被拦下后，消息本来就还在 Telegram 自己的
     * SQLite 里（重启也不会消失）。这里落盘的是「哪些消息被拦过」，供记录/排查用。</p>
     */
    private static final Object STORE_LOCK = new Object();
    private static volatile boolean loaded;
    private static final long STORE_MAX_BYTES = 1024 * 1024L;

    private static File storeFile(int account) {
        Context context = Prefs.appContext();
        if (context == null) {
            return null;
        }
        File base;
        try {
            base = context.getExternalFilesDir(null);
        } catch (Throwable t) {
            base = null;
        }
        if (base == null) {
            try {
                base = context.getFilesDir();
            } catch (Throwable t) {
                base = null;
            }
        }
        if (base == null) {
            return null;
        }
        File dir = new File(base, "TeleFuckData");
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        return new File(dir, "blockrecall-a" + account + ".tsv");
    }

    /** 首次用到时读回所有账号的记录（最多 10 个账号）。 */
    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (STORE_LOCK) {
            if (loaded) {
                return;
            }
            loaded = true;
            for (int account = 0; account < 10; account++) {
                File file = storeFile(account);
                if (file == null || !file.exists()) {
                    continue;
                }
                loadFile(file, account);
            }
        }
    }

    private static void loadFile(File file, int account) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split("\t");
                if (parts.length < 3) {
                    continue;
                }
                long dialogId;
                try {
                    dialogId = Long.parseLong(parts[1].trim());
                } catch (Throwable t) {
                    continue;
                }
                if ("B".equals(parts[0])) {
                    putBlocked(account, dialogId, parseInts(parts[2]));
                } else if ("C".equals(parts[0])) {
                    try {
                        putCleared(account, dialogId, Integer.parseInt(parts[2].trim()));
                    } catch (Throwable ignored) {
                        // 单行坏了跳过
                    }
                }
            }
        } catch (Throwable ignored) {
            // 文件读不了就当没记录
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                    // 关闭失败忽略
                }
            }
        }
    }

    private static List<Integer> parseInts(String text) {
        ArrayList<Integer> ids = new ArrayList<>();
        for (String part : text.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                ids.add(Integer.valueOf(Integer.parseInt(trimmed)));
            } catch (Throwable ignored) {
                // 跳过坏 id
            }
        }
        return ids;
    }

    private static void putBlocked(int account, long dialogId, List<Integer> ids) {
        if (ids.isEmpty()) {
            return;
        }
        String key = key(account, dialogId);
        java.util.LinkedHashSet<Integer> recorded = BLOCKED.get(key);
        if (recorded == null) {
            recorded = new java.util.LinkedHashSet<>();
            java.util.LinkedHashSet<Integer> previous = BLOCKED.putIfAbsent(key, recorded);
            if (previous != null) {
                recorded = previous;
            }
        }
        synchronized (recorded) {
            recorded.addAll(ids);
        }
    }

    private static void putCleared(int account, long dialogId, int minId) {
        String key = key(account, dialogId);
        Integer previous = CLEARED_TO.get(key);
        if (previous == null || previous.intValue() < minId) {
            CLEARED_TO.put(key, Integer.valueOf(minId));
        }
    }

    private static void persistBlocked(int account, long dialogId, List<Integer> added) {
        StringBuilder sb = new StringBuilder("B\t").append(dialogId).append('\t');
        for (int i = 0; i < added.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(added.get(i));
        }
        appendLine(account, sb.toString());
    }

    private static void persistCleared(int account, long dialogId, int minId) {
        appendLine(account, "C\t" + dialogId + "\t" + minId);
    }

    private static void appendLine(int account, String line) {
        synchronized (STORE_LOCK) {
            File file = storeFile(account);
            if (file == null) {
                return;
            }
            try {
                if (file.length() > STORE_MAX_BYTES) {
                    compact(account, file);
                }
                FileOutputStream out = new FileOutputStream(file, true);
                try {
                    out.write((line + "\n").getBytes("UTF-8"));
                    out.flush();
                } finally {
                    out.close();
                }
            } catch (Throwable ignored) {
                // 写盘失败不影响拦截本身
            }
        }
    }

    /** 文件过大时按内存里的去重结果重写一遍。 */
    private static void compact(int account, File file) {
        try {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, java.util.LinkedHashSet<Integer>> entry : BLOCKED.entrySet()) {
                String entryKey = entry.getKey();
                if (!entryKey.startsWith(account + ":")) {
                    continue;
                }
                long dialogId;
                try {
                    dialogId = Long.parseLong(entryKey.substring(entryKey.indexOf(':') + 1));
                } catch (Throwable t) {
                    continue;
                }
                ArrayList<Integer> ids;
                synchronized (entry.getValue()) {
                    ids = new ArrayList<>(entry.getValue());
                }
                if (ids.isEmpty()) {
                    continue;
                }
                sb.append("B\t").append(dialogId).append('\t');
                for (int i = 0; i < ids.size(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(ids.get(i));
                }
                sb.append('\n');
            }
            for (Map.Entry<String, Integer> entry : CLEARED_TO.entrySet()) {
                if (!entry.getKey().startsWith(account + ":")) {
                    continue;
                }
                sb.append("C\t").append(entry.getKey().substring(entry.getKey().indexOf(':') + 1))
                        .append('\t').append(entry.getValue()).append('\n');
            }
            FileOutputStream out = new FileOutputStream(file, false);
            try {
                out.write(sb.toString().getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // 压缩失败就继续追加
        }
    }
// ------------------------------------------------------------------
    // 只读接口：给后续「防撤回记录」页面用；本版本没有 UI 消费方
    // ------------------------------------------------------------------

    /** 某对话被拦下的消息 id（只读快照）。 */
    public static List<Integer> blockedMessageIds(int account, long dialogId) {
        ensureLoaded();
        java.util.LinkedHashSet<Integer> recorded = BLOCKED.get(key(account, dialogId));
        if (recorded == null) {
            return Collections.emptyList();
        }
        synchronized (recorded) {
            return Collections.unmodifiableList(new ArrayList<>(recorded));
        }
    }

    /** 某条消息是否被「防撤回」拦过（渲染标记用）。 */
    public static boolean isBlocked(int account, long dialogId, int messageId) {
        ensureLoaded();
        java.util.LinkedHashSet<Integer> recorded = BLOCKED.get(key(account, dialogId));
        if (recorded == null) {
            return false;
        }
        synchronized (recorded) {
            return recorded.contains(Integer.valueOf(messageId));
        }
    }

    /** 某对话被拦下的「清空到」水位；0 表示没有。 */
    public static int blockedAvailableMinId(int account, long dialogId) {
        ensureLoaded();
        Integer value = CLEARED_TO.get(key(account, dialogId));
        return value == null ? 0 : value.intValue();
    }
}
