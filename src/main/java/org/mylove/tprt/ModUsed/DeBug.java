package org.mylove.tprt.ModUsed;

import com.mojang.logging.LogUtils;

/// 调试输出辅助类。原先直接 System.out.println，改为走 mod 日志（debug 级别）。
public class DeBug {
    // 注意：内部类也叫 Logger，此处必须使用全限定名，否则会解析到内部类
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();

    public static class Logger {
        public static void log(String message) {
            DeBug.LOGGER.debug(message);
        }
    }
}
