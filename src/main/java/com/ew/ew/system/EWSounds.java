package com.ew.ew.system;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Bundled mono cues and vanilla alternatives for worlds with custom sounds disabled. */
public final class EWSounds {

    /**
     * 一个音效条目。
     *
     * @param id       资源路径（不含命名空间），对应 assets/ew/sounds/&lt;id&gt;.ogg
     * @param fallback 素材缺失时播放的原版音效
     * @param volume   音量
     * @param pitch    音高
     * @param desc     给做素材的人看的要求
     */
    public record Entry(String id, SoundEvent fallback, float volume, float pitch, String desc) {

        /** 自定义音效事件。不需要注册表，{@code createVariableRangeEvent} 就够。 */
        public SoundEvent custom() {
            return SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("ew", id));
        }
    }

    // ---------------------------------------------------------------- 清单
    // 这里的顺序 = docs/音效需求清单.md 里的顺序，改一处要一起改。

    public static final Entry DRAW = new Entry(
            "rune/draw", SoundEvents.BOOK_PAGE_TURN, 0.55F, 1.25F,
            "0.35s，干脆、克制。铅笔刮沙 / 金属细丝拉紧。白档起手。");

    public static final Entry DRAW_CHIME = new Entry(
            "rune/draw_chime", SoundEvents.AMETHYST_BLOCK_CHIME, 0.60F, 1.35F,
            "0.6s，清澈、上升。玻璃杯轻敲 / 水晶音叉。蓝档第二拍。");

    public static final Entry FROZEN = new Entry(
            "rune/frozen", SoundEvents.UI_BUTTON_CLICK.value(), 0.70F, 0.7F,
            "0.2s，突然的尽头。琴弦被切断 / 磁带停转。打断专用，全场唯一『轻』的失败音。");

    public static final Entry LOOP_LOW = new Entry(
            "rune/loop_low", SoundEvents.CONDUIT_AMBIENT, 0.35F, 0.8F,
            "3s 循环，不安、持续。潜艇舱内低频 / 大地心跳。紫档起常驻。");

    public static final Entry LOOP_ORGAN = new Entry(
            "rune/loop_organ", SoundEvents.CONDUIT_AMBIENT, 0.40F, 0.6F,
            "30s 循环，分 5 层可单独混音。庄严、逐渐失控。管风琴 + 不协和持续低音。金档。");

    public static final Entry IMPACT_LOW = new Entry(
            "rune/impact_low", SoundEvents.LIGHTNING_BOLT_IMPACT, 0.65F, 0.8F,
            "1.2s，沉闷、有回响。远处雷声 / 大鼓闷击。紫、橙档每拍。");

    public static final Entry IMPACT_BELL = new Entry(
            "rune/impact_bell", SoundEvents.BELL_BLOCK, 0.70F, 0.9F,
            "2.5s，神圣、沉重。教堂大钟带金属泛音。金档每拍。");

    public static final Entry IMPACT_VOID = new Entry(
            "rune/impact_void", SoundEvents.WARDEN_SONIC_BOOM, 0.60F, 0.55F,
            "3s，空洞、不自然。反向雷声 / 真空里一声闷响。黑档每拍。");

    public static final Entry RITUAL_DESCENT = new Entry(
            "rune/ritual_descent", SoundEvents.ENDER_DRAGON_GROWL, 0.55F, 0.5F,
            "3s + 2s 混响尾。沉重、降临。巨大闸门落下。黑档 3s 事件①。");

    public static final Entry RITUAL_CALLING = new Entry(
            "rune/ritual_calling", SoundEvents.AMBIENT_CAVE.value(), 0.60F, 0.55F,
            "4s，人声、被呼唤。反向合唱 / 听不清的耳语。黑档 10s 事件②。");

    public static final Entry RITUAL_INHALE = new Entry(
            "rune/ritual_inhale", SoundEvents.AMBIENT_CAVE.value(), 0.55F, 0.75F,
            "6s，紧张的吸气。录制真实呼出后倒放。黑档 20s 事件③。");

    public static final Entry RITUAL_EXHALE = new Entry(
            "rune/ritual_exhale", SoundEvents.BREEZE_IDLE_GROUND, 0.50F, 0.85F,
            "3s，松弛，但更可怕。真实呼出、带湿气。黑档 29s。");

    public static final Entry RITUAL_PEEL = new Entry(
            "rune/ritual_peel", SoundEvents.WARDEN_LISTENING, 0.55F, 0.7F,
            "8s，慢速撕纸、持续。撕厚纸 / 撕胶带放大。黑档 30s 事件④。");

    public static final Entry RITUAL_TINNITUS = new Entry(
            "rune/ritual_tinnitus", SoundEvents.AMBIENT_CAVE.value(), 0.25F, 1.0F,
            "6s 循环，12kHz 高频耳鸣。必须能单独调音量。黑档 33-38s。");

    public static final Entry RITUAL_SWALLOW = new Entry(
            "rune/ritual_swallow", SoundEvents.WARDEN_NEARBY_CLOSE, 0.60F, 0.6F,
            "2s，非生物的吞咽。水被吸进管道 + 反向人声喉音。黑档 40s 事件⑤。");

    public static final Entry HEARTBEAT = new Entry(
            "rune/heartbeat", SoundEvents.WARDEN_HEARTBEAT, 0.50F, 0.9F,
            "1s 循环，50 BPM 真实心跳。红档起。");

    public static final Entry TICK = new Entry(
            "rune/tick", SoundEvents.NOTE_BLOCK_HAT.value(), 0.45F, 1.6F,
            "0.1s，清晰、短。节拍器 / 打字机。黑档倒计时。");

    public static final Entry RELEASE_SMALL = new Entry(
            "rune/release_small", SoundEvents.AMETHYST_BLOCK_CHIME, 0.65F, 1.5F,
            "1s，释放、干净。玻璃风铃。白、蓝档完成。");

    public static final Entry RELEASE_BIG = new Entry(
            "rune/release_big", SoundEvents.LIGHTNING_BOLT_THUNDER, 0.75F, 1.2F,
            "1.5s，爆发。雷击 + 空气炸裂。橙档完成。");

    public static final Entry RELEASE_RED = new Entry(
            "rune/release_red", SoundEvents.RAVAGER_ROAR, 0.70F, 0.9F,
            "2s，撕裂。湿布撕开 + 尖叫。红档完成。");

    public static final Entry RELEASE_HOLY = new Entry(
            "rune/release_holy", SoundEvents.BELL_BLOCK, 0.80F, 1.1F,
            "3s，圣光炸开。合唱 + 钟声 + 光爆。金档完成。");

    public static final Entry RELEASE_BLACK = new Entry(
            "rune/release_black", SoundEvents.WARDEN_SONIC_BOOM, 0.85F, 0.5F,
            "4s，前 1s 静默或极轻。世界被撕开。地震 + 反向全频扫。黑档完成。");

    public static final Entry SHATTER_BLACK = new Entry(
            "rune/shatter_black", SoundEvents.GLASS_BREAK, 0.90F, 0.75F,
            "4s，破碎 + 惨叫。玻璃碎裂 + 反向混响 + 非人惨叫。黑档破碎，最关键的一个。");

    // ---------------------------------------------------------------- 播放

    /**
     * 播放一个音效。素材没到位时自动落到原版兜底。
     *
     * @param level  服务端世界
     * @param pos    播放位置
     * @param entry  音效条目
     * @param pitchMul 额外的音高倍率（1.0 = 用条目自带音高）
     */
    public static void play(ServerLevel level, Vec3 pos, Entry entry, float pitchMul) {
        float pitch = entry.pitch() * pitchMul;
        boolean bundled = entry==DRAW || entry==DRAW_CHIME || entry==IMPACT_LOW || entry==IMPACT_BELL
                || entry==RELEASE_SMALL || entry==RELEASE_BIG || entry==SHATTER_BLACK;
        if (bundled && com.ew.ew.config.EWConfig.safe(com.ew.ew.config.EWConfig.FX_CUSTOM_SOUNDS)) {
            level.playSound(null, pos.x, pos.y, pos.z, entry.custom(),
                    SoundSource.PLAYERS, entry.volume(), pitch);
        } else {
            level.playSound(null, pos.x, pos.y, pos.z, entry.fallback(),
                    SoundSource.PLAYERS, entry.volume(), pitch);
        }
    }

    public static void play(ServerLevel level, Vec3 pos, Entry entry) {
        play(level, pos, entry, 1.0F);
    }

    private EWSounds() {
    }
}
