package com.ew.ew.client;

import com.ew.ew.EWMod;
import com.ew.ew.client.enemy.EnemyHudLayer;
import com.ew.ew.client.room.ClientRoomStore;
import com.ew.ew.client.room.DeviceInteractionHud;
import com.ew.ew.client.overview.ClientOverviewStore;
import com.ew.ew.client.overview.OverviewInput;
import com.ew.ew.client.overview.OverviewSettings;
import com.ew.ew.client.overview.OverviewWheel;
import com.ew.ew.client.overview.PersonalOverviewUi;
import com.ew.ew.client.overview.TeamTabScreen;
import com.ew.ew.client.overview.TeamTabLayer;
import com.ew.ew.net.RoomActionPayload;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.overview.OverviewModel.PersonalMode;
import com.ew.ew.overview.OverviewModel.TeamTabMode;
import com.ew.ew.registry.EWEntities;
import com.ew.ew.trial.room.RoomDevices;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Input;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.List;
import java.util.Locale;

/** 客户端专用的事件接线（专用服务端不会加载这个类）。 */
@EventBusSubscriber(modid = EWMod.MODID, value = Dist.CLIENT)
public final class EWClientEvents {

    /** 窗口失焦后，必须至少看到一次（聚焦状态下的）全部松开，才允许总览键再次打开。 */
    private static boolean overviewAwaitingRelease;
    /** 上一 tick 的维度；用于切换维度时清空房间装置只读缓存。 */
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> lastRoomDimension;

