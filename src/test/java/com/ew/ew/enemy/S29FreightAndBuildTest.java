package com.ew.ew.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyProfile.Entry;
import com.ew.ew.trial.RunBuildState;
import com.ew.ew.trial.RunBuildState.Archetype;
import com.ew.ew.trial.TrialRun;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomDevices.BrokenStructure;
import com.ew.ew.trial.room.RoomDevices.CachePickup;
import com.ew.ew.trial.room.RoomDevices.DeviceState;
import com.ew.ew.trial.room.RoomDevices.DeviceType;
import com.ew.ew.trial.room.RoomDevices.DeviceView;
import com.ew.ew.trial.room.RoomDevices.Events;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * S29 0.29.0-alpha：M10 崩解者、M11 拾取者、R4 白名单运输井与 RunBuildState 四流派构筑。
 */
class S29FreightAndBuildTest {

    private static final double EPS = 1.0E-9D;
    private static final Path MAIN_SRC = Path.of("src/main/java/com/ew/ew");

    // ============================================================ 两名新敌人

    @Test
    void s29EnemyProfilesPosesVariantAndZeroManaRulesAreFrozen() {
        assertEquals(20, EnemyKind.values().length);
        assertEntry(EnemyKind.M10_BREAKER, 68.0D, 0.20D, 13.0D, 0, 22, 30,
                3.6D, 3.2D);
        assertEntry(EnemyKind.M11_SCAVENGER, 28.0D, 0.34D, 5.0D, 0, 10, 16,
                2.5D, 2.2D);
        for (EnemyKind kind : List.of(EnemyKind.M10_BREAKER, EnemyKind.M11_SCAVENGER)) {
            Entry e = EnemyProfile.of(kind);
            assertTrue(e.zeroMana(), kind + " must never cast");
            assertEquals(0.0D, e.spellDamage(), EPS);
            assertEquals(0.0D, e.manaStart(), EPS);
            assertEquals(0.0D, e.manaRegenPerTick(), EPS);
            assertEquals(0.0D, e.castManaCost(), EPS);
            assertTrue(e.triggerRange() < e.reach(), kind + " trigger must be strictly inside reach");
            assertTrue(kind.implemented());
            assertFalse(kind.isRelcAutomaton());
            assertFalse(kind.isZeroManaAutomaton());
            assertFalse(kind.isPassive());
            assertEquals(kind, EnemyProfile.variantOf(kind), "S29 kinds have no variant");
        }
        assertEquals("m10_breaker", EnemyKind.M10_BREAKER.id());
        assertEquals("m11_scavenger", EnemyKind.M11_SCAVENGER.id());

        for (CombatPose pose : List.of(CombatPose.BREAKER_STOMP, CombatPose.BREAKER_SLAM,
                CombatPose.SCAVENGER_SPRINT, CombatPose.SCAVENGER_STRIKE)) {
            assertEquals(pose, CombatPose.byName(pose.name()));
            assertFalse(pose.isCast());
        }
        assertTrue(EnemyProfile.playableIds().containsAll(List.of(
                "m10_breaker", "m11_scavenger")));
    }

    private static void assertEntry(EnemyKind kind, double hp, double speed, double attack,
                                    int tier, int windup, int cooldown, double reach, double trigger) {
        Entry e = EnemyProfile.of(kind);
        assertEquals(kind, e.kind());
        assertEquals(hp, e.maxHealth(), EPS);
        assertEquals(speed, e.moveSpeed(), EPS);
        assertEquals(attack, e.attackDamage(), EPS);
        assertEquals(0.0D, e.spellDamage(), EPS);
        assertEquals(0.0D, e.manaMax(), EPS);
        assertEquals(0.0D, e.manaStart(), EPS);
        assertEquals(100.0D, e.sanityMax(), EPS);
        assertEquals(tier, e.tierCap());
        assertEquals(windup, e.windupTicks());
        assertEquals(cooldown, e.cooldownTicks());
        assertEquals(reach, e.reach(), EPS);
        assertEquals(trigger, e.triggerRange(), EPS);
        assertEquals(0.0D, e.castManaCost(), EPS);
        assertEquals(0.0D, e.castRange(), EPS);
        assertEquals(0.0D, e.manaRegenPerTick(), EPS);
    }

    @Test
    void s29EntityHooksBuildBuffsAndForbiddenExplosionOrInventoryTheftAreGuarded() throws IOException {
        String entity = Files.readString(MAIN_SRC.resolve("enemy/TrialHumanoid.java"),
                StandardCharsets.UTF_8);
        String goals = Files.readString(MAIN_SRC.resolve("enemy/EnemyGoals.java"),
                StandardCharsets.UTF_8);
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);
        String devices = Files.readString(MAIN_SRC.resolve("trial/room/RoomDevices.java"),
                StandardCharsets.UTF_8);

