package com.ew.ew.enemy;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * S26.2 —— 服务端权威的光丝护盾名册（只运行在逻辑服务端，绝不引用任何客户端类）。
 *
 * <p>{@link EnemyLinks.Board} 的纯逻辑决定「谁连谁」；这里只记「当前这一 tick 哪些目标
 * 确实挂着至少一条金白护盾」。因为只存「有没有」，同一目标被多只 M5 同时连接也只减伤
 * 25% 一次。条目带 2 tick 过期时间：M5 停止 tick（死亡 / 卸载）后自动失效，不会留下幽灵减伤。
 *
 * <p>回蓝去重不在这里：目标实体自己记录 {@code lastSupportManaTick}，同一 gameTime
 * 只有第一只 M5 的 {@code addMana(1.5)} 生效。
 */
public final class EnemyLinkService {

    private record Key(ResourceKey<Level> dimension, int targetId) {
    }

    private static final Map<Key, Long> SHIELD_UNTIL = new ConcurrentHashMap<>();
    /** 名册条目在 M5 最后一次标记后还能存活多少 tick（覆盖同一游戏刻内的先后顺序）。 */
    private static final long TTL_TICKS = 2L;

    private EnemyLinkService() {
    }

    /** M5 每个 tick 为自己仍然有效的 SHIELD 连接调用一次。 */
    public static void markShield(ServerLevel level, int targetId, long gameTime) {
        if (targetId <= 0) {
            return;
        }
        SHIELD_UNTIL.put(new Key(level.dimension(), targetId), gameTime + TTL_TICKS);
    }

    /** 连接被受击打断 / 主动断开时立刻撤销。 */
    public static void clearShield(ServerLevel level, int targetId) {
        if (targetId <= 0) {
            return;
        }
        SHIELD_UNTIL.remove(new Key(level.dimension(), targetId));
    }

    /** 该目标当前是否至少挂着一条有效的金白护盾连接。 */
    public static boolean isShielded(ServerLevel level, int targetId) {
        Key key = new Key(level.dimension(), targetId);
        Long until = SHIELD_UNTIL.get(key);
        if (until == null) {
            return false;
        }
        if (level.getGameTime() > until) {
            SHIELD_UNTIL.remove(key, until);
            return false;
        }
        return true;
    }

    /** 护盾减伤统一入口：是否挂盾只决定乘不乘一次 0.75（多条连接不叠加）。 */
    public static float reduceDamage(float raw, boolean shielded) {
        return shielded ? (float) (raw * EnemyLinks.SHIELD_DAMAGE_MULTIPLIER) : raw;
    }

    /** 测试 / 重载世界时清空名册。 */
    public static void clearAll() {
        SHIELD_UNTIL.clear();
    }
}
