package com.ew.ew.client;

import java.util.HashMap;
import java.util.Map;

import com.ew.ew.config.EWConfig;
import com.ew.ew.item.SpellStaffItem;
import com.ew.ew.net.CastSpellPayload;
import com.ew.ew.spell.SpellCost;
import com.ew.ew.spell.SpellDef;
import com.ew.ew.spell.Sigil;
import com.ew.ew.spell.SpellTier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * 客户端施法控制器。
 *
 * <p>两种出手方式：
 * <ul>
 *   <li><b>右键</b>：按住蓄力，档位随时间自然上抬（白 → 蓝 → 紫 …），松开施放。
 *       滚轮还给原版，档位不再需要手动调。</li>
 *   <li><b>R 轮盘</b>：按住 R 出现轮盘，鼠标指向哪一格就选中哪个构式，松开**立刻**以最低档施放。
 *       它是「应急快放」，右键才是「正式一击」。</li>
 * </ul>
 *
 * <p>这个类只做意图：算出「哪个构式、哪一档、要不要透支」，然后发一个包。
 * 蓝耗、命中、伤害全部等服务端算。
 */
public final class CastController {

    /** 每个构式的冷却结束时刻（客户端 tick）。由服务端回包刷新，纯显示用。 */
    private static final Map<String, Long> COOLDOWN_UNTIL = new HashMap<>();

    private static boolean charging;
    // Mouse release and the subsequent tick can straddle a Shift key-up event.
    private static Boolean releaseShift;
    static void mouseReleased(boolean shift) {
        if (charging) releaseShift=shift;
    }
    private static int chargeStart;
    private static int tier;

    private static boolean wheelOpen;
    private static int wheelHover = -1;
    private static int lastFailTick = -100;

    // ================================================================ 查询

    public static boolean isCharging() {
        return charging;
    }

    public static boolean isWheelOpen() {
        return wheelOpen;
    }

    public static int wheelHover() {
        return wheelHover;
    }

    public static int tier() {
        int forced = EWConfig.safe(EWConfig.DEBUG_FORCED_TIER);
        return forced >= 0 ? forced : tier;
    }

    public static int heldTicks(LocalPlayer player) {
        return charging ? player.tickCount - chargeStart : 0;
    }

    /** 当前构式（右键打的那个）。 */
    public static @Nullable SpellDef activeSpell() {
        return SpellWheel.active();
    }

