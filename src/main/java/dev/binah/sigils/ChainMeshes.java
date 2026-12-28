package dev.binah.sigils;

import java.util.Arrays;
import net.minecraft.world.phys.Vec3;

/** Reduced meshes use the same swatches and rune cells as the full mesh atlas. */
final class ChainMeshes {
    static final int DISC=20,BASE=23,LINK=26;
    private static final int BLACK=1318,GOLD=1040,EDGE=1110;
    private float[] data=new float[6000];
    private int used;
    private void vertex(Vec3 p,int u,int v){
        data[used++]=(float)p.x; data[used++]=(float)p.y; data[used++]=(float)p.z;
        data[used++]=u/2048f; data[used++]=v/2048f;
    }
    private void face(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int color){
        vertex(a,color,750);vertex(b,color,750);vertex(c,color,750);vertex(d,color,750);
    }
    private static Vec3 point(double r,double y,double a){return new Vec3(r*Math.cos(a),y,r*Math.sin(a));}
    private void band(int n,double r,double h,double outer,double top,int color){
        for(int i=0;i<n;i++){
            double a=i*2*Math.PI/n,b=(i+1)*2*Math.PI/n;
            face(point(r,h,a),point(r,h,b),point(outer,top,b),point(outer,top,a),color);
        }
    }
    private void disk(int tier){
        int n=tier==1?32:tier==2?16:8;
        band(n,.135,0,.16,0,EDGE);band(n,.16,0,.466,0,BLACK);band(n,.466,0,.5,0,GOLD);
        band(n,.485,-.042,.485,.042,GOLD);
        if(tier<3){
            band(n,.233,0,.245,0,GOLD);band(n,.421,0,.433,0,EDGE);
            // Separate the two faces so the black backing never masks the front lettering.
            for(int side:new int[]{-1,1})for(int i=0;i<n/2;i++){
                double a=i*4*Math.PI/n,d=2.45/n,y=side*.006;int u=1538+64*(i%8),v=2+64*(i/8);
                vertex(point(.405,y,a-d),u,v);vertex(point(.405,y,a+d),u+60,v);
                vertex(point(.267,y,a+d),u+60,v+60);vertex(point(.267,y,a-d),u,v+60);
            }
        }
        for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            face(point(.50,0,a),point(.44,.06,a-.06),point(.405,0,a),point(.44,-.06,a+.06),EDGE);
        }
    }
    private void gate(int tier){
        int n=tier==1?16:8;
        band(n,.48,.02,.51,.02,GOLD);band(n,.51,.02,.705,.02,BLACK);
        band(n,.705,.02,.75,.02,EDGE);band(n,.74,0,.74,.038,GOLD);
        if(tier==3)return;
        for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            Vec3 tip=point(.57,.875,a),bottom=point(.59,.024,a);
            Vec3 left=point(.68,.28,a-.134),right=point(.68,.28,a+.134);
            Vec3 innerLeft=point(.68,.28,a-.105),innerRight=point(.68,.28,a+.105);
            Vec3 head=point(.588,.782,a),tail=point(.606,.06,a);
            face(bottom,left,innerLeft,tail,GOLD);face(left,tip,head,innerLeft,EDGE);
            face(tip,right,innerRight,head,GOLD);face(right,bottom,tail,innerRight,GOLD);
            face(tail,innerLeft,head,innerRight,BLACK);
        }
    }
    private static Vec3 oval(double a,double r,double z){return new Vec3(.061*r*Math.cos(a),.099*r*Math.sin(a),z);}
    private void link(int tier){
        int n=tier==1?8:tier==2?6:4;
        for(int i=0;i<n;i++){
            double a=i*2*Math.PI/n,b=(i+1)*2*Math.PI/n;
            face(oval(a,.59,0),oval(b,.59,0),oval(b,.86,0),oval(a,.86,0),BLACK);
            face(oval(a,.86,0),oval(b,.86,0),oval(b,1,0),oval(a,1,0),i%3==0?EDGE:GOLD);
            face(oval(a,.96,-.01),oval(b,.96,-.01),oval(b,.96,.01),oval(a,.96,.01),GOLD);
            if(tier==1)face(oval(a,.52,0),oval(b,.52,0),oval(b,.59,0),oval(a,.59,0),GOLD);
        }
    }
    static void build(float[][] mesh){
        ChainMeshes m=new ChainMeshes();
        for(int i=1;i<=3;i++){
            m.used=0;m.disk(i);mesh[DISC+i-1]=Arrays.copyOf(m.data,m.used);
            m.used=0;m.gate(i);mesh[BASE+i-1]=Arrays.copyOf(m.data,m.used);
            m.used=0;m.link(i);mesh[LINK+i-1]=Arrays.copyOf(m.data,m.used);
        }
    }
}
