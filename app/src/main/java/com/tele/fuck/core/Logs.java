package com.tele.fuck.core;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 模块自己的日志：内存环形缓冲 + 按「平台 + 账号」分文件落盘 + 导出。
 *
 * <p>为什么不用框架日志：真机上 LSPosed/Vector 的日志经常被裁剪，出了问题拿不到任何线索。</p>
 *
 * <p><b>分离规则</b>：日志按「宿主包名 + 当前账号」分文件，文件名形如
 * {@code web-a1-20261206-152343.log}（{@code web} = {@code org.telegram.messenger.web}，
 * {@code a1} = 账号 1）。同一个进程里切换账号时自动换新文件，不会串。</p>
 *
 * <p><b>落盘位置</b>：{@code Android/data/<宿主包名>/files/TeleFuckLogs/}
 * （文件管理器可直接进；模块 App 的「日志」页也能通过文件选择器打开查看）。
 * 每次写盘只追加新增行，最多等到 40 行或 2 秒，避免逐行刷盘。</p>
 */
public final class Logs {

    private static final String TAG = "Tele-Fuck";
    private static final int MAX_ENTRIES = 4000;
    private static final int MAX_EXPORT_CHARS = 512 * 1024;
    private static final int MAX_FILE_BYTES = 512 * 1024;
    private static final long FLUSH_INTERVAL_MS = 2000L;
    private static final int FLUSH_LINES = 40;

