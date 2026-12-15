package com.ew.ew.client.overview;

/**
 * 团队 Tab / 个人 Peek 的纯滚轮仲裁：蓄力优先、单页不拦、开关关闭不动作。
 * 返回 0 表示不消费滚轮；-1 为上一页，+1 为下一页。
 */
public final class OverviewWheel {
    private OverviewWheel() {
    }

    public static int pageDelta(boolean charging, boolean wheelPageEnabled,
                                int pageCount, double scrollDeltaY) {
        if (charging || !wheelPageEnabled || pageCount <= 1 || scrollDeltaY == 0.0D) {
            return 0;
        }
        return scrollDeltaY > 0.0D ? -1 : 1;
    }

    public static boolean shouldConsume(boolean charging, boolean wheelPageEnabled,
                                        int pageCount, double scrollDeltaY) {
        return pageDelta(charging, wheelPageEnabled, pageCount, scrollDeltaY) != 0;
    }
}
