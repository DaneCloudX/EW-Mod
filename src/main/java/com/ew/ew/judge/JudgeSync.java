package com.ew.ew.judge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ew.ew.net.JudgeSyncPayload;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 判定表的下发。
 *
 * <p>登录时推一次，{@code /ew judge reload} 之后重推一次。
 * 只发显示需要的东西（id / 触发器 / 文案 / 绑定），条件和效果留在服务端。
 */
public final class JudgeSync {

    private static int version;

    private JudgeSync() {
    }

    /** 表变更时递增，客户端据此判断自己是不是拿到了新表。 */
    public static int version() {
        return version;
    }

    /** 把当前表推给一个玩家。 */
    public static void sendTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, build());
    }

    /** 把当前表推给所有人（重载后用）。 */
    public static void broadcast() {
        version++;
        JudgeSyncPayload payload = build();
        if (playerList() != null) {
            PacketDistributor.sendToAllPlayers(payload);
        }
    }

    private static net.minecraft.server.players.PlayerList playerList() {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getPlayerList();
    }

    private static JudgeSyncPayload build() {
        List<JudgeSyncPayload.Entry> entries = new ArrayList<>();
        for (JudgeDefinition def : JudgeRegistry.all().values()) {
            entries.add(new JudgeSyncPayload.Entry(
                    def.id(), def.trigger().key(), def.hint(), def.text()));
        }
        Map<String, List<String>> bindings = new HashMap<>(JudgeRegistry.bindings());
        return new JudgeSyncPayload(List.copyOf(entries), Map.copyOf(bindings), version);
    }

    /** 物品 id（含 tag 展开）→ 判定 id 列表，服务端用。 */
    public static List<String> judgesFor(ServerPlayer player) {
        var stack = player.getMainHandItem();
        if (stack.isEmpty()) {
            return List.of();
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        List<String> tags = new ArrayList<>();
        stack.getItem().builtInRegistryHolder().tags()
                .forEach(t -> tags.add(t.location().toString()));
        return JudgeRegistry.judgesFor(id, tags);
    }
}
