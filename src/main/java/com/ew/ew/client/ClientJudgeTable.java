package com.ew.ew.client;

import java.util.List;
import java.util.Map;

import com.ew.ew.net.JudgeSyncPayload;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端持有的判定表。
 *
 * <p>检测台的评分在客户端算，所以它必须知道「这件物品带哪些判定」。
 * 表没到之前一律显示「未同步」，而不是猜一个「无判定」——
 * 猜错比空着更糟：玩家会以为这件武器真的没判定。
 */
public final class ClientJudgeTable {

    private static volatile List<JudgeSyncPayload.Entry> entries = List.of();
    private static volatile Map<String, List<String>> bindings = Map.of();
    private static volatile int version = -1;

    private ClientJudgeTable() {
    }

    public static void accept(JudgeSyncPayload payload) {
        entries = List.copyOf(payload.entries());
        bindings = Map.copyOf(payload.bindings());
        version = payload.version();
        com.ew.ew.EWMod.LOGGER.info("[EW] 客户端收到判定表：{} 条，绑定 {} 项，版本 {}",
                entries.size(), bindings.size(), version);
    }

    public static void clear() {
        entries = List.of();
        bindings = Map.of();
        version = -1;
    }

    public static boolean synced() {
        return version >= 0;
    }

    public static int version() {
        return version;
    }

    public static String displayName(String judgeId) {
        for (JudgeSyncPayload.Entry e : entries) {
            if (e.id().equals(judgeId)) {
                return e.hint() == null || e.hint().isBlank() ? e.id() : e.hint();
            }
        }
        return judgeId;
    }

    /** 这件物品带哪些判定。表没同步时返回 null（区别于「无判定」的空列表）。 */
    public static List<String> judgesFor(ItemStack stack) {
        if (!synced() || stack == null || stack.isEmpty()) {
            return null;
        }
        Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return bindings.getOrDefault(id.toString(), List.of());
    }
}
