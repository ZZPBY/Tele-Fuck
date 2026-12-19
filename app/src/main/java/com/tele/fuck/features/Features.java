package com.tele.fuck.features;

import com.tele.fuck.core.Feature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 功能注册表。
 *
 * <p>按分组聚合 5 个 {@code GroupXxx}：每个分组一个文件、各自维护自己的功能数组，
 * 这样新功能可以并行开发、互不冲突。设置界面与 Hook 安装都从这里取。</p>
 */
public final class Features {

    private static volatile List<Feature> all;
    private static volatile Map<String, Boolean> defaults;

    private Features() {
    }

    public static List<Feature> all() {
        List<Feature> local = all;
        if (local != null) {
            return local;
        }
        synchronized (Features.class) {
            if (all == null) {
                List<Feature> list = new ArrayList<>();
                Collections.addAll(list, GroupUnlock.create());
                Collections.addAll(list, GroupMessage.create());
                Collections.addAll(list, GroupTime.create());
                Collections.addAll(list, GroupUi.create());
                Collections.addAll(list, GroupInput.create());
                all = Collections.unmodifiableList(list);
            }
            return all;
        }
    }

    public static List<Feature> ofGroup(int group) {
        List<Feature> result = new ArrayList<>();
        for (Feature feature : all()) {
            if (feature.group == group && !feature.hidden) {
                result.add(feature);
            }
        }
        return result;
    }

    /** 设置面板里会显示的功能（不含 hidden）。 */
    public static List<Feature> visible() {
        List<Feature> result = new ArrayList<>();
        for (Feature feature : all()) {
            if (!feature.hidden) {
                result.add(feature);
            }
        }
        return result;
    }

    /**
     * 实际生效的默认值。
     *
     * <p>按需求：**所有可见功能默认关闭**；三个隐藏功能（登录页二维码、扫码支持选本地图片、
     * 强制拦截 Telegram 自动上传日志）保持 {@code defaultOn = true}。前两项在设置面板里
     * 不显示开关，但 Hook 仍按偏好开关执行；最后一项是强制能力，Hook 不读取偏好。
     * 用户自己在开关面板里改过的值仍然优先（{@code Prefs} 里存了值就不会再看默认值）。</p>
     */
    public static boolean defaultOn(Feature feature) {
        if (feature == null) {
            return false;
        }
        return feature.hidden && feature.defaultOn;
    }

    /** id → 默认值，供 Hooks 在 Hook 内部实时判断开关。 */
    public static Map<String, Boolean> defaults() {
        Map<String, Boolean> local = defaults;
        if (local != null) {
            return local;
        }
        synchronized (Features.class) {
            if (defaults == null) {
                Map<String, Boolean> map = new HashMap<>();
                for (Feature feature : all()) {
                    map.put(feature.id, defaultOn(feature));
                }
                defaults = Collections.unmodifiableMap(map);
            }
            return defaults;
        }
    }
}
