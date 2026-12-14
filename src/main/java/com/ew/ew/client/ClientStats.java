package com.ew.ew.client;

import com.ew.ew.config.EWConfig;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.registry.EWAttributes;

import net.minecraft.client.player.LocalPlayer;

/**
 * 客户端读取角色状态。
 *
 * <p>数据全部来自已同步的 {@code Attachment} 和 {@code Attribute}，不额外发包。
 * 唯一的例外是「上限」：上限由属性 + 服务端配置的基准值共同决定，
 * 而服务端配置在客户端不一定拿得到 —— 所以这里统一走 {@link EWConfig#safe}，
 * 拿不到就用 spec 默认值，宁可显示稍有偏差也不能崩。
 */
public final class ClientStats {

    public static double mana(LocalPlayer player) {
        return player.getData(EWAttachments.MANA);
    }

    /** 与服务端 {@code PlayerStats#maxMana} 保持同一套算法。 */
    public static double maxMana(LocalPlayer player) {
        return com.ew.ew.player.Destiny.max(player,EWConfig.safe(EWConfig.MANA_BASE_MAX));
    }

    public static double sanity(LocalPlayer player) {
        return player.getData(EWAttachments.SANITY);
    }

    public static double maxSanity() {
        return Math.max(1.0D, EWConfig.safe(EWConfig.SANITY_MAX));
    }

    public static boolean locked(LocalPlayer player) {
        return player.getData(EWAttachments.SANITY_LOCKED);
    }

    /** 永久锁定的下界（默认 70），画刻痕用。 */
    public static double lockBelow() {
        return EWConfig.safe(EWConfig.SANITY_LOCK_BELOW);
    }

    /** 开始衰减的阈值（默认 30），画刻痕用。 */
    public static double decayBelow() {
        return EWConfig.safe(EWConfig.SANITY_DECAY_BELOW);
    }

    private ClientStats() {
    }
}
