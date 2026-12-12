package com.tele.fuck.core;

/**
 * 一个可开关的功能。
 *
 * <p>每个功能一个实例、一个偏好键（{@link #id}），在 Telegram 设置里显示为一行开关。
 * {@link #install(Hooks)} 只负责**安装** Hook，不判断开关；是否生效由 Hook 内部
 * 调 {@code hooks.on(id)} 实时判断，这样用户改开关立刻生效。</p>
 *
 * <p>安装失败（锚点缺失、版本不符）只影响自己：框架逐条 try/catch 并记日志。</p>
 */
public abstract class Feature {

    /** 分组键，决定在设置界面里出现在哪个小标题下。 */
    public static final int GROUP_UNLOCK = 0;
    public static final int GROUP_MESSAGE = 1;
    public static final int GROUP_TIME = 2;
    public static final int GROUP_UI = 3;
    public static final int GROUP_INPUT = 4;
    public static final int GROUP_ADVANCED = 5;

    /** 偏好键，同时用作 Hook id 前缀。 */
    public final String id;
    /** 设置界面里的标题（中文）。 */
    public final String title;
    /** 设置界面里的说明，可为 null。 */
    public final String summary;
    /** 默认是否开启。 */
    public final boolean defaultOn;
    /** 所属分组。 */
    public final int group;
    /** 需要的最低宿主版本（见 {@link Version}）；0 表示与模块支持范围一致。 */
    public final int minVersion;
    /**
     * 是否在设置面板里隐藏：隐藏的功能仍然会被安装、也有偏好键与默认值，
     * 只是不占一行给用户开关（用于「默认开启、不需要用户操心」的能力）。
     */
    public final boolean hidden;

    protected Feature(String id, String title, String summary, boolean defaultOn, int group, int minVersion,
                      boolean hidden) {
        this.id = id;
        this.title = title;
        this.summary = summary;
        this.defaultOn = defaultOn;
        this.group = group;
        this.minVersion = minVersion;
        this.hidden = hidden;
    }

    protected Feature(String id, String title, String summary, boolean defaultOn, int group, int minVersion) {
        this(id, title, summary, defaultOn, group, minVersion, false);
    }

    protected Feature(String id, String title, String summary, boolean defaultOn, int group) {
        this(id, title, summary, defaultOn, group, 0, false);
    }

    /**
     * 安装 Hook。返回安装成功的锚点数量。
     * 任一锚点缺失可直接抛异常，由框架记录后跳过本功能。
     */
    public abstract int install(Hooks hooks) throws Throwable;

    /**
     * 用户在设置面板里改了本功能的开关后的额外刷新（可选）。
     *
     * <p>绝大多数功能不需要：它们的 Hook 内部实时读开关，下一次调用自然生效。
     * 只有「宿主把结果缓存在界面里」的功能才需要重发一次宿主通知（例如底栏组成），
     * 在 {@link #install(Hooks)} 里装好的 Hook 之外再做一次即时刷新。</p>
     *
     * <p>运行在宿主进程的 UI 线程；实现要快、失败要吞掉。</p>
     */
    public void onToggle() {
        // 默认无操作
    }

    /** 宿主版本是否满足本功能的要求。 */
    public final boolean versionOk() {
        if (minVersion <= 0) {
            return true;
        }
        int host = Version.host();
        return host == 0 || host >= minVersion;
    }

    @Override
    public String toString() {
        return id + "(" + title + ")";
    }
}
