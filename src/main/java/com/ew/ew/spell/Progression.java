package com.ew.ew.spell;

public final class Progression {
    private Progression() {}
    public static final int MAX = 30;
    public static final String[] TIERS = {"白","蓝","紫","橙"};
    public static final String[] QUALITY = {"普通","稀有","罕见","史诗"};

    public static int level(int xp) {
        return xp>=30 ? 3 : xp>=15 ? 2 : xp>=5 ? 1 : 0;
    }
    public static boolean eligible(SpellDef d,int grade) {
        return grade>=0 && grade<=3 && d!=null && SpellRules.error(d)==null
                && d.modifiers().size()<=(grade>=2 ? 3 : 2);
    }
    public static SpellDef apply(SpellDef d,int grade,int xp) {
        if (!eligible(d,grade)) return null;
        return new SpellDef(d.id(),d.intent(),d.element(),d.form(),d.modifiers(),0,grade,
                d.baseDamage(),d.castTimeTicks(),d.cooldownTicks()-2*level(xp),
                d.range(),d.knockback(),d.radius(),d.durationTicks());
    }
}
