package com.ew.ew.client.overview;

import com.ew.ew.client.ClientJudgeTable;
import com.ew.ew.client.ClientSpells;
import com.ew.ew.client.ClientStats;
import com.ew.ew.client.MonsterInputLock;
import com.ew.ew.item.CloudScythe;
import com.ew.ew.item.ZeroDagger;
import com.ew.ew.net.OverviewSubscribePayload;
import com.ew.ew.net.PersonalOverviewPayload;
import com.ew.ew.net.TeamOverviewPayload;
import com.ew.ew.overview.OverviewDataSource;
import com.ew.ew.overview.OverviewModel.BuildEntry;
import com.ew.ew.overview.OverviewModel.BuildEntryType;
import com.ew.ew.overview.OverviewModel.MemberIdentity;
import com.ew.ew.overview.OverviewModel.MemberVitals;
import com.ew.ew.overview.OverviewModel.OverviewContext;
import com.ew.ew.overview.OverviewModel.OverviewFeature;
import com.ew.ew.overview.OverviewModel.OverviewScene;
import com.ew.ew.overview.OverviewModel.OverviewSnapshot;
import com.ew.ew.overview.OverviewModel.PersonalSnapshot;
import com.ew.ew.overview.OverviewModel.ResultSnapshot;
import com.ew.ew.overview.OverviewModel.SoulWeaponStatus;
import com.ew.ew.overview.OverviewModel.SpellEntry;
import com.ew.ew.overview.OverviewModel.TeamSnapshot;
import com.ew.ew.overview.OverviewModel.LobbyState;
import com.ew.ew.player.Fate;
import com.ew.ew.player.PathRole;
import com.ew.ew.registry.EWAttachments;
import com.ew.ew.registry.EWDataComponents;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.system.Tale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * S25 客户端总览状态仓库。
 *
 * <p>真实数据源只读取本地玩家和原版在线玩家列表；其他玩家的生命/精神力/理智没有同步包
 * 时一律返回 {@link MemberVitals#UNKNOWN} (255)，展示为“—”，不猜任何数值。
 * {@code applyTeam / applyPersonal / applyResult} 是给 S25.2 网络包预留的入口。
 *
 * <p>模拟数据源完全在内存里构造快照，{@code isPreview() == true}；它不写玩家附件、物品或存档。
 */
public final class ClientOverviewStore {

    private static final NetworkOverviewSource NETWORK = new NetworkOverviewSource();
    private static volatile OverviewDataSource source = NETWORK;
    private static volatile OverviewSnapshot cached = OverviewSnapshot.empty(OverviewScene.NONE);
    private static volatile TeamSnapshot networkTeam;
    private static volatile PersonalSnapshot networkPersonal;
    private static volatile ResultSnapshot networkResult;
    private static final TeamAssembler TEAM_ASSEMBLER = new TeamAssembler();
    private static volatile PersonalOverviewPayload personalPayload;

    private static final OverviewInput INPUT = new OverviewInput();
    private static int tickCounter;
    private static int teamPage;
    private static int personalMainPage;
    private static int personalSpellPage;
    private static boolean subscriptionOpen;
    private static long subscriptionTicks;
    private static long lastSubscriptionSendTick = Long.MIN_VALUE / 4;
    private static long nextRenewTick;

    private ClientOverviewStore() {
    }

    public static OverviewInput input() {
        return INPUT;
    }

    public static OverviewDataSource source() {
        return source;
    }

    public static OverviewSnapshot snapshot() {
        OverviewSnapshot value = cached;
        if (value == null) {
            value = source.snapshot();
            cached = value;
        }
        return value;
    }

    public static boolean isPreview() {
        return source.isPreview();
    }

    /** 由客户端 tick 调用，最多每 4 tick 重建一次真实快照；渲染帧只读 cached。 */
    public static void clientTick() {
        tickCounter++;
        if (tickCounter == 1 || tickCounter % 4 == 0) {
            refresh();
        }
    }

    public static void refresh() {
        cached = source.snapshot();
    }

    /** 开启固定种子的模拟预览；只换数据源，不碰任何游戏状态。 */
    public static void showDemo(int count, OverviewScene scene) {
        if (count < 1 || count > 96) {
            throw new IllegalArgumentException("count must be 1..96");
        }
        if (scene == null || scene == OverviewScene.NONE) {
            throw new IllegalArgumentException("scene must be LOBBY, TRIAL or RESULT");
        }
        source = new DemoOverviewSource(count, scene);
        cached = source.snapshot();
        tickCounter = 0;
        resetPages();
        INPUT.reset();
    }

    /** 退出模拟预览，回到真实（基础）数据源。 */
    public static void clearPreview() {
        source = NETWORK;
        resetPages();
        refresh();
    }

    /**
     * 退出 H 编辑器模拟预览时恢复先前数据源（可以是真实 Network，也可以是命令开启的
     * DemoOverviewSource）。不写配置、不发包，只还原 source/缓存和预览用页码。
     */
    public static void restoreSource(OverviewDataSource previous) {
        if (previous == null) {
            clearPreview();
            return;
        }
        source = previous;
        tickCounter = 0;
        resetPages();
        INPUT.reset();
        refresh();
    }

    /**
     * 断线 / 切服 / 重生时彻底清空：丢弃模拟模式、S25.2 预留缓存、翻页与临时按键状态。
     */
    public static void clear() {
        source = NETWORK;
        networkTeam = null;
        networkPersonal = null;
        networkResult = null;
        TEAM_ASSEMBLER.reset();
        personalPayload = null;
        ClientStats.resetAuthoritative();
        resetSubscriptionState();
        cached = OverviewSnapshot.empty(OverviewScene.NONE);
        tickCounter = 0;
        resetPages();
        INPUT.reset();
    }

    // ------------------------------------------------------------ S25.2 网络包预留入口

    public static void applyTeam(TeamSnapshot team) {
        networkTeam = team;
        if (!source.isPreview()) {
            refresh();
        }
    }

    public static void applyTeam(OverviewContext context, List<MemberIdentity> members,
                                 Map<Integer, MemberVitals> vitals) {
        applyTeam(new TeamSnapshot(context, members, vitals));
    }

    public static void applyPersonal(PersonalSnapshot personal) {
        networkPersonal = personal;
        if (!source.isPreview()) {
            refresh();
        }
    }

    public static void applyResult(ResultSnapshot result) {
        networkResult = result;
        if (!source.isPreview()) {
            refresh();
        }
    }

    /**
     * S25.2 网络 S2C：先按 sessionId/revision 丢弃旧/乱序包，再按 kind 更新。
     */
    public static void acceptTeam(TeamOverviewPayload payload) {
        int beforeSession = TEAM_ASSEMBLER.sessionId();
        if (TEAM_ASSEMBLER.accept(payload)) {
            // 真实网络会话一旦建立，旧 S25.1 预留给本地调试的 overlay 不得跨会话压住新快照。
            networkTeam = null;
            networkResult = null;
            if (TEAM_ASSEMBLER.sessionId() != beforeSession) {
                // 新 session 不沿用旧会话的私人结算/构筑与权威上限；服务端在同一 OPEN
                // 回复中会立即重发本人 PersonalOverviewPayload。
                personalPayload = null;
                networkPersonal = null;
                ClientStats.resetAuthoritative();
            }
            if (!source.isPreview()) {
                refresh();
            }
        }
    }

    /** S25.2 网络 S2C：只接收服务端定向发给当前玩家的个人包，并保存权威资源上限。 */
    public static void acceptPersonal(PersonalOverviewPayload payload) {
        if (payload == null) {
            return;
        }
        networkPersonal = null;
        personalPayload = payload;
        ClientStats.applyAuthoritative(payload.maxMana(), payload.maxSanity(),
                payload.lockBelow(), payload.decayBelow());
        if (!source.isPreview()) {
            refresh();
        }
    }

    // ------------------------------------------------------------ 翻页状态

    public static int teamPage() {
        return teamPage;
    }

    public static void setTeamPage(int page) {
        teamPage = Math.max(0, page);
    }

    public static void turnTeamPage(int delta) {
        teamPage = Math.max(0, teamPage + delta);
    }

    public static int personalMainPage() {
        return personalMainPage;
    }

    public static int personalSpellPage() {
        return personalSpellPage;
    }

    public static void setPersonalMainPage(int page) {
        personalMainPage = Math.clamp(page, 0, 1);
    }

    public static void setPersonalSpellPage(int page) {
        personalSpellPage = Math.max(0, page);
    }

    public static void resetPersonalForOpen(int defaultPage) {
        personalMainPage = Math.clamp(defaultPage, 0, 1);
        personalSpellPage = 0;
    }

    public static void resetPages() {
        teamPage = 0;
        personalMainPage = Math.clamp(OverviewSettings.active().personalDefaultPage, 0, 1);
        personalSpellPage = 0;
    }

    /** 仅测试或显式清理用。 */
    public static void resetNetworkOverlayForTest() {
        networkTeam = null;
        networkPersonal = null;
        networkResult = null;
        TEAM_ASSEMBLER.reset();
        personalPayload = null;
        ClientStats.resetAuthoritative();
        resetSubscriptionState();
    }

    // ================================================================ 真实基础数据源

    /** 未收到 S25.2 网络包时的优雅基础快照：本地玩家真实值 + 其他在线玩家未知值（255）。 */
    public static final class NetworkOverviewSource implements OverviewDataSource {

        @Override
        public boolean isPreview() {
            return false;
        }

        @Override
        public OverviewSnapshot snapshot() {
            Minecraft minecraft = Minecraft.getInstance();
            LocalPlayer self = minecraft.player;
            if (self == null || self.level() == null) {
                return OverviewSnapshot.empty(OverviewScene.NONE);
            }
            UUID selfUuid = self.getUUID();
            String dimension = self.level().dimension().identifier().toString();
            OverviewScene scene = "ew:trial".equals(dimension)
                    ? OverviewScene.TRIAL : OverviewScene.LOBBY;
            LobbyState selfLobby = self.isSpectator() ? LobbyState.SPECTATING : LobbyState.PRESENT;

            ProfileInfo selfOnline = null;
            List<ProfileInfo> others = new ArrayList<>();
            ClientPacketListener connection = minecraft.getConnection();
            if (connection != null) {
                try {
                    for (PlayerInfo info : connection.getOnlinePlayers()) {
                        ProfileInfo profile = readProfile(info);
                        if (profile == null || profile.id() == null) {
                            continue;
                        }
                        if (selfUuid.equals(profile.id())) {
                            selfOnline = profile;
                        } else {
                            others.add(profile);
                        }
                    }
                } catch (RuntimeException unavailable) {
                    // 连接切换的极端瞬间列表可能不可用；仍然展示本地玩家，不伪造其他人。
                }
            }

            List<MemberIdentity> members = new ArrayList<>();
            Map<Integer, MemberVitals> vitals = new LinkedHashMap<>();
            int selfPing = selfOnline == null ? -1 : selfOnline.ping();
            PathRole role = Tale.role(self);
            int roleId = role == null ? MemberIdentity.ROLE_NONE : role.ordinal();
            MemberIdentity selfIdentity = new MemberIdentity(0, selfUuid, self.getScoreboardName(),
                    roleId, selfLobby.ordinal(), 0, selfPing);
            members.add(selfIdentity);

            int hpPct = percent(self.getHealth(), self.getMaxHealth());
            int mpPct = percent(ClientStats.mana(self), ClientStats.maxMana(self));
            int sanPct = percent(ClientStats.sanity(self), ClientStats.maxSanity());
            MemberVitals selfVitals = new MemberVitals(0, hpPct, mpPct, sanPct, statusBits(self));
            vitals.put(0, selfVitals);

            int nextId = 1;
            int joinOrder = 1;
            // 原版 getOnlinePlayers() 来自 HashMap.values()，本身不保证加入顺序；S25.1 没有
            // 服务端 joinOrder 包时先按 UUID 固定下来。S25.2 的 applyTeam 会以真实 joinOrder 覆盖。
            others.sort(Comparator.comparing(profile -> profile.id().toString()));
            for (ProfileInfo other : others) {
                boolean spectator = other.spectator();
                int participation = spectator ? LobbyState.SPECTATING.ordinal()
                        : LobbyState.UNKNOWN.ordinal();
                members.add(new MemberIdentity(nextId, other.id(), other.name(),
                        MemberIdentity.ROLE_NONE, participation, joinOrder++, other.ping()));
                vitals.put(nextId, new MemberVitals(nextId, MemberVitals.UNKNOWN, MemberVitals.UNKNOWN,
                        MemberVitals.UNKNOWN, spectator ? MemberVitals.SPECTATOR : 0));
                nextId++;
            }
            OverviewContext context = new OverviewContext(scene, selfLobby, 0, selfUuid);

            PersonalSnapshot personal = buildPersonal(self, selfIdentity, selfVitals, roleId,
                    role != null && Tale.awake(self), Tale.model(self));
            OverviewSnapshot base = new OverviewSnapshot(
                    new TeamSnapshot(context, members, vitals), personal, ResultSnapshot.empty());

            // S25.2 可以逐块覆盖：还没收到的块继续使用基础快照，不会误伤其他区域。
            TeamSnapshot team = networkTeam != null ? networkTeam : base.team();
            if (networkTeam == null) {
                TeamSnapshot assembled = TEAM_ASSEMBLER.buildTeam(selfUuid,
                        base.context().lobbyState());
                if (assembled != null) {
                    team = assembled;
                }
            }
            PersonalSnapshot personalPacket = networkPersonal != null ? networkPersonal : base.personal();
            if (networkPersonal == null && personalPayload != null) {
                personalPacket = mergePersonal(base.personal(), personalPayload);
            }
            ResultSnapshot result = networkResult != null ? networkResult : base.result();
            if (networkResult == null && TEAM_ASSEMBLER.result() != null) {
                result = toResultSnapshot(TEAM_ASSEMBLER.result(), base.result());
            }
            return new OverviewSnapshot(team, personalPacket, result);
        }
    }

    private static PersonalSnapshot buildPersonal(
            LocalPlayer self, MemberIdentity identity, MemberVitals vitals,
            int roleId, boolean awake, String taleModel) {
        List<SpellEntry> spells = new ArrayList<>();
        for (SpellDef def : ClientSpells.all()) {
            spells.add(new SpellEntry(def.id(), ClientSpells.title(def).getString(),
                    ClientSpells.xp(def.id())));
        }

        ItemStack main = self.getMainHandItem();
        String mainName = main.isEmpty() ? "" : main.getHoverName().getString();
        List<String> rawJudges = main.getOrDefault(EWDataComponents.JUDGES.get(), List.of());
        List<String> judgeNames = new ArrayList<>();
        for (String id : rawJudges) {
            judgeNames.add(ClientJudgeTable.displayName(id));
        }

        List<SoulWeaponStatus> soulWeapons = new ArrayList<>();
        ItemStack offhand = self.getOffhandItem();
        collectSoulWeapon(soulWeapons, "主手", main);
        collectSoulWeapon(soulWeapons, "副手", offhand);
        var inventory = self.getInventory();
        int selected = inventory.getSelectedSlot();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (i == selected) {
                continue;
            }
            ItemStack stack = inventory.getItem(i);
            if (stack == main || stack == offhand) {
                continue;
            }
            collectSoulWeapon(soulWeapons, "背包 #" + (i + 1), stack);
        }

        String fateId = self.getData(EWAttachments.FATE);
        return new PersonalSnapshot(
                identity,
                vitals,
                self.getHealth(),
                self.getMaxHealth(),
                ClientStats.mana(self),
                ClientStats.maxMana(self),
                ClientStats.sanity(self),
                ClientStats.maxSanity(),
                ClientStats.locked(self),
                self.getData(EWAttachments.MIND_STAGE),
                self.getData(EWAttachments.MONSTER),
                self.getData(EWAttachments.MONSTER_PENDING),
                roleId,
                awake,
                taleModel,
                fateId,
                "",
                List.of(),
                spells,
                mainName,
                judgeNames,
                ClientJudgeTable.synced(),
                soulWeapons);
    }

    private static void collectSoulWeapon(List<SoulWeaponStatus> out, String location, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Item item = stack.getItem();
        boolean cloud = item instanceof CloudScythe;
        boolean zero = item instanceof ZeroDagger;
        if (!cloud && !zero) {
            return;
        }
        // 真实封印位只读物品数据组件，绝不按物品名或职业猜。
        boolean sealed = stack.getOrDefault(EWDataComponents.SOUL_SEALED.get(), true);
        out.add(new SoulWeaponStatus(location, cloud ? "CloudScythe" : "ZeroDagger",
                stack.getHoverName().getString(), sealed));
    }

    private static int percent(double value, double max) {
        if (!Double.isFinite(value) || !Double.isFinite(max) || max <= 0.0D) {
            return MemberVitals.UNKNOWN;
        }
        return Math.clamp((int) Math.round(value * 100.0D / max), 0, 100);
    }

    private static int statusBits(LocalPlayer self) {
        int hpPct = percent(self.getHealth(), self.getMaxHealth());
        int bits = 0;
        if (hpPct != MemberVitals.UNKNOWN && hpPct <= 25) {
            bits |= MemberVitals.CRITICAL_HP;
        }
        if (ClientStats.sanity(self) <= ClientStats.decayBelow()) {
            bits |= MemberVitals.LOW_SANITY;
        }
        if (ClientStats.locked(self)) {
            bits |= MemberVitals.SANITY_LOCKED;
        }
        if (MonsterInputLock.isLocked(self)) {
            bits |= MemberVitals.MONSTER;
        }
        if (!self.isAlive() || self.isDeadOrDying()) {
            bits |= MemberVitals.DEAD;
        }
        if (self.isSpectator()) {
            bits |= MemberVitals.SPECTATOR;
        }
        return bits;
    }

    private record ProfileInfo(UUID id, String name, int ping, boolean spectator) {
    }

    private static ProfileInfo readProfile(PlayerInfo info) {
        try {
            var profile = info.getProfile();
            if (profile == null || profile.id() == null) {
                return null;
            }
            boolean spectator = info.getGameMode() == GameType.SPECTATOR;
            return new ProfileInfo(profile.id(), profile.name() == null ? "" : profile.name(),
                    Math.max(0, info.getLatency()), spectator);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    // ================================================================ S25.2 client assembly

    /**
     * 客户端订阅节流：OPEN / RENEW / CLOSE 最多每 5 tick 一个（20 tick/s → ≤4 次/秒）。
     * 调用方已经把“团队视图打开、非 VANILLA、非预览、连接存在”算成 eligible。
     */
    public static void clientSubscriptionTick(Minecraft minecraft, boolean eligible) {
        subscriptionTicks++;
        if (source.isPreview()) {
            // 模拟预览/命令预览期间绝不发任何订阅包（包括 CLOSE）；服务端旧租约最迟
            // 240 tick 自行回收，退出预览后由用户重新打开总览触发新的 OPEN。
            subscriptionOpen = false;
            nextRenewTick = 0L;
            return;
        }
        boolean canSend = minecraft != null && minecraft.player != null
                && minecraft.getConnection() != null;
        if (!canSend) {
            subscriptionOpen = false;
            return;
        }
        if (!eligible) {
            if (subscriptionOpen && canSendSubscriptionNow()) {
                sendSubscription(OverviewSubscribePayload.Action.CLOSE);
                subscriptionOpen = false;
                nextRenewTick = 0L;
            }
            return;
        }
        if (!subscriptionOpen) {
            if (canSendSubscriptionNow()) {
                sendSubscription(OverviewSubscribePayload.Action.OPEN);
                subscriptionOpen = true;
                lastSubscriptionSendTick = subscriptionTicks;
                nextRenewTick = subscriptionTicks + 100L;
            }
            return;
        }
        if (subscriptionTicks >= nextRenewTick && canSendSubscriptionNow()) {
            sendSubscription(OverviewSubscribePayload.Action.RENEW);
            lastSubscriptionSendTick = subscriptionTicks;
            nextRenewTick = subscriptionTicks + 100L;
        }
    }

    public static boolean subscriptionOpenForTest() {
        return subscriptionOpen;
    }

    private static boolean canSendSubscriptionNow() {
        return subscriptionTicks - lastSubscriptionSendTick >= 5L;
    }

    private static void sendSubscription(OverviewSubscribePayload.Action action) {
        ClientPacketDistributor.sendToServer(new OverviewSubscribePayload(action));
    }

    private static void resetSubscriptionState() {
        subscriptionOpen = false;
        subscriptionTicks = 0L;
        lastSubscriptionSendTick = Long.MIN_VALUE / 4;
        nextRenewTick = 0L;
    }

    private static List<BuildEntry> buildEntries(
            String opening, List<String> blessings, List<String> effects) {
        List<BuildEntry> out = new ArrayList<>();
        if (opening != null && !opening.isBlank()) {
            out.add(new BuildEntry(BuildEntryType.BLESSING, "overview:opening", opening, ""));
        }
        if (blessings != null) {
            for (int i = 0; i < blessings.size(); i++) {
                String text = blessings.get(i);
                if (text != null && !text.isBlank()) {
                    out.add(new BuildEntry(BuildEntryType.BLESSING,
                            "overview:blessing:" + i, text, ""));
                }
            }
        }
        if (effects != null) {
            for (int i = 0; i < effects.size(); i++) {
                String text = effects.get(i);
                if (text != null && !text.isBlank()) {
                    out.add(new BuildEntry(BuildEntryType.ROOM_EFFECT,
                            "overview:room:" + i, text, ""));
                }
            }
        }
        return List.copyOf(out);
    }

    private static PersonalSnapshot mergePersonal(
            PersonalSnapshot base, PersonalOverviewPayload payload) {
        PersonalOverviewPayload.PrivateResult privateResult = payload.result();
        int roleId = payload.lobby().roleId() >= 0 ? payload.lobby().roleId() : base.roleId();
        String fateId = payload.lobby().fateId().isBlank()
                ? base.fateId() : payload.lobby().fateId();
        String opening = payload.build().openingBlessing();
        List<PersonalOverviewPayload.RouteRoom> route = payload.build().route();
        List<String> blessings = payload.build().blessings();
        List<String> effects = payload.build().roomEffects();
        if (privateResult != null) {
            if (privateResult.roleId() >= 0) {
                roleId = privateResult.roleId();
            }
            if (!privateResult.fateId().isBlank()) {
                fateId = privateResult.fateId();
            }
            opening = privateResult.openingBlessing();
            route = privateResult.route();
            blessings = privateResult.blessings();
            effects = privateResult.roomEffects();
        }
        String trialRoute = String.join(" → ",
                route.stream().map(PersonalOverviewPayload.RouteRoom::title).toList());
        List<BuildEntry> entries = buildEntries(opening, blessings, effects);
        MemberIdentity oldIdentity = base.identity();
        MemberIdentity identity = new MemberIdentity(oldIdentity.memberId(), oldIdentity.uuid(),
                oldIdentity.name(), roleId, payload.lobby().state().ordinal(),
                oldIdentity.joinOrder(), oldIdentity.ping());
        double maxMana = Double.isFinite(payload.maxMana()) && payload.maxMana() > 0.0D
                ? payload.maxMana() : base.maxMana();
        double maxSanity = Double.isFinite(payload.maxSanity()) && payload.maxSanity() > 0.0D
                ? payload.maxSanity() : base.maxSanity();
        return new PersonalSnapshot(identity, base.vitals(), base.health(), base.maxHealth(),
                base.mana(), maxMana, base.sanity(), maxSanity, base.sanityLocked(),
                base.mindStage(), base.monster(), base.monsterPending(), roleId, base.awake(),
                base.taleModel(), fateId, trialRoute, entries, base.spells(),
                base.mainHandName(), base.mainHandJudges(), base.judgeTableSynced(),
                base.soulWeapons());
    }

    private static ResultSnapshot toResultSnapshot(
            TeamOverviewPayload.Result result, ResultSnapshot fallback) {
        if (result == null) {
            return fallback;
        }
        boolean completed = result.victory() || result.failed()
                || !result.reason().isBlank();
        return new ResultSnapshot(result.victory(), completed, result.reason(), fallback.route(),
                result.reachedRoom(), result.totalRooms(), 0, 0, 0, 0, 0,
                List.of(), List.of(), "");
    }

    /**
     * 纯客户端团队包拼装器（不依赖 Minecraft）：严格按会话/修订号丢弃旧包，按 kind 分块更新。
     * 公开给 OverviewSyncPrivacyTest 做旧 sessionId 丢弃验证。
     */
    public static final class TeamAssembler {
        private int sessionId = -1;
        private int revision = -1;
        private TeamOverviewPayload.Context context;
        private List<MemberIdentity> roster = List.of();
        private List<MemberVitals> vitals = List.of();
        private TeamOverviewPayload.Result result;
        private boolean rosterReceived;

        public synchronized boolean accept(TeamOverviewPayload payload) {
            if (payload == null || payload.sessionId() < 0 || payload.revision() < 0) {
                return false;
            }
            if (payload.sessionId() < sessionId) {
                return false;
            }
            if (payload.sessionId() > sessionId) {
                sessionId = payload.sessionId();
                revision = -1;
                context = null;
                roster = List.of();
                vitals = List.of();
                result = null;
                rosterReceived = false;
            }
            if (payload.revision() <= revision) {
                return false;
            }
            revision = payload.revision();
            switch (payload.kind()) {
                case CONTEXT -> context = payload.context();
                case ROSTER -> {
                    roster = List.copyOf(payload.roster());
                    rosterReceived = true;
                }
                case VITALS -> vitals = List.copyOf(payload.vitals());
                case RESULT -> result = payload.result();
            }
            return true;
        }

        public synchronized TeamSnapshot buildTeam(UUID selfUuid, LobbyState fallbackLobby) {
            if (context == null) {
                return null;
            }
            LobbyState selfLobby = fallbackLobby == null ? LobbyState.UNKNOWN : fallbackLobby;
            if (selfUuid != null) {
                for (MemberIdentity member : roster) {
                    if (selfUuid.equals(member.uuid())) {
                        selfLobby = member.lobbyState();
                        break;
                    }
                }
            }
            Map<Integer, MemberVitals> values = new LinkedHashMap<>();
            for (MemberVitals vitalsEntry : vitals) {
                values.put(vitalsEntry.memberId(), vitalsEntry);
            }
            // ROSTER 先到、VITALS 未到（或本页 VITALS 漏了某成员）时，绝不能拿空地图
            // 假装读到 0；为每个已公布成员补齐 255/UNKNOWN 占位，等 VITALS 包覆盖。
            for (MemberIdentity member : roster) {
                values.putIfAbsent(member.memberId(), new MemberVitals(member.memberId(),
                        MemberVitals.UNKNOWN, MemberVitals.UNKNOWN, MemberVitals.UNKNOWN,
                        member.lobbyState() == LobbyState.SPECTATING
                                ? MemberVitals.SPECTATOR : 0));
            }
            OverviewContext overviewContext = new OverviewContext(context.scene(), selfLobby,
                    context.featureFlags(), selfUuid);
            return new TeamSnapshot(overviewContext, roster, values);
        }

        public synchronized void reset() {
            sessionId = -1;
            revision = -1;
            context = null;
            roster = List.of();
            vitals = List.of();
            result = null;
            rosterReceived = false;
        }

        public synchronized int sessionId() {
            return sessionId;
        }

        public synchronized int revision() {
            return revision;
        }

        public synchronized TeamOverviewPayload.Context context() {
            return context;
        }

        public synchronized List<MemberIdentity> roster() {
            return roster;
        }

        public synchronized List<MemberVitals> vitals() {
            return vitals;
        }

        public synchronized TeamOverviewPayload.Result result() {
            return result;
        }
    }

    // ================================================================ 模拟数据源

    public static final class DemoOverviewSource implements OverviewDataSource {

        public static final long FIXED_SEED = 0xE25_1L;

        private final int count;
        private final OverviewScene scene;
        private final long seed;
        private final OverviewSnapshot snapshot;

        public DemoOverviewSource(int count, OverviewScene scene) {
            if (count < 1 || count > 96) {
                throw new IllegalArgumentException("count must be 1..96");
            }
            if (scene == null || scene == OverviewScene.NONE) {
                throw new IllegalArgumentException("scene must be LOBBY, TRIAL or RESULT");
            }
            this.count = count;
            this.scene = scene;
            this.seed = FIXED_SEED ^ (count * 1_009L) ^ (scene.ordinal() * 97L);
            this.snapshot = build();
        }

        @Override
        public OverviewSnapshot snapshot() {
            return snapshot;
        }

        @Override
        public boolean isPreview() {
            return true;
        }

        public int count() {
            return count;
        }

        public OverviewScene scene() {
            return scene;
        }

        public long seed() {
            return seed;
        }

        private OverviewSnapshot build() {
            Random random = new Random(seed);
            UUID selfUuid = UUID.nameUUIDFromBytes(
                    ("ew-demo-self-" + count + "-" + scene.name()).getBytes(StandardCharsets.UTF_8));
            List<MemberIdentity> members = new ArrayList<>(count);
            Map<Integer, MemberVitals> vitals = new LinkedHashMap<>();
            for (int i = 0; i < count; i++) {
                int statusPattern = i % 14;
                LobbyState lobbyState;
                if (statusPattern == 6) {
                    lobbyState = LobbyState.SPECTATING;
                } else if (scene == OverviewScene.LOBBY) {
                    lobbyState = switch (i % 6) {
                        case 1 -> LobbyState.CONFIGURED;
                        case 2 -> LobbyState.SELECTING;
                        case 3 -> LobbyState.PRESENT;
                        case 4 -> LobbyState.READY;
                        case 5 -> LobbyState.CONFIGURED;
                        default -> LobbyState.READY;
                    };
                } else {
                    lobbyState = LobbyState.READY;
                }
                UUID uuid = i == 0 ? selfUuid : UUID.nameUUIDFromBytes(
                        ("ew-demo-member-" + count + "-" + scene.name() + "-" + i)
                                .getBytes(StandardCharsets.UTF_8));
                String name = i == 0 ? "你（模拟）" : "旅客 " + String.format("%02d", i + 1);
                int roleId = i % 5; // 0..4 覆盖全部 5 个古职业
                int ping = lobbyState == LobbyState.SPECTATING ? -1 : 14 + random.nextInt(160);
                MemberIdentity identity = new MemberIdentity(i, uuid, name, roleId,
                        lobbyState.ordinal(), i, ping);
                members.add(identity);
                vitals.put(i, demoVitals(i, statusPattern));
            }

            List<OverviewFeature> features = switch (scene) {
                case LOBBY -> List.of(OverviewFeature.RELICS, OverviewFeature.CURRENCY);
                case TRIAL, RESULT -> List.of(OverviewFeature.values());
                default -> List.of();
            };
            int featureMask = OverviewFeature.maskOf(features.toArray(OverviewFeature[]::new));
            LobbyState contextLobby = members.get(0).lobbyState();
            OverviewContext context = new OverviewContext(scene, contextLobby, featureMask, selfUuid);

            MemberIdentity self = members.get(0);
            MemberVitals selfVitals = vitals.get(0);
            Fate fate = Fate.values()[Math.floorMod(random.nextInt(), Fate.values().length)];
            String taleModel = count % 2 == 0 ? "采集中" : "多向共鸣";

            String trialRoute = switch (scene) {
                case TRIAL -> "接入大厅 → 供能阵列 → 封存库 → 核心区";
                case RESULT -> "接入大厅 → 孵化室 → 修复舱 → 封存库 → 核心区";
                default -> "";
            };
            List<BuildEntry> builds = scene == OverviewScene.LOBBY ? List.of() : List.of(
                    new BuildEntry(BuildEntryType.BLESSING, "demo:shell", "石肤", "受到的伤害 −20%"),
                    new BuildEntry(BuildEntryType.BLESSING, "demo:focus", "回流", "每次清场恢复 25 精神力"),
                    new BuildEntry(BuildEntryType.ROOM_EFFECT, "demo:vault", "封存库",
                            "本局伤害 +20%"),
                    new BuildEntry(BuildEntryType.RELIC, "demo:relic", "霜环遗物", "已解析的遗物条目"),
                    new BuildEntry(BuildEntryType.CURSE, "demo:pact", "血契余响", "受到的伤害 +25%"),
                    new BuildEntry(BuildEntryType.TEMPORARY, "demo:surge", "灵泉余韵",
                            "每秒恢复 2 精神力（本局）"),
                    new BuildEntry(BuildEntryType.OTHER, "demo:token", "补给凭据", "可用次数 2"));

            List<SpellEntry> spells = new ArrayList<>();
            String[] spellNames = {
                    "奥术飞弹", "火焰连弹", "冰霜领域", "棱光连弹", "圣光护盾", "雷鸣冲击",
                    "暗影弹丸", "雷霆波", "霜环脉冲", "余烬阵", "回声矛", "净化星",
                    "碎冰锥", "炽焰环", "静默域", "折光盾"
            };
            int[] xpPattern = {0, 3, 5, 9, 15, 20, 30};
            for (int i = 0; i < spellNames.length; i++) {
                spells.add(new SpellEntry("ew:demo/" + i, spellNames[i], xpPattern[i % xpPattern.length]));
            }

            List<SoulWeaponStatus> soulWeapons = List.of(
                    new SoulWeaponStatus("主手", "CloudScythe", "Cloud (クラウド)", false),
                    new SoulWeaponStatus("副手", "ZeroDagger", "Zero", true),
                    new SoulWeaponStatus("背包 #2", "ZeroDagger", "Zero", false));

            double health = roundOne(20.0D * selfVitals.hpPct() / 100.0D);
            PersonalSnapshot personal = new PersonalSnapshot(
                    self,
                    selfVitals,
                    health,
                    20.0D,
                    roundOne(100.0D * selfVitals.mpPct() / 100.0D),
                    100.0D,
                    roundOne(100.0D * selfVitals.sanPct() / 100.0D),
                    100.0D,
                    false,
                    0,
                    false,
                    false,
                    self.roleId(),
                    true,
                    taleModel,
                    fate.name(),
                    trialRoute,
                    builds,
                    spells,
                    "Cloud (クラウド)",
                    List.of("狂乱", "绝望", "代价"),
                    true,
                    soulWeapons);

            ResultSnapshot result = scene == OverviewScene.RESULT
                    ? new ResultSnapshot(true, true, "回响试炼 · 通关", trialRoute, 6, 6, 37,
                    1_240, 318, 1, 2, List.of("石肤", "回流"), List.of("霜环遗物"),
                    "全队抵达核心区并击退回响巨兽。")
                    : ResultSnapshot.empty();
            return new OverviewSnapshot(new TeamSnapshot(context, members, vitals), personal, result);
        }

        private static MemberVitals demoVitals(int memberId, int pattern) {
            return switch (pattern) {
                case 0 -> new MemberVitals(memberId, 86, 72, 82, 0);
                case 1 -> new MemberVitals(memberId, 17, 50, 65, MemberVitals.CRITICAL_HP);
                case 2 -> new MemberVitals(memberId, 74, 45, 12, MemberVitals.LOW_SANITY);
                case 3 -> new MemberVitals(memberId, 58, 40, 55, MemberVitals.SANITY_LOCKED);
                case 4 -> new MemberVitals(memberId, 42, 20, 3,
                        MemberVitals.MONSTER | MemberVitals.LOW_SANITY);
                case 5 -> new MemberVitals(memberId, 0, 15, 8,
                        MemberVitals.DOWNED | MemberVitals.CRITICAL_HP);
                case 6 -> new MemberVitals(memberId, 255, 255, 255, MemberVitals.SPECTATOR);
                case 7 -> new MemberVitals(memberId, 62, 30, 22,
                        MemberVitals.LOW_SANITY | MemberVitals.SANITY_LOCKED);
                case 8 -> new MemberVitals(memberId, 91, 80, 90, 0);
                case 9 -> new MemberVitals(memberId, 0, 0, 0, MemberVitals.DEAD);
                case 10 -> new MemberVitals(memberId, 255, 255, 255, MemberVitals.DISCONNECTED);
                case 11 -> new MemberVitals(memberId, 77, 66, 70, 0);
                case 12 -> new MemberVitals(memberId, 12, 60, 40, MemberVitals.CRITICAL_HP);
                default -> new MemberVitals(memberId, 100, 95, 100, 0);
            };
        }

        private static double roundOne(double value) {
            return Math.round(value * 10.0D) / 10.0D;
        }
    }
}
