package com.ew.ew.client;

import java.util.Properties;

final class HudLayout {
    // Bottom, upper left, vanilla hearts, vanilla only, previous EW panel.
    int mode;
    final Bar[] bars={new Bar(),new Bar(),new Bar()};
    static final class Bar {
        int x,y,width=182,scale=100,style,numbers,color,alpha=85;
        int w(){return width*scale/100;}
        int h(){return Math.round(14*scale/100f);}
        int left(int screen){return pos(x,screen,w());}
        int top(int screen){return pos(y,screen,h());}
        static int pos(int anchor,int screen,int size){
            int margin=Math.max(0,screen-size);
            return Math.round(anchor*margin/10000f);
        }
        void move(int left,int top,int sw,int sh){
            x=anchor(left,sw-w());y=anchor(top,sh-h());
        }
        static int anchor(int p,int range){
            return range<=0?0:Math.clamp(Math.round(p*10000f/range),0,10000);
        }
    }
    boolean visible(int i){return mode<3 && (mode!=2||i!=0);}
    static HudLayout preset(int mode){
        var l=new HudLayout();l.mode=mode;
        for(int i=0;i<3;i++){
            Bar b=l.bars[i];
            b.width=mode==1?150:182;
            b.x=mode==1?0:5000;
            b.y=mode==1?0:10000;
            b.color=i;
        }
        return l;
    }
    // Pinned presets keep exact spacing at every GUI scale. Free positions are relative.
    boolean[] free=new boolean[3];
    int left(int i,int sw){return !free[i]&&mode==1?8:bars[i].left(sw);}
    int top(int i,int sh){
        if(free[i])return bars[i].top(sh);
        int y=mode==1?8:sh-50;
        if(mode==1){for(int j=0;j<i;j++)y+=bars[j].h();}
        else for(int j=2;j>=i;j--)y-=bars[j].h();
        return Math.max(0,y);
    }
    Properties encode(){
        var p=new Properties();p.setProperty("mode",""+mode);
        for(int i=0;i<3;i++){
            Bar b=bars[i];
            p.setProperty("bar."+i,String.join(",", ""+free[i],""+b.x,""+b.y,""+b.width,""+b.scale,
                ""+b.style,""+b.numbers,""+b.color,""+b.alpha));
        }
        return p;
    }
    static HudLayout decode(Properties p){
        try{
            var l=preset(Math.clamp(Integer.parseInt(p.getProperty("mode","0")),0,4));
            for(int i=0;i<3;i++){
                String[] a=p.getProperty("bar."+i,"").split(",");
                if(a.length!=9)continue;
                Bar b=l.bars[i];l.free[i]=Boolean.parseBoolean(a[0]);
                b.x=num(a[1],0,10000);b.y=num(a[2],0,10000);b.width=num(a[3],110,210);
                b.scale=num(a[4],50,200);b.style=num(a[5],0,1);b.numbers=num(a[6],0,2);
                b.color=num(a[7],0,5);b.alpha=num(a[8],0,100);
            }
            return l;
        }catch(NumberFormatException e){return preset(0);}
    }
    private static int num(String s,int min,int max){return Math.clamp(Integer.parseInt(s),min,max);}
}
