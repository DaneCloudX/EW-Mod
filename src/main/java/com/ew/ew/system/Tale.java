package com.ew.ew.system;

import com.ew.ew.player.*;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.monster.Monster;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import static net.minecraft.commands.Commands.literal;
import static com.ew.ew.registry.EWAttachments.*;

@EventBusSubscriber(modid="ew")
public final class Tale {
    public static PathRole role(Player p) { return PathRole.read(p.getData(PATH)); }
    public static String model(Player p) {
        return PathRole.model(p.getData(BREAK),p.getData(GUARD),p.getData(REVENGE),p.getData(RESCUE));
    }
    public static String counts(Player p) {
        return "破坏 "+p.getData(BREAK)+"   守护 "+p.getData(GUARD)+"   复仇 "+p.getData(REVENGE)+"   救赎 "+p.getData(RESCUE);
    }
    private static int progress(Player p,PathRole r) {
        return r.progress(p.getData(BREAK),p.getData(GUARD),p.getData(REVENGE),p.getData(RESCUE));
    }
    public static boolean awake(Player p) {
        var r=role(p);
        return r!=null && progress(p,r)>=r.goal();
    }
    public static String status(Player p) {
        var r=role(p);
        if(r==null) return "尚未立誓 · /tale 查看职业";
        if(awake(p)) return "已觉醒 · "+r.title;
        return "觉醒条件 · "+r.requirement()+" "+progress(p,r)+" / "+r.goal();
    }
    private static void record(ServerPlayer p,Supplier<AttachmentType<Integer>> stat) {
        String before=model(p);
        boolean wasAwake=awake(p);
        p.setData(stat,Math.min(1000000,p.getData(stat)+1));
        if(!wasAwake && awake(p)) p.sendSystemMessage(Component.literal(status(p)+" · "+role(p).awakenedEffect()));
        if(!before.equals(model(p))) p.sendSystemMessage(Component.literal("Tale · "+model(p)));
    }
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var root=literal("tale").executes(ctx->{
            var p=ctx.getSource().getPlayerOrException();
            p.sendSystemMessage(Component.literal("Tale · "+model(p)+"  "+counts(p)));
            p.sendSystemMessage(Component.literal(status(p)));
            for(var r:PathRole.values()) p.sendSystemMessage(Component.literal("/tale choose "+r.id()+"  "+r.title+" · "+r.effect));
            return 1;
        });
        var choose=literal("choose");
        for(var r:PathRole.values()) {
            choose.then(literal(r.id()).executes(ctx->{
                var p=ctx.getSource().getPlayerOrException();
                p.sendSystemMessage(Component.literal(r.title+" · "+r.effect+"。觉醒后 "+r.awakenedEffect()+"。永久选择，请输入 /tale choose "+r.id()+" confirm"));
                return 1;
            }).then(literal("confirm").executes(ctx->{
                var p=ctx.getSource().getPlayerOrException();
                if(!p.getData(PATH).isEmpty() || !active(p)) {
                    p.sendSystemMessage(Component.literal("已立誓或当前状态无法选择。"));
                    return 0;
                }
                p.setData(PATH,r.id());
                p.sendSystemMessage(Component.literal("古职业已定 · "+r.title));
                p.sendSystemMessage(Component.literal(status(p)));
                return 1;
            })));
        }
        event.getDispatcher().register(root.then(choose));
    }
    private static boolean active(ServerPlayer p) {
        return p.isAlive() && !p.isSpectator() && !MonsterSystem.isLocked(p);
    }
    private static boolean ally(ServerPlayer p,ServerPlayer q) {
        return p!=q && p.getTeam()!=null && p.getTeam()==q.getTeam() && active(q) && p.distanceToSqr(q)<=64;
    }
    private static boolean revenge(ServerPlayer p,Monster m) {
        return p.getLastHurtByMob()==m && p.tickCount-p.getLastHurtByMobTimestamp()<=200;
    }
    private static boolean pursuit(ServerPlayer p,Monster m) {
        if(p.getTeam()==null) return false;
        for(var q:p.level().players()) if(ally(p,q) && revenge(q,m)) return true;
        return false;
    }
    @SubscribeEvent
    public static void modify(LivingDamageEvent.Pre e) {
        if(e.getNewDamage()<=0) return;
        if(e.getEntity() instanceof Monster m && e.getSource().getEntity() instanceof ServerPlayer p && active(p)) {
            var r=role(p);
            if(r==null) return;
            boolean melee=e.getSource().getDirectEntity()==p &&
                    e.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK);
            boolean extended=p.getLastHurtByMob()==m && p.tickCount-p.getLastHurtByMobTimestamp()<=400;
            float factor=PathRole.bonus(r,awake(p),melee,m.getHealth()*2<=m.getMaxHealth(),
                    revenge(p,m),extended,r==PathRole.HUNTER && pursuit(p,m));
            if(factor!=1f) e.setNewDamage(e.getNewDamage()*factor);
        } else if(e.getEntity() instanceof ServerPlayer p && e.getSource().getEntity() instanceof Monster) {
            float factor=1f;
            for(var q:p.level().players()) if(ally(p,q) && role(q)==PathRole.GUARDIAN) {
                factor=Math.min(factor,awake(q) && p.getHealth()*2<=p.getMaxHealth()?.70f:.85f);
            }
            if(factor!=1f) e.setNewDamage(e.getNewDamage()*factor);
        }
    }
    @SubscribeEvent
    public static void observe(LivingDamageEvent.Post e) {
        if(e.getHealthDamage()<=0 || !(e.getEntity() instanceof Monster m)
                || !(e.getSource().getEntity() instanceof ServerPlayer p) || !active(p)) return;
        if((m.getTarget() instanceof ServerPlayer q && ally(p,q)) || pursuit(p,m)) record(p,GUARD);
        else record(p,revenge(p,m)?REVENGE:BREAK);
    }
    public static void assist(ServerPlayer p) {
        if(!p.isShiftKeyDown() || !active(p) || PlayerStats.mana(p)<10) return;
        ServerPlayer target=null;
        for(var q:p.level().players()) if(ally(p,q) && q.getHealth()<q.getMaxHealth()
                && (target==null || p.distanceToSqr(q)<p.distanceToSqr(target))) target=q;
        if(target==null) return;
        float hp=target.getHealth();
        boolean urgent=awake(p) && hp*2<=target.getMaxHealth();
        target.heal(role(p)==PathRole.REDEEMER?(urgent?6:4):2);
        if(target.getHealth()>hp) {
            PlayerStats.addMana(p,-10);
            record(p,RESCUE);
        }
    }
}
