package com.ew.ew.net;

import com.ew.ew.EWMod;
import com.ew.ew.client.CastFeedbackHandler;
import com.ew.ew.system.SpellCaster;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 网络层：一个 C2S（施法请求）+ 一个 S2C（施法结果）。
 *
 * <p>注册版本号写 {@code "2"}：从 1 改了 C2S 的字段（加了 overdraft），
 * 版本不一致的客户端会直接被拦在门外，而不是用错位的字段解析出一个乱七八糟的请求。
 */
@EventBusSubscriber(modid = EWMod.MODID)
public final class EWNetwork {

    /**
     * 协议版本。
     *
     * <p>数值变化等于协议变化：版本不一致的客户端会被挡在门外，
     * 而不是用错位的字段解析出一个乱七八糟的请求。
     *
     * <p>3：RunePayload 改为 Vec3 打包 + 增加 runeId/法向/档位/元素/状态，
     * 并新增 RuneUpdatePayload。
     */
    public static final String VERSION = "18"; // S25.2 总览订阅 / 团队与个人只读快照

    @SubscribeEvent
    public static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
        registrar.playToClient(RoleMenu.TYPE, RoleMenu.CODEC, (msg,ctx) -> ctx.enqueueWork(() ->
                com.ew.ew.client.RoleScreen.open(msg.index())));
        registrar.playToClient(Practice.TYPE, Practice.CODEC, (msg,ctx) -> ctx.enqueueWork(() ->
                com.ew.ew.client.ClientSpells.practice(msg)));
        registrar.playToServer(Engrave.TYPE, Engrave.CODEC, (msg, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer player) msg.craft(player);
        }));

        registrar.playToServer(
                CastSpellPayload.TYPE,
                CastSpellPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        SpellCaster.cast(player, payload);
                    }
                }));

        // 两个包都必须在两端注册，哪怕专用服务端永远不执行那个客户端处理器：
        // 握手会比对频道列表，只在客户端注册 S2C 会被判成
        // 「This channel is missing on the server side」直接踢人。
        registrar.playToClient(
                RunePayload.TYPE,
                RunePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.ClientRunes.accept(payload)));

        registrar.playToClient(
                RuneUpdatePayload.TYPE,
                RuneUpdatePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.ClientRunes.update(payload)));

        registrar.playToClient(
                JudgeSyncPayload.TYPE,
                JudgeSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.ClientJudgeTable.accept(payload)));

        registrar.playToClient(
                SpellSyncPayload.TYPE, SpellSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.ClientSpells.accept(payload)));

        registrar.playToClient(
                CastFeedbackPayload.TYPE,
                CastFeedbackPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> CastFeedbackHandler.accept(payload)));

        registrar.playToServer(
                OverviewSubscribePayload.TYPE,
                OverviewSubscribePayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        com.ew.ew.overview.OverviewSync.handleSubscribe(player, payload.action());
                    }
                }));

        registrar.playToClient(
                TeamOverviewPayload.TYPE,
                TeamOverviewPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.overview.ClientOverviewStore.acceptTeam(payload)));

        registrar.playToClient(
                PersonalOverviewPayload.TYPE,
                PersonalOverviewPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.overview.ClientOverviewStore.acceptPersonal(payload)));

        // S26.3 房间装置：S2C 只读视图快照 + C2S 明确动作（版本仍为 "18"，只追加注册）。
        registrar.playToClient(
                RoomDevicesPayload.TYPE,
                RoomDevicesPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(
                        () -> com.ew.ew.client.room.ClientRoomStore.accept(payload)));

        registrar.playToServer(
                RoomActionPayload.TYPE,
                RoomActionPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        com.ew.ew.trial.Trials.handleRoomAction(player, payload);
                    }
                }));
    }

    private EWNetwork() {
    }
}
