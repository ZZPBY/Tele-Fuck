package com.tele.fuck.core;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/**
 * 「导出日志」：先让用户选保存位置（文件名已自动填好，.txt），再写入。
 *
 * <p>用 {@link Intent#ACTION_CREATE_DOCUMENT}：系统文件选择器会让用户挑目录，
 * 文件名由 {@link Logs#suggestedFileName()} 预填（例如
 * {@code telefuck-web-a1-20261206-152343.txt}）。写文件需要拿到返回的 Uri，
 * 而模块是在宿主的 Activity 里弹的 UI，拿不到 Activity 的 onActivityResult 回调，
 * 所以在 {@code Activity#onActivityResult} 上挂一个钩子按 requestCode 拦截。</p>
 *
 * <p>SAF 不可用时退化为「写到宿主外部私有目录 + 系统分享面板」。</p>
 */
public final class LogExport {

    /** 我们自己占用的 requestCode，避开宿主的取值。 */
    private static final int REQUEST_CODE = 0x5F0C1001;

    private static volatile boolean installed;

    private LogExport() {
    }

    /** 安装 onActivityResult 钩子（幂等，失败不影响其它功能）。 */
    public static void install(Hooks hooks) {
        if (installed) {
            return;
        }
        if (hooks == null) {
            return;
        }
        try {
            hooks.hook(hooks.method("android.app.Activity", "onActivityResult",
                            int.class, int.class, Intent.class),
                    "tf.logs.exportResult", chain -> {
                        Object result = chain.proceed();
                        try {
                            handleResult(chain.getThisObject(), chain.getArg(0), chain.getArg(1), chain.getArg(2));
                        } catch (Throwable t) {
                            Logs.e("Tele-Fuck", "log export result failed", t);
                        }
                        return result;
                    });
            installed = true;
            Logs.d("Tele-Fuck", "log export hook installed");
        } catch (Throwable t) {
            Logs.w("Tele-Fuck", "log export hook unavailable: " + t);
        }
    }

    private static void handleResult(Object activity, Object requestCode, Object resultCode, Object data) {
        if (!(activity instanceof Context)) {
            return;
        }
        if (!(requestCode instanceof Integer) || ((Integer) requestCode) != REQUEST_CODE) {
            return;
        }
        Context context = (Context) activity;
        if (!(resultCode instanceof Integer) || ((Integer) resultCode) != Activity.RESULT_OK) {
            return; // 用户取消：什么都不做
        }
        Object uri = data == null ? null : callGetData(data);
        if (uri instanceof android.net.Uri) {
            boolean ok = Logs.writeToUri(context, (android.net.Uri) uri);
            toast(context, ok ? "日志已导出" : "日志写入失败");
        } else {
            toast(context, "没有拿到保存位置");
        }
    }

    private static Object callGetData(Object data) {
        try {
            return data.getClass().getMethod("getData").invoke(data);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 让用户选目录/文件名并导出；不可用时退化为本地文件 + 分享。 */
    public static void start(Activity activity) {
        if (activity == null) {
            return;
        }
        // 先把内存里的日志刷到会话文件，导出内容才完整
        try {
            Logs.flush();
        } catch (Throwable ignored) {
            // 刷盘失败不影响导出
        }
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TITLE, Logs.suggestedFileName());
            activity.startActivityForResult(intent, REQUEST_CODE);
            return;
        } catch (Throwable t) {
            Logs.w("Tele-Fuck", "SAF export unavailable, falling back: " + t);
        }
        fallback(activity);
    }

    /** SAF 打不开时：写私有目录 + 分享文本。 */
    private static void fallback(Activity activity) {
        java.io.File file = Logs.writeToFile();
        String hint = file != null ? "已写入：\n" + file.getAbsolutePath() : "导出失败";
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Tele-Fuck log");
            send.putExtra(Intent.EXTRA_TEXT, Logs.exportText());
            Intent chooser = Intent.createChooser(send, "导出 Tele-Fuck 日志");
            if (!activity.isFinishing()) {
                activity.startActivity(chooser);
            }
        } catch (Throwable t) {
            Logs.e("Tele-Fuck", "log share failed", t);
        }
        toast(activity, hint);
    }

    private static void toast(Context context, String text) {
        try {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
            // Toast 失败不影响导出
        }
    }
}
