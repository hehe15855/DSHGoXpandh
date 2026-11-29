package io.github.hehe15855.dshxpandh;

import android.content.Context;

import java.util.Collections;
import java.util.List;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 模块激活状态的权威来源：libxposed service。
 *
 * <p>现代框架（LSPosed 等）会把 {@link XposedService} 绑到模块 App 的进程，靠它就能读到
 * 「框架在不在」「作用域有哪些」「正在跑的 hook 目标」——不需要 root，也不需要去读
 * LSPosed 的配置库（那条路要 su + 拷 SQLite + 处理 WAL，故障面大得多）。
 *
 * <p>service 没绑上时返回 null，调用方应回退到旧判据，而不是直接判成「未激活」。
 */
final class XposedStatus {

    private static volatile XposedService service;
    private static volatile boolean registered;

    private XposedStatus() {}

    /** 幂等；在模块自己的进程里调用即可，框架没装也不会抛。 */
    static void init(Context ctx) {
        if (registered) return;
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override public void onServiceBind(XposedService s) {
                    service = s;
                }
                @Override public void onServiceDied(XposedService s) {
                    service = null;
                }
            });
            registered = true;
        } catch (Throwable ignored) {
            // 框架不支持 service（老版本）时保持 registered=false，下次进页面再试
        }
    }

    /** 框架已把 service 绑上来，就等于它认这个模块。 */
    static boolean isActive() {
        return service != null;
    }

    static String frameworkName() {
        XposedService s = service;
        if (s == null) return null;
        try { return s.getFrameworkName(); } catch (Throwable t) { return null; }
    }

    static String frameworkVersion() {
        XposedService s = service;
        if (s == null) return null;
        try { return s.getFrameworkVersion(); } catch (Throwable t) { return null; }
    }

    /** 作用域由框架直接给出，不需要 root 读库。 */
    static List<String> scope() {
        XposedService s = service;
        if (s == null) return Collections.emptyList();
        try {
            List<String> list = s.getScope();
            return list == null ? Collections.<String>emptyList() : list;
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }
}
