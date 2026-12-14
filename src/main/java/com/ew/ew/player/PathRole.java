package com.ew.ew.player;

public enum PathRole {
    BREAKER("破坏者","近战对怪物伤害 +10%"),
    GUARDIAN("守护者","8 格内队友受到怪物伤害 −15%"),
    AVENGER("复仇者","10 秒内对最近伤害你的怪物增伤 30%"),
    REDEEMER("救赎者","潜行施法援护队友时恢复 4 点生命"),
    HUNTER("巡猎者","追击 10 秒内伤害附近队友的怪物 +20%");

    public final String title, effect;
    PathRole(String title,String effect) { this.title=title; this.effect=effect; }
    public String id() { return name().toLowerCase(java.util.Locale.ROOT); }
    public static PathRole read(String id) {
        for(var role:values()) if(role.id().equals(id)) return role;
        return null;
    }
    public String awakenedEffect() {
        return switch(this) {
            case BREAKER -> "破阵 · 近战对半血以下怪物增伤至 25%";
            case GUARDIAN -> "坚守 · 半血以下队友减伤提升至 30%";
            case AVENGER -> "追怨 · 反击增伤 30% 延长至 20 秒";
            case REDEEMER -> "回春 · 半血以下队友改为恢复 6 点";
            case HUNTER -> "合围 · 追击时若自身也受袭则增伤至 40%";
        };
    }
    public int progress(int strikes,int guards,int counters,int heals) {
        return switch(this) {
            case BREAKER -> strikes;
            case GUARDIAN -> guards;
            case AVENGER -> counters;
            case REDEEMER -> heals;
            case HUNTER -> Math.min(guards,counters);
        };
    }
    public int goal() { return this==HUNTER?6:12; }
    public String requirement() {
        return this==HUNTER?"守护与复仇各":title.substring(0,2);
    }
    public static float bonus(PathRole role,boolean awake,boolean melee,boolean weak,
                              boolean recent,boolean extended,boolean pursuit) {
        if(role==BREAKER && melee) return awake && weak?1.25f:1.1f;
        if(role==AVENGER && (recent || awake && extended)) return 1.3f;
        if(role==HUNTER && pursuit) return awake && recent?1.4f:1.2f;
        return 1f;
    }
    public static String model(int strikes,int guards,int counters,int heals) {
        int[] scores={strikes,guards,counters,heals};
        int best=-1,second=-1;
        for(int i=0;i<scores.length;i++) {
            if(best<0 || scores[i]>scores[best]) { second=best; best=i; }
            else if(second<0 || scores[i]>scores[second]) second=i;
        }
        if(scores[best]<3) return "采集中";
        if(Math.min(guards,counters)>=3 && Math.abs(guards-counters)<=2
                && Math.min(guards,counters)>Math.max(strikes,heals)) return HUNTER.title;
        if(scores[best]==scores[second]) return "多向共鸣";
        String prefix=scores[second]>=2 && scores[best]-scores[second]<=2
                ? new String[]{"破阵","守望","追怨","回春"}[second]+"·" : "";
        return prefix+values()[best].title;
    }
}
