package com.ew.ew.spell;

import java.util.EnumSet;
import com.ew.ew.spell.SpellDef.*;

/** Shared validation for the built-in pool, JSON overrides and future rune crafting. */
public final class SpellRules {
    private SpellRules() {}

    public static boolean supported(Form form) {
        return switch (form) {
            case PROJECTILE, WAVE, ARRAY, SELF -> true;
            case ENCHANT, SUMMON, AURA -> false;
        };
    }

    public static boolean compatible(SpellDef d, Modifier m) {
        Form f = d.form();
        if (!supported(f) || !m.implemented()) return false;
        return switch (m) {
            case RAPID, SPLIT, HOMING, PIERCE -> f == Form.PROJECTILE;
            case AREA -> f == Form.ARRAY || f == Form.WAVE;
            case KNOCKBACK -> f == Form.PROJECTILE || f == Form.WAVE;
            case LIFESTEAL -> f != Form.SELF && d.baseDamage() > 0;
            case PERSIST -> f == Form.SELF ? d.durationTicks() >= 20 :
                    d.durationTicks() > 0 && (d.element() == Element.FIRE || d.element() == Element.ICE);
            case CHARGE -> d.baseDamage() > 0;
            case DELAY -> true;
        };
    }

    /** Null for valid spells. Invalid overrides must not replace an existing spell. */
    public static String error(SpellDef d) {
        if (!supported(d.form())) return "形态尚未实现 " + d.form();
        if (d.id().isBlank() || d.id().length()>64) return "构式 id 无效";
        if (d.tierMin()<0 || d.tierMax()>=SpellTier.count() || d.tierMin()>d.tierMax())
            return "阶级区间无效";
        if (d.cooldownTicks()<0 || d.durationTicks()<0 || d.durationTicks()>Integer.MAX_VALUE/2
                || !Float.isFinite(d.baseDamage()) || d.baseDamage()<0
                || !Double.isFinite(d.range()) || d.range()<0 || !Double.isFinite(d.radius())
                || d.radius()<0 || !Double.isFinite(d.knockback())) return "构式数值无效";
        var seen = EnumSet.noneOf(Modifier.class);
        for (Modifier m : d.modifiers()) {
            if (!seen.add(m)) return "修正重复 " + m;
            if (!compatible(d,m)) return d.form() + " / " + d.element() + " 无法应用 " + m;
        }
        return null;
    }
}
