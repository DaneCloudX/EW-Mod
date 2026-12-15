package com.ew.ew.overview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * S25 公共只读展示模型。
 *
 * <p>这个包只描述“要展示什么”，不读取或写入游戏状态，也刻意不依赖任何客户端类，
 * 因而可以放在专用服务端的安全公共包里做单测。古职业与 Tale 模型称谓是两份独立数据，
 * 这里不提供任何从一方推导另一方的捷径。
 */
public final class OverviewModel {

    private OverviewModel() {
    }

    public enum OverviewScene {
        NONE, LOBBY, TRIAL, RESULT
    }

    /** 场景可用信息的位标志。 */
    public enum OverviewFeature {
        TRIAL_ROOM(1),
        TRIAL_ROUTE(1 << 1),
        BLESSINGS(1 << 2),
        RELICS(1 << 3),
        CURRENCY(1 << 4),
        ACTS(1 << 5),
        REST(1 << 6),
        REVIVAL(1 << 7),
        CONTRIBUTION(1 << 8);

        private final int bit;

        OverviewFeature(int bit) {
            this.bit = bit;
        }

        public int bit() {
            return bit;
        }

        /** {@link #bit()} 的同义入口，方便调用方把标志当作掩码使用。 */
        public int mask() {
            return bit;
        }

        public static int maskOf(OverviewFeature... features) {
            int mask = 0;
            if (features != null) {
                for (OverviewFeature feature : features) {
                    if (feature != null) {
                        mask |= feature.bit;
                    }
                }
            }
            return mask;
        }

        public static int allMask() {
            int mask = 0;
            for (OverviewFeature feature : values()) {
                mask |= feature.bit;
            }
            return mask;
        }

        public static boolean isSet(int mask, OverviewFeature feature) {
            return feature != null && (mask & feature.bit) != 0;
        }
    }

    public enum LobbyState {
        PRESENT, SELECTING, CONFIGURED, READY, SPECTATING, UNKNOWN
    }

    public enum TeamTabMode {
        VANILLA, ENHANCED, TALE, AUTO
    }

    public enum SortMode {
        STABLE, ALERT_FIRST
    }

    public enum PersonalMode {
        HOLD, TOGGLE
    }

    public enum BuildEntryType {
        BLESSING, ROOM_EFFECT, RELIC, CURSE, TEMPORARY, OTHER
    }

    /** 团队总览的当前场景、大厅状态、可用信息位与本地玩家标识。 */
    public record OverviewContext(OverviewScene scene, LobbyState lobbyState, int features, UUID selfUuid) {
        public OverviewContext {
            scene = scene == null ? OverviewScene.NONE : scene;
            lobbyState = lobbyState == null ? LobbyState.UNKNOWN : lobbyState;
            features &= OverviewFeature.allMask();
        }

        public OverviewContext(OverviewScene scene, LobbyState lobbyState, int features) {
            this(scene, lobbyState, features, null);
        }

        public boolean has(OverviewFeature feature) {
            return OverviewFeature.isSet(features, feature);
        }
    }

    /**
     * 团队成员身份。
     *
     * <p>{@code roleId} 是 {@link com.ew.ew.player.PathRole} 的序号，-1 表示未知/未立誓；
     * {@code participationState} 是 {@link LobbyState} 的序号。姓名只用于显示，排序兜底永远看 UUID。
     */
    public record MemberIdentity(
            int memberId,
            UUID uuid,
            String name,
            int roleId,
            int participationState,
            int joinOrder,
            int ping) {
        public static final int ROLE_NONE = -1;

        public MemberIdentity {
            uuid = uuid == null ? new UUID(0L, 0L) : uuid;
            name = name == null ? "" : name;
        }

        public LobbyState lobbyState() {
            LobbyState[] states = LobbyState.values();
            return participationState >= 0 && participationState < states.length
                    ? states[participationState] : LobbyState.UNKNOWN;
        }
    }

