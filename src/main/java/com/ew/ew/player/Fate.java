package com.ew.ew.player;

import java.util.Locale;

public enum Fate {
    FRAIL("废柴之命",8,0xFFB5C4C9,"怪物化后仅能经死亡恢复。"),
    COMMON("寻常之命",10,0xFF9FDCC8,"天赋平稳，无额外劫难。"),
    GIFTED("特别之命",13,0xFFC5A3FF,"精神力与构式熟练度成长更快。"),
    CHOSEN("天骄之命",30,0xFFFFCF74,"同维度 64 格内的队友精神力上限降低 5%。");

    public final String title,description;
    public final int tenths,color;
    Fate(String title,int tenths,int color,String description) {
        this.title=title;
        this.tenths=tenths;
        this.color=color;
        this.description=description;
    }
    public String rate() { return String.format(Locale.ROOT,"%.1f",tenths/10.0); }

    public static Fate draw(int roll,boolean available) {
        if(roll<0 || roll>=100000) throw new IllegalArgumentException("天命抽取范围错误");
        if(roll==0) return available?CHOSEN:COMMON;
        if(roll<=10) return FRAIL;
        if(roll<=10010) return GIFTED;
        return COMMON;
    }
    public static Fate read(String id) {
        for(var f:values()) if(f.name().equals(id)) return f;
        return COMMON;
    }
    public double mana(double base,double bonus,boolean cursed) {
        double total=(base*tenths/10.0+bonus)*(cursed?0.95:1.0);
        return Math.clamp(Math.round(total),0,1024);
    }
    public int chance(int base) {
        if(base>=100) return 100;
        return Math.clamp(Math.round(base*tenths/10f),0,100);
    }
    public boolean resists(boolean spent) { return this==CHOSEN && !spent; }
    public boolean canRescue() { return this!=FRAIL; }
}
