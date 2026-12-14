package com.ew.ew.item;

import com.ew.ew.EWMod;
import com.ew.ew.config.EWConfig;
import com.ew.ew.player.*;
import com.ew.ew.system.MonsterSystem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.nbt.CompoundTag;

public final class MindRemedy extends Item {
    private final boolean tear;
    public MindRemedy(Properties p,boolean tear) { super(p); this.tear=tear; }

    private static CompoundTag saved(ServerPlayer p) {
        var root=p.getPersistentData();
        var saved=root.getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        root.put(Player.PERSISTED_NBT_TAG,saved);
        return saved;
    }
    public static void grant(ServerPlayer p) {
        if (!p.level().getServer().isSingleplayer() || p.isSpectator()) return;
        var data=saved(p);
        if(data.getBooleanOr("ew:tear_given",false) || data.getBooleanOr("ew:tear_used",false)) return;
        if (!p.addItem(new ItemStack(EWMod.TEAR.get()))) return;
        data.putBoolean("ew:tear_given",true);
        say(p,"获得醒神之泪 · 每个角色仅一次。主手潜行右键解除锁定，放入副手可在归零时自动使用。");
    }
    private static void say(ServerPlayer p,String text) { p.sendSystemMessage(Component.literal(text)); }

    private static void drink(ServerPlayer p,ItemStack stack) {
        var data=saved(p);
        long now=p.level().getGameTime();
        long left=data.getLongOr("ew:calm_until",0)-now;
        double value=PlayerStats.sanity(p);
        double amount=Mind.dose(value,PlayerStats.isLocked(p),EWConfig.SANITY_DRUG_MIN.get(),
                Math.min(EWConfig.SANITY_REGEN_ABOVE.get(),EWConfig.SANITY_MAX.get()),left);
        if(amount<=0) {
            say(p,PlayerStats.isLocked(p) ? "理智已锁定，静心药剂无效" :
                    left>0 ? "静心药剂冷却中 · 剩余 "+((left+19)/20)+" 秒" : "当前理智不在药剂生效区间");
            return;
        }
        PlayerStats.addSanity(p,amount);
        data.putLong("ew:calm_until",now+6000);
        stack.shrink(1);
        say(p,String.format(java.util.Locale.ROOT,"静心药剂 · 理智 +%.2f",amount));
    }

    public static boolean rescue(ServerPlayer target,ServerPlayer user,ItemStack stack,boolean automatic) {
        if(!stack.is(EWMod.TEAR.get()) || !target.isAlive() || target.isSpectator()) return false;
        if ((automatic || MonsterSystem.isLocked(target)) && !Destiny.of(target).canRescue()) {
            say(user,"废柴之命 · 无法以醒神之泪阻止或解除怪物化");
            return false;
        }
        var data=saved(target);
        if(data.getBooleanOr("ew:tear_used",false)) {
            if(!automatic) say(user,"该角色已使用过醒神之泪");
            return false;
        }
        if(!automatic && !MonsterSystem.isLocked(target) && !PlayerStats.isLocked(target)) {
            say(user,"无需解除锁定 · 可将醒神之泪放入副手");
            return false;
        }
        data.putBoolean("ew:tear_used",true);
        if(MonsterSystem.isLocked(target)) MonsterSystem.recover(target,MonsterSystem.RecoveryPath.ITEM);
        PlayerStats.setSanity(target,Math.max(PlayerStats.sanity(target),EWConfig.SANITY_LOCK_BELOW.get()));
        PlayerStats.setLocked(target,false);
        stack.shrink(1);
        say(target,"醒神之泪已消耗 · 理智锁定解除");
        return true;
    }

    @Override public InteractionResult use(Level level,Player player,InteractionHand hand) {
        if(player instanceof ServerPlayer p && !p.isSpectator() && !MonsterSystem.isLocked(p)) {
            var stack=p.getItemInHand(hand);
            if(tear && hand==InteractionHand.OFF_HAND) return InteractionResult.PASS;
            if(tear && !p.isShiftKeyDown()) say(p,"主手潜行右键使用，或放入副手等待归零");
            else if(tear) rescue(p,p,stack,false);
            else drink(p,stack);
        }
        return InteractionResult.SUCCESS;
    }
    @Override public InteractionResult interactLivingEntity(ItemStack stack,Player player,LivingEntity target,InteractionHand hand) {
        if(!tear || !(target instanceof Player)) return InteractionResult.PASS;
        if(target instanceof ServerPlayer other && player instanceof ServerPlayer p && !p.isSpectator()
                && !MonsterSystem.isLocked(p)) {
            if(hand==InteractionHand.OFF_HAND) return InteractionResult.PASS;
            if(MonsterSystem.isLocked(other)) rescue(other,p,stack,false);
            else say(p,"只能救援正在转化或已经怪物化的玩家");
        }
        return InteractionResult.SUCCESS;
    }
}
