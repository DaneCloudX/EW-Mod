package com.ew.ew.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Quaternionf;
import java.util.ArrayList;
import static java.lang.Math.*;

/** Static local meshes, independently driven by the gallery clock. */
final class TaleCore {
    private record Point(double x,double y,double z) {}
    private record V(float x,float y,float z,int tint) {}
    private static final int CYAN=0xff51ebff, ICE=0xffe0ffff, DARK=0xff101a28;
    private static final class Mesh {
        final ArrayList<V> vertices=new ArrayList<>();
        void vert(Point p,int c){vertices.add(new V((float)p.x,(float)p.y,(float)p.z,c));}
        void face(Point a,Point b,Point c,Point d,int col){
            vert(a,col);vert(b,col);vert(c,col);vert(d,col);
        }
        void render(VertexConsumer out,PoseStack pose){
            var m=pose.last();
            for(V v:vertices)out.addVertex(m,v.x,v.y,v.z).setColor(v.tint);
        }
    }
    private static Point polar(double a,double r,double y){return new Point(r*sin(a),y,r*cos(a));}
    private static Point sphere(double a,double b,double r){return polar(a,r*cos(b),r*sin(b));}
    private static void patch(Mesh m,double a,double b,double w,double h,double r,int c){
        m.face(sphere(a,b,r),sphere(a+w,b,r),sphere(a+w,b+h,r),sphere(a,b+h,r),c);
    }
    private static Mesh processor(){
        Mesh m=new Mesh();
        double u=TAU/64;
        for(int j=-16;j<16;j++)for(int i=0;i<64;i++){
            double a=i*u,b=j*u;
            int shade=(int)(40+22*sin(b)+13*cos(a*3)+((i/4+j/3)&1)*12);
            int metal=0xff000000|(shade<<16)|((shade+12)<<8)|(shade+24);
            boolean bus=j==-1||j==0||i%16==0;
            patch(m,a,b,u,u,3.36,DARK);
            if(bus){
                patch(m,a+.004,b+.004,u-.008,u-.008,3.39,i%4==0?ICE:CYAN);
            }else{
                patch(m,a+.002,b+.002,u-.004,u-.004,3.41,metal);
                if(j%4==1)patch(m,a,b+.004,u,.012,3.43,0xffb4c4d2);
                if(i%4==2&&j%3==0)patch(m,a+.012,b+.02,.045,.026,3.44,j%2==0?0xffffae43:CYAN);
                if(i%5==3)patch(m,a+.02,b+.05,.05,.02,3.45,DARK);
            }
        }
        for(int i=0;i<4;i++){
            double a=i*TAU/4+.05;
            for(int j=0;j<24;j++){
                double s=1.0-j*.04;
                patch(m,a-.19*s,-.19*s,.38*s,.38*s,3.50+j*.004,
                    j==0?0xff95aabd:j==3?CYAN:j==8?0xff4d6075:j>19?ICE:DARK);
            }
        }
        return m;
    }
    // Closed annular sectors with separate top, bottom and radial faces.
    private static void rail(Mesh m,double a,double b,double r,double w,double h,int color){
        Point l=polar(a,r-w,-h),q=polar(b,r-w,-h),u=polar(a,r+w,-h),v=polar(b,r+w,-h);
        Point L=polar(a,r-w,h),Q=polar(b,r-w,h),U=polar(a,r+w,h),V=polar(b,r+w,h);
        m.face(u,v,V,U,color);m.face(q,l,L,Q,color);
        m.face(U,V,Q,L,0xffabbcca);m.face(l,q,v,u,0xff263849);
        m.face(l,u,U,L,DARK);m.face(v,q,Q,V,DARK);
    }
    private static Mesh ring(double r){
        Mesh m=new Mesh();
        for(int i=0;i<144;i++){
            double a=i*TAU/144,b=(i+1)*TAU/144;
            boolean node=i%18<2;
            rail(m,a,b,r,node?.37:.22,node?.39:.21,node?DARK:i%6==0?0xff445367:0xff8395a7);
            if(i%6!=5)for(int s:new int[]{-1,1}){
                double rad=r+s*(node?.38:.23),h=node?.12:.062;
                m.face(polar(a,rad,-h),polar(b,rad,-h),polar(b,rad,h),polar(a,rad,h),node?ICE:CYAN);
                m.face(polar(b,rad,-h),polar(a,rad,-h),polar(a,rad,h),polar(b,rad,h),node?ICE:CYAN);
            }
        }
        return m;
    }
    private static Mesh shell(){
        Mesh m=new Mesh();
        for(int i=0;i<12;i++){
            double a=i*TAU/12,b=(i+1)*TAU/12;
            Point left=polar(a,5.65,0),right=polar(b,5.65,0);
            for(int s:new int[]{1,-1}){
                Point tip=new Point(0,10.6*s,0);
                int color=((i%3==0?58:i%3==1?25:42)<<24)|0x80dfff;
                Point x=s==1?left:right,y=s==1?right:left;
                m.face(x,y,tip,tip,color);
                m.face(x,y,polar(s==1?b:a,5.615,.066*s),polar(s==1?a:b,5.615,.066*s),0xb0c5ffff);
                m.face(x,polar(s==1?a+.017:b-.017,5.65,0),tip,tip,0xbbacfbff);
                if(i%4==1)m.face(x,polar(s==1?a+.098:b-.098,5.65,0),tip,tip,0x42ecffff);
            }
        }
        return m;
    }
    private static final Mesh CPU=processor(),GLASS=shell(),OUTER=ring(9.7),INNER=ring(8.15);
    static void draw(VertexConsumer v,PoseStack p,double t){
        p.pushPose();
        p.mulPose(new Quaternionf().rotateY((float)(t*.19%TAU)));
        CPU.render(v,p);
        p.popPose();
        for(int i=0;i<2;i++){
            p.pushPose();
            p.mulPose(new Quaternionf().rotateZ((float)((i==0?.40:-.43)+.10*sin(t*.25)))
                .rotateX(i==0?.35f:-.25f).rotateY((float)((i==0?.21:-.27)*t%TAU)));
            (i==0?OUTER:INNER).render(v,p);
            p.popPose();
        }
        p.pushPose();
        p.mulPose(new Quaternionf().rotateY((float)(t*.055%TAU)));
        GLASS.render(v,p);
        p.popPose();
    }
}
