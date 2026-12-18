package com.ew.ew.client.enemy;

import com.ew.ew.client.HudChrome;
import com.ew.ew.client.HudKit;
import com.ew.ew.client.room.ClientRoomStore;
import com.ew.ew.config.EWClientConfig;
import com.ew.ew.enemy.AdaptiveArmor;
import com.ew.ew.enemy.EnemyLinks;
import com.ew.ew.enemy.EnemyLock;
import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyVitals;
import com.ew.ew.enemy.EnemyVitals.SanityStage;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomPlan;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.gui.GuiLayer;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * S26.2 敌方战斗 HUD 叠层（纯客户端表现，只读同步字段，绝不改游戏状态）：
 * <ol>
 *   <li>准星外圈平滑方向锁定弧（M7 观测长弓手）：60/144fps 帧间插值、方位实时指向弓手、
 *       进掩体双倍衰减时即时转虚灰外扩并提示「掩体脱锁中」；</li>
 *   <li>准星右侧目标理智 / 精神力 / M5 供能与护盾读数：瞄准任意 {@link TrialHumanoid}（24 格内、有视线）
 *       时清晰显示理智百分比与精神力条，既不提前剧透满理智伪装体，也能一眼看清透支掉理智与 M5 补蓝效果；</li>
 *   <li>低理智异常感知轻度屏角紫晕与角落状态芯片（极克制，绝不遮挡视野）。</li>
 * </ol>
 */
public final class EnemyHudLayer implements GuiLayer {

    public static final Identifier ID = Identifier.fromNamespaceAndPath("ew", "enemy_hud");
    public static final EnemyHudLayer INSTANCE = new EnemyHudLayer();

    private static final double TARGET_PICK_RANGE = 24.0D;

    /** 按弓手实体 id 缓存帧间平滑后的锁定进度，彻底消除 20 TPS 同步跳变感。 */
    private static final Map<Integer, Float> SMOOTH_LOCK = new HashMap<>();
    private static long lastNanos;
    private static float perceptionAlpha;

    private EnemyHudLayer() {
    }

    public static void clear() {
        SMOOTH_LOCK.clear();
        perceptionAlpha = 0.0F;
        lastNanos = 0L;
    }

    @Override
    public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!EWClientConfig.HUD_ENABLED.get()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        ClientLevel level = minecraft.level;
        if (player == null || level == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        float dt = frameDelta();
        float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();
        int cx = w / 2;
        int cy = h / 2;

        // 1. 低理智异常感知：极淡的暗紫四角呼吸暗角 + 右下角微小状态提示；R5 外环侵蚀时同区轻提醒。
        renderPerceptionAtmosphere(graphics, minecraft.font, player, w, h, dt);

        // 2. M7 观测长弓手：准星外圈 60/144fps 丝滑方向锁定弧（纯图形无文字提示）。
        renderArcherLockArcs(graphics, level, player, cx, cy, partialTick, dt);

        // 3. 屏幕上方居中：目标生命 / 理智 / 精神力 / M5 连线信息栏。
        TrialHumanoid aimed = pickAimedEnemy(level, player, partialTick);
        if (aimed != null) {
            renderTopTargetBar(graphics, minecraft.font, level, aimed, cx);
        }
    }

    // ============================================================ 1. 异常感知轻氛围

    private static void renderPerceptionAtmosphere(GuiGraphicsExtractor graphics, Font font,
                                                   LocalPlayer player, int w, int h, float dt) {
        boolean r5Eroding = isPlayerInR5OuterErosion(player);
        boolean active = EnemyEffects.isPerceptionActive();
        float pulse = EnemyEffects.currentPerceptionPulse();
        float target = active ? (0.42F + 0.58F * pulse) : (r5Eroding ? 0.55F : 0.0F);
        float k = 1.0F - (float) Math.exp(-8.0D * dt);
        perceptionAlpha = Mth.lerp(k, perceptionAlpha, target);
        if (perceptionAlpha < 0.02F) {
            return;
        }

        // 克制的边缘暗紫微晕（中心 85% 视野完全通透，不糊屏）。
        int strength = Math.round((r5Eroding ? 44.0F : 36.0F) * perceptionAlpha);
        HudChrome.vignette(graphics, w, h, 0x3D1C6E, strength);

        // 右下角极简状态芯片：外环侵蚀优先提示进入内环，否则提示异常感知态。
        Component label = r5Eroding
                ? Component.literal("◈ 外环理智侵蚀 · 进入内环")
                : Component.literal("◈ 异常感知");
        int textW = font.width(label);
        int x = w - textW - 10;
        int y = h - 18;
        int bgA = Mth.clamp(Math.round(130.0F * perceptionAlpha), 0, 180);
        int fgA = Mth.clamp(Math.round((155.0F + 95.0F * Math.max(pulse, r5Eroding ? 0.5F : 0.0F))
                * Math.min(1.0F, perceptionAlpha * 1.4F)), 40, 255);
        graphics.fill(x - 4, y - 2, x + textW + 4, y + 10, (bgA << 24) | 0x160D26);
        graphics.fill(x - 4, y - 2, x - 3, y + 10, (fgA << 24) | 0xC696FF);
        graphics.text(font, label, x, y, (fgA << 24) | 0xD8B4FE, true);
    }