    /**
     * 成员生命 / 精神力 / 理智百分比与状态位。
     *
     * <p>0..100 才是有效百分比；{@link #UNKNOWN} (255) 表示客户端没有拿到这个值，
     * 展示端只能画“—”，不能拿 0 或 50 之类的假值替代。
     */
    public record MemberVitals(int memberId, int hpPct, int mpPct, int sanPct, int statusBits) {
        public static final int UNKNOWN = 255;
        public static final int CRITICAL_HP = 1;
        public static final int LOW_SANITY = 1 << 1;
        public static final int SANITY_LOCKED = 1 << 2;
        public static final int DOWNED = 1 << 3;
        public static final int DEAD = 1 << 4;
        public static final int SPECTATOR = 1 << 5;
        public static final int DISCONNECTED = 1 << 6;
        public static final int MONSTER = 1 << 7;
        public static final int ALL_STATUS = CRITICAL_HP | LOW_SANITY | SANITY_LOCKED | DOWNED | DEAD
                | SPECTATOR | DISCONNECTED | MONSTER;

        public MemberVitals {
            hpPct = normalizePercent(hpPct);
            mpPct = normalizePercent(mpPct);
            sanPct = normalizePercent(sanPct);
            statusBits &= ALL_STATUS;
        }

        public static int normalizePercent(int value) {
            return value == UNKNOWN || value >= 0 && value <= 100 ? value : UNKNOWN;
        }

        public boolean has(int flag) {
            return (statusBits & flag) != 0;
        }

        public boolean hpKnown() {
            return hpPct != UNKNOWN;
        }

        public boolean manaKnown() {
            return mpPct != UNKNOWN;
        }

        public boolean sanityKnown() {
            return sanPct != UNKNOWN;
        }
    }

    /** 只读团队快照；集合在构造时复制成不可修改快照。 */
    public record TeamSnapshot(
            OverviewContext context,
            List<MemberIdentity> members,
            Map<Integer, MemberVitals> vitals) {
        public TeamSnapshot {
            context = context == null
                    ? new OverviewContext(OverviewScene.NONE, LobbyState.UNKNOWN, 0, null)
                    : context;
            members = members == null ? List.of() : List.copyOf(members);
            Map<Integer, MemberVitals> copy = new LinkedHashMap<>();
            if (vitals != null) {
                copy.putAll(vitals);
            }
            vitals = Collections.unmodifiableMap(copy);
        }

        public MemberVitals vitalsFor(int memberId) {
            return vitals.get(memberId);
        }

        public MemberVitals vitalsFor(MemberIdentity member) {
            return member == null ? null : vitals.get(member.memberId());
        }

        public static TeamSnapshot empty(OverviewScene scene, UUID selfUuid) {
            return new TeamSnapshot(new OverviewContext(scene, LobbyState.UNKNOWN, 0, selfUuid),
                    List.of(), Map.of());
        }
    }

    /** 构筑/试炼效果的一条只读展示项。 */
    public record BuildEntry(BuildEntryType type, String id, String label, String detail) {
        public BuildEntry {
            type = type == null ? BuildEntryType.OTHER : type;
            id = id == null ? "" : id;
            label = label == null ? "" : label;
            detail = detail == null ? "" : detail;
        }
    }

    /** 已掌握构式与熟练度经验（等级与下一档阈值由公共模型计算）。 */
    public record SpellEntry(String id, String name, int xp) {
        public static final int MAX_XP = 30;

        public SpellEntry {
            id = id == null ? "" : id;
            name = name == null ? "" : name;
            xp = Math.clamp(xp, 0, MAX_XP);
        }

        public int level() {
            return xp >= 30 ? 3 : xp >= 15 ? 2 : xp >= 5 ? 1 : 0;
        }

        public int nextLevelXp() {
            return switch (level()) {
                case 0 -> 5;
                case 1 -> 15;
                default -> 30;
            };
        }
    }

    /** 一件身上灵魂武器的展示状态；封印位来自物品组件，绝不从名字猜测。 */
    public record SoulWeaponStatus(String location, String kind, String name, boolean sealed) {
        public SoulWeaponStatus {
            location = location == null ? "" : location;
            kind = kind == null ? "" : kind;
            name = name == null ? "" : name;
        }
    }

