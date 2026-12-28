package dev.binah.sigils;

import java.io.*;
import java.util.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import static dev.binah.sigils.BondFrame.*;

/** All links share a mesh atlas and buffer. No entities or packets per link. */
final class BondRenderer {
    private static final Vec3 Y=new Vec3(0,1,0),X=new Vec3(1,0,0);
    private record Key(int cast,int type,int target){}
    private record Fx(BondFrame frame,long born,boolean ending,int side){}
    private static final Map<Key,Fx> active=new LinkedHashMap<>();
    static final float[][] mesh=new float[29][];
    
    private static final RenderType PASS=RenderType.entityTranslucentEmissive(Sigils.id("textures/fx/bond_mesh.png"),false);
    private static MultiBufferSource.BufferSource buffers;
    static {
        try(var in=new DataInputStream(new BufferedInputStream(BondRenderer.class.getResourceAsStream("/assets/binah_sigils/textures/fx/bonds.bin")))){
            for(int i=0;i<20;i++){var a=mesh[i]=new float[5*in.readInt()];for(int j=0;j<a.length;j++)a[j]=in.readFloat();}
            SkyChains.load(in);ChainMeshes.build(mesh);
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    static void clear(){active.clear();SkyChains.clear();ChainBatch.clear();}
    static void receive(BondFrame f){
        if(f.id()==0)return;
        boolean aim=f.type()==AIM||f.type()==PREVIEW;
        var k=new Key(f.id(),f.type(),aim?0:f.target());
        if(f.reason()==CLEAR || (aim && f.reason()==FINISH)){active.remove(k);prune();return;}
        if(!active.containsKey(k)&&active.size()>=256)active.remove(active.keySet().iterator().next());
        var level=Minecraft.getInstance().level;
        var old=active.get(k);var victim=level.getEntity(f.target());
        if(f.type()==MAIN||f.type()==GATE)SkyChains.watch(victim);
        var lateral=X.yRot((float)-Math.toRadians(f.yaw()));
        double dx=victim==null?0:victim.position().subtract(f.center()).dot(lateral);
        int side=old!=null?old.side:(Math.abs(dx)<.15?(f.target()%2==0?1:-1):(dx>0?1:-1));
        active.put(k,new Fx(f,level.getGameTime(),f.reason()!=LIVE,side));
    }
    private static void prune(){
        Set<Integer> tracked=new HashSet<>();
        for(Key k:active.keySet())if(k.type==MAIN||k.type==GATE)tracked.add(k.target);
        SkyChains.prune(tracked);
    }
    static int duration(LivingEntity v){
        if(v.getUseItem().is(Sigils.CHAIN.get())){
            for(Fx fx:active.values())if(!fx.ending&&fx.frame.type()==PREVIEW&&fx.frame.caster()==v.getId())return fx.frame.duration();
            if(v.isShiftKeyDown())return Balance.selfTicks();
        }
        return v.getUseItem().getUseDuration();
    }
    private static final ArrayList<Fx> priority=new ArrayList<>();
    private static double score(Fx fx,net.minecraft.client.multiplayer.ClientLevel level,Vec3 eye){
        var f=fx.frame;var v=level.getEntity(f.target());
        if(v==null)return Double.MAX_VALUE;
        return v.distanceToSqr(eye)-(f.type()==MAIN?10000:0)-(fx.ending?20000:0);
    }
    static void render(Visuals.Batch b,float partial){
        if(active.isEmpty())return;
        var mc=Minecraft.getInstance();var level=mc.level;
        if(buffers==null)buffers=MultiBufferSource.immediate(new BufferBuilder(262144));
        boolean sorted=Amber.adaptive.get();
        ChainBatch.begin();
        var out=buffers.getBuffer(sorted?ChainBatch.PASS:PASS);
        int before=active.size();
        int strands=0;
        priority.clear();
        var it=active.values().iterator();
        while(it.hasNext()){
            Fx fx=it.next();var f=fx.frame;int type=f.type();double elapsed=level.getGameTime()-fx.born+partial;
            boolean preview=type==PREVIEW||type==AIM;
            double age=f.age()+(preview||fx.ending?0:elapsed);
            if(fx.ending?elapsed>=(preview?4:9):preview?elapsed>15:age>f.duration()+1){it.remove();continue;}
            if(!preview&&type!=RELEASE&&elapsed>5&&level.getEntity(f.target())==null){it.remove();continue;}
            if(type==MAIN)strands+=3;else if(type==GATE)strands++;
            priority.add(fx);
        }
        SkyChains.begin(strands);
        if(Amber.adaptive.get()&&priority.size()>1)priority.sort(Comparator.comparingDouble(fx->score(fx,level,b.eye)));
        for(Fx fx:priority){
            var f=fx.frame;int type=f.type();double elapsed=level.getGameTime()-fx.born+partial;
            boolean preview=type==PREVIEW||type==AIM;
            double age=f.age()+(preview||fx.ending?0:elapsed);
            Entity v=level.getEntity(f.target()),caster=level.getEntity(f.caster());
            if(type!=AIM && type!=PREVIEW && v!=null && v.isInvisibleTo(mc.player))continue;
            boolean local=v==mc.player&&mc.options.getCameraType().isFirstPerson();
            Vec3 pos=v==null?f.center():v.getPosition(partial),body=v==null?pos:pos.add(0,v.getBbHeight()*.5,0);
            if((type==AIM||type==PREVIEW||type==RELEASE?f.center():body).distanceToSqr(b.eye)>96*96)continue;
            double fade=fx.ending?1-elapsed/(preview?4:9):1;
            double t=age/Math.max(1,f.duration()),yaw=-Math.toRadians(f.yaw());
            Vec3 right=X.yRot((float)yaw),front=right.cross(Y);
            if(type==AIM){
                if(f.value()!=0)PrisonView.preview(b,f.center(),f.radius(),f.yaw(),fade*(.22+.48*t),fx.ending?1-fade:Math.min(1,(f.duration()-age)/4));
                continue;
            }
            if(type==PREVIEW || type==RELEASE){
                if(f.value()==0 && type==PREVIEW)continue;
                Vec3 c=f.center();double power=type==RELEASE?1-t:fade*(.28+.6*t);
                if(type==PREVIEW && f.value()==3 && caster!=null)c=caster.getPosition(partial).add(0,.035,0);
                if(type==PREVIEW && f.value()==2 && v!=null && !v.isInvisibleTo(mc.player)){
                    c=pos.add(0,v.onGround()?.035:v.getBbHeight()*.5,0);
                    Vec3 stamp=pos.add(0,v.getBbHeight()+.6,0);
                    if(!local){
                        b.bond(9,stamp,b.right,b.up,.95,0,.98,1);
                        b.bond(8,stamp,b.right,b.up,1.15,age*.034,.9,0);
                        Amber.spot(b,stamp,.85,power*.32);
                    }
                }
                b.ring(c,f.radius(),.085,power,true);b.ring(c,f.radius()-.12,.15,power,false);
                if(caster!=null && !caster.isInvisibleTo(mc.player)){
                    Vec3 base=caster.getPosition(partial).add(0,.025,0);
                    if(ground(base))draw(b,out,3,base,right,Y,1,power);
                    if(caster!=mc.player||!mc.options.getCameraType().isFirstPerson()){
                        b.tile(6,base.add(0,3,0),right,Y,.18,6,0,power);
                        b.tile(6,base.add(0,3,0),front,Y,.18,6,0,power);
                    }
                }
                if(f.value()!=3||caster!=mc.player)b.tile(6,c.add(0,1.8,0),b.right,Y,.09,4,0,power);
                // No sky hardware until the server confirms a primary hit.
                continue;
            }
            if(v==null)continue;
            if(type==LOCK){
                if(!local)Amber.spot(b,pos.add(0,v.getBbHeight()+.77,0),.72,.12+.055*Math.sin(age*.18));
                if(!local)b.bond(12+Math.min(3,f.value()),pos.add(0,v.getBbHeight()+.77,0),b.right,b.up,.62,0,.98,1);
            }else if(type==CLOSE||type==CLASP||type==COMBINE){
                if(local)continue;
                double open=type==AIM?1-t:type==CLASP?Math.max(0,1-2*t):0;
                double size=type==CLASP?.8:1.55;
                double strength=type==AIM?fade*(.23+.77*t):Math.min(1,3*(1-t));
                Vec3 at=(type==CLASP?pos:body.add(0,-size*.47,0)).subtract(front.scale(.42));
                for(int i=0;i<2;i++){
                    Vec3 half=at.add(right.scale((i==0?-1:1)*(.9*open+1-fade)));
                    draw(b,out,5+2*i,half,right,Y,size,strength);
                    draw(b,out,6+2*i,half.add(0,type==CLOSE?.25*Math.max(0,1-age/6):0,0),right,Y,size,strength);
                }
                Vec3 seam=at.add(0,.45*size,0).subtract(front.scale(.12));
                Amber.bar(b,seam,Y,1.12*size,.18*size,.71*strength*Math.max(0,1-Math.abs(age-2)/3));
                Amber.spot(b,seam,.64*size,.83*strength*Math.max(0,1-Math.abs(age-5)/3));
                draw(b,out,9,at,right,Y,size,strength*(1-open));b.ring(pos.add(0,.035,0),.6+open,.05,strength,true);
            }else if(type==TETHER && caster!=null){
                Vec3 eye=caster.getEyePosition(partial).add(right.scale(.28)).add(0,-.34,0);
                Vec3 head=eye.lerp(body,Math.min(1,age/TETHER_TRAVEL));
                Amber.spot(b,head,.83,.72*(1-t));
                if(age>=TETHER_TRAVEL)Amber.spot(b,body,1.42,.6*Math.max(0,1-(age-TETHER_TRAVEL)/4));
                line(b,out,eye,eye.lerp(body,Math.min(1,age/TETHER_TRAVEL)),1.4,1-t*t);
            }else if(type==SNARE){if(!local)draw(b,out,4,body.add(0,-.38,0),right,Y,.76,.8);}
            else if(type==MAIN||type==GATE){
                Vec3 foot=pos.add(0,.035,0);
                if(v instanceof LivingEntity living){
                    boolean descending=f.duration()==STRIKE_TICKS&&f.value()>=0;
                    if(descending && !fx.ending)
                        fade=Math.max(0,Math.min(1,(STRIKE_TICKS-age)/8));
                    double progress=descending?Math.min(1,Math.max(0,age/DESCENT)):1;
                    double reach=progress*progress*(2.8-1.8*progress);
                    // Damage pulses follow the server stamp. Keep launch travel and retraction local.
                    double pulseAge=descending||fx.ending?age:Math.max(age,Math.min(age+4,f.age()+level.getGameTime()-f.tick()+partial));
                    if(f.value()<0){
                        int interval=-f.value();
                        double left=f.duration()-pulseAge;
                        // SkyChains uses a 40-tick cycle with its crest at 20 and final tension at 160.
                        pulseAge=left<12?160-left:20+40*(pulseAge%interval)/interval;
                    }else if(!descending)pulseAge*=160.0/Math.max(1,f.duration());
                    SkyChains.render(b,out,living,pos,type==MAIN,fx.side,partial,fade,reach*fade,pulseAge,local,fx.ending&&f.reason()==BREAK,elapsed);
                }
                if(fx.ending){b.ring(foot,1.7*fade,.09,fade,true);b.tile(6,body,b.right,Y,.15,4,0,fade);}
            }else{
                if(type==SNAP||type==FRACTURE){
                    Amber.spot(b,body,1.46,fade*(1-t)*.57);
                    for(int j=-1;j<=1;j++)Amber.bar(b,body.add(b.right.scale(j*.12)),Y.add(b.right.scale(j*.58+.12)).normalize(),1.6,.105,.84*(1-t));
                }
                for(int i=0;i<8;i++){double a=i*Math.PI/4;Vec3 dir=b.right.scale(Math.cos(a)).add(b.up.scale(Math.sin(a)));
                    b.tile(6,body.add(dir.scale(.25+t)),b.right,b.up,.1,.46,a-Math.PI/2,1-t);}
            }
        }
        priority.clear();
        if(before!=active.size())prune();
        if(sorted)ChainBatch.flush(out);
        buffers.endBatch();
    }
    static Vec3 clip(Vec3 a,Vec3 z){var mc=Minecraft.getInstance();return mc.level.clip(new ClipContext(a,z,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player)).getLocation();}
    static boolean ground(Vec3 a){return clip(a.add(0,.1,0),a.add(0,-.34,0)).y>a.y-.33;}
    private static void line(Visuals.Batch b,VertexConsumer out,Vec3 a,Vec3 end,double scale,double opacity){
        double len=end.distanceTo(a);if(len<.06)return;
        Vec3 y=end.subtract(a).normalize(),x=y.cross(Math.abs(y.y)>.93?X:Y).normalize();
        int n=Math.max(1,(int)Math.round(len/(scale*3.94/16)));
        double step=len/n;for(int j=0;j<n;j++)draw(b,out,0,a.add(y.scale(j*step-.099*scale)),x,y,step*16/3.94,opacity);
    }
    static void draw(Visuals.Batch b,VertexConsumer out,int index,Vec3 at,Vec3 x,Vec3 y,double scale,double opacity){
        drawAxes(b,out,index,at,x.scale(scale),y.scale(scale),x.cross(y).scale(scale),opacity,Double.POSITIVE_INFINITY);
    }
    static void drawAxes(Visuals.Batch b,VertexConsumer out,int index,Vec3 at,Vec3 x,Vec3 y,Vec3 z,double opacity,double limit){
        drawLit(b,out,index,at,x,y,z,opacity,limit,index==0?.29:index==1?.28:index>=13?.16:0);
    }
    static void drawLit(Visuals.Batch b,VertexConsumer out,int index,Vec3 at,Vec3 x,Vec3 y,Vec3 z,double opacity,double limit,double light){
        if(opacity<.02)return;
        Vec3 o=at.subtract(b.eye);int alpha=(int)(255*Math.min(1,opacity));float[] data=mesh[index];
        int strength=light>0?Amber.alpha(light*opacity*Math.min(1,o.lengthSqr()*.45)):0;
        // Preserve moving highlights at distance, omit the expensive idle duplicate mesh.
        boolean accent=light>.32||index<1||index>1&&index<10;
        var gold=strength>0&&(accent||o.lengthSqr()<24*24)&&Amber.reserveMesh(data.length/5,accent)?Amber.buffer(Amber.CHAIN):null;
        boolean sorted=Amber.adaptive.get();
        if(sorted)ChainBatch.prepare(data.length/20,out);
        for(int i=0;i<data.length;i+=5){double u=data[i],v=Math.min(limit,data[i+1]),w=data[i+2];
            float px=(float)(o.x+x.x*u+y.x*v+z.x*w),py=(float)(o.y+x.y*u+y.y*v+z.y*w),pz=(float)(o.z+x.z*u+y.z*v+z.z*w);
            if(gold!=null)Amber.vertex(gold,b.pose,px,py,pz,data[i+3],data[i+4],strength);
            if(sorted)ChainBatch.put(b.pose,(i/5)&3,px,py,pz,data[i+3],data[i+4],alpha);
            else out.vertex(b.pose,px,py,pz)
                .color(255,255,255,alpha).uv(data[i+3],data[i+4]).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(0,1,0).endVertex();}
    }
}

