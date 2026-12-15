package com.ew.ew.client;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWClientConfig;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 精神力 / 理智两条状态条。
 *
 * <p>纯客户端表现层：只读 {@link ClientStats}，不改任何游戏状态、不发包。
 * 全部位置、尺寸、颜色、开关都在 {@code config/ew-client.toml} 的 {@code [hud]} 段。
 *
 * <p>画法是"一条凹槽 + 一条渐变填充"：凹槽有内阴影，填充上亮下暗、末梢一条白线。
 * 只靠矩形也能做出"嵌进面板里的一条槽"的质感，比一整块纯色条耐看很多。
 */
public final class StatsHudLayer implements GuiLayer {

    public static final Identifier ID = Identifier.parse("ew:stats_hud");
    public static final StatsHudLayer INSTANCE = new StatsHudLayer();

    private static final boolean LOG = Boolean.getBoolean("ew.log.hud");

    /** 调试用假数值：{@code -Dew.hud.demo.mana=38 -Dew.hud.demo.sanity=25}。只影响显示。 */
    private static final double DEMO_MANA = propDouble("ew.hud.demo.mana");
    private static final double DEMO_SANITY = propDouble("ew.hud.demo.sanity");
    private static final double DEMO_COST = propDouble("ew.hud.demo.cost");
    private static final boolean DEMO_LOCKED = Boolean.getBoolean("ew.hud.demo.locked");

    private static double shownMana = -1.0D;
    private static double shownSanity = -1.0D;
    private static long lastNanos;
    private static double phase;
    private static long lastLogNanos;

    /** 本次施法将要消耗的精神力。阶段 1 的施法控制器会往这里写。 */
    public static double pendingCost;

    private StatsHudLayer() {
    }