    /**
     * 弹丸渲染：直接借原版的 {@link ThrownItemRenderer}。
     *
     * <p>发射体本身就是一个物品（见 {@code SpellBolt}），所以这一行就等于整套渲染，
     * 不用碰 26.x 的 render state 那一套。1.6 倍大小 + 全亮，暗处也看得见。
     */
    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(EWEntities.SPELL_BOLT.get(),
                context -> new ThrownItemRenderer<com.ew.ew.entity.SpellBolt>(context, 1.6F, true));
    }

    /** HUD 层注册：状态条在下，施法提示在中间，怪物态压暗层盖在最上面（连 HUD 一起压暗）。 */
    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(StatsHudLayer.ID, StatsHudLayer.INSTANCE);
        event.registerAboveAll(EnemyHudLayer.ID, EnemyHudLayer.INSTANCE);
        event.registerAboveAll(DeviceInteractionHud.ID, DeviceInteractionHud.INSTANCE);
        event.registerAboveAll(CastHudLayer.ID, CastHudLayer.INSTANCE);
        event.registerAboveAll(CastWheelLayer.ID, CastWheelLayer.INSTANCE);
        event.registerAboveAll(TeamTabLayer.ID, TeamTabLayer.INSTANCE);
        event.registerAboveAll(PersonalOverviewUi.PEEK_ID, PersonalOverviewUi.PEEK_LAYER);
        event.registerAboveAll(MonsterOverlayLayer.ID, MonsterOverlayLayer.INSTANCE);
    }

    @SubscribeEvent
    public static void onRelease(InputEvent.MouseButton.Post event) {
        var mc=Minecraft.getInstance();
        if (event.getAction()!=org.lwjgl.glfw.GLFW.GLFW_RELEASE || mc.screen!=null ||
                !CastController.isCharging()) return;
        var button=new net.minecraft.client.input.MouseButtonEvent(0,0,event.getMouseButtonInfo());
        if (mc.options.keyUse.matchesMouse(button))
            CastController.mouseReleased((event.getModifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT)!=0);
    }

    /** 施法模态里的滚轮调档；不在模态里一律放行（JEI 翻页、快捷栏切换都不受影响）。 */
    @SubscribeEvent
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (CastController.isCharging()) {
            double delta = event.getScrollDeltaY();
            Minecraft minecraft = Minecraft.getInstance();
            if (delta > 0.0D) {
                CastController.shiftTier(minecraft, 1);
            } else if (delta < 0.0D) {
                CastController.shiftTier(minecraft, -1);
            }
            // 模态内吃掉滚轮，免得同时把快捷栏也切了；蓄力优先级 100% 最高。
            event.setCanceled(true);
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) {
            return;
        }
        OverviewInput.State state = ClientOverviewStore.input().state();
        if (state != OverviewInput.State.TEAM_VISIBLE
                && state != OverviewInput.State.PERSONAL_PEEK) {
            return;
        }
        OverviewSettings settings = OverviewSettings.active();
        if (!settings.teamWheelPage) {
            return;
        }
        double delta = event.getScrollDeltaY();
        if (state == OverviewInput.State.TEAM_VISIBLE) {
            int pages = TeamTabLayer.pageCount(minecraft.getWindow().getGuiScaledWidth(),
                    minecraft.getWindow().getGuiScaledHeight(), 0, 0, settings,
                    ClientOverviewStore.snapshot());
            int pageDelta = OverviewWheel.pageDelta(false, settings.teamWheelPage, pages, delta);
            if (pageDelta != 0) {
                ClientOverviewStore.turnTeamPage(pageDelta);
                event.setCanceled(true);
            }
        } else {
            int pageDelta = OverviewWheel.pageDelta(false, settings.teamWheelPage,
                    PersonalOverviewUi.pageCount(), delta);
            if (pageDelta != 0) {
                PersonalOverviewUi.turnPage(pageDelta);
                event.setCanceled(true);
            }
        }
    }

    /**
     * 手持法杖时把「右键使用」吃掉，改由施法控制器接管。
     *
     * <p>不取消的话右键会去放置方块、开箱子、吃东西；取消了才有「法杖是法器」的手感。
     * 代价也写清楚：拿着法杖时右键不能和方块交互。
     */
    @SubscribeEvent
    public static void onUseItem(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.screen == null && !CastController.isCharging()
                && ClientRoomStore.active()) {
            var aimed = DeviceInteractionHud.aimedDevice(mc.player, 1.0F);
            if (aimed != null && DeviceInteractionHud.isInteractable(aimed)) {
                RoomDevices.Action action = (aimed.type() == RoomDevices.DeviceType.R2_POWER_ARRAY
                        && mc.player.isShiftKeyDown())
                        ? RoomDevices.Action.SET_DESTROY
                        : RoomDevices.Action.INTERACT;
                net.neoforged.neoforge.client.network.ClientPacketDistributor.sendToServer(
                        new RoomActionPayload(aimed.id(), action.ordinal()));
                event.setCanceled(true);
                event.setSwingHand(true);
                return;
            }
        }
        if (CastController.shouldInterceptUse()) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void disconnected(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        CastController.clearSession();
        ClientRunes.clear();
        ClientSpells.clear();
        ClientOverviewStore.clear();
        ClientRoomStore.clear();
        DeviceInteractionHud.clear();
        lastRoomDimension = null;
        EnemyHudLayer.clear();
        overviewAwaitingRelease = false;
    }

    @SubscribeEvent
    public static void respawned(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.Clone event) {
        CastController.clearSession();
        ClientRunes.clear();
        ClientOverviewStore.clear();
        ClientRoomStore.clear();
        DeviceInteractionHud.clear();
        EnemyHudLayer.clear();
        overviewAwaitingRelease = false;
    }

    /** 打开轮盘配置界面。 */
    @SubscribeEvent
    public static void onClientTickKeys(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        while (EWKeyMappings.HUD.consumeClick()) {
            if (minecraft.screen==null && !MonsterInputLock.isLocked(minecraft.player)) minecraft.setScreen(new HudEditor());
        }
        while (EWKeyMappings.FATE.consumeClick()) {
            if (minecraft.screen==null && !MonsterInputLock.isLocked(minecraft.player)) minecraft.setScreen(new FateScreen());
        }
        while (EWKeyMappings.CONFIG.consumeClick()) {
            minecraft.setScreen(new SpellWheelScreen());
        }
    }

    /** 输入接管：每 tick 检查状态，必要时换掉 input 实例；怪物态还要驱动行走。 */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        var dimension = level == null ? null : level.dimension();
        if (!java.util.Objects.equals(dimension, lastRoomDimension)) {
            lastRoomDimension = dimension;
            ClientRoomStore.clear();
        }
        LocalPlayer player = minecraft.player;
        if (player != null) {
            MonsterInputLock.tick(player, minecraft);
            MonsterSteering.tick(player);
        }
        CastController.tick(minecraft);
        tickOverview(minecraft);
    }

    /**
     * 总览仲裁的客户端接线：把实际环境压成纯状态机的 Frame；窗口失焦时同时清 KeyMapping
     * 的按下状态，避免 Alt+Tab 回来出现残留按住键。
     */
    private static void tickOverview(Minecraft minecraft) {
        OverviewSettings.ensureLoaded();
        OverviewSettings settings = OverviewSettings.active();
        ClientOverviewStore.input().setPersonalMode(settings.personalMode);
        ClientOverviewStore.input().setTeamTrigger(settings.teamTrigger);
        ClientOverviewStore.clientTick();
        if (!settings.enabled || !com.ew.ew.config.EWClientConfig.HUD_ENABLED.get()) {
            if (minecraft.screen instanceof PersonalOverviewUi
                    || minecraft.screen instanceof TeamTabScreen) {
                minecraft.setScreen(null);
            }
            ClientOverviewStore.input().reset();
            ClientOverviewStore.clientSubscriptionTick(minecraft, false);
            return;
        }

        boolean focused = minecraft.isWindowActive();
        // 失焦 tick 先把原始按住状态交给纯状态机锁存，再清 KeyMapping：这样即使系统没
        // 补发 key-release，回到窗口也会要求先松开再重新按，不会残留 Alt/Tab 卡键。
        boolean tabDown = minecraft.options.keyPlayerList.isDown();
        boolean altDown = EWKeyMappings.OVERVIEW.isDown();
        boolean prevDown = EWKeyMappings.PAGE_PREV.isDown();
        boolean nextDown = EWKeyMappings.PAGE_NEXT.isDown();
        if (!focused) {
            overviewAwaitingRelease = true;
            clearOverviewHeldKeys(minecraft);
        } else if (overviewAwaitingRelease) {
            // 清过 KeyMapping 后，系统仍可能在重新聚焦时补发 OS key-repeat；这里吞掉
            // 残留的按住状态，直到真的观察到一次全部松开，保证不会自己弹出。
            if (tabDown || altDown || prevDown || nextDown) {
                tabDown = false;
                altDown = false;
                prevDown = false;
                nextDown = false;
            } else {
                overviewAwaitingRelease = false;
            }
        }
        LocalPlayer player = minecraft.player;
        boolean personalScreen = minecraft.screen instanceof PersonalOverviewUi;
        boolean externalScreen = minecraft.screen != null && !personalScreen;
        boolean monsterLocked = player != null && MonsterInputLock.isLocked(player);
        boolean alive = player != null && player.isAlive() && !player.isDeadOrDying();
        boolean disconnected = player == null || minecraft.getConnection() == null;
        boolean charging = CastController.isCharging();
        boolean spellWheel = CastController.isWheelOpen();

        OverviewInput.Frame frame = new OverviewInput.Frame(System.nanoTime(), focused,
                disconnected, alive, monsterLocked, externalScreen, personalScreen, spellWheel,
                charging, tabDown, altDown, prevDown, nextDown);
        OverviewInput.Update update = ClientOverviewStore.input().update(frame);
        applyOverviewUpdate(minecraft, settings, update);
        boolean teamEligible = (ClientOverviewStore.input().state() != OverviewInput.State.NONE
                || minecraft.screen instanceof TeamTabScreen)
                && minecraft.player != null && minecraft.getConnection() != null
                && !ClientOverviewStore.isPreview()
                && TeamTabLayer.effectiveMode(settings.teamMode,
                ClientOverviewStore.snapshot().context().scene()) != TeamTabMode.VANILLA;
        ClientOverviewStore.clientSubscriptionTick(minecraft, teamEligible);
    }

    private static void applyOverviewUpdate(
            Minecraft minecraft, OverviewSettings settings, OverviewInput.Update update) {
        if (update.closePersonalScreen() && minecraft.screen instanceof PersonalOverviewUi) {
            minecraft.setScreen(null);
        }
        if (update.personalOpened()) {
            ClientOverviewStore.resetPersonalForOpen(settings.personalDefaultPage);
        }
        if (update.teamOpened()) {
            ClientOverviewStore.setTeamPage(0);
            if (settings.teamTrigger == PersonalMode.TOGGLE
                    && minecraft.screen == null && minecraft.player != null
                    && !MonsterInputLock.isLocked(minecraft.player)
                    && !CastController.isCharging()) {
                minecraft.setScreen(new TeamTabScreen());
            }
        }
        if (update.pageDelta() != 0) {
            if (update.state() == OverviewInput.State.TEAM_VISIBLE) {
                ClientOverviewStore.turnTeamPage(update.pageDelta());
            } else if (update.state() == OverviewInput.State.PERSONAL_PEEK) {
                PersonalOverviewUi.turnPage(update.pageDelta());
            }
        }
        if (update.openPersonalScreen() && minecraft.screen == null) {
            minecraft.setScreen(new PersonalOverviewUi());
        }
    }

    private static void clearOverviewHeldKeys(Minecraft minecraft) {
        EWKeyMappings.OVERVIEW.setDown(false);
        EWKeyMappings.PAGE_PREV.setDown(false);
        EWKeyMappings.PAGE_NEXT.setDown(false);
        minecraft.options.keyPlayerList.setDown(false);
    }

    /**
     * 客户端 /ew debug overview 压测命令。
     *
     * <p>只用客户端命令事件的 dispatcher：不向服务端发送命令，也不依赖 op 权限。注册时把
     * debug/overview 子节点挂在现有的 /ew 字面量根下；NeoForge 合并服务端命令树时保留它。
     */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ew").then(Commands.literal("debug")
                .then(Commands.literal("overview")
                        .then(Commands.literal("0").executes(ctx -> {
                            ClientOverviewStore.clearPreview();
                            ctx.getSource().sendSuccess(
                                    () -> Component.translatable("ew.overview.debug.off"), false);
                            return 1;
                        }))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 96))
                                .then(Commands.argument("scene", StringArgumentType.word())
                                        .suggests((ctx, builder) -> {
                                            for (String scene : List.of("lobby", "trial", "result")) {
                                                builder.suggest(scene);
                                            }
                                            return builder.buildFuture();
                                        })
                                        .executes(ctx -> {
                                            int count = IntegerArgumentType.getInteger(ctx, "count");
                                            String raw = StringArgumentType.getString(ctx, "scene");
                                            OverviewScene scene = switch (raw.toLowerCase(Locale.ROOT)) {
                                                case "lobby" -> OverviewScene.LOBBY;
                                                case "trial" -> OverviewScene.TRIAL;
                                                case "result" -> OverviewScene.RESULT;
                                                default -> null;
                                            };
                                            if (scene == null) {
                                                ctx.getSource().sendFailure(Component.translatable(
                                                        "ew.overview.debug.bad_scene", raw));
                                                return 0;
                                            }
                                            ClientOverviewStore.showDemo(count, scene);
                                            ctx.getSource().sendSuccess(() -> Component.translatable(
                                                    "ew.overview.debug.started", count, raw), false);
                                            return 1;
                                        }))))));
    }

    /** 兜底：转化中那一帧的输入向量再清零一次（冷启动时 input 可能还没被替换）。 */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        // 只清「完全冻结」的转化中状态。
        // 怪物态用的是 BotInput，它的 keyPresses 里放着跳跃和冲刺，
        // 这里清掉的话玩家实体就只会走不会跳 —— 之前「遇到障碍不跳」就是这个原因。
        if (event.getEntity() instanceof LocalPlayer player && MonsterInputLock.isFrozen(player)) {
            event.getInput().keyPresses = Input.EMPTY;
        }
    }

    /** 左键攻击、右键使用、跳跃等按键映射：全部取消。 */
    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && MonsterInputLock.isLocked(player)) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    /** 阻止打开任何界面，聊天除外（设定书要求保留聊天）。 */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !MonsterInputLock.isLocked(player)) {
            return;
        }
        if (event.getNewScreen() instanceof ChatScreen) {
            return;
        }
        event.setCanceled(true);
    }

    private EWClientEvents() {
    }
}
