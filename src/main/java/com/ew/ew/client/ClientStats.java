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

    private static volatile boolean authoritative;
    private static volatile double authoritativeMaxMana;
    private static volatile double authoritativeMaxSanity;
    private static volatile double authoritativeLockBelow;
    private static volatile double authoritativeDecayBelow;

    /**
     * S25.2：用 PersonalOverviewPayload 的权威上限覆盖客户端本地配置推算。
     * 必须有正的上限与有限的阈值；无效载荷不覆盖，继续原有回退计算。
     */
    public static synchronized void applyAuthoritative(
            double maxMana, double maxSanity, double lockBelow, double decayBelow) {
        if (!Double.isFinite(maxMana) || maxMana <= 0.0D
                || !Double.isFinite(maxSanity) || maxSanity <= 0.0D
                || !Double.isFinite(lockBelow) || lockBelow < 0.0D
                || !Double.isFinite(decayBelow) || decayBelow < 0.0D) {
            resetAuthoritative();
            return;
        }
        authoritativeMaxMana = maxMana;
        authoritativeMaxSanity = maxSanity;
        authoritativeLockBelow = lockBelow;
        authoritativeDecayBelow = decayBelow;
        authoritative = true;
    }

    /** 断线/切服/未收到个人包时无缝回退原有配置计算。 */
    public static synchronized void resetAuthoritative() {
        authoritative = false;
        authoritativeMaxMana = 0.0D;
        authoritativeMaxSanity = 0.0D;
        authoritativeLockBelow = 0.0D;
        authoritativeDecayBelow = 0.0D;
    }

    public static boolean hasAuthoritative() {
        return authoritative;
    }

    public static double mana(LocalPlayer player) {
        return player.getData(EWAttachments.MANA);
    }

    /** 与服务端 {@code PlayerStats#maxMana} 保持同一套算法。 */
    public static double maxMana(LocalPlayer player) {
        if (authoritative) {
            return authoritativeMaxMana;
        }
        return com.ew.ew.player.Destiny.max(player,EWConfig.safe(EWConfig.MANA_BASE_MAX));
    }

    public static double sanity(LocalPlayer player) {
        return player.getData(EWAttachments.SANITY);
    }

    public static double maxSanity() {
        if (authoritative) {
            return authoritativeMaxSanity;
        }
        return Math.max(1.0D, EWConfig.safe(EWConfig.SANITY_MAX));
    }

    public static boolean locked(LocalPlayer player) {
        return player.getData(EWAttachments.SANITY_LOCKED);
    }

    /** 永久锁定的下界（默认 70），画刻痕用。 */
    public static double lockBelow() {
        if (authoritative) {
            return authoritativeLockBelow;
        }
        return EWConfig.safe(EWConfig.SANITY_LOCK_BELOW);
    }

    /** 开始衰减的阈值（默认 30），画刻痕用。 */
    public static double decayBelow() {
        if (authoritative) {
            return authoritativeDecayBelow;
        }
        return EWConfig.safe(EWConfig.SANITY_DECAY_BELOW);
    }

    private ClientStats() {
    }
}
