package org.telegram.messenger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 记录「哪些宿主类被初始化过」的探针。
 *
 * <p>用于回归测试：模块在 {@code onPackageLoaded} 安装阶段绝对不允许触发宿主类的
 * 静态初始化（Application 还没建好，初始化失败会把类永久标记为错误，导致宿主闪退）。
 * 下面的假宿主类在自己的静态块里登记一次，测试断言安装结束后列表为空。</p>
 */
public final class ClassInitProbe {

    public static final List<String> INITIALIZED =
            Collections.synchronizedList(new ArrayList<String>());

    private ClassInitProbe() {
    }

    public static void hit(String name) {
        INITIALIZED.add(name);
    }
}
