package com.ew.ew.client;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.registry.EWAttachments;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.gui.GuiLayer;

/**
 * 怪物态压暗层：盖在 HUD 之上的一层半透明暗色，带淡入淡出与轻微呼吸。
 *
 * <p>纯客户端表现：只读同步过来的 {@code monster} 附件，不修改任何游戏状态。
 * 所有参数都在 {@code config/ew-client.toml} 里。
 */
public final class MonsterOverlayLayer implements GuiLayer {

    public static final Identifier ID = Identifier.parse("ew:monster_overlay");
    public static final MonsterOverlayLayer INSTANCE = new MonsterOverlayLayer();

    /** 调试开关：启动参数加 -Dew.overlay.preview=true 即可无条件下持续显示，用来调参。 */
    private static final boolean FORCED_PREVIEW = Boolean.getBoolean("ew.overlay.preview");

    /** 当前不透明度系数 0 ~ 1，用于帧间平滑。 */
    private static float current;
    private static long lastNanos;
    private static long lastLogNanos;
    private static double phase;

    private MonsterOverlayLayer() {
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!EWClientConfig.OVERLAY_ENABLED.get()) {
            current = 0.0F;
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.options.hideGui) {
            current = 0.0F;
            return;
        }

        float dt = frameDelta();
        boolean preview = player.getData(EWAttachments.OVERLAY_PREVIEW);
        boolean monster = player.getData(EWAttachments.MONSTER);
        boolean pending = player.getData(EWAttachments.MONSTER_PENDING);
        boolean active = monster || pending || preview || FORCED_PREVIEW;

        int stage=player.getData(EWAttachments.MIND_STAGE);
        if (!active && stage>0) {
            int w=graphics.guiWidth(),h=graphics.guiHeight();
            boolean night=player.level().isDarkOutside();
            if (night) graphics.fill(0,0,w,h,0x160D071C);
            double pulse=Math.sin(player.tickCount*0.08);
            int strength=(int)((stage==3?145:stage==2?80:28)*(0.90+0.10*pulse));
            HudChrome.vignette(graphics,w,h,stage==3?0x490F29:0x271342,strength);
            if (stage>=2) {
                int extent=(int)(Math.min(w,h)*(stage==3?0.16:0.065)*(1+0.08*pulse));
                for(int i=0;i<extent;i+=3) {
                    int a=(int)((stage==3?105:48)*Math.pow(1-i/(double)extent,2));
                    int c=(a<<24)|0x160C23;
                    graphics.fill(i,0,i+3,h,c);
                    graphics.fill(w-i-3,0,w-i,h,c);
                    graphics.fill(i,i,w-i,i+3,c);
                    graphics.fill(i,h-i-3,w-i,h-i,c);
                }
            }
        }

        int fadeTicks = EWClientConfig.OVERLAY_FADE_TICKS.get();
        if (fadeTicks <= 0) {
            current = active ? 1.0F : 0.0F;
        } else {
            // 20 tick = 1 秒；走完整个淡入需要 fadeTicks / 20 秒
            float step = dt * 20.0F / (float) fadeTicks;
            current = active
                    ? Math.min(1.0F, current + step)
                    : Math.max(0.0F, current - step);
        }

        if (current <= 0.001F) {
            return;
        }

        phase += dt;
        double amplitude = EWClientConfig.OVERLAY_PULSE_AMPLITUDE.get();
        double speed = EWClientConfig.OVERLAY_PULSE_SPEED.get();
        float pulse = EWClientConfig.OVERLAY_PULSE.get()
                ? (float) ((1.0D - amplitude) + amplitude * Math.sin(phase * speed))
                : 1.0F;

        int alpha = Math.round(EWClientConfig.OVERLAY_MAX_ALPHA.get() * current * pulse);
        if (alpha <= 0) {
            return;
        }
        int rgb = EWClientConfig.OVERLAY_COLOR_RGB.get() & 0xFFFFFF;
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();

        // 底色只压一半，另一半用边角更浓的"暗角"补 —— 平铺一层死板的半透明色会显得很廉价，
        // 而视野边缘更黑能让人下意识往中间看，压迫感强得多。
        graphics.fill(0, 0, w, h, (Math.round(alpha * 0.55F) << 24) | rgb);

        // 暗角优先用一张 64x64 的渐变图；贴图缺失时退回逐圈矩形（旧画法）。
        if (!HudChrome.vignette(graphics, w, h, rgb, Math.round(alpha * 0.55F))) {
            int rings = 8;
            int band = Math.max(6, Math.min(w, h) / 34);
            for (int i = 0; i < rings; i++) {
                int inset = i * band;
                int right = w - inset;
                int bottom = h - inset;
                if (right <= inset || bottom <= inset) {
                    break;
                }
                int a = Math.round(alpha * 0.5F * (1.0F - (float) i / rings));
                if (a <= 0) {
                    continue;
                }
                int color = (a << 24) | rgb;
                graphics.fill(inset, inset, right, inset + band, color);
                graphics.fill(inset, bottom - band, right, bottom, color);
                graphics.fill(inset, inset + band, inset + band, bottom - band, color);
                graphics.fill(right - band, inset + band, right, bottom - band, color);
            }
        }

        if (EWClientConfig.LOG_RENDER.get() || Boolean.getBoolean("ew.log.overlay")) {
            long now = System.nanoTime();
            if (now - lastLogNanos >= 1_000_000_000L) {
                lastLogNanos = now;
                EWMod.LOGGER.info("[EW] 压暗层绘制中：alpha={} preview={} monster={} size={}x{}",
                        alpha, preview, monster, graphics.guiWidth(), graphics.guiHeight());
            }
        }
    }

    /** 用真实时间算帧间隔，避免依赖 DeltaTracker 的单位。 */
    private static float frameDelta() {
        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0.0F : (now - lastNanos) / 1.0E9F;
        lastNanos = now;
        return Math.min(dt, 0.25F); // 卡顿或切窗口时不要一次跳完
    }
}
