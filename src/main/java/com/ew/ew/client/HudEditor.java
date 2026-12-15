package com.ew.ew.client;

import com.ew.ew.client.overview.OverviewScreens;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.network.chat.Component;
import java.io.IOException;

final class HudEditor extends Screen {
    static final int[] WIDTH_STEPS = {110, 120, 130, 140, 150, 160, 170, 180, 182, 190, 200, 210};
    HudLayout draft=HudLayout.decode(TaleHud.active().encode());
    private int focus,drag=-1,ox,oy;
    private final int[] xs=new int[3],ys=new int[3];
    private boolean group,error,bottom;
    private static final String[] names={"生命","精神力","理智"};
    HudEditor(){super(Component.literal("编辑状态栏"));focus=draft.mode==2?1:0;}
    @Override public void extractBackground(GuiGraphicsExtractor g,int x,int y,float dt){}
    private int base(){return bottom?height-123:8;}
    private int start(){return width/2-150;}
    private int control(double x,double y){
        int dx=(int)x-start(),dy=(int)y-base()-20;
        if(dx<0||dx>=300||dy<0||dy>=72)return -1;
        return dy/18*5+dx/60;
    }
    private void apply(int id){
        var b=draft.bars[focus];
        if(id<5){draft=HudLayout.preset(id);focus=id==2?1:0;return;}
        switch(id){
            case 5,6,7 -> {if(draft.visible(id-5))focus=id-5;}
            case 8 -> group=!group;
            case 9 -> bottom=!bottom;
            case 10 -> b.width=nextWidth(b.width);
            case 11 -> b.style=1-b.style;
            case 12 -> b.numbers=(b.numbers+1)%3;
            case 13 -> b.color=(b.color+1)%6;
            case 14 -> b.alpha=b.alpha>=100?0:Math.min(100,b.alpha+15);
            case 15 -> b.scale=Math.max(50,b.scale-10);
            case 16 -> b.scale=Math.min(Math.min(200,width*100/b.width),b.scale+10);
            case 17 -> {draft=HudLayout.preset(0);focus=0;}
            case 18 -> onClose();
            case 19 -> {try{TaleHud.save(draft);onClose();}catch(IOException e){error=true;}}
        }
        b.scale=Math.min(b.scale,width*100/b.width);
    }
    static int nextWidth(int current){
        for(int step:WIDTH_STEPS)if(step>current)return step;
        return WIDTH_STEPS[0];
    }
    static int prevWidth(int current){
        for(int i=WIDTH_STEPS.length-1;i>=0;i--)if(WIDTH_STEPS[i]<current)return WIDTH_STEPS[i];
        return WIDTH_STEPS[WIDTH_STEPS.length-1];
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        if(e.button()==1){
            if(control(e.x(),e.y())==10){
                var b=draft.bars[focus];
                b.width=prevWidth(b.width);
                b.scale=Math.min(b.scale,width*100/b.width);
                return true;
            }
            return false;
        }
        if(e.button()!=0)return false;
        int id=control(e.x(),e.y());
        if(id>=0){apply(id);return true;}
        for(int i=2;i>=0;i--)if(draft.visible(i)){
            int x=draft.left(i,width),y=draft.top(i,height);
            if(e.x()>=x&&e.x()<x+draft.bars[i].w()&&e.y()>=y&&e.y()<y+draft.bars[i].h()){
                drag=focus=i;ox=(int)e.x();oy=(int)e.y();
                for(int j=0;j<3;j++){xs[j]=draft.left(j,width);ys[j]=draft.top(j,height);}
                return true;
            }
        }
        // 只有没有命中原始状态条时才把底部区域当作入口：这样已拖到底部的 S24 条仍可抓取，
        // 不改变原有拖动优先级，也不会丢 undragged 的 draft。
        int entry=entry(e.x(),e.y());
        if(entry>=0){
            minecraft.setScreen(entry==0?new OverviewScreens.SettingsScreen(this)
                    :new OverviewScreens.PreviewScreen(this));
            return true;
        }
        return false;
    }
    private int entry(double x,double y){
        int left=start(),top=base()+97;
        if(y<top||y>=top+16)return -1;
        if(x>=left&&x<left+146)return 0;
        if(x>=left+154&&x<left+300)return 1;
        return -1;
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy){
        if(drag<0)return false;
        int a=(int)e.x()-ox,b=(int)e.y()-oy;
        int center=width/2-draft.bars[drag].w()/2-xs[drag];
        if(Math.abs(a-center)<5)a=center;
        for(int i=0;i<3;i++)if(draft.visible(i)&&(group||i==drag)){
            a=Math.clamp(a,-xs[i],Math.max(0,width-draft.bars[i].w())-xs[i]);
            b=Math.clamp(b,-ys[i],Math.max(0,height-draft.bars[i].h())-ys[i]);
        }
        for(int i=0;i<3;i++)if(draft.visible(i)&&(group||i==drag)){
            draft.free[i]=true;draft.bars[i].move(xs[i]+a,ys[i]+b,width,height);
        }
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){if(drag>=0)mouseDragged(e,0,0);drag=-1;return true;}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt){
        var p=minecraft.player;if(p==null)return;
        g.fill(0,0,width,height,0x38000c19);
        if(drag>=0)g.fill(width/2,0,width/2+1,height,0x6870faff);
        TaleHud.draw(g,draft,ClientStats.mana(p),ClientStats.sanity(p),focus);
        int x=start(),y=base(),hover=control(mx,my);
        var bar=draft.bars[focus];
        String[] buttons={"经典","Tale","原版红心","纯原版","旧版 EW",names[0],names[1],names[2],
            group?"整组拖动":"单条拖动","移动面板","宽 "+bar.width,bar.style==0?"连续":"分段",
            new String[]{"数值","百分比","无数字"}[bar.numbers],"颜色","底色 "+bar.alpha+"%",
            "−  缩小","＋  放大","恢复默认","取消","保存"};
        g.fill(x-5,y-2,x+305,y+116,0xf2061423);
        g.fill(x-5,y-2,x+305,y-1,0xff74e7f1);
        g.centeredText(font,error?"保存失败，请检查配置目录":draft.mode>=3?"保存后生效 · 选择前三种预设可编辑":
            "拖动状态栏   /   "+names[focus]+"   "+bar.scale+"%   /   Esc 取消",width/2,y+5,0xffdcf6ff);
        for(int i=0;i<20;i++){
            int a=x+i%5*60,b=y+20+i/5*18;
            boolean on=i==draft.mode||i==focus+5&&draft.visible(focus)||i==19;
            g.fill(a,b,a+58,b+16,on?0xff71e7ee:hover==i?0xff35566b:0xff172d40);
            g.centeredText(font,buttons[i],a+29,b+4,on?0xff05121d:i==13?0xff000000|TaleHud.colors[bar.color]:0xffe1ebf7);
        }
        int entryHover=entry(mx,my);
        for(int i=0;i<2;i++){
            int a=x+i*154,b=y+97;
            g.fill(a,b,a+146,b+16,entryHover==i?0xff35566b:0xff172d40);
            if(entryHover==i)g.fill(a,b,a+146,b+1,0xff74e7f1);
            g.centeredText(font,Component.translatable(i==0?"ew.hud.overview_settings"
                    :"ew.hud.overview_preview"),a+73,b+4,0xffdcf6ff);
        }
    }
}
