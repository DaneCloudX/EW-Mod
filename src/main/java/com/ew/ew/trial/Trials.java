package com.ew.ew.trial;

import java.util.*;
import com.ew.ew.player.*;
import com.ew.ew.system.Tale;
import com.ew.ew.system.MonsterSystem;
import com.ew.ew.system.SpellCaster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static com.ew.ew.registry.EWAttachments.*;
import static com.ew.ew.trial.TrialRun.Phase.*;
import static com.ew.ew.trial.TrialRun.Gift.*;
import static net.minecraft.commands.Commands.literal;

@EventBusSubscriber(modid="ew")
public final class Trials {
    private static final ResourceKey<Level> DIM=ResourceKey.create(Registries.DIMENSION,Identifier.fromNamespaceAndPath("ew","trial"));
    private static Trials current;
    static Trials active(){return current;}
    static Trials activeFor(ServerPlayer p){return owns(p)?current:null;}
    ServerPlayer player(){return player;}
    TrialRun run(){return run;}
    int ticks(){return ticks;}
    private final ServerPlayer player;
    private final ServerLevel arena;
    private final TrialRun run;
    private final List<Mob> wave=new ArrayList<>();
    private int ticks;
    private int doorReady;
    private boolean entering=true;
    private boolean roar;
    private Trials(ServerPlayer p,ServerLevel level) {
        player=p;
        arena=level;
        run=new TrialRun(p.getRandom().nextLong());
    }
    private static int say(ServerPlayer p,String s){
        p.sendSystemMessage(Component.literal("§6回响试炼 §8· §f"+s));
        return 1;
    }
    private static boolean owns(ServerPlayer p){return current!=null && current.player==p;}
    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event){
        var root=literal("trial").executes(c->{
            var p=c.getSource().getPlayerOrException();
            if(owns(p)) return current.status();
            String last=p.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG).getStringOr("ew:last_trial","");
            if(!last.isEmpty()) say(p,"上局 · "+last);
            return say(p,"通关 "+p.getData(TRIAL_WINS)+" 次 · /trial start [职业] · breaker / guardian / avenger / redeemer / hunter · /trial leave 撤离");
        });
        var enter=literal("start").executes(c->start(c.getSource().getPlayerOrException(),PathRole.BREAKER));
        for(var role:PathRole.values()) enter.then(literal(role.id()).executes(c->start(c.getSource().getPlayerOrException(),role)));
        root.then(enter);
        root.then(literal("leave").executes(c->{
            var p=c.getSource().getPlayerOrException();
            if(owns(p)) current.finish("主动撤离");
            else if(p.level().dimension()==DIM) home(p);
            else return say(p,"未进入试炼");
            return 1;
        }));
        var pick=literal("pick");
        for(int n=1;n<=3;n++){
            int i=n;
            pick.then(literal(""+i).executes(c->{
                var p=c.getSource().getPlayerOrException();
                if(!owns(p) || p.level()!=current.arena || !p.isAlive()) return say(p,"未进入试炼");
                return current.pick(i);
            }));
        }
        var route=literal("route");
        for(int n=1;n<=2;n++){
            int index=n;
            route.then(literal(""+index).executes(c->{
                var p=c.getSource().getPlayerOrException();
                if(!owns(p)||p.level()!=current.arena||!p.isAlive())return 0;
                return current.travel(index);
            }));
        }
        event.getDispatcher().register(root.then(route).then(pick));
    }
    static int start(ServerPlayer p,PathRole role){
        boolean hall=Gallery.inside(p);
        if(hall && (Gallery.role(p)!=role || Gallery.fate(p)==null || Gallery.gift(p)==0 || Gallery.origin(p).isEmpty()))
            return say(p,"请在琥珀门选择职业和祝福后启动");
        if(current!=null) return say(p,"试炼场已占用");
        if((!hall && p.level().dimension()!=Level.OVERWORLD) || !p.isAlive() || p.isSpectator() ||
           p.isPassenger() || p.isSleeping() || MonsterSystem.isLocked(p)) return say(p,"请在主世界正常状态下进入");
        var level=p.level().getServer().getLevel(DIM);
        if(level==null || level.getDifficulty()==Difficulty.PEACEFUL) return say(p,"需要试炼维度与非和平难度");
        if(!level.players().isEmpty()) return say(p,"试炼场尚有人停留");
        if(RunProfile.active(p)) return say(p,"还有角色数据待恢复");
        if(p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()) return say(p,"请关闭容器并放下鼠标物品");
        for(int i=1;i<=4;i++) if(!p.inventoryMenu.getSlot(i).getItem().isEmpty()) return say(p,"请先收起合成栏物品");
        var backup=RunProfile.capture(p);
        var t=new Trials(p,level);
        // Keep the four arena chunks active while the player changes dimensions.
        level.getChunkSource().addTicketWithRadius(TicketType.ENDER_PEARL,new net.minecraft.world.level.ChunkPos(0,0),3);
        t.build();
        p.setData(TRIAL_HOME,hall?Gallery.origin(p):p.getX()+" "+p.getY()+" "+p.getZ()+" "+p.getYRot()+" "+p.getXRot());
        if(!p.teleportTo(level,.5,65,5.5,Set.of(),180,0,true)){
            p.setData(TRIAL_HOME,"");
            return say(p,"传送失败");
        }
        current=t;
        S24TrialAdapter.onTrialStarted(p);
        var fate=hall?Gallery.fate(p):TrialRun.draw(p.getRandom().nextInt(100));
        if(hall) t.run.opening(Gallery.gift(p));
        Gallery.consume(p);
        RunProfile.enter(p,backup,role,fate);
        say(p,"本局 · "+role.title+" / "+fate.title+" · 装备和成长仅限本局");
        say(p,"试炼场准备中…");
        return 1;
    }
    private static void home(ServerPlayer p){
        var world=p.level().getServer().overworld();
        String[] a=p.getData(TRIAL_HOME).split(" ");
        if(a.length!=5){
            var spawn=world.getRespawnData().pos();
            p.teleportTo(world,spawn.getX()+.5,spawn.getY(),spawn.getZ()+.5,Set.of(),0,0,true);
            return;
        }
        if(p.teleportTo(world,Double.parseDouble(a[0]),Double.parseDouble(a[1]),Double.parseDouble(a[2]),
                Set.of(),Float.parseFloat(a[3]),Float.parseFloat(a[4]),true)) p.setData(TRIAL_HOME,"");
        else say(p,"请用 /trial leave 重试返回");
    }
    private void build(){
        for(int x=-9;x<=9;x++) for(int z=-9;z<=9;z++){
            int r=Math.max(Math.abs(x),Math.abs(z));
            for(int y=64;y<=72;y++){
                var block=y==64?(r==7 || r==0?Blocks.SEA_LANTERN:Blocks.DEEPSLATE_TILES):
                    y==72?Blocks.POLISHED_BLACKSTONE:r==9?((x+z)%4==0?Blocks.CHISELED_DEEPSLATE:Blocks.DEEPSLATE_BRICKS):Blocks.AIR;
                arena.setBlock(new BlockPos(x,y,z),block.defaultBlockState(),2);
            }
        }
    }
    private void clearStaleEnemies(){
        for(var item:arena.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new AABB(-10,63,-10,11,75,11))) item.discard();
        for(var orb:arena.getEntitiesOfClass(ExperienceOrb.class,new AABB(-10,63,-10,11,75,11))) orb.discard();
        for(var m:arena.getEntitiesOfClass(Mob.class,new AABB(-10,63,-10,11,75,11)))
            if(m.entityTags().contains("ew_trial")) m.discard();
    }
    // Reuse the loaded arena. Only the shell, cover and northern terminals change.
    private void terminals(){
        for(int x=-6;x<=6;x++)for(int y=65;y<=68;y++){
            var block=Blocks.DEEPSLATE_BRICKS;
            if(run.phase()==PICK && x%5==0 && y<=67)
                block=x<0?Blocks.SEA_LANTERN:x==0?Blocks.OCHRE_FROGLIGHT:Blocks.PEARLESCENT_FROGLIGHT;
            if(run.phase()==ROUTE){
                int distance=run.doors().size()==1?Math.abs(x):Math.abs(Math.abs(x)-3);
                if(distance<=1)block=y==68||distance==1?Blocks.SEA_LANTERN:
                    x<0?Blocks.CYAN_CONCRETE:x>0?Blocks.ORANGE_CONCRETE:Blocks.RED_CONCRETE;
            }
            arena.setBlock(new BlockPos(x,y,-9),block.defaultBlockState(),2);
        }
    }
    private void layout(){
        var trim=switch(run.site()){
            case ENTRY -> Blocks.POLISHED_BASALT;
            case RELAY -> Blocks.WAXED_OXIDIZED_CUT_COPPER;
            case INFIRMARY -> Blocks.SMOOTH_QUARTZ;
            case VAULT -> Blocks.WAXED_CUT_COPPER;
            case NEST -> Blocks.PURPUR_BLOCK;
            case CORE -> Blocks.RED_NETHER_BRICKS;
        };
        for(int x=-8;x<=8;x++)for(int z=-8;z<=8;z++){
            int a=Math.abs(x),b=Math.abs(z);
            if(Math.max(a,b)==6 || a==8 || b==8)
                arena.setBlock(new BlockPos(x,64,z),trim.defaultBlockState(),2);
            if(a==8 || b==8){
                for(int y=65;y<=71;y++){
                    boolean rib=(a==8?b:a)%4==0;
                    var block=y==71||rib?(rib && y==69?Blocks.SEA_LANTERN:trim):Blocks.AIR;
                    if(z==-8 && y<71)block=Blocks.AIR;
                    arena.setBlock(new BlockPos(x,y,z),block.defaultBlockState(),2);
                }
            }
            if(a>5||b>4)continue;
            boolean cover=switch(run.site()){
                case ENTRY -> a==4 && b==3 && x*z>0;
                case RELAY -> a==3 && b==3;
                case INFIRMARY -> a>=3 && z==0;
                case VAULT -> a==4 && b<=2;
                case NEST -> a>=2 && a<=4 && z==(x>0?2:-2);
                case CORE -> a==5 && b==4;
            };
            for(int h=0;h<3;h++)
                arena.setBlock(new BlockPos(x,65+h,z),(cover?(h==2?Blocks.SHROOMLIGHT:trim):Blocks.AIR).defaultBlockState(),2);
        }
        terminals();
    }
    private void spawn(){
        wave.clear();
        if(!player.teleportTo(arena,.5,65,5.5,Set.of(),180,0,true)){run.fail();return;}
        layout();
        int bonus=2*(run.room()-1);
        switch(run.site()){
            case ENTRY -> {
                add(EntityType.HUSK,-3,20,"沙影");
                add(player.getRandom().nextBoolean()?EntityType.SPIDER:EntityType.HUSK,3,16,"游荡者");
            }
            case RELAY -> {for(int x:new int[]{-4,0,4})add(EntityType.SPIDER,x,10+bonus,"回响幼蛛");}
            case INFIRMARY -> {for(int x:new int[]{-3,3})add(EntityType.HUSK,x,18+bonus,"残损沙影");}
            case VAULT -> {
                add(EntityType.VINDICATOR,0,34+bonus,"精英 · 断誓者");
                add(EntityType.HUSK,3,16+bonus,"守库者");
            }
            case NEST -> {for(int x:new int[]{-5,-2,2,5})add(EntityType.SPIDER,x,14+bonus,"潜伏者");}
            case CORE -> add(EntityType.RAVAGER,0,70,"首领 · 回响巨兽");
        }
        status();
    }
    private void add(EntityType<? extends Mob> type,int x,int hp,String name){
        var mob=type.create(arena,EntitySpawnReason.EVENT);
        if(mob==null){run.fail();return;}
        mob.setPos(x+.5,65,-5.5);
        mob.setCustomName(Component.literal(name));
        mob.setCustomNameVisible(true);
        mob.addTag("ew_trial");
        mob.setPersistenceRequired();
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(hp);
        mob.setHealth(hp);
        if(!arena.addFreshEntity(mob)){run.fail();return;}
        wave.add(mob);
        if(!player.isCreative()) mob.setTarget(player);
    }
    private int status(){
        say(player,"第 "+run.room()+" / "+TrialRun.LAST+" 关 · "+run.site().title+" · "+
            (run.phase()==PICK?"右键北墙三盏灯选奖励（从左到右）":run.phase()==ROUTE?"右键北墙光门前进":"击败全部敌人")+" · /trial leave 撤离");
        for(int j=0;j<run.doors().size();j++)
            say(player,(run.doors().size()==1?"中门":j==0?"左门":"右门")+" /trial route "+(j+1)+"  "+run.doors().get(j).description());
        int i=0;
        for(var g:run.offers()) say(player,"/trial pick "+(++i)+"  "+g.text);
        return 1;
    }
    private int pick(int index){
        var g=run.pick(index);
        if(g==null) return say(player,"现在不能选择奖励");
        if(g==SPRING) player.heal(8);
        if(g==SURGE) PlayerStats.addMana(player,40);
        say(player,"获得 "+g.text);
        doorReady=ticks+12;
        terminals();
        return status();
    }
    private int travel(int index){
        if(!run.travel(index))return say(player,"路线不可用");
        SpellCaster.clearInFlight(player);
        spawn();
        return 1;
    }
    private void discard(){
        for(var mob:wave) if(!mob.isRemoved()) mob.discard();
        wave.clear();
        clearStaleEnemies();
        current=null;
    }
    private void finish(String reason){
        // S25.2：必须在清理场地与 RunProfile.restore 之前冻结只读结算快照。
        S24TrialAdapter.onTrialFinished(this, reason);
        discard();
        SpellCaster.clearInFlight(player);
        if(run.phase()==WON){
            int wins=Math.min(1000000,player.getData(TRIAL_WINS)+1);
            player.setData(TRIAL_WINS,wins);
            reason="通关！累计 "+wins+" 次";
        }
        String report=reason+" · 第 "+run.room()+" 关 · "+Tale.role(player).title+" / "+Destiny.of(player).title+" · Tale "+Tale.model(player);
        var saved=player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        report+=" · "+run.route();
        saved.putString("ew:last_trial",report);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG,saved);
        say(player,report);
        if(player.level()==arena && player.isAlive()) home(player);
        if(player.level()!=arena) RunProfile.restore(player);
    }
    private void tick(){
        if(MonsterSystem.isLocked(player)){finish("理智崩溃");return;}
        if(run.phase()==FAILED){finish("试炼失败");return;}
        if(player.level()!=arena || !player.isAlive() || player.isSpectator() ||
            arena.getDifficulty()==Difficulty.PEACEFUL || player.getY()<63 || ++ticks>18000){
            finish("试炼结束");return;
        }
        if(entering){
            if(ticks>200){finish("场地加载超时");return;}
            if(ticks<15) return;
            for(int x=-1;x<=0;x++) for(int z=-1;z<=0;z++)
                if(!arena.getChunkSource().isPositionTicking(net.minecraft.world.level.ChunkPos.pack(x,z))) return;
            clearStaleEnemies();
            entering=false;
            spawn();
            return;
        }
        if(ticks%20==0 && run.regen()>0) PlayerStats.addMana(player,run.regen());
        if(run.phase()!=FIGHT){
            if(ticks%10==0){
                int x=player.getBlockX();
                String tip=run.phase()==PICK?"北墙三灯 · "+run.offers().get(x<-2?0:x>2?2:1).text:
                    run.doors().size()==1?"北墙中门 · "+run.doors().getFirst().description():
                    (x<0?"北墙左门 · ":"北墙右门 · ")+run.doors().get(x<0?0:1).description();
                player.sendOverlayMessage(Component.literal(tip+" · 右键选择"));
            }
            return;
        }
        for(var mob:wave) if(mob.isRemoved() && !mob.isDeadOrDying()){finish("敌人异常离场");return;}
        wave.removeIf(LivingEntity::isDeadOrDying);
        if(wave.isEmpty()){
            run.clear();
            if(run.phase()==WON) finish("通关");
            else {
                if(run.healOnClear()>0)player.heal(run.healOnClear());
                if(run.manaOnClear()>0)PlayerStats.addMana(player,run.manaOnClear());
                if(run.room()>1)say(player,"清场 · "+run.site().description());
                terminals();
                status();
            }
            return;
        }
        if(run.room()==TrialRun.LAST && !roar && wave.getFirst().getType()==EntityType.RAVAGER && wave.getFirst().getHealth()<=35){
            roar=true;
            say(player,"巨兽怒吼 · 两只回响幼蛛加入战斗");
            add(EntityType.SPIDER,-2,10,"回响幼蛛");
            add(EntityType.SPIDER,2,10,"回响幼蛛");
        }
        if(ticks%40==0) player.sendOverlayMessage(Component.literal("回响试炼 · "+run.room()+"/"+TrialRun.LAST+" "+run.site().title+"  敌人 "+wave.size()+"  剩余 "+((18000-ticks)/20)+" 秒"));
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){
        if(current!=null) current.tick();
    }
    @SubscribeEvent public static void damage(LivingDamageEvent.Pre e){
        var t=current;
        if(t==null || e.getEntity().level()!=t.arena) return;
        if(e.getEntity()==t.player) e.setNewDamage(e.getNewDamage()*t.run.incoming());
        if(e.getSource().getEntity()==t.player && t.wave.contains(e.getEntity()))
            e.setNewDamage(e.getNewDamage()*t.run.outgoing());
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void lethal(LivingDeathEvent e){
        if(current!=null && e.getEntity()==current.player && current.player.level()==current.arena){
            e.setCanceled(true);
            current.player.setHealth(1);
            current.run.fail();
        }
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){
        if(current!=null && e.getEntity()==current.player) current.discard();
    }
    @SubscribeEvent public static void recover(ServerTickEvent.Post e){
        for(var p:e.getServer().getPlayerList().getPlayers())
            if(p.level().dimension()!=DIM && !owns(p) && RunProfile.active(p)) RunProfile.restore(p);
        var arena=e.getServer().getLevel(DIM);
        if(arena!=null && !arena.players().isEmpty()){
            for(var p:List.copyOf(arena.players()))
                if(!owns(p) && p.isAlive() && p.tickCount%20==0) home(p);
        }
    }
    @SubscribeEvent public static void blockUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock e){
        if(e.getEntity().level().dimension()!=DIM)return;
        e.setCanceled(true);
        if(!(e.getEntity() instanceof ServerPlayer p)||!owns(p)||!p.isAlive()||
            e.getHand()!=net.minecraft.world.InteractionHand.MAIN_HAND)return;
        var pos=e.getPos();
        if(pos.getZ()!=-9||pos.getY()<65||pos.getY()>68)return;
        int x=pos.getX();
        if(current.run.phase()==PICK && pos.getY()<=67 && Math.abs(x)<=5 && x%5==0)current.pick(x/5+2);
        else if(current.run.phase()==ROUTE && current.ticks>=current.doorReady){
            if(current.run.doors().size()==1 && Math.abs(x)<=1)current.travel(1);
            else if(current.run.doors().size()==2 && Math.abs(Math.abs(x)-3)<=1)current.travel(x<0?1:2);
        }
    }
    @SubscribeEvent public static void breakBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock e){
        if(e.getEntity().level().dimension()==DIM) e.setCanceled(true);
    }
    @SubscribeEvent public static void placeBlock(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent e){
        if(e.getLevel() instanceof ServerLevel level && level.dimension()==DIM) e.setCanceled(true);
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e){current=null;}
}
