package com.ew.ew.trial;

import java.util.*;
import com.ew.ew.command.TrialDebug;
import com.ew.ew.enemy.EnemyProfile;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.TrialHumanoid;
import com.ew.ew.entity.SpellBolt;
import com.ew.ew.net.RoomActionPayload;
import com.ew.ew.player.*;
import com.ew.ew.registry.EWEntities;
import com.ew.ew.system.Tale;
import com.ew.ew.system.MonsterSystem;
import com.ew.ew.system.SpellCaster;
import com.ew.ew.trial.room.RoomPlan;
import com.ew.ew.trial.room.RoomRuntime;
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
    /** S26.3：供 /ew debug room 判断是否与正式试炼冲突。 */
    public static boolean trialInProgress(){return current!=null;}
    /** S30 /ew ping：正式试炼优先取当前玩家所在的战斗房运行时；否则交调试房。 */
    public static RoomRuntime roomRuntimeFor(ServerPlayer p){
        if(current!=null && current.player==p && current.roomRuntime!=null
            && p.level()==current.arena) return current.roomRuntime;
        return null;
    }
    /** S26.3：试炼维度（调试房间与正式试炼共用）。 */
    public static ServerLevel trialLevel(net.minecraft.server.MinecraftServer server){return server.getLevel(DIM);}
    /** S26.3 C2S 房间动作入口：正式试炼优先，否则交给独立调试房间。 */
    public static void handleRoomAction(ServerPlayer p,RoomActionPayload payload){
        if(current!=null && current.player==p){
            if(current.roomRuntime!=null && current.run.phase()==FIGHT && p.level()==current.arena)
                current.roomRuntime.onAction(p,payload.deviceId(),payload.actionOrdinal());
            return;
        }
        TrialDebug.debugRoomAction(p,payload.deviceId(),payload.actionOrdinal());
    }
    private final ServerPlayer player;
    private final ServerLevel arena;
    private final TrialRun run;
    private final List<Mob> wave=new ArrayList<>();
    private final long seed;
    /** S26.3：RELAY（R1）/ VAULT（R2）/ S27 INFIRMARY（R3）由它接管；其余房间为 null。 */
    private RoomRuntime roomRuntime;
    private int ticks;
    private int doorReady;
    private boolean entering=true;
    /** S31 B2 双路线结局写入本次通关报告的固定文本；B1 也有“仲裁终止”记录。 */
    private String bossEndingReport;
    /** S28：独立跨房事件状态，随本次 Trials 生命周期释放；不改 TrialRun / RunProfile。 */
    private final RunEventState eventState = new RunEventState();
    /** S29：四流派构筑，随本次 Trials 生命周期释放；不写 TrialRun / RunProfile。 */
    private final RunBuildState buildState = new RunBuildState();
    /** 当前正在打的是 2→3 之间的事件转场房（run.site 仍是选定的第 3 战斗房）。 */
    private boolean eventInterludeRunning;
    private Trials(ServerPlayer p,ServerLevel level) {
        player=p;
        arena=level;
        long seed=p.getRandom().nextLong();
        run=new TrialRun(seed);
        this.seed=seed;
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
        if(TrialDebug.isDebugRoomActive()) return say(p,"调试房间仍在使用，请先 /ew debug room clear");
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
        if(!p.teleportTo(level,RoomPlan.SPAWN_X,RoomPlan.SPAWN_Y,RoomPlan.SPAWN_Z,Set.of(),RoomPlan.SPAWN_YAW,0,true)){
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
        // 共享 31×31×15 外壳统一由 RoomBuilder 按 RoomPlan 边界铺；LEGACY 分支只铺外壳，
        // 内部陈设由 layout() 负责。上游精装修 RoomBuilder 时这里会自动跟随。
        com.ew.ew.trial.room.RoomBuilder.buildRoom(arena,new RoomPlan.Spec(run.site(),seed),List.of());
    }
    private void clearStaleEnemies(){
        var bounds=RoomPlan.clearBounds();
        for(var item:arena.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,bounds)) item.discard();
        for(var orb:arena.getEntitiesOfClass(ExperienceOrb.class,bounds)) orb.discard();
        for(var m:arena.getEntitiesOfClass(Mob.class,bounds))
            if(m.entityTags().contains("ew_trial")) m.discard();
    }
    // Reuse the loaded arena. Only the shell, cover and northern terminals change.
    private void terminals(){
        for(int x=-RoomPlan.TERMINAL_HALF_WIDTH;x<=RoomPlan.TERMINAL_HALF_WIDTH;x++)
            for(int y=RoomPlan.TERMINAL_MIN_Y;y<=RoomPlan.TERMINAL_MAX_Y;y++){
            var block=Blocks.DEEPSLATE_BRICKS;
            if(run.phase()==PICK && x%RoomPlan.PICK_LAMP_SPACING==0 && y<=67)
                block=x<0?Blocks.SEA_LANTERN:x==0?Blocks.OCHRE_FROGLIGHT:Blocks.PEARLESCENT_FROGLIGHT;
            if(run.phase()==ROUTE){
                int distance=run.doors().size()==1?Math.abs(x):Math.abs(Math.abs(x)-RoomPlan.ROUTE_DOOR_OFFSET);
                if(distance<=1)block=y==68||distance==1?Blocks.SEA_LANTERN:
                    x<0?Blocks.CYAN_CONCRETE:x>0?Blocks.ORANGE_CONCRETE:Blocks.RED_CONCRETE;
            }
            arena.setBlock(new BlockPos(x,y,RoomPlan.NORTH_WALL_Z),block.defaultBlockState(),2);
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
        // 共享 31×31×15 外壳已经由 build() / RoomBuilder 铺好：这里先清空内部，再画 LEGACY 陈设。
        for(int x=RoomPlan.MIN_X+1;x<RoomPlan.MAX_X;x++)
            for(int z=RoomPlan.MIN_Z+1;z<RoomPlan.MAX_Z;z++)
                for(int y=RoomPlan.FLOOR_Y+1;y<RoomPlan.CEILING_Y;y++)
                    arena.setBlock(new BlockPos(x,y,z),Blocks.AIR.defaultBlockState(),2);
        int inner=RoomPlan.MAX_X-1;
        int ring=inner-2;
        for(int x=-inner;x<=inner;x++)for(int z=-inner;z<=inner;z++){
            int a=Math.abs(x),b=Math.abs(z);
            if(a==ring||b==ring)
                arena.setBlock(new BlockPos(x,RoomPlan.FLOOR_Y,z),trim.defaultBlockState(),2);
            if((a==ring||b==ring) && (a+b)%6==0)
                arena.setBlock(new BlockPos(x,RoomPlan.FLOOR_Y,z),Blocks.SEA_LANTERN.defaultBlockState(),2);
            boolean cover=switch(run.site()){
                case ENTRY -> a==4 && b==3 && x*z>0;
                case RELAY -> a==3 && b==3;
                case INFIRMARY -> a>=3 && z==0;
                case VAULT -> a==4 && b<=2;
                case NEST -> a>=2 && a<=4 && z==(x>0?2:-2);
                case CORE -> a==5 && b==4;
            };
            if(cover) for(int h=0;h<3;h++)
                arena.setBlock(new BlockPos(x,RoomPlan.FLOOR_Y+1+h,z),
                    (h==2?Blocks.SHROOMLIGHT:trim).defaultBlockState(),2);
        }
    }
    private void spawn(){
        if(roomRuntime!=null){roomRuntime.stop();roomRuntime=null;}
        wave.clear();
        eventInterludeRunning=false;
        if(!player.teleportTo(arena,RoomPlan.SPAWN_X,RoomPlan.SPAWN_Y,RoomPlan.SPAWN_Z,Set.of(),RoomPlan.SPAWN_YAW,0,true)){run.fail();return;}
        RoomPlan.RoomKind siteKind=RoomPlan.resolveSiteKind(run.site(),seed);
        if(RoomPlan.usesDevices(siteKind)){
            var spec=new RoomPlan.Spec(run.site(),seed,siteKind);
            roomRuntime=RoomRuntime.create(arena,spec,player);
            roomRuntime.setActProgress01(roomProgress01());
            roomRuntime.setEventState(eventState);
            roomRuntime.setBuildState(buildState);
            com.ew.ew.trial.room.RoomBuilder.buildRoom(arena,spec,roomRuntime.devices().views());
            roomRuntime.spawnWave();
            roomRuntime.sendSnapshot(player);
            status();
            return;
        }
        layout();
        terminals(); // 进入战斗：把上一阶段留在北墙的灯 / 光门刷回普通墙砖
        int bonus=2*(run.room()-1);
        var spawns=RoomPlan.legacySpawnPoints(run.site());
        switch(run.site()){
            case ENTRY -> {
                // S27：ENTRY 彻底告别原版僵尸 / 蜘蛛，改为 2 只试手人形原型（M13 + M2）。
                // 当前进度 0.0 走同一套渐进曲线：前 20% 房间 0% 混淆保护，必为原版教学样本。
                List<EnemyKind> base=List.of(EnemyKind.M13_WARDEN,EnemyKind.M2_HEAVY);
                List<EnemyKind> resolved=EnemyProfile.applyVariantCurve(
                    base,roomProgress01(),seed);
                for(int i=0;i<spawns.size() && i<resolved.size();i++)
                    addHumanoid(resolved.get(i),spawns.get(i));
            }
            case INFIRMARY -> {
                // S27 起由 RoomRuntime 的 R3_SILENT_WARD 接管，不会走到这里。
            }
            case NEST -> {for(var at:spawns)add(EntityType.SPIDER,at,14+bonus,"潜伏者");}
            case CORE -> {
                // S31：CORE 已由 RoomPlan.resolveSiteKind(CORE, seed) 分派 B1/B2 RoomRuntime，旧巨兽路径退役。
            }
            case RELAY, VAULT -> { /* RoomRuntime 已接管，不会走到这里 */ }
        }
        status();
    }
    /** S27：房间进度按 0..1 线性映射（ENTRY=0，CORE=1），供变体曲线使用。 */
    private double roomProgress01(){
        return Math.max(0.0D,Math.min(1.0D,
            (run.room()-1)/(double)(TrialRun.LAST-1)));
    }
    /** S27：正式试炼 ENTRY 使用与 RoomRuntime 同一种 ew:trial_humanoid 实体。 */
    private void addHumanoid(EnemyKind kind,RoomPlan.Point at){
        TrialHumanoid mob=EWEntities.TRIAL_HUMANOID.get().create(arena,EntitySpawnReason.EVENT);
        if(mob==null){run.fail();return;}
        mob.setKind(kind);
        mob.setHealth(mob.getMaxHealth());
        double dx=player.getX()-at.x(),dz=player.getZ()-at.z();
        float yaw=Math.abs(dx)+Math.abs(dz)<1.0E-6D?0.0F:
            (float)(Math.toDegrees(Math.atan2(dz,dx))-90.0D);
        mob.snapTo(at.x(),at.y(),at.z(),yaw,0.0F);
        mob.setCustomName(Component.translatable("entity.ew.trial_humanoid."+kind.id()));
        mob.setCustomNameVisible(true);
        mob.addTag("ew_trial");
        mob.setPersistenceRequired();
        if(!arena.addFreshEntity(mob)){run.fail();return;}
        wave.add(mob);
        if(!player.isCreative()) mob.setTarget(player);
    }
    private void add(EntityType<? extends Mob> type,RoomPlan.Point at,int hp,String name){
        var mob=type.create(arena,EntitySpawnReason.EVENT);
        if(mob==null){run.fail();return;}
        mob.setPos(at.x(),at.y(),at.z());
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
            (run.phase()==PICK?"右键北墙三盏灯选奖励（从左到右）":run.phase()==ROUTE?"右键北墙光门前进":fightTip())+" · /trial leave 撤离");
        for(int j=0;j<run.doors().size();j++)
            say(player,(run.doors().size()==1?"中门":j==0?"左门":"右门")+" /trial route "+(j+1)+"  "+run.doors().get(j).description());
        int i=0;
        for(var g:run.offers()) say(player,"/trial pick "+(++i)+"  "+g.text);
        return 1;
    }
    private String fightTip(){
        if(roomRuntime==null) return "击败全部敌人";
        if(roomRuntime.kind()==RoomPlan.RoomKind.EVENT_CHAMBER){
            return roomRuntime.devices().eventResolved()?"事件已抉择 · 击杀伏击后进入下一战斗房":
                "右键北侧事件选项抉择";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.R5_PRAYER_HALL){
            return "中断三座祷告祭坛（"+roomRuntime.devices().disruptedPrayerAltars()
                +"/"+roomRuntime.devices().totalPrayerAltars()+"）· 清光敌人不会通关";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.R4_FREIGHT_SHAFT){
            return "击杀全部敌人通关 · 引导崩解者砸开白名单结构可解封资源点";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.R6_COGNITION_CORRIDOR){
            return "击杀全部敌人 · 触发东西隐藏认知机关可全员 +30MP 并清零解析者层数";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.BOSS_ARBITER){
            return "击破 B1 Relc 终端仲裁机 · 三座外围终端最多封锁 2 模块 · P2/P3 启用解析护甲";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.BOSS_PRAYER){
            return "击破 B2 无声祷告者 · P2/P3 断供三座三角节点 · 清醒/异化双结局";
        }
        if(RoomPlan.forSite(run.site())==RoomPlan.RoomKind.R1_OBSERVATION){
            int done=0;
            for(var v:roomRuntime.devices().views())
                if(v.type()==com.ew.ew.trial.room.RoomDevices.DeviceType.R1_OBSERVATION
                    && v.state()==com.ew.ew.trial.room.RoomDevices.DeviceState.DISABLED) done++;
            return "读完两处观测装置（"+done+"/2）或清场";
        }
        if(RoomPlan.forSite(run.site())==RoomPlan.RoomKind.R3_SILENT_WARD){
            return "收集三份模拟记录（"+roomRuntime.devices().collectedRecordCount()
                +"/3）或清场 · 被动人形非敌对";
        }
        return "击败全部敌人 · 供能阵列四态影响敌方回蓝";
    }
    private int pick(int index){
        var g=run.pick(index);
        if(g==null) return say(player,"现在不能选择奖励");
        buildState.applyGift(g);
        if(g==SPRING) player.heal(8);
        if(g==SURGE) PlayerStats.addMana(player,40);
        say(player,"获得 "+g.text+" · 构筑 "+buildState.summary());
        doorReady=ticks+12;
        terminals();
        return status();
    }
    private int travel(int index){
        if(!run.travel(index))return say(player,"路线不可用");
        SpellCaster.clearInFlight(player);
        // S28：第 2 房清场并选定第 3 房后，仅插入一次事件转场；不改 run.room()/history。
        if(run.room()==3 && !eventState.interludeOffered()){
            enterEventInterlude();
            return 1;
        }
        spawn();
        return 1;
    }
    /** 插入一次 EVENT_CHAMBER 转场房：run.site/run.room 仍保留已选定的第 3 战斗房。 */
    private void enterEventInterlude(){
        if(roomRuntime!=null){roomRuntime.stop();roomRuntime=null;}
        wave.clear();
        if(!player.teleportTo(arena,RoomPlan.SPAWN_X,RoomPlan.SPAWN_Y,RoomPlan.SPAWN_Z,
                Set.of(),RoomPlan.SPAWN_YAW,0,true)){run.fail();return;}
        RunEventState.EventKind kind=eventState.startInterlude(seed);
        eventInterludeRunning=true;
        RoomPlan.Spec spec=RoomPlan.eventSpec(seed);
        roomRuntime=RoomRuntime.createEvent(arena,seed,player,kind,eventState);
        roomRuntime.setBuildState(buildState);
        com.ew.ew.trial.room.RoomBuilder.buildRoom(arena,spec,roomRuntime.devices().views());
        roomRuntime.spawnWave();
        roomRuntime.sendSnapshot(player);
        status();
    }
    private void discard(){
        if(roomRuntime!=null){roomRuntime.stop();roomRuntime=null;}
        for(var mob:wave) if(!mob.isRemoved()) mob.discard();
        wave.clear();
        clearStaleEnemies();
        eventState.reset();
        buildState.reset();
        eventInterludeRunning=false;
        current=null;
    }
    /**
     * S31 第一幕压轴结局结算：B2 按 Boss 死亡瞬间的理智/异化状态锁死双路线，
     * 立即发放纪念奖励并写入本次 ew:last_trial 报告；B1 记“仲裁终止”。
     */
    private void settleBossEnding(){
        if(roomRuntime==null || !roomRuntime.isBossRoom() || bossEndingReport!=null) return;
        if(roomRuntime.kind()==RoomPlan.RoomKind.BOSS_PRAYER){
            var route=roomRuntime.bossEndingRoute();
            double sanity=roomRuntime.bossEndingSanity();
            int nodes=roomRuntime.bossEndingNodes();
            String sanityText=String.format(java.util.Locale.ROOT,"%.1f",sanity);
            if(route==com.ew.ew.enemy.BossBrain.Prayer.EndingRoute.FULL_MUTATION){
                int disrupted=Math.max(0,3-nodes);
                player.heal(6.0F);
                PlayerStats.addMana(player,45.0D);
                var gained=buildState.grantBonusUpgrade(seed);
                say(player,"第一幕终局 · 彻底异化（称号：弑信者）· 获裂信残核 · 断供节点 "
                    +disrupted+" · 高风险爆发布局纪念奖励");
                if(gained!=null) say(player,"结局构筑 · "+gained.title()+" 升至 Lv."
                    +buildState.rank(gained));
                bossEndingReport="第一幕终局：彻底异化／弑信者／裂信残核（断供节点 "
                    +disrupted+"）";
            }else{
                // 未异化且理智 >0 的清醒终止路线（含 PENDING 兜底，永不误判成弑信者）。
                player.heal(12.0F);
                PlayerStats.addMana(player,60.0D);
                PlayerStats.addSanity(player,15.0D);
                say(player,"第一幕终局 · 清醒终止（称号：止祷者）· 获静祷遗核 · 剩余理智 "
                    +sanityText+" · 节点 "+nodes);
                bossEndingReport="第一幕终局：清醒终止／止祷者／静祷遗核（剩余理智 "
                    +sanityText+"，节点 "+nodes+"）";
            }
        }else{
            say(player,"第一幕终局 · 仲裁终止（B1 Relc 终端仲裁机已停摆）");
            bossEndingReport="第一幕终局：仲裁终止／B1 Relc 终端仲裁机";
        }
    }
    private void finish(String reason){
        String endingReport = this.bossEndingReport;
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
        if(endingReport!=null && !endingReport.isEmpty()) report+=" · "+endingReport;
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
        if(ticks%20==0){
            double regen=run.regen()+eventState.extraManaRegenPerSecond()
                +buildState.extraManaRegenPerSecond();
            if(regen>0) PlayerStats.addMana(player,regen);
        }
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
        if(roomRuntime!=null){
            RoomRuntime.Outcome outcome=roomRuntime.tick();
            if(outcome==RoomRuntime.Outcome.FAILED){finish("敌人异常离场");return;}
            if(outcome==RoomRuntime.Outcome.CLEARED){cleared();return;}
            if(ticks%40==0) player.sendOverlayMessage(Component.literal(runtimeOverlay()));
            return;
        }
        for(var mob:wave) if(mob.isRemoved() && !mob.isDeadOrDying()){finish("敌人异常离场");return;}
        wave.removeIf(LivingEntity::isDeadOrDying);
        if(wave.isEmpty()){cleared();return;}
        // S31：原 Ravager 半血咆哮幼蛛已随 CORE 双 Boss 分派退役。
        if(ticks%40==0) player.sendOverlayMessage(Component.literal("回响试炼 · "+run.room()+"/"+TrialRun.LAST+" "+run.site().title+"  敌人 "+wave.size()+"  剩余 "+((18000-ticks)/20)+" 秒"));
    }
    /** 房间清场（击杀清场或 R1 读条通关）后的统一结算：奖励、阶段推进与胜利收束。 */
    private void cleared(){
        // S28：事件转场房清场不等于第 3 战斗房清场，不得 run.clear()；立即进入已选定的战斗房。
        if(eventInterludeRunning && roomRuntime!=null
            && roomRuntime.kind()==RoomPlan.RoomKind.EVENT_CHAMBER){
            roomRuntime.stop();
            roomRuntime=null;
            eventInterludeRunning=false;
            eventState.activateForNextCombat();
            spawn();
            return;
        }
        if(roomRuntime!=null && roomRuntime.isBossRoom()){
            settleBossEnding();
        }
        double eventClearMana=eventState.onCombatCleared();
        run.clear();
        if(run.phase()==WON) finish("通关");
        else {
            if(run.healOnClear()>0)player.heal(run.healOnClear());
            float buildClearHealth=buildState.clearBonusHealth();
            if(buildClearHealth>0) player.heal(buildClearHealth);
            if(run.manaOnClear()>0)PlayerStats.addMana(player,run.manaOnClear());
            if(eventClearMana>0)PlayerStats.addMana(player,eventClearMana);
            double buildClearSanity=buildState.clearBonusSanity();
            if(buildClearSanity>0) PlayerStats.addSanity(player,buildClearSanity);
            if(run.room()>1)say(player,"清场 · "+run.site().description());
            terminals();
            status();
        }
    }
    private String runtimeOverlay(){
        String head="回响试炼 · "+run.room()+"/"+TrialRun.LAST+" "+run.site().title;
        if(roomRuntime.kind()==RoomPlan.RoomKind.EVENT_CHAMBER){
            return "回响试炼 · 事件抉择  "+roomRuntime.wave().size()+" 敌人  "+((18000-ticks)/20)+" 秒";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.R5_PRAYER_HALL){
            return head+"  祭坛 "+roomRuntime.devices().disruptedPrayerAltars()
                +"/"+roomRuntime.devices().totalPrayerAltars()+"  敌人 "+roomRuntime.wave().size()
                +"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.R4_FREIGHT_SHAFT){
            return head+"  结构 "+roomRuntime.devices().brokenStructureCount()
                +"/"+roomRuntime.devices().totalBreakableCount()+"  敌人 "+roomRuntime.wave().size()
                +"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.R6_COGNITION_CORRIDOR){
            int switches=0;
            for(var v:roomRuntime.devices().views())
                if(v.type()==com.ew.ew.trial.room.RoomDevices.DeviceType.R6_HIDDEN_SWITCH
                    && v.state()==com.ew.ew.trial.room.RoomDevices.DeviceState.SWITCH_TRIGGERED) switches++;
            return head+"  机关 "+switches+"/2  敌人 "+roomRuntime.wave().size()
                +"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.BOSS_ARBITER){
            TrialHumanoid boss=null;
            for(var mob:roomRuntime.wave()) if(mob instanceof TrialHumanoid h
                && h.getKind()==EnemyKind.B1_ARBITER) boss=h;
            return boss==null?head+"  B1 仲裁机已停摆":
                head+"  B1 "+boss.getBossPhase()+"  模块 "+boss.getArbiterModule()
                    +"  封锁 "+boss.arbiterBrain().lockedCount()+"/2  敌人 "
                    +roomRuntime.wave().size()+"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        if(roomRuntime.kind()==RoomPlan.RoomKind.BOSS_PRAYER){
            TrialHumanoid boss=null;
            for(var mob:roomRuntime.wave()) if(mob instanceof TrialHumanoid h
                && h.getKind()==EnemyKind.B2_PRAYER) boss=h;
            return boss==null?head+"  B2 祷告者已沉寂":
                head+"  B2 "+boss.getBossPhase()+"  节点 "
                    +roomRuntime.devices().activeManaNodeCount()+"/3"
                    +(boss.isPrayerMutated()?"  已异化":"")+"  敌人 "
                    +roomRuntime.wave().size()+"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        if(RoomPlan.forSite(run.site())==RoomPlan.RoomKind.R1_OBSERVATION){
            int done=0;
            for(var v:roomRuntime.devices().views())
                if(v.type()==com.ew.ew.trial.room.RoomDevices.DeviceType.R1_OBSERVATION
                    && v.state()==com.ew.ew.trial.room.RoomDevices.DeviceState.DISABLED) done++;
            return head+"  观测 "+done+"/2  敌人 "+roomRuntime.wave().size()+"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        if(RoomPlan.forSite(run.site())==RoomPlan.RoomKind.R3_SILENT_WARD){
            return head+"  记录 "+roomRuntime.devices().collectedRecordCount()
                +"/3  敌人 "+roomRuntime.wave().size()+"  剩余 "+((18000-ticks)/20)+" 秒";
        }
        return head+"  敌人 "+roomRuntime.wave().size()+"  剩余 "+((18000-ticks)/20)+" 秒";
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post e){
        if(current!=null) current.tick();
        TrialDebug.tickDebugRoom();
    }
    @SubscribeEvent public static void damage(LivingDamageEvent.Pre e){
        if(e.getEntity() instanceof ServerPlayer hurt){
            TrialDebug.debugOnPlayerDamaged(hurt);
            double debugIncoming=TrialDebug.debugIncomingDamageMultiplier(hurt);
            if(debugIncoming!=1.0D) e.setNewDamage((float)(e.getNewDamage()*debugIncoming));
        }
        if(e.getSource().getEntity() instanceof ServerPlayer attacker){
            double debugOutgoing=TrialDebug.debugOutgoingDamageMultiplier(
                attacker,e.getEntity(),isSpellDamage(e));
            if(debugOutgoing!=1.0D) e.setNewDamage((float)(e.getNewDamage()*debugOutgoing));
            if(isSpellDamage(e)){
                float refund=TrialDebug.debugSpellHitManaRefund(attacker,e.getEntity());
                if(refund>0.0F) PlayerStats.addMana(attacker,refund);
            }
        }
        var t=current;
        // S27：LivingDamageEvent.Pre 先于伤害落实转发误伤被动人形；RoomRuntime 内部另有
        // TrialHumanoid 的即时回调 + 40 tick 冷却，两路通知也只结算一次有限惩罚。
        if(e.getEntity() instanceof TrialHumanoid patient
            && patient.getKind()==EnemyKind.PASSIVE_PATIENT
            && e.getSource().getEntity() instanceof ServerPlayer attacker){
            TrialDebug.debugOnPassiveHarmed(attacker,patient);
            if(t!=null && t.roomRuntime!=null && patient.level()==t.arena)
                t.roomRuntime.onPassiveHarmed(attacker,patient);
        }
        if(t==null || e.getEntity().level()!=t.arena) return;
        if(e.getEntity()==t.player){
            e.setNewDamage(e.getNewDamage()*t.run.incoming()
                *t.eventState.incomingDamageMultiplier()
                *t.buildState.incomingDamageMultiplier());
            if(t.roomRuntime!=null) t.roomRuntime.onPlayerDamaged(t.player);
        }
        if(e.getSource().getEntity()==t.player && t.isWaveMob(e.getEntity())){
            boolean spell=isSpellDamage(e);
            double sanityRatio=PlayerStats.sanity(t.player)
                /Math.max(1.0E-9D,com.ew.ew.config.EWConfig.SANITY_MAX.get());
            double outgoing=t.run.outgoing()
                *t.eventState.outgoingDamageMultiplier(spell)
                *t.buildState.lowSanityDamageMultiplier(sanityRatio);
            if(!spell){
                boolean punishable = e.getEntity() instanceof TrialHumanoid target
                    && target.isPunishable();
                outgoing*=t.buildState.meleeDamageMultiplier(punishable);
            }
            e.setNewDamage((float)(e.getNewDamage()*outgoing));
            if(spell){
                float refund=t.buildState.spellHitManaRefund();
                if(refund>0.0F) PlayerStats.addMana(t.player,refund);
            }
        }
    }
    private static boolean isSpellDamage(LivingDamageEvent.Pre e){
        return e.getSource().getDirectEntity() instanceof SpellBolt;
    }
    private boolean isWaveMob(net.minecraft.world.entity.Entity entity){
        return wave.contains(entity) || (roomRuntime!=null && roomRuntime.ownsMob(entity));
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
                if(!owns(p) && p.isAlive() && p.tickCount%20==0 && !TrialDebug.ownsDebugPlayer(p)) home(p);
        }
    }
    @SubscribeEvent public static void blockUse(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock e){
        if(e.getEntity().level().dimension()!=DIM)return;
        e.setCanceled(true);
        if(!(e.getEntity() instanceof ServerPlayer p)||!p.isAlive()||
            e.getHand()!=net.minecraft.world.InteractionHand.MAIN_HAND)return;
        if(TrialDebug.debugBlockUse(p,e.getPos()))return;
        if(!owns(p))return;
        var pos=e.getPos();
        if(current.run.phase()==FIGHT && current.roomRuntime!=null){
            current.roomRuntime.interact(p,pos);
            return;
        }
        if(pos.getZ()!=RoomPlan.NORTH_WALL_Z||pos.getY()<RoomPlan.TERMINAL_MIN_Y||pos.getY()>RoomPlan.TERMINAL_MAX_Y)return;
        int x=pos.getX();
        if(current.run.phase()==PICK && pos.getY()<=67 && Math.abs(x)<=RoomPlan.PICK_LAMP_SPACING
            && x%RoomPlan.PICK_LAMP_SPACING==0)current.pick(x/RoomPlan.PICK_LAMP_SPACING+2);
        else if(current.run.phase()==ROUTE && current.ticks>=current.doorReady){
            if(current.run.doors().size()==1 && Math.abs(x)<=1)current.travel(1);
            else if(current.run.doors().size()==2 && Math.abs(Math.abs(x)-RoomPlan.ROUTE_DOOR_OFFSET)<=1)current.travel(x<0?1:2);
        }
    }
    @SubscribeEvent public static void breakBlock(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock e){
        if(e.getEntity().level().dimension()==DIM) e.setCanceled(true);
    }
    @SubscribeEvent public static void placeBlock(net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent e){
        if(e.getLevel() instanceof ServerLevel level && level.dimension()==DIM) e.setCanceled(true);
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent e){current=null;TrialDebug.resetDebugRoom();
        TrialDebug.resetDebugEventState();TrialDebug.resetDebugBuildState();}
}
