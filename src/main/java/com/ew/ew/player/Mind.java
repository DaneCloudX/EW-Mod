package com.ew.ew.player;

/** Pure rules shared by the server, cast preview and boundary tests. */
public final class Mind {
    private Mind() {}
    public static int stage(double value,boolean locked,double lock,double decay,boolean calm) {
        if(calm) return 0;
        if(value<decay) return 3;
        if(value<(lock+decay)/2) return 2;
        return locked || value<lock ? 1 : 0;
    }
    public static double dose(double value,boolean locked,double lower,double upper,long remaining) {
        if(locked || remaining>0 || value<lower || value>=upper) return 0;
        return Math.min(10,upper-value);
    }
    public static double decay(double perSecond,boolean night,boolean calm) {
        return perSecond*(night && !calm ? 2 : 1)/20;
    }
    public static String warning(double before,double after,double lock,double decay,boolean locked) {
        if(after>=before) return "";
        if(after<=0) return "理智归零";
        if(!locked && before>=lock && after<lock) return "将锁定理智";
        if(before>=decay && after<decay) return "将持续衰减";
        if(before>=(lock+decay)/2 && after<(lock+decay)/2) return "将进入中度错乱";
        return "";
    }
}
