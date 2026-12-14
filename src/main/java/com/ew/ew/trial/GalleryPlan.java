package com.ew.ew.trial;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.Blocks.*;
import static java.lang.Math.*;

/** Local y=0 is the finished marble floor. South is the arrival balcony. */
final class GalleryPlan {
    static final int BASE=0;
    final Map<BlockPos,BlockState> blocks=new LinkedHashMap<>();
    private final Block ink=POLISHED_BLACKSTONE_BRICKS, rim=POLISHED_DEEPSLATE, white=SMOOTH_QUARTZ,
            gold=WAXED_CUT_COPPER, light=SEA_LANTERN, grey=POLISHED_ANDESITE, dark=DEEPSLATE_TILES;
    private void put(int x,int y,int z,Block b){
        blocks.put(new BlockPos(x,BASE+y,z),b.defaultBlockState());
    }
    private void box(int x,int y,int z,int dx,int dy,int dz,Block b){
        for(int i=x;i<x+dx;i++) for(int j=y;j<y+dy;j++) for(int k=z;k<z+dz;k++) put(i,j,k,b);
    }
    private void stair(int x,int y,int z,Block b,Direction face){
        blocks.put(new BlockPos(x,BASE+y,z),b.defaultBlockState().setValue(StairBlock.FACING,face));
    }
    private final Block amber=OCHRE_FROGLIGHT, metal=POLISHED_BLACKSTONE,blue=CYAN_STAINED_GLASS;
    GalleryPlan(){
        // Three nested orders: sunken court, twin processional galleries, ribbed vault.
        for(int x=-44;x<=44;x++)for(int z=-55;z<=55;z++){
            int a=abs(x),b=abs(z),r=max(max(a,b),(int)ceil((a+b)*.7));
            int h=r<13?-1:0;
            put(x,h,z,r==12?light:r==13||r==18?grey:r==14||a==26?metal:r==17?gold:rim);
            if(r==13)put(x,-1,z,white);
            if(r==12)put(x,0,z,CYAN_CARPET);
            if(a==44||b==55)box(x,1,z,1,53,1,dark);
            put(x,64,z,dark);
            int y=51-max(0,max(a-20,b-31));
            if(r<=22){
                y=52+(22-r)/2;
                put(x,y,z,r>=20?white:r%6==0||a==b||a==0||b==0?gold:light);
                if(r<20)put(x,y-1,z,LIGHT_BLUE_STAINED_GLASS);
                if(r>=19)put(x,50,z,r==19?gold:white);
            }else{
                put(x,y,z,a==22||b==33?gold:dark);
                if((b%16<=1&&a>=20)||(a%16<=1&&b>=24)){
                    box(x,y-2,z,1,2,1,white);
                    if((a+b)%9==0)put(x,y-3,z,amber);
                }
            }
            for(int level:new int[]{15,31}){
                int width=level==15?32:35;
                boolean bridge=b>=43&&(z<0?a>=13||level==31:a>=17);
                if(a>=width||bridge){
                    boolean edge=a==width&&!bridge||b==43&&bridge&&a<width||bridge&&(z<0?a==13&&level==15:a==17);
                    put(x,level,z,edge?white:grey);
                    put(x,level-1,z,edge?gold:ink);
                    if(edge){
                        put(x,level+1,z,(a+b)%6==0?gold:LIGHT_BLUE_STAINED_GLASS);
                        if((a+b)%6==0)put(x,level+2,z,LANTERN);
                    }
                }
            }
            if(z>=35&&a<=16){
                int step=min(z-34,8);
                box(x,1,z,1,step,1,rim);
                if(a<13&&z<=42)stair(x,step,z,POLISHED_ANDESITE_STAIRS,Direction.SOUTH);
                if(a==13)put(x,step,z,amber);
                if(a==14)box(x,step,z,1,2,1,white);
                if(a==15&&z%4==0)box(x,step,z,1,3,1,light);
            }
        }
        for(int s:new int[]{-1,1}){
            for(int z=-54;z<=54;z++){
                int k=abs(z)%16;k=min(k,16-k);
                for(int y=1;y<=34;y++){
                    int f=y%16;
                    boolean window=k>=3&&f>=6&&f<=13;
                    put(s*43,y,z,window?blue:f==0||f==5||f==14?metal:white);
                    if(window)put(s*44,y,z,k==4||f==9?WAXED_OXIDIZED_CUT_COPPER:f==11?gold:k==7?light:ink);
                }
                if(k<=2)for(int y=1;y<=39;y++){
                    int x=37-max(0,y-31);
                    put(s*x,y,z,k==0?light:k==1?gold:white);
                    put(s*(x+1),y,z,white);
                    if(y<=5||y>=12&&y<=14||y>=27&&y<=30)
                        put(s*(x-1),y,z,y==4||y==28?gold:white);
                }
                for(int door:new int[]{8,24})if(abs(z-door)<=3){
                    box(s*42,1,z,1,5,1,abs(z-door)==3?gold:metal);
                    put(s*42,5,z,z==door?amber:rim);
                }
            }
            // Inset arch supports and hanging light standards at each bay.
            for(int bay:new int[]{-32,-16,0,16,32}){
                for(int i=0;i<=8;i++){
                    int y=6+i;
                    box(s*(37-i),y,bay-1,1,2,3,white);
                    if(i==7)put(s*30,y-1,bay,amber);
                }
                box(s*29,29,bay,1,11,1,metal);
                box(s*29,24,bay,1,5,1,amber);
                for(int y:new int[]{23,29})box(s*29-1,y,bay-1,3,1,3,gold);
                for(int i=-1;i<=1;i++)box(s*32,17,bay+i,1,9-abs(i),1,i==0?WARPED_PLANKS:CYAN_CONCRETE);
            }
            for(int a=18;a<=29;a++)for(int i=0;i<=15;i++){
                int z=-28-i,h=min(15,i+1),x=s*a;
                box(x,1,z,1,h,1,ink);
                if(a==18||a==29){
                    put(x,h,z,white);put(x,h+1,z,i%3==0?amber:LIGHT_BLUE_STAINED_GLASS);
                }else if(i<15)stair(x,h,z,POLISHED_ANDESITE_STAIRS,Direction.NORTH);
                else box(x,16,z,1,2,1,AIR);
            }
            // Rear stairs to upper walk.
            for(int a=39;a<=42;a++)for(int i=0;i<16;i++){
                int z=20+i;
                box(a*s,31,z,1,3,1,AIR);
                stair(a*s,16+i,z,POLISHED_ANDESITE_STAIRS,Direction.SOUTH);
            }
        }
        for(int x=-42;x<=42;x++){
            int a=abs(x);
            for(int y=1;y<=45;y++){
                int edge=max(a,y-12+max(0,a-5));
                put(x,y,-53,a%8<=1?white:y%10==0?gold:metal);
                if(a%8==0)put(x,y,-52,light);
                if(a<=14&&y<=26){
                    put(x,y,-50,edge<=10?(a==0?amber:a==9||a+y==20?gold:GRAY_CONCRETE):metal);
                    if(edge>=11&&edge<=14)box(x,y,-49,1,1,2,edge==11?amber:edge==14?gold:white);
                }
                if(a>=15&&a<=17)put(x,y,-46,a==16?light:white);
            }
            if(a<14)for(int i=1;i<=10;i++){
                int z=-39-i,h=min(6,i);
                box(x,1,z,1,h,1,metal);
                if(i<=6)stair(x,h,z,POLISHED_ANDESITE_STAIRS,Direction.NORTH);
                if(a==12)put(x,h,z,amber);
                if(a==13)put(x,h+1,z,white);
            }
        }
        put(0,-2,0,LODESTONE);
        // Sample above finished surfaces so stairs, landings and the recessed court follow the same falloff.
        for(int x=-40;x<=40;x+=4)for(int z=-52;z<=52;z+=4){
            for(int y=-1;y<=33;y++){
                var surface=blocks.get(new BlockPos(x,BASE+y,z));
                if(surface!=null && !surface.isAir() && !surface.is(LIGHT))
                    fillLight(x,y+1,z,y<10?15:14);
            }
            int vault=51-max(0,max(abs(x)-20,abs(z)-31));
            if(max(max(abs(x),abs(z)),ceil((abs(x)+abs(z))*.7))>=20)
                fillLight(x,vault-3,z,15);
        }
        for(int side:new int[]{-1,1})for(int y=4;y<=32;y+=5){
            for(int z=-50;z<=50;z+=5)fillLight(side*41,y,z,14);
            for(int x=-40;x<=40;x+=5)fillLight(x,y,side*47,14);
        }
        for(int y=14;y<=34;y+=5)for(int i=0;i<12;i++){
            double angle=i*PI/6;
            fillLight((int)round(7*cos(angle)),y,(int)round(7*sin(angle)),15);
        }
    }
    private void fillLight(int x,int y,int z,int level){
        var pos=new BlockPos(x,BASE+y,z);
        blocks.putIfAbsent(pos,LIGHT.defaultBlockState().setValue(LightBlock.LEVEL,level));
    }
}