    private static final SimpleDateFormat TIME =
            new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static final SimpleDateFormat STAMP =
            new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);

    private static final ArrayDeque<String> ENTRIES = new ArrayDeque<>();
    private static final List<String> PENDING = new ArrayList<>();
    /** 等待上传到模块 App 的新行（与写盘队列分开，互不消耗）。 */
    private static final List<String> UPLOAD_PENDING = new ArrayList<>();
    private static final int MAX_UPLOAD_PENDING = 5000;
    private static final Object LOCK = new Object();

    private static volatile long startedAt = System.currentTimeMillis();
    private static volatile String sessionKey = "";
    private static volatile File sessionFile;
    private static volatile long lastFlush;

    private Logs() {
    }

    // ------------------------------------------------------------------
    // 会话标识：平台 + 账号
    // ------------------------------------------------------------------

    /** 例如 {@code web-a1}；取不到账号时是 {@code web}。 */
    public static String sessionKey() {
        String cached = sessionKey;
        if (!cached.isEmpty()) {
            return cached;
        }
        String key = platformTag() + "-a" + accountId();
        sessionKey = key;
        return key;
    }

    /** 宿主包名后缀：org.telegram.messenger → messenger，.web → web。 */
    public static String platformTag() {
        try {
            Context context = Prefs.appContext();
            if (context != null) {
                String pkg = context.getPackageName();
                int dot = pkg.lastIndexOf('.');
                return dot >= 0 ? pkg.substring(dot + 1) : pkg;
            }
        } catch (Throwable ignored) {
            // 拿不到就当未知
        }
        return "unknown";
    }

    /** 当前账号序号（0 起）；取不到返回 -1。 */
    public static int accountId() {
        try {
            Class<?> userConfig = Version.load("org.telegram.messenger.UserConfig");
            Object value = userConfig.getField("selectedAccount").get(null);
            if (value instanceof Integer) {
                return (Integer) value;
            }
        } catch (Throwable ignored) {
            // 登录前/混淆构建都可能取不到
        }
        return -1;
    }

    // ------------------------------------------------------------------
    // 记录
    // ------------------------------------------------------------------

    public static void d(String tag, String msg) {
        emit(Log.DEBUG, tag, msg, null);
    }

    public static void i(String tag, String msg) {
        emit(Log.INFO, tag, msg, null);
    }

    public static void w(String tag, String msg) {
        emit(Log.WARN, tag, msg, null);
    }

    public static void w(String tag, String msg, Throwable t) {
        emit(Log.WARN, tag, msg + " · " + describe(t), t);
    }

    public static void e(String tag, String msg) {
        emit(Log.ERROR, tag, msg, null);
    }

    public static void e(String tag, String msg, Throwable t) {
        emit(Log.ERROR, tag, msg + " · " + describe(t), t);
    }

    /** 记录一条：进内存缓冲、进落盘队列，同时照常写系统 logcat。 */
    public static void emit(int priority, String tag, String msg, Throwable t) {
        String line;
        synchronized (TIME) {
            line = TIME.format(new Date()) + " " + level(priority) + "/" + tag + ": " + msg;
        }
        synchronized (ENTRIES) {
            ENTRIES.addLast(line);
            while (ENTRIES.size() > MAX_ENTRIES) {
                ENTRIES.removeFirst();
            }
        }
        synchronized (LOCK) {
            PENDING.add(line);
            // 同一行也进上传队列：跨进程送到模块 App 的日志页
            UPLOAD_PENDING.add(line);
            while (UPLOAD_PENDING.size() > MAX_UPLOAD_PENDING) {
                UPLOAD_PENDING.remove(0);
            }
        }
        maybeFlush(false);
        try {
            if (t == null) {
                Log.println(priority, tag, msg);
            } else {
                Log.println(priority, tag, msg + "\n" + Log.getStackTraceString(t));
            }
        } catch (Throwable ignored) {
            // 系统日志不可用（被裁剪/被 hook）时忽略
        }
    }

    private static void maybeFlush(boolean force) {
        long now = System.currentTimeMillis();
        int pending;
        synchronized (LOCK) {
            pending = PENDING.size();
        }
        if (!force && pending < FLUSH_LINES && (now - lastFlush) < FLUSH_INTERVAL_MS) {
            return;
        }
        flush();
    }

    /** 把待写行追加到当前会话文件；失败静默（日志本身不能影响宿主）。 */
    public static void flush() {
        flushToDisk();
        try {
            LogBridge.flushNow();
        } catch (Throwable ignored) {
            // 跨进程通道不可用不影响本地写盘
        }
    }

    private static void flushToDisk() {
        List<String> batch;
        synchronized (LOCK) {
            if (PENDING.isEmpty()) {
                lastFlush = System.currentTimeMillis();
                return;
            }
            batch = new ArrayList<>(PENDING);
            PENDING.clear();
            lastFlush = System.currentTimeMillis();
        }
        try {
            File file = sessionFile();
            if (file == null) {
                return;
            }
            if (file.length() > MAX_FILE_BYTES) {
                File rolled = new File(file.getParentFile(),
                        file.getName().replace(".log", "-" + sessionKey() + "-roll.log"));
                if (rolled.exists()) {
                    // 已经滚过一次就继续追加（不无限堆文件）
                    file = rolled;
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    file.renameTo(rolled);
                    file = sessionFile();
                    if (file == null) {
                        return;
                    }
                }
            }
            FileOutputStream out = new FileOutputStream(file, true);
            try {
                StringBuilder sb = new StringBuilder(batch.size() * 96);
                for (String line : batch) {
                    sb.append(line).append('\n');
                }
                out.write(sb.toString().getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // 写盘失败不影响内存日志
        }
    }

    /** 当前会话的日志文件；没有外部目录时退内部私有目录。 */
    public static File sessionFile() {        File cached = sessionFile;
        String key = sessionKey() + "-" + STAMP.format(new Date(startedAt));
        if (cached != null && cached.getParentFile() != null && cached.getName().startsWith(key)) {
            return cached;
        }
        File dir = logDir();
        if (dir == null) {
            return null;
        }
        File file = new File(dir, key + ".log");
        sessionFile = file;
        return file;
    }

    /** 日志目录：首选外部私有目录（文件管理器和模块 App 的文件选择器都能进）。 */
    public static File logDir() {
        try {
            Context context = Prefs.appContext();
            if (context == null) {
                return null;
            }
            File base = context.getExternalFilesDir(null);
            if (base == null) {
                base = context.getFilesDir();
            }
            if (base == null) {
                return null;
            }
            File dir = new File(base, "TeleFuckLogs");
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            return dir;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 当前会话文件的可读路径（给 UI 提示用）；没有则返回 null。 */
    public static String sessionFilePath() {
        File file = sessionFile();
        return file == null ? null : file.getAbsolutePath();
    }

    // ------------------------------------------------------------------
    // 导出
    // ------------------------------------------------------------------

    /**
     * 取出自上次上传以来新增的行（供 {@link LogBridge} 跨进程送到模块 App）。
     *
     * <p>只清上传队列，不影响写盘队列 {@code PENDING}，所以同一行既会落盘也会上传。</p>
     */
    public static List<String> drainForUpload() {
        synchronized (LOCK) {
            if (UPLOAD_PENDING.isEmpty()) {
                return java.util.Collections.emptyList();
            }
            List<String> out = new ArrayList<>(UPLOAD_PENDING);
            UPLOAD_PENDING.clear();
            return out;
        }
    }

    public static List<String> snapshot() {
        synchronized (ENTRIES) {
            return new ArrayList<>(ENTRIES);
        }
    }

    public static String exportText() {
        StringBuilder sb = new StringBuilder(64 * 1024);
        sb.append("Tele-Fuck log\n");
        sb.append("module  : ").append(BuildInfo.moduleSummary()).append('\n');
        sb.append("session : ").append(sessionKey()).append('\n');
        sb.append("file    : ").append(sessionFilePath()).append('\n');
        sb.append("started : ").append(readable(startedAt)).append('\n');
        sb.append("export  : ").append(readable(System.currentTimeMillis())).append("\n\n");
        for (String line : snapshot()) {
            sb.append(line).append('\n');
            if (sb.length() > MAX_EXPORT_CHARS) {
                sb.append("…(truncated)\n");
                break;
            }
        }
        return sb.toString();
    }

    /** 导出建议文件名：{@code telefuck-web-a1-20261206-152343.txt}。 */
    public static String suggestedFileName() {
        return "telefuck-" + sessionKey() + "-" + STAMP.format(new Date(startedAt)) + ".txt";
    }

    /** 把日志写到 SAF 返回的 Uri。 */
    public static boolean writeToUri(Context context, Uri uri) {
        if (context == null || uri == null) {
            return false;
        }
        try {
            OutputStream out = context.getContentResolver().openOutputStream(uri, "wt");
            if (out == null) {
                return false;
            }
            try {
                out.write(exportText().getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
            return true;
        } catch (Throwable t) {
            emit(Log.ERROR, TAG, "log write to uri failed", t);
            return false;
        }
    }

    /** 兜底：写到宿主外部私有目录（SAF 不可用时）。 */
    public static File writeToFile() {
        File dir = logDir();
        if (dir == null) {
            return null;
        }
        try {
            File file = new File(dir, suggestedFileName());
            FileOutputStream out = new FileOutputStream(file);
            try {
                out.write(exportText().getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
            return file;
        } catch (Throwable t) {
            emit(Log.ERROR, TAG, "log export failed", t);
            return null;
        }
    }

    static String readable(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(millis));
    }

    private static String level(int priority) {
        switch (priority) {
            case Log.DEBUG:
                return "D";
            case Log.INFO:
                return "I";
            case Log.WARN:
                return "W";
            case Log.ERROR:
                return "E";
            default:
                return "?";
        }
    }

    private static String describe(Throwable t) {
        if (t == null) {
            return "null";
        }
        String message = t.getMessage();
        return message == null ? t.getClass().getSimpleName()
                : t.getClass().getSimpleName() + ": " + message;
    }

    /** 诊断用的极简模块信息（避免依赖 BuildConfig）。 */
    static final class BuildInfo {
        static String moduleSummary() {
            return moduleVersion() + " · Telegram " + Version.hostString()
                    + " · support " + Version.format(Version.MIN_SUPPORTED) + "+";
        }

        static String moduleVersion() {
            // 用模块自己的版本号（宿主的 versionName 是 Telegram 的版本，区分不了模块修订）
            return "v" + Version.MODULE_VERSION;
        }
    }

    /** 目前只有模块 App 会用；留在 core 方便以后扩展。 */
    @SuppressWarnings("unused")
    static void noop(Activity activity) {
    }
}
