package com.ew.ew.config;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jspecify.annotations.Nullable;

/**
 * 玩家会看到的**文本**，单独一份文件：{@code config/ew-text.toml}。
 *
 * <p>放这里的原因：这些字是给玩家读的，策划/服主要反复改，不该埋在代码或 lang 里。
 *
 * <p>规则：
 * <ul>
 *   <li>`%s` 会被替换成玩家名（`triggered`/`recovered` 各一个，`locked` 没有）；</li>
 *   <li>留空 = **不发送这条消息**；</li>
 *   <li>格式串写错（比如多写了 `%d`）不会崩，会原样输出。</li>
 * </ul>
 */
public final class EWTextConfig {

    public static final ModConfigSpec SPEC;

    // ------------------------------------------------------------ 怪物化
    public static final ModConfigSpec.ConfigValue<String> MONSTER_PENDING;
    public static final ModConfigSpec.ConfigValue<String> MONSTER_TRIGGERED;
    public static final ModConfigSpec.ConfigValue<String> MONSTER_RECOVERED;

    // ------------------------------------------------------------ 理智
    public static final ModConfigSpec.ConfigValue<String> SANITY_LOCKED;

    // ------------------------------------------------------------ 低语
    public static final ModConfigSpec.ConfigValue<List<? extends String>> WHISPER_LINES;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();

        b.comment("============ 配置版本 ============",
                        "不要手改：用于配置结构迁移，和 ew-server.toml 各自独立。")
                .defineInRange("configVersion", ConfigMigrator.CURRENT_VERSION, 0, 999);

        b.comment("============ 怪物化文本 ============",
                        "留空表示不发送；%s 会被替换成玩家名。")
                .push("monster");

        MONSTER_PENDING = b.comment("理智归零、开始转化时发给本人的那句。")
                .define("pending", "有什么东西握住了你的手。");

        MONSTER_TRIGGERED = b.comment("转化完成、向附近玩家广播的那句。%s = 玩家名。")
                .define("triggered", "「%s」不再是自己了。");

        MONSTER_RECOVERED = b.comment("被救赎/击杀后广播的那句。%s = 玩家名。")
                .define("recovered", "「%s」回来了。");

        b.pop();

        b.comment("============ 理智文本 ============").push("sanity");

        SANITY_LOCKED = b.comment("理智跌破 70% 锁定那一刻发给本人的那句。")
                .define("locked", "有什么东西断掉了。你知道它接不回去了。");

        b.pop();

        b.comment("============ 低语文本 ============",
                        "聊天栏幻听随机抽一句；说话人由 [whisper] 的配置决定。")
                .push("whisper");

        WHISPER_LINES = b.comment("幻听句子池。删到只剩一行就是固定同一句。")
                .defineList("lines", List.of(
                        "别回头。",
                        "你听见了吗？",
                        "它就在你身后。",
                        "你本来可以停下来的。",
                        "别太相信那个人。",
                        "还剩下多少了？"),
                        o -> o instanceof String);

        b.pop();

        SPEC = b.build();
    }

    /** 取一条文本；空白返回 null 表示「不发送」。 */
    public static @Nullable Component text(ModConfigSpec.ConfigValue<String> value, @Nullable Object... args) {
        String template = value.get();
        if (template == null || template.isBlank()) {
            return null;
        }
        return Component.literal(format(template, args));
    }

    /** 幻听句子池；空列表返回空数组。 */
    public static String[] whisperLines() {
        List<? extends String> lines = WHISPER_LINES.get();
        return lines.toArray(new String[0]);
    }

    /** 容错格式化：占位符对不上就原样返回，绝不因为一句文本崩服。 */
    private static String format(String template, @Nullable Object... args) {
        if (args == null || args.length == 0) {
            return template;
        }
        try {
            return String.format(template, args);
        } catch (RuntimeException broken) {
            return template;
        }
    }

    private EWTextConfig() {
    }
}
