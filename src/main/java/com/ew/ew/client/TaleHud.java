package com.ew.ew.client;

import java.nio.file.*;
import java.io.IOException;
import java.util.Properties;
import com.ew.ew.config.EWClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

@EventBusSubscriber(modid="ew",value=Dist.CLIENT)
public final class TaleHud {
    static final int[] colors={0xff565e,0x50ebf2,0xc696ff,0xffbc57,0x67efad,0xf5f8ff};
    private static final String[][] symbols={
        {"0110110","1111111","1111111","1111111","0111110","0011100","0001000"},
        {"0001000","0011100","0111110","1111111","0111110","0011100","0001000"},
        {"0000000","0011100","0100010","1001001","0100010","0011100","0000000"}};
    static final Path file=Path.of("config","ew-hud.properties");
    private static HudLayout layout;
    static HudLayout active(){
        if(layout==null){
            Properties p=new Properties();
            if(Files.exists(file))try(var in=Files.newInputStream(file)){p.load(in);}
            catch(IOException|IllegalArgumentException e){com.ew.ew.EWMod.LOGGER.warn("HUD config",e);}
            layout=HudLayout.decode(p);
        }
        return layout;
    }
    static void save(HudLayout l)throws IOException{
        Files.createDirectories(file.getParent());
        Path temp=file.resolveSibling("ew-hud.tmp");
        try(var out=Files.newOutputStream(temp)){l.encode().store(out,"EW client HUD");}
        Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
        layout=l;
    }
    static int lift(int w,int h){
        var l=active();int lift=0;
        if(!EWClientConfig.HUD_ENABLED.get())return 0;
        for(int i=0;i<3;i++)if(l.visible(i)&&l.top(i,h)+l.bars[i].h()>h-95&&
            Math.abs(l.left(i,w)+l.bars[i].w()/2-w/2)<l.bars[i].w()/2+85)
            lift=Math.max(lift,h-44-l.top(i,h));
        return lift;
    }
    private static boolean shifted;
    @SubscribeEvent public static void before(RenderGuiLayerEvent.Pre e){
        if(!EWClientConfig.HUD_ENABLED.get())return;
        var screen=Minecraft.getInstance().screen;
        var l=screen instanceof HudEditor editor?editor.draft:active();
        if(e.getName().equals(VanillaGuiLayers.PLAYER_HEALTH)&&l.visible(0)&&(screen==null||screen instanceof HudEditor)){
            e.setCanceled(true);return;
        }
        if((screen==null||screen instanceof HudEditor)&&(e.getName().equals(VanillaGuiLayers.OVERLAY_MESSAGE)||e.getName().equals(VanillaGuiLayers.SELECTED_ITEM_NAME)||e.getName().equals(VanillaGuiLayers.CHAT))){
            var g=e.getGuiGraphics();int dy=screen instanceof HudEditor?60:lift(g.guiWidth(),g.guiHeight());if(dy>0&&e.getName().equals(VanillaGuiLayers.CHAT))dy+=18;
            if(dy>0){g.pose().pushMatrix();g.pose().translate(0,-dy);shifted=true;}
        }
    }
    @SubscribeEvent public static void after(RenderGuiLayerEvent.Post e){
        if(shifted&&(e.getName().equals(VanillaGuiLayers.OVERLAY_MESSAGE)||e.getName().equals(VanillaGuiLayers.SELECTED_ITEM_NAME)||e.getName().equals(VanillaGuiLayers.CHAT))){
            e.getGuiGraphics().pose().popMatrix();shifted=false;
        }
    }
    static void draw(GuiGraphicsExtractor g,HudLayout l,double mana,double sanity,int focus){
        var mc=Minecraft.getInstance();var p=mc.player;
        if(p==null||p.isSpectator()&&focus<0)return;
        for(int i=0;i<3;i++)if(l.visible(i)){
            var b=l.bars[i];
            double value=i==0?p.getHealth():i==1?mana:sanity;
            double max=Math.max(1,i==0?p.getMaxHealth():i==1?ClientStats.maxMana(p):ClientStats.maxSanity());
            double ratio=Math.clamp(value/max,0,1);
            String text=switch(b.numbers){
                case 0 -> Math.round(value)+"/"+Math.round(max);
                case 1 -> Math.round(ratio*100)+"%";
                default -> "";
            };
            if(i==0&&p.getAbsorptionAmount()>0)text+=" +"+Math.round(p.getAbsorptionAmount());
            int w=b.width,len=w-23-(text.isEmpty()?0:Math.max(43,mc.font.width(text)+5));
            int col=0xff000000|colors[b.color],edge=focus==i?0xff79faff:0x78408a9c;
            var pose=g.pose();pose.pushMatrix();
            pose.translate(l.left(i,g.guiWidth()),l.top(i,g.guiHeight()));
            pose.scale(b.scale/100f,b.scale/100f);
            g.fill(0,0,w,14,(b.alpha*255/100<<24)|0x051424);
            g.fill(0,0,1,14,edge);g.fill(w-1,0,w,14,edge);
            if(i==0||l.free[i]||i==1&&l.mode==2||focus==i)g.fill(1,0,w-1,1,edge);
            if(i==2||l.free[i]||focus==i)g.fill(1,13,w-1,14,edge);
            for(int y=0;y<7;y++)for(int x=0;x<7;x++)if(symbols[i][y].charAt(x)=='1')
                g.fill(6+x,4+y,7+x,5+y,col);
            g.fill(18,5,18+len,9,0xff334251);
            int end=18+(int)Math.round(len*ratio);
            g.fill(18,5,end,9,col);
            if(i==1&&StatsHudLayer.pendingCost>0)
                g.fill(Math.max(18,end-(int)Math.ceil(len*StatsHudLayer.pendingCost/max)),5,end,9,0xffff9379);
            if(i==2&&ClientStats.locked(p))g.fill(18,10,18+len,11,0xffff6278);
            if(b.style==1)for(int n=1;n<10;n++)g.fill(18+n*len/10,5,19+n*len/10,9,0xff092031);
            g.text(mc.font,text,w-5-mc.font.width(text),3,0xfff0f9ff,true);
            pose.popMatrix();
        }
    }
}