        assertTrue(entity.contains("FLAG_SCAVENGER_BUFFED = 1 << 6"));
        assertTrue(entity.contains("public boolean isScavengerBuffed()"));
        assertTrue(entity.contains("SCAVENGER_BUFF_TICKS = 200"));
        assertTrue(entity.contains("SCAVENGER_BUFF_DAMAGE_MULT = 1.35F"));
        assertTrue(entity.contains("SCAVENGER_BUFF_SPEED_MULT = 1.25D"));
        assertTrue(entity.contains("public void setBreakerSlamHandler("));
        assertTrue(entity.contains("public void notifyBreakerSlam("));
        assertTrue(entity.contains("setScavengerCacheTarget("));
        assertTrue(entity.contains("getScavengerCacheTarget()"));
        assertTrue(entity.contains("setScavengerConsumeHandler("));
        assertTrue(entity.contains("setScavengerDoubleLootHandler("));
        assertTrue(entity.contains("public void grantScavengerBuff()"));
        assertTrue(entity.contains("SoundEvents.AMETHYST_CLUSTER_BREAK"));
        assertTrue(entity.contains("SoundEvents.PLAYER_LEVELUP"));
        assertTrue(entity.contains("case M10_BREAKER -> 0.75D"));
        assertTrue(entity.contains("kind == EnemyKind.M10_BREAKER ? 1.26D"));
        assertTrue(entity.contains("case M10_BREAKER -> new ItemStack(Items.NETHERITE_AXE)"));
        assertTrue(entity.contains("case M11_SCAVENGER -> new ItemStack(Items.GOLDEN_SWORD)"));
        assertTrue(entity.contains("this.scavengerDoubleLootHandler.accept(killer, this)"));

        assertTrue(goals.contains("private void tickBreaker(LivingEntity target)"));
        assertTrue(goals.contains("private void tickScavenger(LivingEntity target)"));
        assertTrue(goals.contains("CombatPose.BREAKER_SLAM"));
        assertTrue(goals.contains("CombatPose.BREAKER_STOMP"));
        assertTrue(goals.contains("CombatPose.SCAVENGER_SPRINT"));
        assertTrue(goals.contains("CombatPose.SCAVENGER_STRIKE"));
        assertTrue(goals.contains("SoundEvents.ANVIL_LAND"));
        assertTrue(goals.contains("SoundEvents.STONE_BREAK"));
        assertTrue(goals.contains("this.mob.notifyBreakerSlam(impact)"));
        assertTrue(goals.contains("this.mob.notifyScavengerConsume(cache)"));
        assertTrue(goals.contains("TrialHumanoid.SCAVENGER_BUFF_DAMAGE_MULT"));
        assertTrue(goals.contains("2.2D"));
        assertTrue(goals.contains("2.1D"));

        assertTrue(runtime.contains("setBreakerSlamHandler(this::onBreakerSlam)"));
        assertTrue(runtime.contains("setScavengerConsumeHandler(this::onScavengerConsume)"));
        assertTrue(runtime.contains("setScavengerDoubleLootHandler(this::onScavengerDoubleLoot)"));
        assertTrue(runtime.contains("events.cachePickups()"));
        assertTrue(runtime.contains("RoomDevices.CACHE_MANA"));
        assertTrue(runtime.contains("SCAVENGER_DOUBLE_MANA"));
        assertTrue(runtime.contains("grantBuildRank(player)"));
        assertTrue(runtime.contains("buildState.grantBonusUpgrade(spec.seed())"));
        assertTrue(runtime.contains("devices.onBreakerSlam(impact.x, impact.y, impact.z)"));
        assertTrue(devices.contains("public Events onBreakerSlam("));

