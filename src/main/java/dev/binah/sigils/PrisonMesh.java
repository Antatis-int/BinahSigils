package dev.binah.sigils;

import java.io.*;
import java.util.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

/** Baked Blockbench components. Arc coordinates are angle, vertical offset and radial depth. */
final class PrisonMesh {
    private static final float[][] pieces=new float[14][];
    private static final MultiBufferSource.BufferSource batch=MultiBufferSource.immediate(new BufferBuilder(262144));
    private static final RenderType pass=RenderType.entityTranslucentEmissive(Sigils.id("textures/fx/confinement.png"),false);
    private static final Vec3 Y=new Vec3(0,1,0);
    static {
        try(var in=new DataInputStream(new BufferedInputStream(PrisonMesh.class.getResourceAsStream("/assets/binah_sigils/textures/fx/confinement.bin")))){
            for(int i=0;i<pieces.length;i++){float[] data=pieces[i]=new float[5*in.readInt()];for(int j=0;j<data.length;j++)data[j]=in.readFloat();}
            if(in.read()!=-1)throw new IOException("Unexpected rim data");
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    private record Arc(float[] band,float[] trim,float[] rail,float[][] joints){}
    private static float[][] curve(double r){
        float[][] result=new float[6][];
        for(int i=0;i<6;i++){
            float[] v=result[i]=pieces[i].clone();
            for(int j=0;j<v.length;j+=5){double a=v[j]/r,d=r+v[j+2];v[j]=(float)(d*Math.sin(a));v[j+2]=(float)(d*Math.cos(a));}
        }
        return result;
    }
    private static final Map<Float,Arc> cache=new LinkedHashMap<>();
    private static float[] bend(int index,double r){
        float[] m=pieces[index].clone();double pitch=Math.PI/4;
        for(int i=0;i<m.length;i+=5){
            double a=.94/r+(m[i]-.94/12)*(pitch-1.88/r)/(pitch-1.88/12);
            m[i]=(float)((r+m[i+2])*Math.sin(a));m[i+2]=(float)((r+m[i+2])*Math.cos(a));
        }
        return m;
    }
    private static double illumination;
    private static void vertex(VertexConsumer out,Visuals.Batch b,Vec3 o,Vec3 x,Vec3 y,Vec3 z,double u,double v,double w,float tu,float tv,int alpha){
        int lit=(int)(alpha*illumination);
        if(lit>0)Amber.vertex(Amber.buffer(Amber.RIM),b.pose,o.x+x.x*u+y.x*v+z.x*w,o.y+x.y*u+y.y*v+z.y*w,o.z+x.z*u+y.z*v+z.z*w,tu,tv,Math.min(216,lit));
        out.vertex(b.pose,(float)(o.x+x.x*u+y.x*v+z.x*w),(float)(o.y+x.y*u+y.y*v+z.y*w),(float)(o.z+x.z*u+y.z*v+z.z*w))
          .color(255,255,255,alpha).uv(tu,tv).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0,1,0).endVertex();
    }
    private static void draw(Visuals.Batch b,float[] m,Vec3 at,Vec3 x,Vec3 y,Vec3 z,double opacity){
        if(opacity<=.01)return;Vec3 o=at.subtract(b.eye);var out=batch.getBuffer(pass);int a=(int)(255*Math.min(1,opacity));
        double old=illumination;if(illumination>0&&!Amber.reserve(m.length/5))illumination=0;
        boolean reverse=y.y<0&&Math.abs(y.y)>.99;
        for(int j=0;j<m.length;j+=5){int i=reverse?j/20*20+15-j%20:j;vertex(out,b,o,x,y,z,m[i],m[i+1],m[i+2],m[i+3],m[i+4],a);}
        illumination=old;
    }
    static void finish(){batch.endBatch();}
    static void segment(Visuals.Batch b,Vec3 center,double r,double angle,int mirror,double opacity,double opening,double light,boolean preview,int sector){
        Vec3 n=new Vec3(Math.sin(angle),0,Math.cos(angle)),x=Y.cross(n),y=Y.scale(mirror),joint=center.add(n.scale(r));
        double tm=net.minecraft.client.Minecraft.getInstance().level.getGameTime()+net.minecraft.client.Minecraft.getInstance().getFrameTime();
        double phase=tm*.039-mirror*angle;
        double gain=Amber.intensity()*Math.min(1,joint.distanceToSqr(b.eye)/4);
        illumination=gain*(.15+.18*Math.pow(.5+.5*Math.cos(phase),5)+.53*light);
        Amber.spot(b,joint.add(y.scale(-.29)),.96,opacity*(.22+.16*Math.sin(phase)+.43*light));
        int lod=joint.distanceToSqr(b.eye)>22*22?3:0;
        if(cache.size()>24)cache.clear();
        Arc arc=cache.computeIfAbsent((float)r,k->new Arc(bend(6,k),bend(7,k),bend(8,k),curve(k)));
        for(int i=0;i<2;i++){
            double theta=angle+(.23*opening-.028*light)*(i==0?-1:1)/r;
            Vec3 at=center.add(y.scale(.09*opening-.045*light));
            Vec3 axis=new Vec3(Math.sin(theta),0,Math.cos(theta));
            draw(b,arc.joints[lod+i],at,Y.cross(axis),y,axis,opacity);
        }
        draw(b,arc.joints[lod+2],center,x,y,n,opacity);
        if(preview)return;
        draw(b,arc.band,center,x,y,n,.93*opacity);draw(b,arc.trim,center,x,y,n,opacity);
        draw(b,arc.rail,center,x,y,n,opacity*(.64+.36*light));
        int count=12+(int)Math.round((r-12)*Math.PI/4/.60);
        var out=batch.getBuffer(pass);
        for(int i=0;i<count;i++){
            double theta=angle+(1.39+i*(Math.PI*r/4-2.78)/(count-1))/r;
            Vec3 d=new Vec3(Math.sin(theta),0,Math.cos(theta));
            int face=b.eye.subtract(center).dot(d)>r?1:-1;
            Vec3 pt=center.add(d.scale(r-.038+face*.033)).add(y.scale(-.33)).subtract(b.eye),along=Y.cross(d).scale(face);
            int tile=((sector%2)*12+(face==1?i:count-1-i))%24;
            double wave=Math.pow(.5+.5*Math.cos(tm*.105-2*mirror*theta),8);
            illumination=gain*(.17+.51*wave+.3*light);
            if(illumination>0&&!Amber.reserve(4))illumination=0;
            int a=(int)(255*Math.min(1,opacity*(.77+.1*(i%2)+.36*light)));
            for(int j=0;j<4;j++){
                boolean right=j==1||j==2,top=j>=2;
                vertex(out,b,pt,along,Y,d,right?.14:-.14,top?.154:-.154,0,(tile*56+(right?55.6f:.4f))/2048,(top?1680.4f:1743.6f)/2048,a);
            }
        }
    }
    static void impact(Visuals.Batch b,Vec3 at,Vec3 x,Vec3 up,Vec3 normal,double age){
        illumination=Amber.intensity()*.56;
        double alpha=Math.min(1,(6-age)/4),gap=Math.max(0,1-age/2)*.215;
        for(int i=0;i<2;i++)draw(b,pieces[9+i],at.add(up.scale(i==0?gap:-gap)),x,up,normal,alpha);
        draw(b,pieces[13],at,x,up,normal,alpha);
        for(int i=11;i<=12;i++)draw(b,pieces[i],at,x.scale(.66+.12*age),up.scale(.75+.09*age),normal,alpha);
    }
}
