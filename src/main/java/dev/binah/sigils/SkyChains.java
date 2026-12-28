package dev.binah.sigils;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.*;
import java.util.*;
import net.minecraft.client.model.*;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import static dev.binah.sigils.BondRenderer.*;

/** Client geometry only. Positions are in blocks, link dimensions in sixteenths. */
final class SkyChains {
    private static final Vec3 X=new Vec3(1,0,0),Y=new Vec3(0,1,0),Z=new Vec3(0,0,1);
    private record Rig(Vec3 start,Vec3 end,Vec3 cross,double disc,double[] scales){}
    private record Slope(Vec3 direction,double height,double roll){}
    private static final Rig[] rigs=new Rig[7];
    private static final Slope[] slopes=new Slope[5];
    private static Vec3 read(DataInputStream in)throws IOException{return new Vec3(in.readFloat(),in.readFloat(),in.readFloat());}
    static void load(DataInputStream in)throws IOException{
        for(int j=0;j<rigs.length;j++){
            Vec3 a=read(in),b=read(in),x=read(in);double disc=in.readFloat();double[] sizes=new double[in.readInt()];
            for(int i=0;i<sizes.length;i++)sizes[i]=in.readFloat();
            rigs[j]=new Rig(a,b,x,disc,sizes);
        }
        for(int j=0;j<slopes.length;j++)slopes[j]=new Slope(read(in),in.readFloat(),Math.toRadians(in.readFloat()));
        if(in.read()!=-1)throw new IOException("Unexpected chain data");
    }
    private record Arm(Vec3 pivot,float rx,float ry,float rz){
        Arm(ModelPart m){this(new Vec3(m.x,24-m.y,-m.z).scale(1./16),m.xRot,m.yRot,m.zRot);}
        Vec3 turn(Vec3 v){return v.xRot(-rx).yRot(ry).zRot(rz);}
        Vec3 apply(Vec3 v,int sign){return pivot.add(turn(v.subtract(sign*5./16,22./16,0)));}
    }
    private record Arms(Arm left,Arm right,long tick){}
    private static final Map<LivingEntity,Arms> poses=new WeakHashMap<>();
    private static final Map<LivingEntity,Detail> details=new WeakHashMap<>();
    private static int full,fullLimit;
    static void begin(int strands){
        full=0;fullLimit=Amber.detail.get();
        // Grow the reserve for flowing highlights when many anchors are visible.
        if(Amber.adaptive.get()&&strands>12)fullLimit=Math.min(fullLimit,Math.max(3,96/strands));
    }
    static void clear(){poses.clear();details.clear();}
    static void reload(){details.clear();}
    private static final class Detail {
        final Part[] parts={new Part(),new Part(),new Part()};
        Vec3 foot;long tick;boolean floor;int tier=-1;
        boolean grounded(Vec3 p,long now){
            if(!Amber.cache.get()||foot==null||foot.distanceToSqr(p)>1e-8||now-tick>=4){
                foot=p;tick=now;floor=clip(p.add(0,.04,0),p.add(0,-.085,0)).y>p.y-.084;
            }
            return floor;
        }
        int level(double distance,int strands){
            if(!Amber.lod.get())return 0;
            double near=Amber.distance.get(),mid=Math.max(20,near+4),far=Math.max(40,mid+4);
            if(tier<0)tier=distance<=near?0:distance<=mid?1:distance<=far?2:3;
            if(distance>far+1)tier=3;
            else if(distance>mid+.75&&tier<2)tier=2;
            else if(distance>near+.5&&tier<1)tier=1;
            if(distance<near-.5)tier=0;
            else if(distance<mid-.75&&tier>1)tier=1;
            else if(distance<far-1&&tier>2)tier=2;
            if(tier==0&&Amber.adaptive.get()&&full+strands>fullLimit)return 1;
            if(tier==0)full+=strands;
            return tier;
        }
    }
    private static final class Part {
        Vec3 from,to,clipped;long stamp;double length,scale;boolean primary;
        double[] sizes,previous,offsets;
        Vec3 ceiling(Vec3 a,Vec3 b,long now){
            if(!Amber.cache.get()||from==null||now-stamp>=4||from.distanceToSqr(a)>1e-8||to.distanceToSqr(b)>1e-8){
                from=a;to=b;stamp=now;clipped=shorten(a,b);
            }
            return clipped;
        }
        double[] shape(double len,double s,boolean main){
            if(!Amber.cache.get()||sizes==null||Math.abs(len-length)>1e-6||s!=scale||primary!=main){
                length=len;scale=s;primary=main;sizes=fit(len,s,main);
            }
            return sizes;
        }
        double[] offsets(double[] values){
            if(values!=previous){
                previous=values;
                if(offsets==null||offsets.length<values.length)offsets=new double[values.length];
                offsets[0]=1.59*values[0];
                for(int i=1;i<values.length;i++)offsets[i]=offsets[i-1]+.985*(values[i-1]+values[i]);
            }
            return offsets;
        }
    }
    private static boolean visible(Visuals.Batch b,Vec3 a,Vec3 z,double r){
        return !Amber.culling.get()||b.frustum==null||b.frustum.isVisible(new net.minecraft.world.phys.AABB(a,z).inflate(r));
    }
    static void watch(Entity v){
        if(v instanceof LivingEntity living&&standard(v.getType())&&!poses.containsKey(living))poses.put(living,null);
    }
    static void prune(Set<Integer> tracked){
        details.keySet().removeIf(v->v.isRemoved()||!tracked.contains(v.getId()));
        poses.keySet().removeIf(v->v.isRemoved()||!tracked.contains(v.getId()));
    }
    static void capture(LivingEntity v,EntityModel<?> model){
        if(!poses.containsKey(v))return;
        poses.put(v,model instanceof HumanoidModel<?> h&&h.leftArm.visible&&h.rightArm.visible?
            new Arms(new Arm(h.leftArm),new Arm(h.rightArm),v.level().getGameTime()):null);
    }
    private static boolean standard(EntityType<?> t){
        return t==EntityType.PLAYER||t==EntityType.ZOMBIE||t==EntityType.HUSK||t==EntityType.DROWNED||t==EntityType.SKELETON||t==EntityType.STRAY||t==EntityType.WITHER_SKELETON||t==EntityType.ZOMBIFIED_PIGLIN||t==EntityType.PIGLIN||t==EntityType.PIGLIN_BRUTE;
    }
    private record Frame(Vec3 origin,Vec3 x,Vec3 z){
        Vec3 dir(Vec3 v){return x.scale(v.x).add(0,v.y,0).add(z.scale(v.z));}
        Vec3 at(Vec3 v){return origin.add(dir(v));}
    }
    private record Pulse(double age,boolean broken,double elapsed,Detail detail,int tier,long tick){}
    static void render(Visuals.Batch b,VertexConsumer out,LivingEntity v,Vec3 pos,boolean main,int side,float partial,double fade,double reach,double age,boolean local,boolean broken,double elapsed){
        Detail detail=details.computeIfAbsent(v,k->new Detail());
        long now=v.level().getGameTime();
        // Use a conservative bound, then test each individual strand against its own endpoints.
        if(!visible(b,pos,pos.add(0,v.getBbHeight()+12,0),14+v.getBbWidth()))return;
        int tier=detail.level(pos.distanceTo(b.eye)/(main?1.25:1),main?3:1);
        Pulse pulse=new Pulse(age,broken,elapsed,detail,tier,now);
        float yaw=-Mth.rotLerp(partial,v.yBodyRotO,v.yBodyRot)*Mth.DEG_TO_RAD;
        Frame frame=new Frame(pos,X.yRot(yaw),Z.yRot(yaw));
        Arms arms=null;
        if(standard(v.getType())&&!v.isBaby()&&v.getPose()==Pose.STANDING&&!v.isPassenger()){
            watch(v);
            arms=poses.get(v);
            if(arms!=null&&v.level().getGameTime()-arms.tick>1)arms=null;
        }
        boolean human=arms!=null;
        double intensity=fade*(.82+.18*Math.max(0,1-Math.abs(age%40-20)/7));
        Vec3 foot=pos.add(0,.025,0);
        if(v.isAlive()&&!local&&visible(b,foot,foot,3.7)&&detail.grounded(foot,now)){
            double w=human?(main?.92:.86):Mth.clamp(v.getBbWidth()*1.15,.32,3.6);
            int gate=human?(tier==0?(foot.distanceToSqr(b.eye)<100||Amber.lod.get()?12:2):ChainMeshes.BASE+tier-1):11;
            drawAxes(b,out,gate,foot,frame.x.scale(w),Y.scale(human?(main?.655:.599):.52),frame.z.scale(w),intensity,Double.POSITIVE_INFINITY);
        }
        if(human){
            if(main)for(int i=0;i<3;i++)human(b,out,frame,arms,i,reach,intensity,local,pulse);
            else human(b,out,frame,arms,3+(side>0?1:0)+((v.getId()&1)*2),reach,intensity,local,pulse);
        }else surface(b,out,v,frame,main,side,reach,intensity,pulse);
    }
    private static void human(Visuals.Batch b,VertexConsumer out,Frame f,Arms arms,int i,double reach,double alpha,boolean local,Pulse pulse){
        Rig r=rigs[i];int sign=r.start.x>0?1:-1;Arm arm=i==1?null:sign>0?arms.left:arms.right;
        Vec3 pin=r.start.add(r.end.subtract(r.start).normalize().scale(1.59*r.scales[0]/16));
        Vec3 center=f.at(arm==null?pin:arm.apply(pin,sign));
        Vec3 axis=f.at(r.end).subtract(center).normalize();
        Vec3 start=center.subtract(axis.scale(1.59*r.scales[0]/16));
        Vec3 x=orthogonal(axis,f.dir(arm==null?r.cross:arm.turn(r.cross)));
        Vec3 anchor=f.at(r.end);
        if(!visible(b,center,anchor,2.2))return;
        Part part=pulse.detail.parts[i<3?i:0];
        Vec3 end=part.ceiling(center,anchor,pulse.tick);
        if(end.subtract(center).dot(axis)<.06)return;
        if(reach>.88&&!local){
            Vec3 zero=arm==null?Vec3.ZERO:arm.apply(Vec3.ZERO,sign);
            drawAxes(b,out,13+i,f.at(zero),f.dir(arm==null?X:arm.turn(X)),f.dir(arm==null?Y:arm.turn(Y)),f.dir(arm==null?Z:arm.turn(Z)),alpha*(reach-.88)/.12,Double.POSITIVE_INFINITY);
        }
        double[] sizes=r.scales;double len=end.distanceTo(start)*16;
        if(Math.abs(len-length(sizes))>.01)sizes=part.shape(len,sizes[0],i<3);
        strand(b,out,part,start,end,x,sizes,reach,alpha,sizes==r.scales?r.disc:disc(sizes),pulse);
    }
    private static Vec3 orthogonal(Vec3 y,Vec3 ref){
        Vec3 x=ref.subtract(y.scale(ref.dot(y)));
        return x.lengthSqr()<1e-7?y.cross(Math.abs(y.x)<.9?X:Z).normalize():x.normalize();
    }
    private static Vec3 shorten(Vec3 a,Vec3 target){
        Vec3 hit=clip(a,target);if(hit.distanceToSqr(target)<.000001)return target;
        double len=hit.distanceTo(a);
        return len<.10?a:hit.lerp(a,Math.min(.36,.94/len));
    }
    private static void surface(Visuals.Batch b,VertexConsumer out,LivingEntity v,Frame f,boolean main,int side,double reach,double alpha,Pulse pulse){
        var box=v.getBoundingBox();var type=v.getType();double w=box.getXsize(),h=box.getYsize(),d=box.getZsize();
        Vec3 center=f.origin.add(box.getCenter().subtract(v.position()));
        Vec3 x=X,z=Z;
        if(type==EntityType.COW||type==EntityType.SHEEP||type==EntityType.HORSE||type==EntityType.PIG||type==EntityType.WOLF||type==EntityType.GOAT||type==EntityType.DONKEY){
            x=f.z;z=f.x.scale(-1);center=center.add(0,h*.08,0);w*=1.21;d*=.60;h*=.40;
        }else if(type==EntityType.SPIDER||type==EntityType.CAVE_SPIDER){
            x=f.x;z=f.z;center=center.subtract(z.scale(d*.12));w*=.36;d*=.38;h*=.49;
        }else if(type==EntityType.SILVERFISH||type==EntityType.ENDERMITE){
            x=f.z;z=f.x.scale(-1);w*=.60;h*=.61;d*=.46;
        }else if(type==EntityType.PHANTOM||type==EntityType.BAT||type==EntityType.BEE||type==EntityType.PARROT){
            x=f.x;z=f.z;w*=.52;d*=.57;h*=.62;
        }else{
            // World-aligned fallback deliberately excludes projecting limbs and decorations.
            w*=.70;d*=.52;h*=.52;
        }
        double s=Math.min(1.56,16*Math.min(w/10,Math.min(h/5,d/4.5)));
        if(s<.01)return;
        double a=Math.min(.314*w,3.6*s/16),dy=(h/w<.60?-.07:-.18)*h;
        Frame body=new Frame(center,x,z);
        for(int j=0;j<(main?3:1);j++){
            int i=main?j:side<0?3:4;Slope spec=slopes[i];
            Vec3 normal=i==2?z.scale(-1):z;
            Vec3 contact=center.add(normal.scale(d/2)).add(x.scale(i==2?0:(i==0||i==3?a:-a))).add(0,i==2?.02*h:dy,0);
            Vec3 rise=body.dir(spec.direction).scale(spec.height*Math.min(1,.74+.22*s)/16);
            Vec3 axis=rise.normalize(),u=axis.cross(normal).normalize();
            Vec3 across=u.scale(Math.cos(spec.roll)).subtract(u.cross(axis).scale(Math.sin(spec.roll)));
            Vec3 first=touch(contact,normal,across,axis,s);
            if(!visible(b,first,first.add(rise),2.2))continue;
            Part part=pulse.detail.parts[j];
            Vec3 end=part.ceiling(first,first.add(rise),pulse.tick);if(first.distanceToSqr(end)<.004)continue;
            Vec3 start=first.subtract(axis.scale(1.59*s/16));
            double[] sizes=part.shape(end.distanceTo(start)*16,s,main);
            if(Math.abs(sizes[0]-s)>1e-6){
                first=touch(contact,normal,across,axis,sizes[0]);start=first.subtract(axis.scale(1.59*sizes[0]/16));
                end=start.add(axis.scale(length(sizes)/16));
            }
            strand(b,out,part,start,end,across,sizes,reach,alpha,disc(sizes),pulse);
        }
    }
    private static Vec3 touch(Vec3 p,Vec3 n,Vec3 x,Vec3 y,double scale){
        Vec3 z=x.cross(y);float[] m=mesh[10];double best=Double.POSITIVE_INFINITY;int at=0;
        double dx=x.dot(n),dy=y.dot(n),dz=z.dot(n);
        for(int i=0;i<m.length;i+=5){double dot=m[i]*dx+m[i+1]*dy+m[i+2]*dz;if(dot<best){best=dot;at=i;}}
        return p.add(n.scale(.001*scale)).subtract(x.scale(m[at]*scale)).subtract(y.scale(m[at+1]*scale)).subtract(z.scale(m[at+2]*scale));
    }
    private static double disc(double[] sizes){return Math.max(1.12,.695*sizes[sizes.length-1]);}
    private static double length(double[] sizes){double sum=.605*(sizes[0]+sizes[sizes.length-1]);for(double s:sizes)sum+=1.97*s;return sum;}
    private static double blend(int i){return i<=4?0:i>=12?1:.5-.5*Math.cos(Math.PI*(i-4)/8);}
    private static double[] fit(double len,double s,boolean main){
        double top=Math.min(main?2.52:2.02,3.45*s),best=Double.POSITIVE_INFINITY,weight=0,chosen=0;int count=12;
        for(int n=2;n<=178;n+=2){
            weight+=1.97*(blend(n-2)+blend(n-1));if(n<12)continue;
            double factor=weight+.605*blend(n-1),diff=Math.abs(s*(1.97*n+1.21)+factor*(top-s)-len);
            if(diff>best)break;best=diff;chosen=factor;count=n;
        }
        double delta=(len-s*(1.97*count+1.21))/chosen;
        if(delta<0){count=Math.max(2,2*(int)Math.round((len/s-1.21)/3.94));s=len/(1.97*count+1.21);delta=0;}
        double[] sizes=new double[count];for(int i=0;i<count;i++)sizes[i]=s+blend(i)*delta;return sizes;
    }
    private static void strand(Visuals.Batch b,VertexConsumer out,Part part,Vec3 start,Vec3 end,Vec3 x,double[] sizes,double reach,double alpha,double radius,Pulse pulse){
        Vec3 y=end.subtract(start).normalize(),z=x.cross(y);double len=end.distanceTo(start),offset=1.59*sizes[0];
        radius=Math.min(radius,len*.78);
        if(!visible(b,start,end,Math.max(.6,radius)))return;
        int tier=pulse.tier;
        // An anchor can be much farther away than its grip. Keep the close links in full detail.
        int discTier=tier==0&&Amber.lod.get()&&Amber.adaptive.get()&&fullLimit<Amber.detail.get()
                &&end.distanceToSqr(b.eye)>Math.pow(Amber.distance.get()+2,2)?1:tier;
        double[] offsets=part.offsets(sizes);
        double phase=pulse.age%40,flight=Math.min(15,Math.max(5,len*1.34));
        double arrival=pulse.age>148?160-pulse.age:20-phase;
        double disk=Math.max(0,1-Math.abs(arrival-flight)/4);
        double launch=Math.max(0,1-pulse.age/5);
        double strain=pulse.broken?Math.max(0,1-pulse.elapsed/4):Math.max(0,1-Math.abs(157-pulse.age)/4);
        double near=end.distanceToSqr(b.eye)<4?.24:1;
        double energy=alpha*near*(.28+.56*Math.max(launch,disk));
        if(visible(b,end,end,radius)){
        drawLit(b,out,discTier==0?1:ChainMeshes.DISC+discTier-1,end,x.scale(radius),y.scale(-radius),z.scale(-radius),alpha*near,Double.POSITIVE_INFINITY,.21+.58*disk+.35*launch);
        Amber.spot(b,end.subtract(y.scale(.08)),radius*.98,energy);
        for(int k=0;k<3&&(tier<2||!Amber.adaptive.get());k++){
            double a=pulse.age*.13+k*Math.PI*2/3;
            Vec3 q=end.add(x.scale(radius*.44*Math.cos(a))).add(z.scale(radius*.44*Math.sin(a))).subtract(y.scale(.06));
            Amber.spot(b,q,.36*radius,energy*.75);
        }
        }
        double contact=Math.max(0,1-Math.abs(arrival)/3.5);
        if(reach>.95)Amber.spot(b,start,.72,alpha*(.14+.58*Math.max(contact,Math.max(0,1-pulse.age/4))));
        if(pulse.broken){
            Vec3 tear=start.lerp(end,.23);
            for(int k=0;k<6;k++){
                Vec3 axis=x.scale((k%2==0?1:-1)*(.6+.1*k)).add(y.scale(.22*(k-2.5))).normalize();
                Amber.bar(b,tear.add(axis.scale(pulse.elapsed*.105)),axis,.32,.11,alpha*.88);
            }
        }
        for(int i=0;i<sizes.length;i++){
            double s=sizes[i];offset=offsets[i];
            double left=len*reach-offset/16;if(left<=-1.59*s/16)break;
            Vec3 at=end.subtract(y.scale(left));if(at.distanceToSqr(b.eye)<.12)continue;
            Vec3 u=(i&1)==0?x:z;
            double along=Math.min(1,offset/(16*len));
            double crest=Math.max(0,1-Math.abs(arrival-flight*along)/2.7);
            if(reach<1)crest=Math.max(crest,Math.max(0,1-offset/19));
            if(strain>0)crest=Math.max(crest,strain*Math.max(0,1-Math.abs(along-.23)*8));
            double power=.14+.70*crest;
            if(crest>.25)Amber.spot(b,at,.35*s,.29*alpha*crest);
            drawLit(b,out,tier==0?10:ChainMeshes.LINK+tier-1,at,u.scale(s),y.scale(s),u.cross(y).scale(s),alpha,left/s,power);
        }
    }
}
