package com.ew.ew.trial;

import java.util.*;
import com.ew.ew.player.Fate;

public final class TrialRun {
    public static final int LAST=5;
    public enum Room {
        ENTRY("接入大厅","沙影与游荡者"),
        RELAY("供能阵列","三只幼蛛 · 清场恢复 40 精神力"),
        INFIRMARY("修复舱","两只沙影 · 清场恢复 6 生命"),
        VAULT("封存库","精英与护卫 · 本局增伤 20%"),
        NEST("孵化室","四只蜘蛛 · 本局减伤 12%"),
        CORE("核心区","回响巨兽");
        public final String title,detail;
        Room(String title,String detail){this.title=title;this.detail=detail;}
        public String description(){return title+" · "+detail;}
    }
    private Room site=Room.ENTRY;
    private List<Room> doors=List.of();
    private final List<Room> history=new ArrayList<>(List.of(Room.ENTRY));
    public Room site(){return site;}
    public List<Room> doors(){return doors;}
    public String route(){return String.join(" → ",history.stream().map(r->r.title).toList());}
    /** S25.2 只读适配：结构化经过房间列表，不改变 S24 路线/随机规则。 */
    List<Room> historyRooms(){return List.copyOf(history);}
    /** S25.2 只读适配：已获局内祝福（开局的 opening 单独读取）。 */
    Set<Gift> acquiredGifts(){return Collections.unmodifiableSet(EnumSet.copyOf(gifts));}
    /** S25.2 只读适配：开局祝福编号（0 未选，1..3 对应 Gallery 三种开局）。 */
    int openingValue(){return opening;}
    public boolean travel(int option){
        if(phase!=Phase.ROUTE || option<1 || option>doors.size())return false;
        site=doors.get(option-1);
        history.add(site);
        doors=List.of();
        room++;
        phase=Phase.FIGHT;
        return true;
    }
    public enum Gift {
        EDGE("锋芒 · 伤害 +25%"), SHELL("石肤 · 受到的伤害 −20%"),
        SPRING("回春 · 立即恢复 8 生命"), SURGE("灵泉 · 立即恢复 40 精神力，每秒再回 2"),
        MEND("续航 · 此后每次清场恢复 3 生命"), FOCUS("回流 · 此后每次清场恢复 25 精神力"),
        PACT("血契 · 伤害 +50%，受到的伤害 +25%");
        public final String text;
        Gift(String text){this.text=text;}
    }
    public enum Phase { FIGHT, PICK, ROUTE, WON, FAILED }
    private Phase phase=Phase.FIGHT;
    private int room=1;
    private final Random rng;
    private final EnumSet<Gift> gifts=EnumSet.noneOf(Gift.class);
    private List<Gift> offers=List.of();
    public TrialRun(long seed){rng=new Random(seed);}
    public int room(){return room;}
    public Phase phase(){return phase;}
    public List<Gift> offers(){return offers;}
    public boolean has(Gift g){return gifts.contains(g);}
    public void clear(){
        if(phase!=Phase.FIGHT) return;
        if(room==LAST){phase=Phase.WON;return;}
        var pool=new ArrayList<>(EnumSet.complementOf(gifts));
        Collections.shuffle(pool,rng);
        offers=List.copyOf(pool.subList(0,3));
        phase=Phase.PICK;
    }
    public Gift pick(int index){
        if(phase!=Phase.PICK || index<1 || index>offers.size()) return null;
        Gift g=offers.get(index-1);
        gifts.add(g);
        offers=List.of();
        if(room==LAST-1) doors=List.of(Room.CORE);
        else {
            var pool=new ArrayList<>(List.of(Room.RELAY,Room.INFIRMARY,Room.VAULT,Room.NEST));
            pool.removeAll(history);
            Collections.shuffle(pool,rng);
            doors=List.copyOf(pool.subList(0,2));
        }
        phase=Phase.ROUTE;
        return g;
    }
    public void fail(){if(phase!=Phase.WON) phase=Phase.FAILED;}
    public static Fate draw(int roll) {
        if(roll<0 || roll>=100) throw new IllegalArgumentException("roll");
        if(roll<10) return Fate.FRAIL;
        if(roll<75) return Fate.COMMON;
        return roll==99?Fate.CHOSEN:Fate.GIFTED;
    }
    private int opening;
    public void opening(int n){
        if(n<1 || n>3 || opening!=0 || room!=1 || phase!=Phase.FIGHT) throw new IllegalArgumentException();
        opening=n;
    }
    public int regen(){return (has(Gift.SURGE)?2:0)+(opening==3?2:0);}
    public int healOnClear(){return (site==Room.INFIRMARY?6:0)+(has(Gift.MEND)?3:0);}
    public int manaOnClear(){return (site==Room.RELAY?40:0)+(has(Gift.FOCUS)?25:0);}
    private boolean cleared(Room r){return history.contains(r) && (site!=r || phase==Phase.PICK || phase==Phase.ROUTE);}
    public float outgoing(){
        return 1f+(cleared(Room.VAULT)?.20f:0)+(opening==1?.15f:0)+(has(Gift.EDGE)?.25f:0)+(has(Gift.PACT)?.5f:0);
    }
    public float incoming(){return (cleared(Room.NEST)?.88f:1f)*(opening==2?.88f:1f)*(has(Gift.SHELL)?.8f:1f)*(has(Gift.PACT)?1.25f:1f);}
}
