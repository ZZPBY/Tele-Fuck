package com.tele.fuck;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;

/**
 * 模块 App 侧的日志接收器。
 *
 * <p>宿主进程（Telegram）里的钩子没法直接写 {@code com.tele.fuck} 的私有目录，
 * 所以用这个 {@code ContentProvider} 做通道：{@code core.LogBridge} 每 1.5 秒
 * {@code insert} 一批新行，这里追加到 {@code getFilesDir()/logs/<key>.log}。</p>
 *
 * <p>{@code key} 由宿主侧给出（{@code Logs.sessionKey()}，固定为
 * {@code Tele-Fuck-log}），所以所有客户端/账号的日志都会落到同一个
 * {@code files/logs/Tele-Fuck-log.log}；升级后第一次写入会把最近一份旧日志迁移过来。</p>
 *
 * <p>导出用的 {@link LogActivity} 直接读目录，不依赖本 Provider 的 {@code query}；
 * 这里保留 {@code query} 只是方便以后从外部（adb、别的工具）查看。</p>
 */
public final class LogProvider extends ContentProvider {

    public static final String AUTHORITY = "com.tele.fuck.logs";

    /** 一次写入的行。 */
    public static final String COLUMN_KEY = "key";
    public static final String COLUMN_LINES = "lines";

    /** query 返回的列。 */
    public static final String COLUMN_SIZE = "size";
    public static final String COLUMN_PATH = "path";
    public static final String COLUMN_MTIME = "mtime";

    private static final String TAG = "Tele-Fuck";
    private static final String LOG_DIR = "logs";
    /** 宿主识别不到客户端 / 账号时的默认日志名。 */
    private static final String DEFAULT_KEY = "Tele-Fuck-log";
    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        if (values == null) {
            return null;
        }
        String key = values.getAsString(COLUMN_KEY);
        String lines = values.getAsString(COLUMN_LINES);
        if (!write(getContext(), key, lines)) {
            return null;
        }
        return Uri.withAppendedPath(uri, sanitize(key));
    }

    /**
     * 追加一批日志到 {@code files/logs/<key>.log}。
     *
     * <p>ContentProvider 与 {@link LogReceiver} 共用这段落盘逻辑：前者是 Android 10 及更早
     * 版本的通道，后者是 Android 11+ 包可见性挡住 provider 后的显式广播通道。</p>
     *
     * @return 写入成功返回 true；Context / 目录不可用时返回 false（调用方决定是否重试）
     */
    static boolean write(Context context, String key, String lines) {
        if (context == null) {
            return false;
        }
        if (key == null || key.isEmpty()) {
            key = DEFAULT_KEY;
        }
        if (lines == null) {
            lines = "";
        }
        try {
            File dir = logsDir(context);
            if (dir == null) {
                return false;
            }
            File file = new File(dir, sanitize(key) + ".log");
            migrateLegacy(dir, file);
            rotateIfNeeded(file);
            FileOutputStream out = new FileOutputStream(file, true);
            try {
                out.write(lines.getBytes("UTF-8"));
                if (!lines.isEmpty() && !lines.endsWith("\n")) {
                    out.write('\n');
                }
                out.flush();
            } finally {
                out.close();
            }
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "log append failed: " + t);
            return false;
        }
    }

    /**
     * 列出日志文件：{@code key / size / path / mtime}。
     * {@code uri} 的最后一段如果指定了 key，就只返回该文件。
     */
    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(
                new String[]{COLUMN_KEY, COLUMN_SIZE, COLUMN_PATH, COLUMN_MTIME}, 8);
        Context context = getContext();
        if (context == null) {
            return cursor;
        }
        File dir = logsDir(context);
        if (dir == null) {
            return cursor;
        }
        String wanted = uri != null && uri.getLastPathSegment() != null
                && !"logs".equals(uri.getLastPathSegment()) ? uri.getLastPathSegment() : null;
        File[] files = dir.listFiles();
        if (files == null) {
            return cursor;
        }
        for (File file : files) {
            if (file == null || !file.isFile()) {
                continue;
            }
            String name = file.getName();
            if (!name.endsWith(".log")) {
                continue;
            }
            String key = name.substring(0, name.length() - 4);
            if (wanted != null && !wanted.equals(key)) {
                continue;
            }
            cursor.addRow(new Object[]{key, file.length(), file.getAbsolutePath(), file.lastModified()});
        }
        return cursor;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        Context context = getContext();
        if (context == null || uri == null) {
            return 0;
        }
        File dir = logsDir(context);
        String key = uri.getLastPathSegment();
        if (dir == null || key == null || "logs".equals(key)) {
            return 0;
        }
        File file = new File(dir, sanitize(key) + ".log");
        //noinspection ResultOfMethodCallIgnored
        return file.delete() ? 1 : 0;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    /** 文件超过 2MB 就把当前文件挪成 {@code <name>.roll.log}，后续继续写新文件。 */
    private static void rotateIfNeeded(File file) {
        try {
            if (!file.exists() || file.length() <= MAX_FILE_BYTES) {
                return;
            }
            String name = file.getName();
            String base = name.endsWith(".log") ? name.substring(0, name.length() - 4) : name;
            File rolled = new File(file.getParentFile(), base + ".roll.log");
            if (rolled.exists()) {
                // 已经滚过一次就继续往当前文件追加，避免无限堆文件
                return;
            }
            //noinspection ResultOfMethodCallIgnored
            file.renameTo(rolled);
        } catch (Throwable ignored) {
            // 滚动失败就继续追加，不影响日志
        }
    }

    /**
     * 旧版本日志名可能是 {@code unknown-a-1.log} / {@code web-a0.log} 等；第一次写入
     * {@code Tele-Fuck-log.log} 时，把最新的一份旧日志改名过来，避免升级后旧日志“消失”。
     */
    private static void migrateLegacy(File dir, File target) {
        if (!(DEFAULT_KEY + ".log").equals(target.getName()) || target.exists()) {
            return;
        }
        File[] files = dir.listFiles((d, name) -> name.endsWith(".log")
                && !name.endsWith(".roll.log"));
        if (files == null || files.length == 0) {
            return;
        }
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (File legacy : files) {
            if (!legacy.getName().equals(target.getName()) && legacy.renameTo(target)) {
                return;
            }
        }
    }

    /** {@code web-a1} 这类 key 映射成安全文件名；空 key 用默认名。 */
    static String sanitize(String key) {
        if (key == null || key.isEmpty()) {
            return DEFAULT_KEY;
        }
        StringBuilder sb = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            sb.append(ok ? c : '_');
        }
        return sb.toString();
    }

    /** {@code getFilesDir()/logs}，不存在就建。 */
    static File logsDir(Context context) {
        try {
            File dir = new File(context.getFilesDir(), LOG_DIR);
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            return dir;
        } catch (Throwable t) {
            Log.w(TAG, "log dir unavailable: " + t);
            return null;
        }
    }
}
