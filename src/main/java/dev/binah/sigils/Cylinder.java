package dev.binah.sigils;

import net.minecraft.world.phys.Vec3;

/** Sweep the reference point against the intersection of a disk and a vertical slab. */
record Cylinder(Vec3 center,double radius,double half){
    private static final double EPS=1e-6,SKIN=.002;
    boolean contains(Vec3 point){Vec3 v=point.subtract(center);return v.horizontalDistanceSqr()<=radius*radius && Math.abs(v.y)<=half;}
    record Hit(Vec3 point,Vec3 normal,Vec3 allowed,double fraction){}
    Hit sweep(Vec3 from,Vec3 step){return sweep(from,step,contains(from));}
    Hit sweep(Vec3 from,Vec3 step,boolean inside){
        if(step.lengthSqr()<1e-14)return null;
        Vec3 a=from.subtract(center);double q=step.horizontalDistanceSqr(),b=a.x*step.x+a.z*step.z,c=a.horizontalDistanceSqr()-radius*radius;
        double near=Double.NEGATIVE_INFINITY,far=Double.POSITIVE_INFINITY;
        if(q<1e-15){if(c>0)return null;}
        else{
            double disc=b*b-q*c;if(disc<0)return null;
            double root=Math.sqrt(disc);near=(-b-root)/q;far=(-b+root)/q;
        }
        double low=Double.NEGATIVE_INFINITY,high=Double.POSITIVE_INFINITY;
        if(Math.abs(step.y)<1e-12){if(Math.abs(a.y)>half)return null;}
        else{double t0=(-half-a.y)/step.y,t1=(half-a.y)/step.y;low=Math.min(t0,t1);high=Math.max(t0,t1);}
        double enter=Math.max(near,low),leave=Math.min(far,high);
        double t=inside?leave:enter;
        if(!Double.isFinite(t)||t>1+EPS||(!inside&&(leave-enter<1e-9||leave<=0)))return null;
        if(t< -EPS && (t*step.length()<-.00051 || contains(from)==inside))return null;
        t=Math.max(0,Math.min(1,t));Vec3 point=from.add(step.scale(t)),at=point.subtract(center);
        boolean cap=inside?high<far:low>near;
        Vec3 n=cap?new Vec3(0,Math.copySign(1,at.y),0):at.multiply(1,0,1).normalize();
        Vec3 remain=step.scale(1-t);
        Vec3 slide=at.add(remain.subtract(n.scale(remain.dot(n)))).add(n.scale(inside?-SKIN:SKIN));
        if(inside){
            double r=Math.sqrt(slide.horizontalDistanceSqr()),k=r>radius-SKIN?(radius-SKIN)/r:1;
            slide=new Vec3(slide.x*k,Math.max(-half+SKIN,Math.min(half-SKIN,slide.y)),slide.z*k);
        }
        return new Hit(point,n,slide.subtract(a),t);
    }
}
