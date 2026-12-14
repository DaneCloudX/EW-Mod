package com.ew.ew.client;

import com.ew.ew.player.PathRole;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.*;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid="ew",value=Dist.CLIENT)
public final class RoleScreen extends Screen {
    private final PathRole[] roles=PathRole.values();
    private int index;
    private CameraType previous;
    private Entity oldCamera, camera;
    private RemotePlayer preview;
    private boolean hidden;
    private float yaw=165;
    private RoleScreen(int i){super(Component.literal("选择职业"));index=Math.floorMod(i,roles.length);}
    public static void open(int index){
        var mc=Minecraft.getInstance();
        if(mc.player!=null && mc.level!=null && mc.level.dimension().identifier().toString().equals("ew:gallery"))
            mc.setScreen(new RoleScreen(index));
    }
    @Override protected void init(){
        if(camera!=null)return;
        var mc=minecraft;
        var local=mc.player;
        var world=mc.level;
        previous=mc.options.getCameraType();
        hidden=mc.options.hideGui;
        oldCamera=mc.getCameraEntity();
        camera=new ArmorStand(world,0,0,0);
        camera.snapTo(.5,.97-camera.getEyeHeight(),-6.65,0,6);
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.options.hideGui=true;
        mc.setCameraEntity(camera);
        preview=new RemotePlayer(world,new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"TalePreview")){
            @Override public PlayerSkin getSkin(){return local.getSkin();}
            @Override public boolean isModelPartShown(PlayerModelPart part){return local.isModelPartShown(part);}
        };
        preview.setId(-preview.getId());
        preview.snapTo(.5,0,-3.5,yaw,0);
        preview.setNoGravity(true);
        turn();
        world.addEntity(preview);
    }
    private void turn(){
        preview.setYRot(yaw);
        preview.yBodyRot=preview.yBodyRotO=yaw;
        preview.yHeadRot=preview.yHeadRotO=yaw;
    }
    @SubscribeEvent public static void framing(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFov e){
        if(e.usedConfiguredFov() && Minecraft.getInstance().screen instanceof RoleScreen)e.setFOV(70);
    }
    @SubscribeEvent public static void isolate(RenderPlayerEvent.Pre<?> e){
        if(Minecraft.getInstance().screen instanceof RoleScreen s && s.preview!=null &&
            e.getRenderState().id!=s.preview.getId())e.setCanceled(true);
    }
    @Override public void tick(){
        if(minecraft.player==null || !minecraft.player.isAlive() || minecraft.level!=preview.level()
            || minecraft.getCameraEntity()!=camera){onClose();return;}
        turn();
    }
    @Override public void removed(){
        if(camera==null)return;
        if(preview!=null)preview.discard();
        if(minecraft.getCameraEntity()==camera)minecraft.setCameraEntity(minecraft.level==camera.level()?oldCamera:minecraft.player);
        minecraft.options.setCameraType(previous);
        minecraft.options.hideGui=hidden;
        camera=null;
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void extractBackground(GuiGraphicsExtractor g,int x,int y,float dt){}
    private void select(int delta){index=Math.floorMod(index+delta,roles.length);}
    private void confirm(){
        minecraft.player.connection.sendCommand("hall role "+roles[index].id());
        onClose();
    }
    @Override public boolean keyPressed(KeyEvent e){
        switch(e.key()){
            case GLFW.GLFW_KEY_LEFT,GLFW.GLFW_KEY_A -> select(-1);
            case GLFW.GLFW_KEY_RIGHT,GLFW.GLFW_KEY_D -> select(1);
            case GLFW.GLFW_KEY_ENTER,GLFW.GLFW_KEY_KP_ENTER -> confirm();
            default -> {return super.keyPressed(e);}
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(dy!=0)select(dy>0?-1:1);
        return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy){
        if(e.button()!=0||e.y()>height*.68)return false;
        yaw+=(float)dx;turn();return true;
    }
    private int gap(){return Math.min(87,width/6);}
    private int row(){return height*72/100;}
    private int button(){return height*91/100;}
    private int tab(double x,double y){
        int i=(int)Math.round((x-width/2)/gap())+2;
        return Math.abs(y-row())<12 && i>=0 && i<roles.length?i:-1;
    }
    private boolean over(double x,double y){return Math.abs(x-width/2)<52&&Math.abs(y-button())<=11;}
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice){
        if(e.button()!=0)return false;
        int i=tab(e.x(),e.y());
        if(i>=0)index=i;
        else if(over(e.x(),e.y()))confirm();
        return true;
    }
    private void label(GuiGraphicsExtractor g,String s,int x,int y,float scale,int color){
        var pose=g.pose();pose.pushMatrix();pose.translate(x,y);pose.scale(scale,scale);
        g.text(font,s,-font.width(s)/2,-4,color,false);
        pose.popMatrix();
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt){
        int c=width/2,r=row(),b=button();
        g.fillGradient(0,0,width,height/4,0xe3071423,0x00071423);
        g.fillGradient(0,height*57/100,width,r,0x00071322,0xe6071322);
        g.fillGradient(0,r,width,height,0xe6071322,0xff050f1c);
        label(g,"选 择 职 业",c,height/11,1.6f,0xfff0faff);
        int hover=tab(mx,my);
        for(int i=0;i<roles.length;i++){
            int x=c+(i-2)*gap();
            label(g,roles[i].title,x,r,i==index?1.32f:1.1f,i==index?0xffffffff:hover==i?0xff8fffff:0xffa6b7ca);
            if(i==index)g.fill(x-18,r+10,x+18,r+12,0xff62efff);
        }
        label(g,roles[index].effect,c,(r+b)/2,1,0xffe0efff);
        g.fill(c-52,b-11,c+52,b+11,over(mx,my)?0xffccffff:0xff73e4f7);
        label(g,"确认选择",c,b,1.1f,0xff082131);
    }
}
