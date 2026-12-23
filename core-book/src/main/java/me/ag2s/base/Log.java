package me.ag2s.base;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Log {
    private static final Logger LOGGER = LoggerFactory.getLogger("core-book");

    private Log() {}

    public static int d(String tag, String msg) {
        LOGGER.debug("[{}] {}", tag, msg);
        return 0;
    }

    public static int d(String tag, String msg, Throwable tr) {
        LOGGER.debug("[{}] {}", tag, msg, tr);
        return 0;
    }

    public static int i(String tag, String msg) {
        LOGGER.info("[{}] {}", tag, msg);
        return 0;
    }

    public static int w(String tag, String msg) {
        LOGGER.warn("[{}] {}", tag, msg);
        return 0;
    }

    public static int w(String tag, String msg, Throwable tr) {
        LOGGER.warn("[{}] {}", tag, msg, tr);
        return 0;
    }

    public static int e(String tag, String msg) {
        LOGGER.error("[{}] {}", tag, msg);
        return 0;
    }

    public static int e(String tag, String msg, Throwable tr) {
        LOGGER.error("[{}] {}", tag, msg, tr);
        return 0;
    }

    public static int v(String tag, String msg) {
        LOGGER.trace("[{}] {}", tag, msg);
        return 0;
    }
}