    private static boolean isPlayerInR5OuterErosion(LocalPlayer player) {
        if (!ClientRoomStore.active() || ClientRoomStore.roomKind() != RoomPlan.RoomKind.R5_PRAYER_HALL) {
            return false;
        }
        boolean altarRemaining = false;
        for (RoomDevices.DeviceView d : ClientRoomStore.devices()) {
            if (d.type() == RoomDevices.DeviceType.R5_PRAYER_ALTAR
                    && d.state() != RoomDevices.DeviceState.DISABLED) {
                altarRemaining = true;
                break;
            }
        }
        if (!altarRemaining) {
            return false;
        }
        double dist = Math.hypot(player.getX() - 0.5D, player.getZ() - 0.5D);
        return RoomPlan.inside(player.getX(), player.getZ()) && dist > RoomPlan.R5_INNER_RADIUS;
    }

    // ============================================================ 2. M7 准星外圈锁定弧

    private static void renderArcherLockArcs(GuiGraphicsExtractor graphics,
                                             ClientLevel level, LocalPlayer player,
                                             int cx, int cy, float partialTick, float dt) {
        Vec3 playerPos = player.getPosition(partialTick);
        float playerYawDeg = Mth.rotLerp(partialTick, player.yHeadRotO, player.yHeadRot);
        float playerYawRad = (float) Math.toRadians(playerYawDeg);
        double lookX = -Math.sin(playerYawRad);
        double lookZ = Math.cos(playerYawRad);
        double rightX = -lookZ;
        double rightZ = lookX;

        Map<Integer, Boolean> seen = new HashMap<>();
        float smoothFactor = 1.0F - (float) Math.exp(-18.0D * dt);

        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TrialHumanoid archer) || !archer.isAlive()) {
                continue;
            }
            if (archer.getKind() != EnemyKind.M7_ARCHER && archer.getKind() != EnemyKind.M7_EMPTY_STRING) {
                continue;
            }
            if (archer.getLockTargetId() != player.getId()) {
                continue;
            }
            EnemyLock.Stage stage = archer.getLockStage();
            if (stage == null || stage == EnemyLock.Stage.IDLE || stage == EnemyLock.Stage.RECOVER) {
                continue;
            }

            int id = archer.getId();
            seen.put(id, Boolean.TRUE);
            boolean decaying = archer.isLockDecaying();

            float targetProg = switch (stage) {
                case DETECT -> 0.08F;
                case LOCKING -> Mth.clamp(archer.getLockProgress(), 0.0F, 1.0F);
                case CONFIRMED -> 1.0F;
                default -> 0.0F;
            };
            float prev = SMOOTH_LOCK.getOrDefault(id, targetProg);
            float prog = Mth.lerp(smoothFactor, prev, targetProg);
            SMOOTH_LOCK.put(id, prog);

            // 计算弓手相对玩家视线的水平方位角：0 = 正前方（屏幕上方），+π/2 = 右方，π = 后方。
            Vec3 archerPos = archer.getPosition(partialTick);
            double dx = archerPos.x - playerPos.x;
            double dz = archerPos.z - playerPos.z;
            double forwardDot = dx * lookX + dz * lookZ;
            double rightDot = dx * rightX + dz * rightZ;
            double screenAngle = Math.atan2(-forwardDot, rightDot);

            float radius = Mth.lerp(smooth(prog), 36.0F, 17.5F);
            double halfSpan = Math.toRadians(Mth.lerp(prog, 30.0F, 18.0F));

            int argb;
            boolean dashed = false;
            int thickness = 2;
            if (stage == EnemyLock.Stage.CONFIRMED) {
                // 确认阶段（最后 8 tick）：高亮红橙 + 轻脉冲，提示立刻横移躲开红线！
                float flash = 0.85F + 0.15F * Mth.sin((level.getGameTime() + partialTick) * 1.8F);
                int a = Mth.clamp(Math.round(245.0F * flash), 180, 255);
                argb = (a << 24) | 0xFF4D36;
                thickness = 3;
            } else if (decaying) {
                // 躲入掩体双倍衰减中：立刻转冷青灰虚弧并往外退散。
                argb = 0xC894CBE8;
                dashed = true;
            } else if (stage == EnemyLock.Stage.DETECT) {
                argb = 0xB8FFC24B;
                dashed = true;
            } else {
                int rgb = lerpRgb(0xFFC24B, 0xFF7B32, prog);
                int a = Mth.clamp(Math.round(Mth.lerp(prog, 185.0F, 240.0F)), 0, 255);
                argb = (a << 24) | rgb;
            }

            drawHudArc(graphics, cx, cy, radius, screenAngle - halfSpan, screenAngle + halfSpan,
                    argb, thickness, dashed);
            // 锁定中在更外层补一道淡淡参考弧，让收紧进度一眼可见。
            if (stage == EnemyLock.Stage.LOCKING && !decaying) {
                drawHudArc(graphics, cx, cy, 36.0F, screenAngle - halfSpan * 0.75D,
                        screenAngle + halfSpan * 0.75D, 0x45FFC24B, 1, false);
            }
            // 弧顶微小方向尖头（指向弓手方位）。
            drawHudChevron(graphics, cx, cy, radius + thickness + 3.0F, screenAngle, argb);
            if (stage == EnemyLock.Stage.CONFIRMED) {
                drawHudArc(graphics, cx, cy, radius - 2.0F, screenAngle - halfSpan * 0.85D,
                        screenAngle + halfSpan * 0.85D, 0xCCFFFFFF, 1, false);
            }
        }

        // 清理已脱锁 / 已死亡弓手的平滑缓存。
        Iterator<Map.Entry<Integer, Float>> it = SMOOTH_LOCK.entrySet().iterator();
        while (it.hasNext()) {
            if (!seen.containsKey(it.next().getKey())) {
                it.remove();
            }
        }
    }

    private static void drawHudArc(GuiGraphicsExtractor g, int cx, int cy, float radius,
                                   double startRad, double endRad, int argb,
                                   int thickness, boolean dashed) {
        int steps = Math.max(12, (int) Math.ceil(Math.abs(endRad - startRad) * radius * 1.4D));
        for (int i = 0; i <= steps; i++) {
            if (dashed && ((i / 3) & 1) == 1) {
                continue;
            }
            double t = i / (double) steps;
            double a = startRad + (endRad - startRad) * t;
            int px = Math.round(cx + (float) (Math.cos(a) * radius));
            int py = Math.round(cy + (float) (Math.sin(a) * radius));
            g.fill(px - thickness / 2, py - thickness / 2,
                    px - thickness / 2 + thickness, py - thickness / 2 + thickness, argb);
        }
    }

    private static void drawHudChevron(GuiGraphicsExtractor g, int cx, int cy, float tipRadius,
                                       double angle, int argb) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double perpX = -sin;
        double perpY = cos;
        int tx = Math.round(cx + (float) (cos * tipRadius));
        int ty = Math.round(cy + (float) (sin * tipRadius));
        g.fill(tx - 1, ty - 1, tx + 1, ty + 1, argb);
        for (int s = 1; s <= 3; s++) {
            double bx = cx + cos * (tipRadius - s * 1.2D);
            double by = cy + sin * (tipRadius - s * 1.2D);
            int lx = Math.round((float) (bx + perpX * s * 0.95D));
            int ly = Math.round((float) (by + perpY * s * 0.95D));
            int rx = Math.round((float) (bx - perpX * s * 0.95D));
            int ry = Math.round((float) (by - perpY * s * 0.95D));
            g.fill(lx, ly, lx + 2, ly + 2, argb);
            g.fill(rx, ry, rx + 2, ry + 2, argb);
        }
    }

    // ============================================================ 3. 准星右侧理智 / 精神力读数

    private static TrialHumanoid pickAimedEnemy(ClientLevel level, LocalPlayer player, float partialTick) {
        Vec3 eye = player.getEyePosition(partialTick);
        Vec3 look = player.getViewVector(partialTick);
        Vec3 end = eye.add(look.scale(TARGET_PICK_RANGE));

        TrialHumanoid best = null;
        double bestDistSq = TARGET_PICK_RANGE * TARGET_PICK_RANGE;
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TrialHumanoid mob) || !mob.isAlive() || mob.isInvisible()) {
                continue;
            }
            AABB box = mob.getBoundingBox().inflate(0.28D);
            var hit = box.clip(eye, end);
            if (hit.isEmpty()) {
                continue;
            }
            double distSq = eye.distanceToSqr(hit.get());
            if (distSq < bestDistSq && player.hasLineOfSight(mob)) {
                bestDistSq = distSq;
                best = mob;
            }
        }
        return best;
    }

    private static void renderTopTargetBar(GuiGraphicsExtractor g, Font font,
                                           ClientLevel level, TrialHumanoid mob, int cx) {
        EnemyKind kind = mob.getKind();
        EnemyProfile.Entry profile = EnemyProfile.of(kind);
        boolean hasSanity = profile.sanityMax() > 0.0D;
        boolean hasMana = profile.manaMax() > 0.0D;

        // 检查附近 M5 / M9 是否正在给这只怪连护盾丝 / 回蓝丝。
        boolean manaLinked = false;
        boolean shieldLinked = false;
        int mobId = mob.getId();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TrialHumanoid other) || !other.isAlive()
                    || (other.getKind() != EnemyKind.M5_SUPPORT && other.getKind() != EnemyKind.M9_SUFFERER)) {
                continue;
            }
            if (other.getLinkAId() == mobId) {
                if (other.getLinkAType() == EnemyLinks.LinkType.MANA) {
                    manaLinked = true;
                } else if (other.getLinkAType() == EnemyLinks.LinkType.SHIELD) {
                    shieldLinked = true;
                }
            }
            if (other.getLinkBId() == mobId) {
                if (other.getLinkBType() == EnemyLinks.LinkType.MANA) {
                    manaLinked = true;
                } else if (other.getLinkBType() == EnemyLinks.LinkType.SHIELD) {
                    shieldLinked = true;
                }
            }
        }

        boolean disguisedAsPatient = kind == EnemyKind.M1_DISGUISED
                && (mob.getFlags() & TrialHumanoid.FLAG_ENRAGED) == 0;
        Component title = kind == EnemyKind.M7_EMPTY_STRING
                ? Component.translatable("entity.ew.trial_humanoid." + EnemyKind.M7_ARCHER.id())
                : kind == EnemyKind.M6_HOLLOW
                ? Component.translatable("entity.ew.trial_humanoid." + EnemyKind.M6_ERODER.id())
                : disguisedAsPatient
                ? Component.translatable("entity.ew.trial_humanoid." + EnemyKind.PASSIVE_PATIENT.id())
                : mob.hasCustomName() ? mob.getCustomName()
                : Component.translatable("entity.ew.trial_humanoid." + kind.id());
        float hp = Math.max(0.0F, mob.getHealth());
        float maxHp = Math.max(1.0F, mob.getMaxHealth());
        float hpRatio = Mth.clamp(hp / maxHp, 0.0F, 1.0F);
        int shownMaxHp = (disguisedAsPatient && hp >= maxHp - 0.01F)
                ? (int) Math.round(EnemyProfile.of(EnemyKind.PASSIVE_PATIENT).maxHealth())
                : Math.round(maxHp);
        int shownHp = (disguisedAsPatient && hp >= maxHp - 0.01F) ? shownMaxHp : Math.round(hp);
        String hpText = shownHp + "/" + shownMaxHp;

        int sanityPct = hasSanity ? Math.round(Mth.clamp(mob.getSanityRatio(), 0.0F, 1.0F) * 100.0F) : 0;
        String sanityText = hasSanity ? ("理智 " + sanityPct + "%") : "理智 0% · 异化";
        int manaPct = hasMana ? Math.round(Mth.clamp(mob.getManaRatio(), 0.0F, 1.0F) * 100.0F) : 0;
        String manaText = manaLinked ? ("精神 " + manaPct + "% +供能") : ("精神 " + manaPct + "%");

        String badge = shieldLinked ? "护盾 -25%" : "";
        int badgeColor = 0xFFFFE699;
        if (kind == EnemyKind.M8_ANALYZER && mob.getAdaptStacks() > 0) {
            AdaptiveArmor.DamageCategory cat = mob.getAdaptCategory();
            int pct = (int) Math.round(mob.getAdaptStacks() * AdaptiveArmor.DR_PER_STACK * 100.0D);
            String catName = switch (cat) {
                case MELEE -> "近战";
                case RANGED -> "远程";
                case MAGIC -> "法术";
                default -> "";
            };
            if (!catName.isEmpty()) {
                badge = (badge.isEmpty() ? "" : badge + " · ") + "解析·" + catName + " -" + pct + "%";
                badgeColor = switch (cat) {
                    case MELEE -> 0xFFFFB84D;
                    case RANGED -> 0xFF5CEBF5;
                    case MAGIC -> 0xFFB07CFF;
                    default -> 0xFFFFE699;
                };
            }
        }
        int row1MinW = font.width(title) + 12 + font.width(hpText)
                + (badge.isEmpty() ? 0 : font.width(badge) + 10);
        int contentW = Math.max(176, row1MinW);
        int panelH = 11 + 6 + 13 + (hasMana ? 13 : 0);
        int x = cx - contentW / 2;
        int y = 10;

        HudKit.panel(g, x, y, contentW, panelH, 5);

        int curY = y;
        // 第一行：怪物名（左） + 血量数字 / 护盾徽章（右）
        g.text(font, title, x, curY, (kind.isPassive() || disguisedAsPatient) ? 0xFFB0D3D3 : 0xFFEAE6F2, true);
        int rightX = x + contentW;
        int hpW = font.width(hpText);
        g.text(font, hpText, rightX - hpW, curY, 0xFFE8B4B8, true);
        if (!badge.isEmpty()) {
            int bw = font.width(badge);
            g.text(font, badge, rightX - hpW - bw - 8, curY, badgeColor, true);
        }
        curY += 11;

        // 第二行：生命条
        drawMiniBar(g, x, curY, contentW, 3, hpRatio, 0xE05263);
        curY += 6;

        // 第三行：理智文字 + 条
        float sRatio = hasSanity ? Mth.clamp(mob.getSanityRatio(), 0.0F, 1.0F) : 0.0F;
        SanityStage stage = hasSanity
                ? EnemyVitals.stageOf(sRatio * profile.sanityMax(), profile.sanityMax())
                : SanityStage.COLLAPSED;
        int sRgb = sanityColor(stage);
        g.text(font, sanityText, x, curY, 0xFF000000 | sRgb, true);
        drawMiniBar(g, x + 70, curY + 3, contentW - 70, 3, sRatio, sRgb);
        curY += 13;

        // 第四行：精神力文字 + 条（施法体 / 辅策体可见）
        if (hasMana) {
            float mRatio = Mth.clamp(mob.getManaRatio(), 0.0F, 1.0F);
            int mTextColor = manaLinked ? 0xFF50EBF2 : 0xFF8CCBF5;
            g.text(font, manaText, x, curY, mTextColor, true);
            int mLabelW = Math.max(70, font.width(manaText) + 6);
            if (contentW - mLabelW >= 24) {
                drawMiniBar(g, x + mLabelW, curY + 3, contentW - mLabelW, 3,
                        mRatio, manaLinked ? 0x50EBF2 : 0x4EA6F2);
            }
        }
    }

    private static void drawMiniBar(GuiGraphicsExtractor g, int x, int y, int w, int h,
                                    float ratio, int rgb) {
        g.fill(x, y, x + w, y + h, 0xCC0D121D);
        int fill = Math.round(w * Mth.clamp(ratio, 0.0F, 1.0F));
        if (fill > 0) {
            g.fill(x, y, x + fill, y + h, 0xFF000000 | rgb);
        }
    }

    private static int sanityColor(SanityStage stage) {
        return switch (stage) {
            case STABLE -> 0x63D6E8;
            case STRAINED -> 0xC696FF;
            case CRITICAL -> 0xFFBC57;
            case COLLAPSED -> 0xFF565E;
        };
    }

    private static float smooth(float t) {
        float x = Mth.clamp(t, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }

    private static int lerpRgb(int c0, int c1, float t) {
        float u = Mth.clamp(t, 0.0F, 1.0F);
        int r = Math.round(Mth.lerp(u, (c0 >> 16) & 0xFF, (c1 >> 16) & 0xFF));
        int g = Math.round(Mth.lerp(u, (c0 >> 8) & 0xFF, (c1 >> 8) & 0xFF));
        int b = Math.round(Mth.lerp(u, c0 & 0xFF, c1 & 0xFF));
        return (r << 16) | (g << 8) | b;
    }

    private static float frameDelta() {
        long now = System.nanoTime();
        if (lastNanos == 0L) {
            lastNanos = now;
            return 1.0F / 60.0F;
        }
        float dt = (now - lastNanos) / 1_000_000_000.0F;
        lastNanos = now;
        return Mth.clamp(dt, 0.001F, 0.1F);
    }
}
