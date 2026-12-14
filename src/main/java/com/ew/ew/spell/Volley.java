package com.ew.ew.spell;

/** RAPID schedules volleys, SPLIT changes each volley's spread. */
public record Volley(int delay, double angle, boolean first) {
    public static final int INTERVAL = 2;
    public static java.util.List<Volley> plan(SpellDef def) {
        int width = def.has(SpellDef.Modifier.SPLIT) ? SpellCost.SPLIT_COUNT : 1;
        var shots = new java.util.ArrayList<Volley>(def.bolts() * width);
        for (int wave=0; wave<def.bolts(); wave++) {
            for (int i=0; i<width; i++) {
                int offset = i - width/2;
                shots.add(new Volley(wave*INTERVAL, offset*SpellCost.SPLIT_SPREAD_DEG, wave==0 && offset==0));
            }
        }
        return shots;
    }
}
