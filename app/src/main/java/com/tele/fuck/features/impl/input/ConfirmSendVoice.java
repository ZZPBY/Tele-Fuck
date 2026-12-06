package com.tele.fuck.features.impl.input;

import com.tele.fuck.core.Feature;
import com.tele.fuck.core.Hooks;

import java.lang.reflect.Method;

/**
 * 发送语音 / 录像前确认。
 *
 * <p>两条锚点（Telegram 13.4.4）：</p>
 * <ol>
 *   <li><b>语音</b>：before 钩 {@code MediaController#stopRecording(int, boolean, int, boolean, long)}
 *       （{@code MediaController.java:5512}，public）。只有 {@code send == 1} 才真的发送
 *       （{@code stopRecordingInternal} 里 {@code if (send == 1)} 才构造 SendMessageParams，{@code :5469}）；
 *       {@code 0}=丢弃、{@code 3}=定时模式先留住文件等时间选择器（之后会再用 1 调一次）。
 *       取消 = 返回 null 拦下本次 stop，弹窗；OK 用原参数重放，Cancel 把 {@code args[0]=0} 再重放（丢弃录音），
 *       与参考实现 {@code C1190} 一致。</li>
 *   <li><b>录像</b>：参考实现钩的 {@code ChatActivity$ChatActivityEnterViewDelegate#needStartRecordVideo}
 *       在 13.4.4 已搬到 {@code ChatActivityEnterView$ChatActivityEnterViewDelegate} 且是抽象方法，
 *       装不上。改用具体实现 {@code InstantCameraView2#send(int, boolean, int, int, int, long, long)}
 *       （{@code InstantCameraView2.java:497}）：只在 {@code state == 1 || state == 4}（发送）时弹窗，
 *       {@code state == 3} 是暂停预览，必须放行。取消 = 返回 null 并调
 *       {@code InstantCameraView2#cancel(false)}（{@code :559}）把已录片段丢掉，避免相机卡在暂停态。</li>
 * </ol>
 *
 * <p>两条锚点各自 try/catch：录像接口变了不影响语音确认。</p>
 */
public final class ConfirmSendVoice extends Feature {

    private static final String ID = "confirmBeforeSendingVoiceOrVideo";
    private static final String MEDIA_CONTROLLER = "org.telegram.messenger.MediaController";
    private static final String CAMERA = "org.telegram.ui.Components.InstantCameraView2";

    public ConfirmSendVoice() {
        super(ID, "发送语音/录像前确认",
                "松开录音、发送圆视频之前先弹窗确认；取消会丢弃已录的片段",
                false, GROUP_INPUT);
    }

    @Override
    public int install(final Hooks hooks) {
        int count = 0;

        // 1) 语音：MediaController#stopRecording
        try {
            final Method method = hooks.anyMethod(MEDIA_CONTROLLER, "stopRecording", 5);
            hooks.hook(method, "tf." + ID + ".voice", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                if (Confirm.toInt(chain.getArg(0)) != 1) {
                    // 0=丢弃、2=预览、3=定时模式先留住文件：都不是「发送」
                    return chain.proceed();
                }
                final Object self = chain.getThisObject();
                final Object[] args = chain.getArgs().toArray();
                boolean shown = Confirm.ask(hooks, self, "发送语音", "确定要发送这条语音消息吗？\n取消将丢弃录音。",
                        "发送", "取消",
                        () -> Confirm.replay(hooks, method, self, args),
                        () -> {
                            Object[] discard = args.clone();
                            discard[0] = 0;
                            Confirm.replay(hooks, method, self, discard);
                        });
                return shown ? null : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失：本功能在宿主上不生效，模块照常工作
        }

        // 2) 录像：InstantCameraView2#send
        try {
            final Method method = hooks.anyMethod(CAMERA, "send", 7);
            hooks.hook(method, "tf." + ID + ".video", chain -> {
                if (!hooks.on(ID)) {
                    return chain.proceed();
                }
                int state = Confirm.toInt(chain.getArg(0));
                if (state != 1 && state != 4) {
                    // state 3 是暂停预览，不能拦
                    return chain.proceed();
                }
                final Object self = chain.getThisObject();
                final Object[] args = chain.getArgs().toArray();
                boolean shown = Confirm.ask(hooks, self, "发送录像", "确定要发送这段录像吗？\n取消将丢弃录像。",
                        "发送", "取消",
                        () -> Confirm.replay(hooks, method, self, args),
                        () -> hooks.call(self, "cancel", false));
                return shown ? null : chain.proceed();
            });
            count++;
        } catch (Throwable ignored) {
            // 锚点缺失
        }

        return count;
    }
}