        // 红线：白名单结构绝不被自由爆炸破坏；M11 的代码绝不触碰玩家背包 / 货币。
        for (String source : List.of(entity, goals, runtime, devices)) {
            assertFalse(source.contains("level.explode"), "no free vanilla explosion allowed");
            assertFalse(source.contains(".getInventory("), "M11 must not steal player inventory");
            assertFalse(source.contains("getInventory()."), "M11 must not steal player inventory");
        }
        assertFalse(entity.contains("player.getInventory"));
        assertFalse(runtime.contains("player.getInventory"));
    }

    // ============================================================ RunBuildState

    @Test
    void buildGiftMappingMaxRankResetAndDeterministicBonusUpgradeWork() {
        assertEquals(3, RunBuildState.MAX_RANK);
        assertEquals(Archetype.COUNTER_MELEE, Archetype.byId("melee"));
        assertEquals(Archetype.SPELL_CYCLE, Archetype.byId("spell"));
        assertEquals(Archetype.LOW_SANITY, Archetype.byId("sanity"));
        assertEquals(Archetype.SUSTAIN_GUARD, Archetype.byId("sustain"));
        assertNull(Archetype.byId("unknown"));
        assertEquals("近战反制", Archetype.COUNTER_MELEE.title());

        for (TrialRun.Gift gift : TrialRun.Gift.values()) {
            RunBuildState state = new RunBuildState();
            Archetype expected = switch (gift) {
                case EDGE -> Archetype.COUNTER_MELEE;
                case PACT -> Archetype.LOW_SANITY;
                case SURGE, FOCUS -> Archetype.SPELL_CYCLE;
                case SHELL, SPRING, MEND -> Archetype.SUSTAIN_GUARD;
            };
            assertEquals(expected, state.applyGift(gift), gift.name());
            assertEquals(1, state.totalRanks());
            assertEquals(1, state.rank(expected));
        }

        RunBuildState capped = new RunBuildState();
        assertEquals(1, capped.addRank(Archetype.COUNTER_MELEE));
        assertEquals(2, capped.addRank(Archetype.COUNTER_MELEE));
        assertEquals(3, capped.addRank(Archetype.COUNTER_MELEE));
        assertEquals(3, capped.addRank(Archetype.COUNTER_MELEE));
        assertEquals(3, capped.totalRanks());
        assertTrue(capped.summary().contains("近战反制 Lv.3"));
        assertTrue(capped.summary().contains("施法循环 Lv.0"));
        assertEquals(0, capped.rank(null));

        // 确定性：同样的等级分布 + seed => 同样的 +1 流派。
        RunBuildState first = new RunBuildState();
        RunBuildState second = new RunBuildState();
        Archetype firstPick = first.grantBonusUpgrade(0x55L);
        Archetype secondPick = second.grantBonusUpgrade(0x55L);
        assertNotNull(firstPick);
        assertEquals(firstPick, secondPick);
        assertEquals(1, first.totalRanks());
        assertEquals(1, first.rank(firstPick));

        // 优先推进有效等级最高的未满级流派。
        RunBuildState highest = new RunBuildState();
        highest.addRank(Archetype.SPELL_CYCLE);
        assertEquals(Archetype.SPELL_CYCLE, highest.grantBonusUpgrade(987654321L));
        assertEquals(2, highest.rank(Archetype.SPELL_CYCLE));
        assertEquals(Archetype.SPELL_CYCLE, highest.grantBonusUpgrade(1L));
        assertEquals(3, highest.rank(Archetype.SPELL_CYCLE));
        Archetype afterCap = highest.grantBonusUpgrade(0L);
        assertNotNull(afterCap);
        assertTrue(afterCap != Archetype.SPELL_CYCLE, "full archetype is skipped");
        assertEquals(4, highest.totalRanks());

        for (Archetype archetype : Archetype.values()) {
            while (highest.rank(archetype) < RunBuildState.MAX_RANK) {
                highest.addRank(archetype);
            }
        }
        assertEquals(12, highest.totalRanks());
        assertNull(highest.grantBonusUpgrade(1L), "all four full -> no free rank");

        highest.reset();
        assertEquals(0, highest.totalRanks());
        for (Archetype archetype : Archetype.values()) {
            assertEquals(0, highest.rank(archetype));
        }
        assertTrue(highest.summary().contains("近战反制 Lv.0"));
    }

    @Test
    void buildStateDamageManaSanityAndClearFormulasMatchEveryRank() {
        RunBuildState state = new RunBuildState();
        assertEquals(1.0F, state.meleeDamageMultiplier(false), 1.0E-6F);
        assertEquals(1.0F, state.meleeDamageMultiplier(true), 1.0E-6F);
        for (int rank = 1; rank <= 3; rank++) {
            state.addRank(Archetype.COUNTER_MELEE);
            float base = 1.0F + 0.08F * rank;
            float punish = switch (rank) {
                case 1 -> 1.20F;
                case 2 -> 1.32F;
                default -> 1.45F;
            };
            assertEquals(base, state.meleeDamageMultiplier(false), 1.0E-5F, "melee rank " + rank);
            assertEquals(base * punish, state.meleeDamageMultiplier(true), 1.0E-5F,
                    "punishable rank " + rank);
        }
        assertFalse(state.addRank(Archetype.COUNTER_MELEE) > RunBuildState.MAX_RANK);

        RunBuildState spell = new RunBuildState();
        assertEquals(0.0F, spell.spellHitManaRefund(), 1.0E-6F);
        assertEquals(0, spell.extraManaRegenPerSecond());
        float[] refunds = {0.0F, 4.0F, 7.0F, 10.0F};
        for (int rank = 1; rank <= 3; rank++) {
            spell.addRank(Archetype.SPELL_CYCLE);
            assertEquals(refunds[rank], spell.spellHitManaRefund(), 1.0E-6F);
            assertEquals(rank, spell.extraManaRegenPerSecond());
        }

        RunBuildState low = new RunBuildState();
        for (int rank = 0; rank <= 3; rank++) {
            if (rank > 0) {
                low.addRank(Archetype.LOW_SANITY);
            }
            float light = new float[]{1.0F, 1.15F, 1.25F, 1.35F}[rank];
            float deep = new float[]{1.0F, 1.30F, 1.47F, 1.65F}[rank];
            assertEquals(1.0F, low.lowSanityDamageMultiplier(0.70D), 1.0E-6F);
            assertEquals(1.0F, low.lowSanityDamageMultiplier(0.95D), 1.0E-6F);
            assertEquals(light, low.lowSanityDamageMultiplier(0.699D), 1.0E-5F);
            assertEquals(light, low.lowSanityDamageMultiplier(0.40D), 1.0E-5F);
            assertEquals(deep, low.lowSanityDamageMultiplier(0.399D), 1.0E-5F);
        }
        assertEquals(1.0F, low.lowSanityDamageMultiplier(Double.NaN), 1.0E-6F);

        RunBuildState tank = new RunBuildState();
        float[] incoming = {1.0F, 0.90F, 0.82F, 0.75F};
        float[] health = {0.0F, 3.0F, 5.0F, 8.0F};
        double[] sanity = {0.0D, 8.0D, 14.0D, 20.0D};
        for (int rank = 0; rank <= 3; rank++) {
            if (rank > 0) {
                tank.addRank(Archetype.SUSTAIN_GUARD);
            }
            assertEquals(incoming[rank], tank.incomingDamageMultiplier(), 1.0E-6F);
            assertEquals(health[rank], tank.clearBonusHealth(), 1.0E-6F);
            assertEquals(sanity[rank], tank.clearBonusSanity(), 1.0E-6F);
        }
    }

    // ============================================================ R4 plan / navigation

    @Test
    void r4PlanKeepsVaultMappingAndRotatesOnlyViaResolveSiteKind() {
        assertEquals(RoomPlan.RoomKind.R2_POWER,
                RoomPlan.forSite(TrialRun.Room.VAULT), "S26/27/28 regression contract");
        assertEquals(RoomPlan.RoomKind.R4_FREIGHT_SHAFT,
                RoomPlan.resolveSiteKind(TrialRun.Room.VAULT, RoomPlan.r4DebugSeed()));
        long r4Seed = RoomPlan.r4DebugSeed();
        assertTrue(RoomPlan.vaultUsesFreightShaft(r4Seed));
        boolean sawFreight = false;
        boolean sawPower = false;
        for (long seed = 0; seed < 128; seed++) {
            boolean freight = RoomPlan.vaultUsesFreightShaft(seed);
            assertEquals(freight, RoomPlan.vaultUsesFreightShaft(seed));
            assertEquals(freight ? RoomPlan.RoomKind.R4_FREIGHT_SHAFT : RoomPlan.RoomKind.R2_POWER,
                    RoomPlan.resolveSiteKind(TrialRun.Room.VAULT, seed));
            sawFreight |= freight;
            sawPower |= !freight;
        }
        assertTrue(sawFreight && sawPower, "deterministic 50/50 vault rotation");
        for (TrialRun.Room site : List.of(TrialRun.Room.ENTRY, TrialRun.Room.RELAY,
                TrialRun.Room.INFIRMARY, TrialRun.Room.NEST)) {
            assertEquals(RoomPlan.forSite(site), RoomPlan.resolveSiteKind(site, 17L));
        }
        assertEquals(RoomPlan.RoomKind.LEGACY,
                RoomPlan.forSite(TrialRun.Room.CORE), "S31 keeps CORE legacy forSite contract");
        assertTrue(RoomPlan.resolveSiteKind(TrialRun.Room.CORE, 17L)
                == RoomPlan.RoomKind.BOSS_ARBITER
                || RoomPlan.resolveSiteKind(TrialRun.Room.CORE, 17L)
                == RoomPlan.RoomKind.BOSS_PRAYER);
        RoomPlan.Spec spec = RoomPlan.freightSpec(r4Seed);
        assertEquals(RoomPlan.RoomKind.R4_FREIGHT_SHAFT, spec.kind());
        assertEquals(TrialRun.Room.VAULT, spec.site());
        assertTrue(RoomPlan.usesDevices(RoomPlan.RoomKind.R4_FREIGHT_SHAFT));
    }

    @Test
    void r4AnchorsBreakableWhitelistAndProtectedCellsHaveZeroIntersection() {
        assertAnchor(RoomPlan.R4_BREAK_WEST, -8, 65, 1, 1);
        assertAnchor(RoomPlan.R4_BREAK_EAST, 8, 65, 1, 3);
        assertAnchor(RoomPlan.R4_BREAK_NORTH, 0, 65, -7, 2);
        assertEquals(3, RoomPlan.R4_BREAKABLES.size());
        assertAnchor(RoomPlan.R4_CACHE_CENTER, 0, 65, 3, 2);
        assertAnchor(RoomPlan.R4_CACHE_WEST, -11, 65, 1, 1);
        assertAnchor(RoomPlan.R4_CACHE_EAST, 11, 65, 1, 3);
        assertEquals(3, RoomPlan.R4_CACHES.size());
        assertPoint(RoomPlan.R4_BREAKER, 0.5D, 65.0D, -2.5D);
        assertPoint(RoomPlan.R4_SCAVENGER, 4.5D, 65.0D, 4.5D);
        assertPoint(RoomPlan.R4_STRIKER, -4.5D, 65.0D, -3.5D);
        assertPoint(RoomPlan.R4_ARCHER, 0.5D, 71.0D, -10.5D);

        Set<String> all = new HashSet<>();
        for (int breakable = 0; breakable <= 2; breakable++) {
            List<int[]> blocks = RoomPlan.r4BreakableBlocks(breakable);
            assertFalse(blocks.isEmpty(), "breakable " + breakable + " must have whitelist blocks");
            for (int[] block : blocks) {
                int x = block[0], y = block[1], z = block[2];
                assertTrue(RoomPlan.inside(x, y, z), "whitelist block outside room: " + x + "," + y + "," + z);
                assertFalse(RoomPlan.isProtectedR4Cell(x, y, z),
                        "protected cell overlaps breakable " + breakable + " at " + x + "," + y + "," + z);
                assertTrue(all.add(x + ":" + y + ":" + z), "duplicate whitelist block");
            }
        }
        assertTrue(RoomPlan.r4BreakableBlocks(99).isEmpty());
        // 出生点、北出口、中央主干道、两条永备主楼梯都受保护。
        assertTrue(RoomPlan.isProtectedR4Cell(0, 65, 12));
        assertTrue(RoomPlan.isProtectedR4Cell(0, 65, -13));
        assertTrue(RoomPlan.isProtectedR4Cell(0, 65, 0));
        assertTrue(RoomPlan.isProtectedR4Cell(-13, 65, 0));
        assertTrue(RoomPlan.isProtectedR4Cell(13, 65, 0));
        assertFalse(RoomPlan.isProtectedR4Cell(-11, 65, 1),
                "west cache is behind the breakable partition, not on the permanent stair");
        assertFalse(RoomPlan.isProtectedR4Cell(11, 65, 1));
        assertFalse(RoomPlan.isProtectedR4Cell(-14, 65, 14));
    }

    @Test
    void allEightBreakableMasksKeepEveryCoreNodeReachableByBfs() {
        for (int mask = 0; mask <= 7; mask++) {
            assertTrue(RoomPlan.r4NavigableUnderMask(mask),
                    "R4 must never soft-lock under brokenMask=" + mask);
        }
        // 多 bit 组合不会破坏永备主路；屏蔽高位后仍使用低 3 bit。
        assertTrue(RoomPlan.r4NavigableUnderMask(0b1111));
        assertTrue(RoomPlan.r4NavigableUnderMask(-1));
        assertEquals(11, RoomPlan.R4Node.values().length);
        assertTrue(List.of(RoomPlan.R4Node.values()).containsAll(List.of(
                RoomPlan.R4Node.SPAWN, RoomPlan.R4Node.FLOOR_CENTER,
                RoomPlan.R4Node.MAIN_STAIR_WEST, RoomPlan.R4Node.MAIN_STAIR_EAST,
                RoomPlan.R4Node.MID_WEST, RoomPlan.R4Node.MID_EAST,
                RoomPlan.R4Node.UPPER_NORTH, RoomPlan.R4Node.NORTH_EXIT,
                RoomPlan.R4Node.WEST_SHORTCUT, RoomPlan.R4Node.EAST_SHORTCUT,
                RoomPlan.R4Node.NORTH_RAMP)));

        List<RoomPlan.Spawn> spawns = RoomPlan.spawns(RoomPlan.RoomKind.R4_FREIGHT_SHAFT);
        assertEquals(List.of(EnemyKind.M10_BREAKER, EnemyKind.M11_SCAVENGER,
                EnemyKind.M3_STRIKER, EnemyKind.M7_ARCHER),
                spawns.stream().map(RoomPlan.Spawn::kind).toList());
        List<RoomPlan.Spawn> r4 = RoomPlan.r4Spawns(0x1234L, 0.0D);
        assertEquals(4, r4.size());
        assertPoint(r4.get(0).at(), 0.5D, 65.0D, -2.5D);
        assertPoint(r4.get(1).at(), 4.5D, 65.0D, 4.5D);
        assertPoint(r4.get(2).at(), -4.5D, 65.0D, -3.5D);
        assertPoint(r4.get(3).at(), 0.5D, 71.0D, -10.5D);
        boolean sawHighArcherVariant = false;
        for (long seed = 0; seed < 256; seed++) {
            List<RoomPlan.Spawn> scaled = RoomPlan.r4Spawns(seed, 0.50D);
            assertEquals(List.of(EnemyKind.M10_BREAKER, EnemyKind.M11_SCAVENGER,
                            EnemyKind.M3_STRIKER),
                    scaled.subList(0, 3).stream().map(RoomPlan.Spawn::kind).toList());
            assertTrue(scaled.get(3).kind() == EnemyKind.M7_ARCHER
                    || scaled.get(3).kind() == EnemyKind.M7_EMPTY_STRING);
            sawHighArcherVariant |= scaled.get(3).kind() == EnemyKind.M7_EMPTY_STRING;
        }
        assertTrue(sawHighArcherVariant, "r4Spawns must apply the S27 curve to its high archer");
    }

    // ============================================================ R4 RoomDevices

    @Test
    void r4DevicesBreakUnlocksCachesAndPlayerPickupIsIdempotent() {
        RoomDevices devices = RoomDevices.r4();
        assertEquals(6, devices.size());
        assertEquals(3, devices.totalBreakableCount());
        assertEquals(0, devices.brokenStructureCount());
        for (int i = 0; i < 3; i++) {
            DeviceView b = devices.view(i);
            assertEquals(DeviceType.R4_BREAKABLE, b.type());
            assertEquals(DeviceState.STRUCTURE_INTACT, b.state());
            assertEquals(i, b.visualFlags());
        }
        DeviceView center = devices.view(3);
        assertEquals(DeviceType.R4_TEMP_CACHE, center.type());
        assertEquals(DeviceState.CACHE_AVAILABLE, center.state());
        assertEquals(0xF, center.visualFlags());
        assertEquals(DeviceState.CACHE_SEALED, devices.view(4).state());
        assertEquals(DeviceState.CACHE_SEALED, devices.view(5).state());
        assertEquals(0, devices.view(4).visualFlags());
        assertEquals(1, devices.view(5).visualFlags());
        assertEquals(3, devices.nearestAvailableCache(0.0D, 3.0D).id());
        assertTrue(devices.use(0, 5, 1.0D, 0.0D, 1L).brokenStructures().isEmpty(),
                "BREAKABLE rejects direct player interaction");
        assertEquals(DeviceState.STRUCTURE_INTACT, devices.view(0).state());

        Events slam = devices.onBreakerSlam(-7.5D, 65.0D, 1.5D);
        assertEquals(1, slam.brokenStructures().size());
        BrokenStructure broken = slam.brokenStructures().get(0);
        assertEquals(0, broken.deviceId());
        assertEquals(0, broken.breakableIndex());
        assertEquals(DeviceState.STRUCTURE_BROKEN, devices.view(0).state());
        assertEquals(DeviceState.CACHE_AVAILABLE, devices.view(4).state(),
                "west break unlocks west cache immediately");
        assertEquals(DeviceState.CACHE_SEALED, devices.view(5).state(),
                "west break must not unlock east cache");
        assertEquals(1, devices.brokenStructureCount());
        assertEquals(4, devices.nearestAvailableCache(-11.0D, 1.0D).id());
        assertTrue(devices.onBreakerSlam(-7.5D, 65.0D, 1.5D).brokenStructures().isEmpty(),
                "already-broken structure is idempotent");
        assertTrue(devices.onBreakerSlam(10.0D, 65.0D, 1.5D).brokenStructures().size() == 1,
                "east board can be broken independently");
        assertEquals(DeviceState.CACHE_AVAILABLE, devices.view(5).state());

        Events tooFar = devices.use(3, 9, 3.81D, 0.0D, 10L);
        assertTrue(tooFar.cachePickups().isEmpty());
        Events picked = devices.use(3, 9, 3.80D, 0.0D, 11L);
        assertEquals(1, picked.cachePickups().size());
        CachePickup pickup = picked.cachePickups().get(0);
        assertEquals(3, pickup.deviceId());
        assertEquals(9, pickup.playerId());
        assertEquals(DeviceState.CACHE_COLLECTED, devices.view(3).state());
        assertTrue(devices.use(3, 9, 1.0D, 0.0D, 12L).cachePickups().isEmpty());
        assertEquals(1, devices.view(3).interactionTicks());
        assertFalse(picked.isEmpty());
        assertEquals(20.0D, RoomDevices.CACHE_MANA, EPS);
        assertEquals(4.0F, RoomDevices.CACHE_HEALTH, 1.0E-6F);
        assertEquals(8.0D, RoomDevices.CACHE_SANITY, EPS);
        assertEquals(4.2D, RoomDevices.BREAKER_SMASH_RANGE, EPS);
    }

    @Test
    void r4CacheMobConsumptionIsIdempotentAndSealedCacheCannotBeStolen() {
        RoomDevices devices = RoomDevices.r4();
        assertFalse(devices.consumeCacheByMob(4), "west cache still sealed");
        assertFalse(devices.consumeCacheByMob(3 + 5), "east cache still sealed");
        assertTrue(devices.consumeCacheByMob(3));
        assertEquals(DeviceState.CACHE_CONSUMED_BY_MOB, devices.view(3).state());
        assertFalse(devices.consumeCacheByMob(3), "same cache can only be consumed once");
        assertTrue(devices.use(3, 7, 1.0D, 0.0D, 99L).cachePickups().isEmpty(),
                "already mob-consumed cache cannot be collected by player");

        devices.onBreakerSlam(-7.5D, 65.0D, 1.5D);
        assertEquals(DeviceState.CACHE_AVAILABLE, devices.view(4).state());
        assertTrue(devices.consumeCacheByMob(4));
        assertEquals(DeviceState.CACHE_CONSUMED_BY_MOB, devices.view(4).state());
        assertFalse(devices.consumeCacheByMob(4));
        assertTrue(devices.nearestAvailableCache(-11.0D, 1.0D) == null,
                "no available caches remain west of center after center/mob consumed");
    }

    @Test
    void r4ClearIsWaveEmptyAndNeverBlockedByIntactStructuresOrCaches() {
        RoomPlan.RoomKind r4 = RoomPlan.RoomKind.R4_FREIGHT_SHAFT;
        assertFalse(RoomRuntime.shouldSignalClear(r4, true, false, false));
        assertFalse(RoomRuntime.shouldSignalClear(r4, true, false, false));
        assertTrue(RoomRuntime.shouldSignalClear(r4, false, true, false));
        assertFalse(RoomRuntime.shouldSignalClear(r4, false, true, true));
        assertFalse(RoomRuntime.shouldSignalClear(r4,
                true, true, true, false, false, false, false));
        assertFalse(RoomRuntime.shouldSignalClear(r4,
                true, true, true, false, false, false, true));
        assertTrue(RoomRuntime.shouldSignalClear(r4,
                true, true, true, true, true, true, false),
                "intact structures/caches and noisy flags cannot gate R4 wave clear");
    }

    // ============================================================ wiring / red lines

    @Test
    void trialsAndDebugWireBuildStateAndR4DebugCommands() throws IOException {
        String trials = Files.readString(MAIN_SRC.resolve("trial/Trials.java"),
                StandardCharsets.UTF_8);
        String debug = Files.readString(MAIN_SRC.resolve("command/TrialDebug.java"),
                StandardCharsets.UTF_8);
        String commands = Files.readString(MAIN_SRC.resolve("command/EWCommands.java"),
                StandardCharsets.UTF_8);
        String runtime = Files.readString(MAIN_SRC.resolve("trial/room/RoomRuntime.java"),
                StandardCharsets.UTF_8);

        assertTrue(trials.contains("private final RunBuildState buildState = new RunBuildState()"));
        assertTrue(trials.contains("buildState.applyGift(g)"));
        assertTrue(trials.contains("RoomPlan.resolveSiteKind(run.site(),seed)"));
        assertTrue(trials.contains("t.buildState.meleeDamageMultiplier(punishable)"));
        assertTrue(trials.contains("buildState.lowSanityDamageMultiplier(sanityRatio)"));
        assertTrue(trials.contains("buildState.incomingDamageMultiplier()"));
        assertTrue(trials.contains("buildState.spellHitManaRefund()"));
        assertTrue(trials.contains("buildState.extraManaRegenPerSecond()"));
        assertTrue(trials.contains("buildState.clearBonusHealth()"));
        assertTrue(trials.contains("buildState.clearBonusSanity()"));
        assertTrue(trials.contains("roomRuntime.setBuildState(buildState)"));
        assertTrue(trials.contains("buildState.reset()"));
        assertTrue(trials.contains("TrialDebug.debugSpellHitManaRefund"));

        assertTrue(debug.contains("private static final RunBuildState debugBuildState"));
        assertTrue(debug.contains("Commands.literal(\"pair9\")"));
        assertTrue(debug.contains("Commands.literal(\"r4\")"));
        assertTrue(debug.contains("buildNode()"));
        assertTrue(debug.contains("private static int addBuildRank("));
        assertTrue(debug.contains("private static int clearBuild("));
        assertTrue(debug.contains("debugBuildState.addRank(archetype)"));
        assertTrue(debug.contains("debugBuildState.reset()"));
        assertTrue(debug.contains("debugBuildState.extraManaRegenPerSecond()"));
        assertTrue(debug.contains("debugBuildState.clearBonusHealth()"));
        assertTrue(debug.contains("debugBuildState.spellHitManaRefund()"));
        assertTrue(debug.contains("room.setBuildState(debugBuildState)"));
        assertTrue(debug.contains("EnemyKind.M10_BREAKER, EnemyKind.M11_SCAVENGER"));
        assertTrue(commands.contains("TrialDebug.buildNode()"));

        assertTrue(runtime.contains("private void tickR4Caches()"));
        assertTrue(runtime.contains("private void onBreakerSlam("));
        assertTrue(runtime.contains("private void onScavengerConsume("));
        assertTrue(runtime.contains("private void onScavengerDoubleLoot("));
        assertTrue(runtime.contains("private void grantBuildRank("));
        assertTrue(runtime.contains("setBuildUpgradeHandler"));
        assertTrue(runtime.contains("case R4_FREIGHT_SHAFT -> waveEmpty;"));
    }

    @Test
    void runBuildStateIsPureJavaAndProtectedFilesStayUntouched() throws IOException {
        String source = Files.readString(MAIN_SRC.resolve("trial/RunBuildState.java"),
                StandardCharsets.UTF_8);
        assertFalse(source.contains("import net.minecraft"));
        assertFalse(source.contains("net.minecraft."));
        assertFalse(source.contains("com.ew.ew.client"));
        for (String line : source.split("\\R")) {
            if (line.trim().startsWith("import ")) {
                assertTrue(line.trim().startsWith("import java."),
                        "RunBuildState imports only JDK java.* types: " + line.trim());
            }
        }
        assertTrue(source.contains("public enum Archetype"));
        assertTrue(source.contains("COUNTER_MELEE(\"melee\", \"近战反制\")"));
        assertTrue(source.contains("SPELL_CYCLE(\"spell\", \"施法循环\")"));
        assertTrue(source.contains("LOW_SANITY(\"sanity\", \"低理智收益\")"));
        assertTrue(source.contains("SUSTAIN_GUARD(\"sustain\", \"生存续航\")"));
        assertTrue(source.contains("public float meleeDamageMultiplier(boolean targetPunishable)"));
        assertTrue(source.contains("public float lowSanityDamageMultiplier(double sanityRatio)"));

        String network = Files.readString(MAIN_SRC.resolve("net/EWNetwork.java"),
                StandardCharsets.UTF_8);
        assertTrue(network.contains("public static final String VERSION = \"18\""));
        String trialRun = Files.readString(MAIN_SRC.resolve("trial/TrialRun.java"),
                StandardCharsets.UTF_8);
        assertFalse(trialRun.contains("RunBuildState"), "TrialRun must stay S24/S25 pure");
        assertFalse(trialRun.contains("buildState"));
        String runProfile = Files.readString(MAIN_SRC.resolve("trial/RunProfile.java"),
                StandardCharsets.UTF_8);
        assertFalse(runProfile.contains("RunBuildState"));
    }

    private static void assertAnchor(RoomPlan.Anchor anchor, int x, int y, int z, int facing) {
        assertEquals(x, anchor.x());
        assertEquals(y, anchor.y());
        assertEquals(z, anchor.z());
        assertEquals(facing, anchor.facingOrdinal());
    }

    private static void assertPoint(RoomPlan.Point p, double x, double y, double z) {
        assertEquals(x, p.x(), EPS);
        assertEquals(y, p.y(), EPS);
        assertEquals(z, p.z(), EPS);
    }
}
