package com.ew.ew.client;

import com.ew.ew.player.*;
import com.ew.ew.system.Tale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class FateScreen extends Screen {
    FateScreen() { super(Component.literal("天命")); }
    private boolean story;
    protected void init() {
        addRenderableWidget(new ChromeButton(width/2-128,height/2+76,124,20,
                Component.literal(story?"返回天命":"古职业 / Tale"),b->{story=!story; rebuildWidgets();},null));
        addRenderableWidget(new ChromeButton(width/2+4,height/2+76,124,20,
                Component.translatable("gui.done"),b->onClose(),null));
    }
    private void line(GuiGraphicsExtractor g,int dy,String s,int color) {
        HudKit.textCenter(g,font,Component.literal(s),width/2,height/2+dy,color);
    }
    public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        var player=minecraft.player;
        if(player==null) return;
        Fate fate=Destiny.of(player);
        int x=width/2,y=height/2;
        HudKit.panel(g,x-148,y-106,296,212,6);
        if(story) {
            var role=Tale.role(player);
            line(g,-90,"古 职 业   /   "+(role==null?"尚未立誓":role.title),0xFFEBD4A7);
            line(g,-68,role==null?"输入 /tale 查看职业与选择方式":role.effect,0xFFE5DEED);
            g.fill(x-126,y-48,x+126,y-47,0x556F6589);
            line(g,-35,"Tale   ·   "+Tale.model(player),0xFF9CE6CD);
            line(g,-13,Tale.counts(player),0xFF99DEFF);
            line(g,8,role==null?"守护与复仇并重可形成巡猎者":Tale.status(player),0xFFEBD4A7);
            if(role!=null) line(g,28,role.awakenedEffect(),Tale.awake(player)?0xFF9CE6CD:0xFFB8AAC2);
            
            line(g,49,"潜行施法援护 8 格内队友 · 额外 10 精神力",0xFFEBD4A7);
            super.extractRenderState(g,mx,my,dt);
            return;
        }
        line(g,-91,player.level().dimension().identifier().toString().equals("ew:trial")?"天  命   /   仅限本局":"天  命   /   此生不改",0xFFB2A4C4);
        line(g,-69,"✦   "+fate.title+"   ✦",fate.color);
        g.fill(x-126,y-51,x+126,y-50,0x556F6589);
        line(g,-40,"精神力上限  "+Math.round(ClientStats.maxMana(player))+"    ·    基准 × "+fate.rate(),0xFF99DEFF);
        line(g,-22,"自创构式熟练度  +"+fate.rate()+" / 次  ·  小数累计",0xFF9CE6CD);
        line(g,-4,"装备判定获取率    史诗 "+fate.chance(30)+"%    传说 "+fate.chance(60)+"%",0xFFEBD4A7);
        g.fill(x-126,y+13,x+126,y+14,0x556F6589);
        line(g,24,fate.description,0xFFE5DEED);
        if(fate==Fate.CHOSEN)
            line(g,44,Destiny.spent(player)?"天命反抗已耗尽":"首次理智归零时，保留 1 点理智",fate.color);
        else if(Destiny.cursed(player)) line(g,44,"受到天骄诅咒 · 精神力上限 −5%",0xFFFF9AAB);
        else line(g,44,"装备加成单独结算",0xFFB8AAC2);
        super.extractRenderState(g,mx,my,dt);
    }
}
