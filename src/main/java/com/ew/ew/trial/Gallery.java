package com.ew.ew.trial;

import com.ew.ew.player.*;
import com.ew.ew.system.MonsterSystem;
import com.ew.ew.registry.EWAttachments;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static net.minecraft.commands.Commands.literal;
import static com.ew.ew.trial.GalleryPlan.BASE;

@EventBusSubscriber(modid="ew")
public final class Gallery {
    static final ResourceKey<Level> DIM=ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("ew","gallery"));
    private static final String SAVE="ew:gallery_spawn",ROLE="ew:gallery_role",FATE="ew:gallery_fate",GIFT="ew:gallery_gift";
    private static final String[] sealed={"希望者","浴火者","创造者"};
    private static final Set<UUID> pending=new HashSet<>();
    private static final Set<UUID> queue=new LinkedHashSet<>();
    private static Iterator<Map.Entry<BlockPos,BlockState>> work;
    private static boolean ready,upgrading;
    private static final BlockPos REVISION = new BlockPos(0,BASE-5,0);
    private static int say(ServerPlayer p,String text){
        p.sendSystemMessage(Component.literal("§6Tale 模拟舱 §8· §f"+text));return 1;
    }
    static boolean inside(ServerPlayer p){return p.level().dimension()==DIM;}
    private static boolean valid(ServerPlayer p){
        return p.level().dimension()==Level.OVERWORLD && p.isAlive() && !p.isPassenger() && !p.isSleeping()
                && !p.isSpectator() && !MonsterSystem.isLocked(p) && !RunProfile.active(p);
    }
    @SubscribeEvent public static void register(RegisterCommandsEvent e){
        e.getDispatcher().register(literal("hall").executes(c->{
            var p=c.getSource().getPlayerOrException();
            if(inside(p)&&ready){spawn(p,p.level());return 1;}
            if(!inside(p)&&!valid(p))return say(p,"请从主世界进入");
            var level=p.level().getServer().getLevel(DIM);
            if(level==null) return say(p,"未加载回廊维度");
            queue.add(p.getUUID());
            return say(p,"正在校准 · /hall leave 可取消");
        }).then(literal("role").then(net.minecraft.commands.Commands.argument("id",com.mojang.brigadier.arguments.StringArgumentType.word()).executes(c->{
            var p=c.getSource().getPlayerOrException();
            var choice=PathRole.read(com.mojang.brigadier.arguments.StringArgumentType.getString(c,"id"));
            if(choice==null || !inside(p) || !p.isAlive() || p.isSpectator() || Math.abs(p.getX()-.5)>16
                || Math.abs(p.getZ()+49)>8 || !pending.remove(p.getUUID()))return 0;
            var data=p.getPersistentData();
            data.putString(ROLE,choice.id());
            if(fate(p)==null)data.putString(FATE,TrialRun.draw(p.getRandom().nextInt(100)).name());
            data.remove(GIFT);
            return say(p,choice.title+" · "+fate(p).title+" · 右键选祝福，潜行右键换职业");
        }))).then(literal("gate").executes(c->{
            var p=c.getSource().getPlayerOrException();
            if(!inside(p)||p.getY()>75||!p.isAlive())return say(p,"请先进入大厅");
            return p.teleportTo(p.level(),.5,BASE+7,-46.5,Set.of(),180,0,true)?1:0;
        })).then(literal("leave").executes(c->leave(c.getSource().getPlayerOrException()))));
    }
    private static void spawn(ServerPlayer p,ServerLevel l){
        if(!inside(p)) p.getPersistentData().putString(SAVE,p.getX()+" "+p.getY()+" "+p.getZ()+" "+p.getYRot()+" "+p.getXRot());
        if(p.teleportTo(l,.5,BASE+9,44.5,Set.of(),180,-10,true)){
            p.fallDistance=0;
            say(p,"沿青色引导线前往琥珀门，或用 /hall gate 直达，右键配置模拟。/hall leave 返回。");
        }
    }
    private static int leave(ServerPlayer p){
        queue.remove(p.getUUID());
        if(!inside(p)) return say(p,"已取消入场");
        String[] a=p.getPersistentData().getStringOr(SAVE,"").split(" ");
        var l=p.level().getServer().overworld();
        if(a.length==5) p.teleportTo(l,Double.parseDouble(a[0]),Double.parseDouble(a[1]),Double.parseDouble(a[2]),Set.of(),Float.parseFloat(a[3]),Float.parseFloat(a[4]),true);
        else {
            var pos=l.getRespawnData().pos();
            p.teleportTo(l,pos.getX()+.5,pos.getY(),pos.getZ()+.5,Set.of(),0,0,true);
        }
        return 1;
    }
    static boolean gate(int x,int z){return Math.abs(x)<=10 && z<=-49 && z>=-50;}
    static String boon(int id){
        return switch(id){case 1->"烈日 · 增伤 15%";case 2->"磐石 · 减伤 12%";case 3->"潮汐 · 每秒回复 2 精神力";default->"未选祝福";};
    }
    static PathRole role(ServerPlayer p){return PathRole.read(p.getPersistentData().getStringOr(ROLE,""));}
    static int gift(ServerPlayer p){return p.getPersistentData().getIntOr(GIFT,0);}
    static Fate fate(ServerPlayer p){
        String s=p.getPersistentData().getStringOr(FATE,"");
        return s.isEmpty()?null:Fate.read(s);
    }
    static void consume(ServerPlayer p){
        pending.remove(p.getUUID());
        for(String k:List.of(ROLE,FATE,GIFT,SAVE))p.getPersistentData().remove(k);
    }
    static String origin(ServerPlayer p){return p.getPersistentData().getStringOr(SAVE,"");}
    private static void use(ServerPlayer p,int x,int z){
        if(!gate(x,z)){
            if(Math.abs(x)>=41 && (Math.abs(z-8)<=2||Math.abs(z-24)<=2))say(p,"舱室尚未开放");
            return;
        }
        var data=p.getPersistentData();
        if(role(p)==null||p.isShiftKeyDown()){
            pending.add(p.getUUID());
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,new com.ew.ew.net.RoleMenu("gallery",role(p)==null?0:role(p).ordinal()));
        }else if(gift(p)==0){
            pending.remove(p.getUUID());
            int id=x<-1?1:x>1?3:2;
            data.putInt(GIFT,id);
            say(p,boon(id)+" · 再次右键确认启动，潜行右键重新配置");
        }else Trials.start(p,role(p));
    }
    @SubscribeEvent public static void interact(PlayerInteractEvent.RightClickBlock e){
        if(e.getEntity().level().dimension()!=DIM) return;
        e.setCanceled(true);
        if(e.getHand()==InteractionHand.MAIN_HAND && e.getEntity() instanceof ServerPlayer p && p.isAlive() && !p.isSpectator())
            use(p,e.getPos().getX(),e.getPos().getZ());
    }
    @SubscribeEvent public static void breakBlock(PlayerInteractEvent.LeftClickBlock e){
        if(e.getEntity().level().dimension()==DIM)e.setCanceled(true);
    }
    @SubscribeEvent public static void place(BlockEvent.EntityPlaceEvent e){
        if(e.getLevel() instanceof ServerLevel l && l.dimension()==DIM)e.setCanceled(true);
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e){work=null;queue.clear();pending.clear();ready=false;}
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){
        var server=e.getServer();var l=server.getLevel(DIM);
        if(l==null)return;
        if(!queue.isEmpty() || work!=null || (!ready && !l.players().isEmpty())){
            if(!ready && work==null){
                ready=l.getBlockState(REVISION).is(Blocks.LODESTONE);
                upgrading=false;
                for(int depth=2;depth<=4;depth++)
                    upgrading |= l.getBlockState(new BlockPos(0,BASE-depth,0)).is(Blocks.LODESTONE);
                if(!ready){
                    l.getChunkSource().addTicketWithRadius(TicketType.PORTAL,new net.minecraft.world.level.ChunkPos(0,0),6);
                    work=new GalleryPlan().blocks.entrySet().iterator();
                }
            }
            if(work!=null){
                for(int i=0;i<2800 && work.hasNext();i++){
                    var b=work.next();
                    var original=b.getValue().getBlock();
                    var material=com.ew.ew.registry.TaleMaterials.replacement(original);
                    if(original==Blocks.LIGHT){
                        if(l.isEmptyBlock(b.getKey()))l.setBlock(b.getKey(),b.getValue(),2);
                        continue;
                    }
                    if(upgrading){
                        var existing=l.getBlockState(b.getKey());
                        boolean legacy=existing.is(com.ew.ew.registry.TaleMaterials.legacyPanel()) &&
                            (original==Blocks.POLISHED_DEEPSLATE || original==Blocks.POLISHED_ANDESITE
                             || original==Blocks.SMOOTH_QUARTZ || original==Blocks.DEEPSLATE_TILES);
                        if(!legacy && (material==original || !existing.is(original)))continue;
                    }
                    l.setBlock(b.getKey(),material==original?b.getValue():material.defaultBlockState(),2|16);
                }
                if(work.hasNext())return;
                l.setBlock(REVISION,Blocks.LODESTONE.defaultBlockState(),2|16);
                com.ew.ew.EWMod.LOGGER.info("Tale gallery materials ready, S21 lighting upgrade={}",upgrading);
                work=null;ready=true;
            }
            for(UUID id:queue){
                var p=server.getPlayerList().getPlayer(id);
                if(p!=null && (inside(p)||valid(p))) spawn(p,l);
            }
            queue.clear();
        }
        if(l.players().isEmpty())return;
        long t=l.getGameTime();
        if(t%3==0){
            double a=t*.08;
            l.sendParticles(ParticleTypes.END_ROD,.5+3.6*Math.cos(a),BASE+23+Math.sin(a*2),.5+3.6*Math.sin(a),2,.05,.05,.05,.01);
        }
        for(var p:List.copyOf(l.players())){
            if(p.getY()<BASE-3||p.getY()>BASE+75){if(ready)spawn(p,l);else queue.add(p.getUUID());continue;}
            if(t%15!=0)continue;
            String help=p.getBlockZ()>-40?"沿青色光带前往琥珀门":role(p)==null?"右键配置模拟":gift(p)==0?
                role(p).title+" · 潜行右键换职业 · 右键门左侧烈日 / 中磐石 / 右侧潮汐":role(p).title+" · "+boon(gift(p))+" · 右键启动";
            p.sendOverlayMessage(Component.literal("§e"+help));
        }
    }
}
