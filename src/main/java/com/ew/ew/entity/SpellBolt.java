package com.ew.ew.entity;

import com.ew.ew.registry.EWEntities;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 施法弹丸（{@code ew:spell_bolt}）。
 *
 * <p>用 {@link ThrowableItemProjectile} 做基类是刻意的：它自带「发射体 = 一个物品」的同步与
 * 判定，客户端渲染可以直接复用原版的 {@code ThrownItemRenderer}，**不用写一行渲染代码**。
 * 外观就是那个物品的 16×16 图标在飞 —— 阶段 1 够用，等以后要真实模型再换渲染器。
 *
 * <p>参数（伤害/击退/点燃/减速）由施法时写进实体，命中时一次性结算。
 */
public class SpellBolt extends ThrowableItemProjectile {

    private float damage;
    private double knockback;
    private int igniteTicks;
    private int slowTicks;

    public SpellBolt(EntityType<? extends SpellBolt> type, Level level) {
        super(type, level);
    }

    public SpellBolt(Level level, LivingEntity owner, ItemStack stack) {
        super(EWEntities.SPELL_BOLT.get(), owner, level, stack);
    }

    /** 由施法管线在 spawn 后立刻调用。 */
    public void configure(float damage, double knockback, int igniteTicks, int slowTicks) {
        configure(damage, knockback, igniteTicks, slowTicks, 0, false, 0.0D);
    }

    /**
     * @param pierce  还能穿过几个目标（0 = 命中即消失）
     * @param homing  是否追踪最近的敌人
     */
    public void configure(float damage, double knockback, int igniteTicks, int slowTicks,
                          int pierce, boolean homing, double lifesteal) {
        this.damage = damage;
        this.knockback = knockback;
        this.igniteTicks = igniteTicks;
        this.slowTicks = slowTicks;
        this.pierceLeft = pierce;
        this.homing = homing;
        this.lifesteal = lifesteal;
    }

    /** 穿透剩下的次数。 */
    private int pierceLeft;
    /** 是否追踪。 */
    private boolean homing;
    /** 吸血比例（0 = 不吸血）。 */
    private double lifesteal;
    /** 命中玩家时额外削减的理智值（透支施法体等使用）。 */
    private double sanityDrain;

    public void setSanityDrain(double sanityDrain) {
        this.sanityDrain = Math.max(0.0D, sanityDrain);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.AMETHYST_SHARD;
    }

    /** 弹丸的拖尾：颜色跟着发射体物品走，省掉一整套同步字段。 */
    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide() && this.homing && this.tickCount > 1) {
            steerTowardsTarget();
        }
        if (this.level().isClientSide()) {
            DustParticleOptions dust = new DustParticleOptions(colorOf(this.getItem()), 0.9F);
            this.level().addParticle(dust, this.getX(), this.getY(), this.getZ(), 0.0D, 0.0D, 0.0D);
        }
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        super.onHitEntity(result);
        if (!(this.level() instanceof ServerLevel server)) {
            return;
        }
        Entity target = result.getEntity();
        if (target instanceof LivingEntity living) {
            // 连发的三颗弹丸是同一次施法，不该被原版的 10 tick 无敌帧吃掉后两颗
            living.invulnerableTime = 0;
            if (this.damage > 0.0F
                    && living.hurtServer(server, server.damageSources().indirectMagic(this, this.getOwner()), this.damage)) {
                Vec3 direction = this.getDeltaMovement().normalize();
                living.push(direction.x * this.knockback, 0.2D, direction.z * this.knockback);
                living.hurtMarked = true;
                if (this.igniteTicks > 0) {
                    living.igniteForTicks(this.igniteTicks);
                }
                if (this.slowTicks > 0) {
                    living.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, this.slowTicks, 1), this.getOwner());
                }
                if (this.lifesteal > 0.0D
                        && this.getOwner() instanceof net.minecraft.world.entity.LivingEntity owner) {
                    owner.heal((float) (this.damage * this.lifesteal));
                }
                if (this.sanityDrain > 0.0D && living instanceof net.minecraft.server.level.ServerPlayer sp) {
                    com.ew.ew.player.PlayerStats.addSanity(sp, -this.sanityDrain);
                }
            }
        }
        burst(server);
    }

    @Override
    protected void onHitBlock(BlockHitResult result) {
        super.onHitBlock(result);
        if (this.level() instanceof ServerLevel server) {
            burst(server);
        }
    }

    @Override
    protected void onHit(HitResult result) {
        boolean entityHit = result instanceof EntityHitResult;
        super.onHit(result);
        if (this.level().isClientSide()) {
            return;
        }
        // 穿透修正：还能穿的时候不消失，只往前顶一点，避免立刻重复命中同一个目标
        if (entityHit && this.pierceLeft > 0) {
            this.pierceLeft--;
            Vec3 dir = this.getDeltaMovement().normalize().scale(0.6D);
            this.setPos(this.getX() + dir.x, this.getY() + dir.y, this.getZ() + dir.z);
            return;
        }
        this.discard();
    }

    /** 追踪：把速度朝最近的敌人缓慢掰过去。 */
    private void steerTowardsTarget() {
        LivingEntity target = this.level().getEntitiesOfClass(LivingEntity.class,
                        this.getBoundingBox().inflate(12.0D),
                        e -> e != this.getOwner() && e.isAlive() && !(e instanceof net.minecraft.world.entity.player.Player))
                .stream()
                .min(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(this)))
                .orElse(null);
        if (target == null) {
            return;
        }
        Vec3 desired = target.position().add(0.0D, target.getBbHeight() * 0.5D, 0.0D)
                .subtract(this.position()).normalize().scale(this.getDeltaMovement().length());
        Vec3 mixed = this.getDeltaMovement().scale(0.75D).add(desired.scale(0.25D));
        this.setDeltaMovement(mixed);
    }

    private void burst(ServerLevel server) {
        com.ew.ew.system.EWSounds.play(server,position(),com.ew.ew.system.EWSounds.IMPACT_BELL);
        DustParticleOptions dust = new DustParticleOptions(colorOf(this.getItem()), 1.3F);
        server.sendParticles(dust, this.getX(), this.getY(), this.getZ(), 12, 0.2D, 0.2D, 0.2D, 0.05D);
    }

    private static int colorOf(ItemStack stack) {
        if (stack.is(Items.ENDER_PEARL)) return 0xC63891;
        if (stack.is(Items.QUARTZ)) return 0xADC3EF;
        if (stack.is(Items.FIRE_CHARGE)) {
            return 0xFF642F;
        }
        if (stack.is(Items.BLUE_ICE)) {
            return 0x56E8FF;
        }
        if (stack.is(Items.GLOWSTONE_DUST)) {
            return 0xFFCF48;
        }
        return 0xB89AFF;
    }
}
