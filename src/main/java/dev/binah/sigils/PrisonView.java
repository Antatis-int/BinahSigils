package dev.binah.sigils;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import static dev.binah.sigils.PrisonFrame.*;

/** Separate presentation layer for the two mirrored inscription rims. */
final class PrisonView {
    private static final Map<Integer,PrisonFrame> fields=new HashMap<>();
    private static final class Flash {
        final PrisonFrame f;final long born;final SlashPattern.Blade[] blades;
        Vec3 contact;
        Flash(PrisonFrame f,long born){this.f=f;this.born=born;blades=cuts(f);}
    }
    private static SlashPattern.Blade[] cuts(PrisonFrame f){
        if(f.kind()!=RAIN)return null;
        long seed=f.tick()*0x9e3779b97f4a7c15L+31L*f.id()+f.target();
        Random rng=new Random(seed);
        // Compress a short Fairy cast into a local fan. Trim the tapered muzzle.
        return SlashPattern.build(SlashPattern.choose(rng,null),rng.nextBoolean(),9,Balance.rainRadius.get());
    }
    private static final List<Flash> events=new ArrayList<>();
    private static final Vec3 Y=new Vec3(0,1,0);
    static void clear(){fields.clear();events.clear();}
    static void receive(PrisonFrame f){
        var level=Minecraft.getInstance().level;if(level==null||!level.dimension().location().equals(f.dimension()))return;
        if(f.kind()==REMOVE){fields.remove(f.id());events.removeIf(fx->fx.f.id()==f.id()&&(fx.f.kind()!=RAIN||f.tick()<f.end()));}
        else if(f.kind()==FIELD)fields.put(f.id(),f);
        else if(f.kind()==LINK){
            events.removeIf(fx->fx.f.id()==f.id()&&fx.f.kind()==RAIN);
            if(events.size()>=1024)events.remove(0);events.add(new Flash(f,level.getGameTime()));
        }
        else {if(events.size()>=1024)events.remove(0);events.add(new Flash(f,level.getGameTime()));}
    }
    static Vec3 limit(Entity e,Vec3 d){
        if(fields.isEmpty()||e!=Minecraft.getInstance().player)return d;
        for(var f:fields.values())if(f.barred()&&e.level().getGameTime()<f.end()){
            var h=new Cylinder(f.center(),f.radius(),f.height()).sweep(e.getBoundingBox().getCenter(),d);
            if(h!=null){
                d=h.allowed();
                if(!e.level().noCollision(e,e.getBoundingBox().move(d)))return Vec3.ZERO;
            }
        }
        return d;
    }
    static void preview(Visuals.Batch b,Vec3 c,double r,float yaw,double alpha,double opening){
        b.ring(c,r,.065,alpha,true);
        for(int sign:new int[]{-1,1}){
            Vec3 edge=c.add(0,sign*Balance.prisonHeight.get(),0);b.ring(edge,r,.05,alpha,true);
            for(int j=0;j<8;j++)PrisonMesh.segment(b,edge,r,-Math.toRadians(yaw)+j*Math.PI/4,sign,alpha,opening,0,true,j);
        }
    }
    private static Vec3 radial(double a){return new Vec3(Math.sin(a),0,Math.cos(a));}
    private static void rim(Visuals.Batch b,PrisonFrame f,int mirror,double alpha,double time){
        Vec3 c=f.center().add(0,mirror*f.height(),0);double r=f.radius(),base=-Math.toRadians(f.yaw());
        for(int j=0;j<8;j++){
            double a=base+j*Math.PI/4;Vec3 n=radial(a),x=Y.cross(n);Vec3 joint=c.add(n.scale(r));
            double glow=Math.max(0,1-(time-f.start())/4);
            for(var flash:events)if(flash.f.id()==f.id()&&flash.f.kind()==LINK){
                Vec3 dir=flash.f.point().subtract(c).multiply(1,0,1).normalize();
                if((dir.lengthSqr()==0&&j==0)||dir.dot(radial(a+Math.PI/8))>=Math.cos(Math.PI/8))glow=Math.max(glow,1-(time-flash.born)/7);
            }
            Vec3 arcCenter=c.add(radial(a+Math.PI/8).scale(r));
            if(b.frustum==null||b.frustum.isVisible(new net.minecraft.world.phys.AABB(arcCenter,arcCenter).inflate(r*.4+2,2,r*.4+2)))
                PrisonMesh.segment(b,c,r,a,mirror,alpha,0,glow,false,j);
            double pulse=(time*.12+j*1.98)%Math.min(7,f.height());
            Amber.spot(b,joint.add(0,-mirror*pulse,0),.26,alpha*.46*Math.sin(Math.PI*pulse/7));
            for(int k=0;k<6 && 2.3+k*.95<f.height();k++)b.tile(6,joint.add(0,-mirror*(2.3+k*.95),0),x,Y,.033,.74,0,alpha*(.6-.08*k));
            if(mirror>0)b.tile(6,f.center().add(n.scale(r)),x,Y,.18,.35,0,alpha);
        }
    }
    static void render(Visuals.Batch b,float partial){
        var level=Minecraft.getInstance().level;double t=level.getGameTime()+partial;
        fields.values().removeIf(f->t>=f.end()+1||!level.dimension().location().equals(f.dimension()));
        for(var f:fields.values()){
            double alpha=Math.min(1,Math.min((t-f.start()+1)/4,(f.end()+1-t)/6));
            if(alpha<=0)continue;
            rim(b,f,1,alpha,t);rim(b,f,-1,alpha,t);
            b.ring(f.center(),f.radius(),.055,.65*alpha,true);
        }
        for(var it=events.iterator();it.hasNext();){
            var flash=it.next();var f=flash.f;double age=t-flash.born;
            if(age>=(f.kind()==RAIN?FALL_TICKS+8:12)){it.remove();continue;}
            if(f.kind()==LINK)continue;
            Vec3 at=f.point();
            if(f.kind()==HIT){
                Vec3 normal=f.normal(),x=Math.abs(normal.y)>.9?new Vec3(1,0,0):Y.cross(normal).normalize(),up=normal.cross(x);
                PrisonMesh.impact(b,at,x,up,normal,age);
                Amber.spot(b,at,1.72,.47*Math.max(0,1-age/6));
                Vec3 delta=at.subtract(f.center());double theta=Math.atan2(delta.x,delta.z);
                for(int side:new int[]{-1,1})for(int i=0;i<4;i++){
                    double travel=age*.35-i*.23;if(travel<0)continue;
                    Vec3 n=radial(theta+side*travel/f.radius());
                    Vec3 q=f.center().add(n.scale(f.radius())).add(0,delta.y,0);
                    Amber.bar(b,q,Y.cross(n),.94,.23,(1-age/12)*(.65-i*.13));
                }
            }else if(f.kind()==RAIN){
                var victim=level.getEntity(f.target());
                if(victim!=null&&victim.isInvisibleTo(Minecraft.getInstance().player))continue;
                Vec3 top=f.normal();
                if(top.lengthSqr()==0)top=new Vec3(at.x,f.center().y+f.height(),at.z);
                if(flash.contact!=null)at=flash.contact;
                else if(victim!=null){
                    at=victim.getPosition(partial).add(victim.getBoundingBox().getCenter().subtract(victim.position()));
                    if(age>=FALL_TICKS)flash.contact=at;
                }
                Vec3 forward=b.right.cross(b.up);
                double progress=Math.min(1,age/FALL_TICKS);
                Vec3 head=top.lerp(at,progress);
                Amber.plane(b.pose,top.subtract(b.eye),new Vec3(1,0,0),new Vec3(0,0,1),3,1.02,1.02,.44*Math.max(0,1-age/3));
                Amber.spot(b,top,1.54,.66*Math.max(0,1-age/3));
                Amber.spot(b,head,.86,.41*Math.max(0,1-age/10));
                if(age>=FALL_TICKS)Amber.spot(b,at,1.75,.58*Math.max(0,1-(age-FALL_TICKS)/4));
                // Successive crossing cuts follow the front down from the upper rim.
                Vec3 dir=at.subtract(top).normalize(),side=dir.cross(b.eye.subtract(head)).normalize();
                double tail=Math.min(2.2,head.distanceTo(top));
                if(tail>.01&&age<FALL_TICKS+2)b.tile(Visuals.FAIRY_TRAIL,head.subtract(dir.scale(tail*.5)),dir,side,tail,.26,0,Math.min(.9,(FALL_TICKS+2-age)*.45));
                int index=0,first=0;
                while(first<flash.blades.length&&flash.blades[first].distance()<1.5)first++;
                for(var blade:flash.blades){
                    if(blade.distance()<1.5)continue;
                    double u=index++/(double)(flash.blades.length-1-first);
                    double phase=age-FALL_TICKS*u;
                    if(phase<0||phase>=8)continue;
                    double open=Math.min(1,.4+phase*.9),fade=Math.min(1,(8-phase)/5);
                    if(u<.8)fade*=Math.max(0,1-phase/5);
                    Vec3 pt=top.lerp(at,u).add(b.right.scale(blade.x()*.68*u)).add(b.up.scale(blade.y()*.46*u))
                            .add(forward.scale((u-.5)*.44*u));
                    double alpha=fade*Math.min(1,.28+.72*pt.distanceToSqr(b.eye)/9);
                    double width=blade.width()*open;
                    b.tile(Visuals.FAIRY_CUT,pt,b.right,b.up,width,blade.height(),blade.angle(),alpha);
                    if(blade.trail()>0){
                        Vec3 along=b.right.scale(Math.cos(blade.angle())).add(b.up.scale(Math.sin(blade.angle())));
                        b.tile(Visuals.FAIRY_TRAIL,pt.add(along.scale(-.16)),b.right,b.up,width*.84,blade.height()*.48,blade.angle()-.07,alpha*.78);
                    }
                }
            }
        }
        PrisonMesh.finish();
    }
}
