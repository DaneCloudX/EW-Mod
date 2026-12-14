package com.ew.ew.client;

import com.ew.ew.spell.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.Locale;

final class FormulaScreen extends Screen {
    private final Screen parent;
    private final String id;
    private int x,y;
    FormulaScreen(Screen parent,String id) {
        super(Component.literal("构式详情"));
        this.parent=parent;
        this.id=id;
    }
    protected void init() {
        x=width/2-150;
        y=height/2-111;
        addRenderableWidget(new ChromeButton(x+75,y+191,150,20,Component.literal("返回轮盘"), b->onClose(),null));
    }
    public void onClose() { minecraft.setScreen(parent); }
    public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        HudKit.panel(g,x,y,300,222,6);
        var d=ClientSpells.byId(id);
        if (d!=null) {
            HudKit.textCenter(g,font,ClientSpells.title(d),x+150,y+15,0xffffda90);
            int xp=ClientSpells.xp(id);
            int level=Progression.level(xp);
            int next=new int[]{5,15,30,30}[level];
            int line=33;
            for(String part:id.substring("ew:learned/".length()).split("/")) {
                g.text(font,Component.translatable("item.ew."+Inscription.key(part)),x+18,y+line,0xffcfbfdc,false);
                line+=14;
            }
            for(int i=0;i<=d.tierMax();i++) {
                var tier=SpellTier.byIndex(i);
                g.text(font,Component.translatable(tier.translationKey()).append(" · 精神力 "+(int)SpellCost.mana(d,tier)),x+160,y+33+i*15,0xff93ddff,false);
            }
            g.text(font,Component.literal("熟练度 "+level+"   "+xp+" / "+next),x+18,y+110,0xff8ae6c0,false);
            g.text(font,Component.literal(String.format(Locale.ROOT,"冷却 %.1f 秒",d.cooldownTicks()/20.0)),x+160,y+110,0xfff5dbaf,false);
            g.fill(x+18,y+126,x+282,y+130,0xff403649);
            g.fill(x+18,y+126,x+18+264*xp/next,y+130,0xff73d8b2);
            HudKit.textCenter(g,font,Component.literal(level==3?"已达最高熟练度":"每次施法 +"+com.ew.ew.player.Destiny.of(minecraft.player).rate()+"，升级后冷却缩短 0.1 秒"),x+150,y+142,0xffe0d7eb);
            HudKit.textCenter(g,font,Component.literal("实际阶级受法杖与服务器上限约束"),x+150,y+165,0xffb4aabf);
        }
        super.extractRenderState(g,mx,my,dt);
    }
}