    public static int cooldownRemaining(@Nullable SpellDef def) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (def == null || player == null) {
            return 0;
        }
        Long until = COOLDOWN_UNTIL.get(def.id());
        return until == null ? 0 : (int) Math.max(0L, until - player.tickCount);
    }

    static void clearSession() {
        cancel();
        wheelOpen = false;
        wheelHover = -1;
        COOLDOWN_UNTIL.clear();
        lastFailTick = -100;
    }

    /** 服务端回包：记录冷却。 */
    public static void onFeedback(String spellId, int result, int cooldownTicks) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || spellId == null) {
            return;
        }
        if (result == com.ew.ew.net.CastFeedbackPayload.Result.INTERRUPTED.id()
                || (result == com.ew.ew.net.CastFeedbackPayload.Result.COOLDOWN.id() && cooldownTicks == 0)) {
            COOLDOWN_UNTIL.remove(spellId);
        } else if (cooldownTicks > 0) {
            COOLDOWN_UNTIL.put(spellId, (long) player.tickCount + cooldownTicks);
        }
    }

    /**
     * 右键是否应该被「吃掉」（不放置方块、不与方块交互）。
     *
     * <p>**原版交互优先**：准星对着箱子、按钮、门、拉杆这类能被右键使用的方块时，
     * 这里返回 false —— 让原版照常开箱子、按按钮，法术不出手。
     * 只有对着空气、地面、石头这类「右键什么也不会发生」的目标，才把右键变成施法键。
     */
    public static boolean shouldInterceptUse() {
        var level=Minecraft.getInstance().level;
        if(level!=null && level.dimension().identifier().toString().equals("ew:gallery")) return false;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.screen != null) {
            return false;
        }
        if (!EWConfig.safe(EWConfig.CAST_ENABLED) || MonsterInputLock.isLocked(player)) {
            return false;
        }
        if (!(player.getMainHandItem().getItem() instanceof SpellStaffItem)) {
            return false;
        }
        return !crosshairOnInteractable(minecraft);
    }

    /**
     * 准星指着的方块能不能被右键使用。
     *
     * <p>判法是「有容器界面」+ 一批原版里右键会有反应的方块。不追求穷举 ——
     * 漏掉的方块最坏结果是「右键它变成施法」，而不会卡住任何原版交互。
     */
    public static boolean crosshairOnInteractable(Minecraft minecraft) {
        if (!(minecraft.hitResult instanceof BlockHitResult hit)) {
            return false;
        }
        Level level = minecraft.level;
        if (level == null) {
            return false;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);

        // 有界面的方块：箱子、熔炉、工作台、附魔台、铁砧、织布机……
        if (state.getMenuProvider(level, pos) != null) {
            debug("容器 " + state);
            return true;
        }
        if (state.is(BlockTags.BUTTONS) || state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.FENCE_GATES) || state.is(BlockTags.BEDS) || state.is(BlockTags.ANVIL)) {
            debug("标签方块 " + state);
            return true;
        }
        Block block = state.getBlock();
        boolean special = block instanceof LeverBlock || block instanceof NoteBlock || block instanceof CakeBlock
                || block instanceof RepeaterBlock || block instanceof ComparatorBlock
                || block instanceof DaylightDetectorBlock || block instanceof ShulkerBoxBlock;
        debug("准星方块 " + state + " 可交互=" + special);
        return special;
    }

    private static void debug(String message) {
        if (Boolean.getBoolean("ew.log.cast")) {
            System.out.println("[EW] crosshair: " + message);
        }
    }

    // ================================================================ 每 tick

    public static void tick(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.screen != null || MonsterInputLock.isLocked(player)
                || !minecraft.isWindowActive()) {
            // 切窗口 / 开界面 / 被接管：静默取消，绝不能因为失焦把法术放出去
            cancel();
            closeWheel();
            return;
        }

        tickWheel(minecraft, player);
        if (!wheelOpen) {
            tickCharge(minecraft, player);
        } else {
            cancel();
        }
    }

    private static void tickWheel(Minecraft minecraft, LocalPlayer player) {
        boolean down = EWKeyMappings.WHEEL.isDown();
        if (down && !wheelOpen) {
            wheelOpen = true;
            wheelHover = -1;
            // 放开鼠标：视角不再跟着鼠标转，光标位置就是轮盘的指向（和真正的轮盘菜单一致）
            minecraft.mouseHandler.releaseMouse();
        }
        if (!wheelOpen) {
            return;
        }
        if (down) {
            wheelHover = hoveredSector(minecraft);
            return;
        }
        // 松开：选中并立刻施放
        int chosen = wheelHover;
        closeWheel();
        if (chosen >= 0) {
            SpellWheel.select(chosen);
            quickCast(minecraft, player, SpellWheel.def(chosen));
        }
    }

    private static void tickCharge(Minecraft minecraft, LocalPlayer player) {
        boolean down = minecraft.options.keyUse.isDown();
        SpellDef def = activeSpell();

        if (!charging) {
            if (down && def != null && holdingStaff(player)) {
                // 准星对着能被右键使用的方块：这一下交给原版（开箱子 / 按按钮），不蓄力
                if (crosshairOnInteractable(minecraft)) {
                    return;
                }
                releaseShift=null;
                charging = true;
                chargeStart = player.tickCount;
                // 档位是「记住的选择」：换构式后夹回它的合法区间，而不是每次从最低档开始
                tier = Mth.clamp(tier, def.tierMin(), highestAllowed(player, def));
            }
            return;
        }

        if (def == null || !holdingStaff(player)) {
            cancel();
            return;
        }

        // 档位由滚轮决定（见 shift），这里只负责把它夹合法并刷新 HUD/粒子
        tier = Mth.clamp(tier, def.tierMin(), highestAllowed(player, def));
        StatsHudLayer.pendingCost = SpellCost.castMana(def, SpellTier.byIndex(tier()), ClientStats.maxMana(player));
        spawnRing(player, def, SpellTier.byIndex(tier));

        if (!down) {
            release(player, def);
        }
    }

    private static void release(LocalPlayer player, SpellDef def) {
        int cooling = cooldownRemaining(def);
        if (cooling > 0) {
            player.sendSystemMessage(
                    Component.translatable("ew.cast.cooldown").withStyle(net.minecraft.ChatFormatting.GRAY));
            cancel();
            return;
        }
        int chosen = Mth.clamp(tier, def.tierMin(), highestAllowed(player, def));
        send(def, chosen, releaseShift!=null ? releaseShift : player.isShiftKeyDown());
        cancel();
    }

    /** 轮盘快放：以这个构式允许的最低档立刻出手。 */
    private static void quickCast(Minecraft minecraft, LocalPlayer player, @Nullable SpellDef def) {
        if (def == null) {
            return;
        }
        if (!holdingStaff(player)) {
            return;
        }
        int max = highestAllowed(player, def);
        if (max < def.tierMin()) {
            return; // 法杖撑不起这个构式的最低档
        }
        if (cooldownRemaining(def) > 0) {
            player.sendSystemMessage(
                    Component.translatable("ew.cast.cooldown").withStyle(net.minecraft.ChatFormatting.GRAY));
            return;
        }
        send(def, def.tierMin(), player.isShiftKeyDown());
        minecraft.getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.3F, 0.4F));
    }

    private static void send(SpellDef def, int tierIndex, boolean overdraft) {
        ClientPacketDistributor.sendToServer(new CastSpellPayload(def.id(), tierIndex, overdraft));
        if (Boolean.getBoolean("ew.log.cast")) {
            System.out.println("[EW] 施放 " + def.id() + " 档位=" + SpellTier.byIndex(tierIndex).id()
                    + " 透支=" + overdraft);
        }
    }

    private static void cancel() {
        charging = false;
        releaseShift=null;
        StatsHudLayer.pendingCost = 0.0D;
    }

    private static void closeWheel() {
        if (!wheelOpen) {
            return;
        }
        wheelOpen = false;
        wheelHover = -1;
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.mouseHandler.isMouseGrabbed()) {
            minecraft.mouseHandler.grabMouse();
        }
    }

    // ================================================================ 档位

    /**
     * 滚轮升档 / 降档。**只在按住右键的施法模态里生效**，所以不会和快捷栏切换打架。
     *
     * @return true 表示这次滚轮被施法吃掉了（调用方要 cancel 事件）
     */
    public static boolean shiftTier(Minecraft minecraft, int delta) {
        LocalPlayer player = minecraft.player;
        if (!charging || player == null) {
            return false;
        }
        SpellDef def = activeSpell();
        if (def == null) {
            return false;
        }
        int max = highestAllowed(player, def);
        int target = tier + delta;
        if (target < def.tierMin() || target > max) {
            // 到头了：一声「咔」，别让玩家以为滚轮坏了
            failFeedback(player);
            return true;
        }
        tier = target;
        playChime(SpellTier.byIndex(tier));
        StatsHudLayer.pendingCost = SpellCost.castMana(def, SpellTier.byIndex(tier()), ClientStats.maxMana(player));
        return true;
    }

    private static void failFeedback(LocalPlayer player) {
        if (player.tickCount - lastFailTick < 2) {
            return;
        }
        lastFailTick = player.tickCount;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 0.45F, 0.5F));
    }

    private static int highestAllowed(LocalPlayer player, SpellDef def) {
        int cap = SpellTier.count() - 1;
        ItemStack held = player.getMainHandItem();
        if (held.getItem() instanceof SpellStaffItem staff) {
            cap = Math.min(cap, staff.tierCap());
        }
        cap = Math.min(cap, (int) EWConfig.safe(EWConfig.CAST_TIER_MAX));
        return Math.max(def.tierMin(), Math.min(def.tierMax(), cap));
    }

    private static boolean holdingStaff(LocalPlayer player) {
        return player.getMainHandItem().getItem() instanceof SpellStaffItem;
    }

    // ================================================================ 轮盘命中

    /** 鼠标指向哪个扇区；离圆心太近就保持上一次的选择，避免抖动。 */
    private static int hoveredSector(Minecraft minecraft) {
        var window = minecraft.getWindow();
        double scaleX = (double) window.getGuiScaledWidth() / window.getWidth();
        double scaleY = (double) window.getGuiScaledHeight() / window.getHeight();
        double mx = minecraft.mouseHandler.xpos() * scaleX;
        double my = minecraft.mouseHandler.ypos() * scaleY;

        double cx = window.getGuiScaledWidth() / 2.0D;
        double cy = window.getGuiScaledHeight() / 2.0D;
        double dx = mx - cx;
        double dy = my - cy;
        if (dx * dx + dy * dy < 18.0D * 18.0D) {
            return wheelHover;
        }
        double angle = Math.toDegrees(Math.atan2(dy, dx)); // -180 ~ 180，0 = 正右
        int index = (int) Math.floor((angle + 90.0D + 30.0D) / 60.0D);
        return Math.floorMod(index, SpellWheel.SLOTS);
    }

    // ================================================================ 表现

    /** 脚下法阵 + 准星落点提示。 */
    private static void spawnRing(LocalPlayer player, SpellDef def, SpellTier tier) {
        Level level = player.level();
        DustParticleOptions dust = new DustParticleOptions(tier.color(), 0.85F);
        int points = 12 + 2*tier.ordinal();
        int ink=Sigil.tint(def.element());
        DustParticleOptions accent=new DustParticleOptions(ink,0.85F);
        double radius = 0.95D;
        double spin = player.tickCount * 0.03D;
        for (int i = 0; i < points; i++) {
            double angle = Math.PI * 2.0D * i / points + spin;
            double x = player.getX() + Math.cos(angle) * radius;
            double z = player.getZ() + Math.sin(angle) * radius;
            double height=switch(def.form()) {
                case SELF -> 0.8+0.65*Math.sin(angle*2+spin*4);
                case ARRAY -> 0.06;
                case WAVE -> 0.26+0.2*Math.cos(3*angle+spin*6);
                default -> 0.1+0.45*(1+Math.cos(angle-spin*8));
            };
            level.addParticle(i%4==0?dust:accent, x, player.getY() + height, z, 0.0D, 0.002D, 0.0D);
        }
        level.addParticle(dust, player.getX(), player.getY() + 1.0D, player.getZ(), 0.0D, 0.02D, 0.0D);

        if (def.form()==SpellDef.Form.SELF || def.form()==SpellDef.Form.ARRAY) return;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        Vec3 end = eye.add(look.scale(Math.min(24.0D,def.range())));
        HitResult hit = level.clip(new ClipContext(
                eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        Vec3 target = hit.getType() == HitResult.Type.MISS ? end : hit.getLocation();
        DustParticleOptions marker = new DustParticleOptions(ink, 0.7F);
        level.addParticle(marker, target.x - 0.2D, target.y, target.z, 0.0D, 0.0D, 0.0D);
        level.addParticle(marker, target.x + 0.2D, target.y, target.z, 0.0D, 0.0D, 0.0D);
        level.addParticle(marker, target.x, target.y - 0.2D, target.z, 0.0D, 0.0D, 0.0D);
        level.addParticle(marker, target.x, target.y + 0.2D, target.z, 0.0D, 0.0D, 0.0D);
    }

    private static void playChime(SpellTier tier) {
        float pitch = 1.0F + tier.ordinal() * 0.12F;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, pitch, 0.3F));
    }

    private CastController() {
    }
}