    private static double propDouble(String key) {
        try {
            return Double.parseDouble(System.getProperty(key, "-1"));
        } catch (NumberFormatException bad) {
            return -1.0D;
        }
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!EWClientConfig.HUD_ENABLED.get()) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.options.hideGui || minecraft.screen != null) {
            shownMana = -1.0D;
            shownSanity = -1.0D;
            return;
        }

        float dt = frameDelta();
        phase += dt;

        double maxMana = ClientStats.maxMana(player);
        double mana = ClientStats.mana(player);
        double maxSanity = ClientStats.maxSanity();
        double sanity = ClientStats.sanity(player);
        double cost = pendingCost;
        boolean locked = ClientStats.locked(player);

        boolean demo = false;
        if (DEMO_MANA >= 0.0D) {
            mana = DEMO_MANA;
            demo = true;
        }
        if (DEMO_SANITY >= 0.0D) {
            sanity = DEMO_SANITY;
            demo = true;
        }
        if (DEMO_COST >= 0.0D) {
            cost = DEMO_COST;
            demo = true;
        }
        if (DEMO_LOCKED) {
            locked = true;
            demo = true;
        }

        if (shownMana < 0.0D) {
            shownMana = mana;
            shownSanity = sanity;
        } else {
            double speed = EWClientConfig.HUD_SMOOTHING.get();
            shownMana = approach(shownMana, mana, dt, speed);
            shownSanity = approach(shownSanity, sanity, dt, speed);
        }

        if (TaleHud.active().mode != 4) {
            TaleHud.draw(graphics, TaleHud.active(), shownMana, shownSanity, -1);
            return;
        }
        int width = EWClientConfig.HUD_BAR_WIDTH.get();
        int height = EWClientConfig.HUD_BAR_HEIGHT.get();
        int gap = EWClientConfig.HUD_BAR_GAP.get();

        Font font = minecraft.font;
        boolean showNumbers = EWClientConfig.HUD_SHOW_NUMBERS.get();
        boolean showLock = EWClientConfig.HUD_SHOW_LOCK.get();
        int leftPad = showLock ? 15 : 6;

        String manaText = Math.round(shownMana) + "/" + Math.round(maxMana);
        String sanityText = shortNumber(shownSanity) + "/" + Math.round(maxSanity);
        int textWidth = showNumbers ? Math.max(font.width(manaText), font.width(sanityText)) : 0;
        int textGap = showNumbers ? 5 : 0;

        int x = anchorX(graphics, width, leftPad, textWidth, textGap);
        int y = anchorY(graphics, height, gap);

        int manaY = y;
        int sanityY = y + height + gap;

        // ---- 面板：投影 + 暗金描边 + 斜面高光，把两条槽包成一块"仪表"
        HudKit.panel(graphics, x, manaY, width + textGap + textWidth, sanityY + height - manaY, leftPad, 6, 6, 6);

        // ---- 精神力
        double manaFrac = maxMana <= 0.0D ? 0.0D : Mth.clamp(shownMana / maxMana, 0.0D, 1.0D);
        int manaRgb = EWClientConfig.HUD_MANA_COLOR.get() & 0xFFFFFF;
        HudKit.bar(graphics, x, manaY, width, height, manaFrac, manaRgb, 1.0F, false);

        // 本次消耗：从"扣完之后"标到"现在"，红段 + 边界白线
        if (cost > 0.0D) {
            drawPendingCost(graphics, x, manaY, width, height, manaFrac, maxMana, shownMana, cost);
        }

        // ---- 理智
        double sanityFrac = Mth.clamp(shownSanity / maxSanity, 0.0D, 1.0D);
        int sanityRgb = EWClientConfig.HUD_SANITY_COLOR.get() & 0xFFFFFF;
        double decayBelow = ClientStats.decayBelow();
        boolean danger = shownSanity <= decayBelow;
        float pulse = 1.0F;
        if (danger) {
            double ramp = Math.max(2.0D, decayBelow * 0.18D);
            float t = (float) Mth.clamp((decayBelow - shownSanity) / ramp, 0.0D, 1.0D);
            sanityRgb = HudKit.mix(sanityRgb, EWClientConfig.HUD_SANITY_DANGER_COLOR.get() & 0xFFFFFF, t);
            if (EWClientConfig.HUD_SANITY_PULSE.get()) {
                pulse = 0.925F + 0.075F * (float) Math.sin(phase * EWClientConfig.HUD_SANITY_PULSE_SPEED.get());
            }
        }
        HudKit.bar(graphics, x, sanityY, width, height, sanityFrac, sanityRgb, pulse, danger);

        // 刻痕：70% 永久锁定线、30% 衰减线（画在槽里，1px 竖线 + 顶部一个亮点）
        if (EWClientConfig.HUD_SHOW_THRESHOLDS.get()) {
            int tick = EWClientConfig.HUD_THRESHOLD_COLOR.get();
            drawTick(graphics, x, sanityY, width, height, ClientStats.lockBelow() / maxSanity, tick);
            drawTick(graphics, x, sanityY, width, height, decayBelow / maxSanity, tick);
        }

        // ---- 锁定标记：一个 5x7 的小锁
        if (showLock && locked) {
            drawLock(graphics, x - 9, sanityY, EWClientConfig.HUD_LOCK_COLOR.get());
        }

        // ---- 数字：右对齐，让两条读数的右边缘对齐
        if (showNumbers) {
            int color = 0xFFE9E4F0;
            graphics.text(font, manaText, x + width + textGap + (textWidth - font.width(manaText)),
                    manaY - 2, color, true);
            graphics.text(font, sanityText, x + width + textGap + (textWidth - font.width(sanityText)),
                    sanityY - 2, color, true);
        }

        int stage=player.getData(com.ew.ew.registry.EWAttachments.MIND_STAGE);
        if (stage>0 || MonsterInputLock.isLocked(player)) {
            String status=MonsterInputLock.isFrozen(player) ? "转化中" :
                    MonsterInputLock.isLocked(player) ? "怪物化 · 已失控" :
                    stage==3 ? (player.level().isDarkOutside() ? "重度错乱 · 夜间双倍衰减" : "重度错乱 · 理智衰减") :
                    stage==2 ? "中度错乱" : "轻度错乱";
            int labelY=sanityY+height+10;
            if (labelY+10>graphics.guiHeight()) labelY=manaY-18;
            graphics.text(font,status,Math.clamp(x,2,Math.max(2,graphics.guiWidth()-font.width(status)-2)),
                    labelY,stage>=3?0xFFFF8599:0xFFE9B4FA,true);
        }
        if (LOG) {
            long now = System.nanoTime();
            if (now - lastLogNanos >= 1_000_000_000L) {
                lastLogNanos = now;
                EWMod.LOGGER.info("[EW] HUD 绘制：mana={}/{} sanity={}/{} locked={} demo={} at ({},{})",
                        fmt(shownMana), fmt(maxMana), fmt(shownSanity), fmt(maxSanity),
                        locked, demo, x, y);
            }
        }
    }

    // ================================================================ 细节

    private static void drawPendingCost(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                        double manaFrac, double maxMana, double mana, double cost) {
        int red = EWClientConfig.HUD_DRAIN_COLOR.get();
        double after = mana - cost;
        if (after >= 0.0D) {
            double afterFrac = maxMana <= 0.0D ? 0.0D : Mth.clamp(after / maxMana, 0.0D, 1.0D);
            int from = x + 1 + (int) Math.round((w - 2) * afterFrac);
            int to = x + 1 + (int) Math.round((w - 2) * manaFrac);
            if (to > from) {
                g.fill(from, y + 1, to, y + h - 1, red);
                g.fill(from, y + 1, from + 1, y + h - 1, 0xFFFFFFFF);
            }
        } else {
            int from = x + 1 + (int) Math.round((w - 2) * manaFrac);
            g.fill(from, y + 1, x + w - 1, y + h - 1, red);
        }
    }

    private static void drawTick(GuiGraphicsExtractor g, int x, int y, int w, int h, double frac, int color) {
        if (frac <= 0.0D || frac >= 1.0D) {
            return;
        }
        int tx = x + 1 + (int) Math.round((w - 2) * frac);
        g.fill(tx, y, tx + 1, y + h, color);
        g.fill(tx, y - 1, tx + 1, y, 0x88FFFFFF);
    }

    /** 5x7 的小锁：上面一个拱，下面一个方身。 */
    private static void drawLock(GuiGraphicsExtractor g, int x, int y, int color) {
        int dark = (color & 0x00FFFFFF) | 0xFF000000;
        g.fill(x + 1, y - 1, x + 4, y, dark);        // 拱顶
        g.fill(x, y, x + 1, y + 3, dark);            // 左柱
        g.fill(x + 4, y, x + 5, y + 3, dark);        // 右柱
        g.fill(x, y + 3, x + 5, y + 7, dark);        // 锁身
        g.fill(x + 2, y + 4, x + 3, y + 6, 0xFF000000); // 锁孔
    }

    // ================================================================ 布局

    private static int anchorX(GuiGraphicsExtractor g, int width, int leftPad, int textWidth, int textGap) {
        int offset = EWClientConfig.HUD_OFFSET_X.get();
        String anchor = EWClientConfig.HUD_ANCHOR.get();
        int total = width + textGap + textWidth;
        int min = leftPad + 4;
        if ("ABOVE_HOTBAR".equals(anchor)) {
            return Math.max(min, g.guiWidth() / 2 - total / 2 + offset);
        }
        if ("BESIDE_HOTBAR".equals(anchor)) {
            return Math.max(min, g.guiWidth() / 2 - 91 - total - 12 + offset);
        }
        return Math.max(min, offset);
    }

    private static int anchorY(GuiGraphicsExtractor g, int height, int gap) {
        int offset = EWClientConfig.HUD_OFFSET_Y.get();
        String anchor = EWClientConfig.HUD_ANCHOR.get();
        int total = height * 2 + gap;
        if ("ABOVE_HOTBAR".equals(anchor)) {
            return g.guiHeight() - 62 - total + offset;
        }
        if ("BESIDE_HOTBAR".equals(anchor)) {
            return g.guiHeight() - 4 - total + offset;
        }
        return Math.max(4, offset);
    }

    // ================================================================ 工具

    private static float frameDelta() {
        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0.0F : (now - lastNanos) / 1.0E9F;
        lastNanos = now;
        return Math.min(dt, 0.25F);
    }

    private static double approach(double shown, double target, float dt, double speed) {
        if (speed <= 0.0D) {
            return target;
        }
        return shown + (target - shown) * Math.min(1.0D, dt * speed);
    }

    private static String fmt(double value) {
        return String.format("%.1f", value);
    }

    private static String shortNumber(double value) {
        double rounded = Math.round(value);
        if (Math.abs(value - rounded) < 0.05D) {
            return Long.toString(Math.round(rounded));
        }
        return String.format("%.1f", value);
    }
}