    /**
     * 个人双页快照。
     *
     * <p>{@code roleId/awake} 与 {@code taleModel} 完全独立：前者是玩家主动选择的古职业，
     * 后者只是 Tale 采集展示的称谓。{@code health/mana/sanity} 都是数据源给出的原始值，
     * 不经过 HUD 的平滑插值。
     */
    public record PersonalSnapshot(
            MemberIdentity identity,
            MemberVitals vitals,
            double health,
            double maxHealth,
            double mana,
            double maxMana,
            double sanity,
            double maxSanity,
            boolean sanityLocked,
            int mindStage,
            boolean monster,
            boolean monsterPending,
            int roleId,
            boolean awake,
            String taleModel,
            String fateId,
            String trialRoute,
            List<BuildEntry> buildEntries,
            List<SpellEntry> spells,
            String mainHandName,
            List<String> mainHandJudges,
            boolean judgeTableSynced,
            List<SoulWeaponStatus> soulWeapons) {
        public PersonalSnapshot {
            identity = identity == null ? new MemberIdentity(-1, new UUID(0L, 0L), "", -1,
                    LobbyState.UNKNOWN.ordinal(), 0, -1) : identity;
            vitals = vitals == null ? new MemberVitals(identity.memberId(), 255, 255, 255, 0) : vitals;
            taleModel = taleModel == null ? "" : taleModel;
            fateId = fateId == null ? "" : fateId;
            trialRoute = trialRoute == null ? "" : trialRoute;
            buildEntries = buildEntries == null ? List.of() : List.copyOf(buildEntries);
            spells = spells == null ? List.of() : List.copyOf(spells);
            mainHandName = mainHandName == null ? "" : mainHandName;
            mainHandJudges = mainHandJudges == null ? List.of() : List.copyOf(mainHandJudges);
            soulWeapons = soulWeapons == null ? List.of() : List.copyOf(soulWeapons);
            mindStage = Math.clamp(mindStage, 0, 3);
        }

        public static PersonalSnapshot empty(UUID selfUuid) {
            MemberIdentity blank = new MemberIdentity(-1, selfUuid, "", -1,
                    LobbyState.UNKNOWN.ordinal(), 0, -1);
            return new PersonalSnapshot(blank, new MemberVitals(-1, 255, 255, 255, 0),
                    0, 0, 0, 0, 0, 0, false, 0, false, false, -1, false,
                    "", "", "", List.of(), List.of(), "", List.of(), false, List.of());
        }

        public boolean hasTrialSummary() {
            if (!trialRoute.isBlank()) {
                return true;
            }
            for (BuildEntry entry : buildEntries) {
                if (entry.type() == BuildEntryType.BLESSING) {
                    return true;
                }
            }
            return false;
        }

        public List<BuildEntry> entriesOf(BuildEntryType type) {
            List<BuildEntry> result = new ArrayList<>();
            for (BuildEntry entry : buildEntries) {
                if (entry.type() == type) {
                    result.add(entry);
                }
            }
            return List.copyOf(result);
        }
    }

    /** 结算页的只读汇总；没有网络包时保持空值，展示端自然隐藏对应区域。 */
    public record ResultSnapshot(
            boolean victory,
            boolean completed,
            String outcome,
            String route,
            int roomsCleared,
            int totalRooms,
            int contribution,
            int damageDealt,
            int damageTaken,
            int downs,
            int revivals,
            List<String> blessings,
            List<String> relics,
            String summary) {
        public ResultSnapshot {
            outcome = outcome == null ? "" : outcome;
            route = route == null ? "" : route;
            blessings = blessings == null ? List.of() : List.copyOf(blessings);
            relics = relics == null ? List.of() : List.copyOf(relics);
            summary = summary == null ? "" : summary;
        }

        public static ResultSnapshot empty() {
            return new ResultSnapshot(false, false, "", "", 0, 0, 0, 0, 0, 0, 0,
                    List.of(), List.of(), "");
        }
    }

    /** 一次总览刷新所需的完整只读快照。 */
    public record OverviewSnapshot(TeamSnapshot team, PersonalSnapshot personal, ResultSnapshot result) {
        public OverviewSnapshot {
            team = team == null ? TeamSnapshot.empty(OverviewScene.NONE, null) : team;
            personal = personal == null ? PersonalSnapshot.empty(team.context().selfUuid()) : personal;
            result = result == null ? ResultSnapshot.empty() : result;
        }

        public static OverviewSnapshot empty(OverviewScene scene) {
            return new OverviewSnapshot(TeamSnapshot.empty(scene, null),
                    PersonalSnapshot.empty(null), ResultSnapshot.empty());
        }

        public OverviewContext context() {
            return team.context();
        }

        public List<MemberIdentity> members() {
            return team.members();
        }

        public Map<Integer, MemberVitals> vitals() {
            return team.vitals();
        }
    }
}
