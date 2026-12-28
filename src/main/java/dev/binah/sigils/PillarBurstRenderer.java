package dev.binah.sigils;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** One world-space mesh batch for all pillar impacts in a frame. Times are in client ticks. */
final class PillarBurstRenderer {
    static final int SHOVE_TICKS = 14, SEAL_TICKS = 8, BURST_TICKS = 16;
    private static final int SURGE_TICKS = 12, SPLASH_TICKS = 10;

    // FX 19 is also used by the small pursuit splash, which keeps its own timing.
    static int extraTicks(double radius) {
        return radius >= Balance.burstRadius.get() ? SURGE_TICKS : SPLASH_TICKS;
    }

    // Preserve the original attack motion. Only stretch the keyframes after
    // the rim reaches full range or the wall seal opens.
    private static double fadeTime(double age, int open, int original, int duration) {
        if (age <= open || original == duration) return age;
        return open + (age - open) * (original - open) / (duration - open);
    }

    private static final ResourceLocation ATLAS = new ResourceLocation("binah_sigils", "textures/fx/pillar_burst.png");
    private static final int SEAL=24, FLAKE=25, GLOW=26, RAY=27, CHIP=28, SOLID=29, BAND=30, EDGE=31;
    private static final int INK_BAND=32, INK_EDGE=33;
    private static final int WHITE=0xffffff, GOLD=0xffbf47, IVORY=0xffe6a2, COPPER=0xae732e, INK=0x0b090e;
    private static final double PART=Math.PI/4;
    private static double halfArc(){return Math.toRadians(Balance.shoveAngle.get()*.5);}
    private static final double SHARD_CORE=.86, WAKE_CORE=.90, JOINT_CORE=.87;
    private static final double SEAL_CORE=.74;
    private static final int MID_GOLD=0xffd568, HIGHLIGHT=0xfff8d4;
    private static final int[] SEAL_RUNES={2,4,7,5,1,0,3,6};
    private static final double[] HEIGHTS={.15,.54,.66,.78};
    private static final double[] LIGHTS={1,.54,.8,.97,.5,.91};
    private static final Vec3 UP=new Vec3(0,1,0);
    private static final MultiBufferSource.BufferSource MESH=MultiBufferSource.immediate(new BufferBuilder(65536));
    private final Matrix4f pose;
    private final Vec3 eye, right, up, pixelStep;
    private final VertexConsumer vertices;
    private double x,y,z, nearX,nearZ, levelView;
    private boolean highlightGold;

    PillarBurstRenderer(Matrix4f pose, Vec3 eye, Vec3 right, Vec3 up) {
        this.pose=pose; this.eye=eye; this.right=right; this.up=up;
        double focal=.5*Minecraft.getInstance().getWindow().getHeight()*Math.abs(RenderSystem.getProjectionMatrix().m11());
        pixelStep=right.cross(up).scale(1/Math.max(1,focal));
        vertices=MESH.getBuffer(RenderType.entityTranslucentEmissive(ATLAS,false));
    }

    void finish() { MESH.endBatch(); }

    // Shove uses the same atlas and vertex batch as the flight-ending rings.
    // The endpoints come from Combat.shove, including the caster's C07 roll.
    static double front(double range,double t) {
        return range-(range-Math.min(.88,range))*Math.pow(1-clamp(t/4),2.28);
    }

    static int runeCount(double range) {
        return Math.min(7,Math.max(4,(int)Math.round(range*.47)));
    }

    void shove(Vec3 at,Vec3 end,double age) {
        if (age<0 || age>=SHOVE_TICKS) return;
        double t=fadeTime(age,4,10,SHOVE_TICKS);
        Vec3 axis=end.subtract(at);
        double range=axis.horizontalDistance();
        if (range<.001 || !Double.isFinite(range)) return;
        x=at.x-eye.x; y=at.y-eye.y; z=at.z-eye.z;
        double yaw=Math.atan2(axis.z,axis.x), r=front(range,t);
        double alpha=(1-smooth((t-4.92)/4.16))*(.5+.5*smooth(t/.74));
        double rise=.55+.45*smooth(t/2), tear=smooth((t-4.2)/4.7);
        double floor=-.44-.16*tear;
        // Render radial streaks first, with the original light and flat gold.
        if (alpha>.01) rays(yaw,r,t,alpha);
        highlightGold=true;
        if (alpha>.01) {
            double travel=smooth(t/4.5);
            for (int side=-1;side<=1;side+=2) {
                for (int j=0;j<3;j++) {
                    double a=yaw+side*(j+1)*(halfArc()/4), d=r*(.91-.018*j);
                    ribbon(a-.455*(halfArc()/4),a+.455*(halfArc()/4),6,d,-.53,d-.06,-.556,INK_EDGE,
                            .85*alpha,.5+side*(travel-.5));
                }
                ribbon(yaw,yaw+side*halfArc(),32,r,floor,r,floor-.028,INK_EDGE,alpha,travel);
            }
            int count=runeCount(range);
            for (int i=0;i<8;i++) {
                int wing=Math.abs(2*i-7)/2;
                double center=yaw+(i-3.5)*(halfArc()/4);
                Vec3 span=new Vec3(-Math.sin(center),0,Math.cos(center));
                Amber.plane(pose,new Vec3(x+r*Math.cos(center),y+floor,z+r*Math.sin(center)),span,UP,1,r*(halfArc()/4)*1.3,.32,.38*alpha);
                double split=smooth((t-4.10-.28*(wing+.5))/3.7);
                double h=HEIGHTS[wing]*rise*(1-.63*split);
                double low=floor+(.08+.062*(wing+.5))*split;
                double half=(halfArc()/4)*(.474-.26*split);
                double a=center-half,b=center+half,outer=r-.14*split,inner=outer-.46*h;
                double power=alpha*(1-.86*split);
                double sweep=clamp((t-.28*(wing+.5)-.36)/2.94);
                double glint=.5+(i<4?-1:1)*(sweep-.5)*.90;
                ribbon(a,b,count,outer,low+h,inner,low,wing==0?INK_EDGE:INK_BAND,.98*power,glint);
                ribbon(a,b,count,outer,low+h,outer-.084,low+h,INK_EDGE,power,glint);
                for(int edge=0;edge<2;edge++){
                    double k=edge==0?a:b, delta=Math.min(.008,.010/outer);
                    strip(k-delta,k+delta,1,outer,low+h,inner,low,SOLID,MID_GOLD,power,false);
                }
                if (wing!=0) {
                    double size=Math.min(.79*h,2*half*inner/count*.96);
                    for (int j=0;j<count;j++){
                        int id=i*count+j+2;
                        double angle=a+(j+.5)*2*half/count;
                        double lift=.42*split*noise(id);
                        // Match each sloped chord, then bias toward its visible side.
                        double c=Math.cos(angle),s=Math.sin(angle);
                        double mid=(outer-.23*h)*Math.cos(half/count);
                        double face=(x*c+z*s+mid-.46*(y+low+h*.5))>0?-1:1;
                        double radius=mid+.034*face+.46*lift;
                        sprite(id%24,c*radius,low+.5*h+lift,s*radius,
                                new Vec3(s*face,0,-c*face),new Vec3(.46*c,1,.46*s),
                                size,size,.54*split*(noise(id)-.5),WHITE,power*LIGHTS[id%6]);
                    }
                }
            }
            // Keep the central seam low and clear of the crosshair.
            for (int j=-4;j<=4;j++) if(j!=0) {
                double k=yaw+j*(halfArc()/4), h=(.18+.053*Math.abs(j))*rise;
                double c=Math.cos(k),s=Math.sin(k);
                diamond(new Vec3(c*(r-.08),floor+h*.85,s*(r-.08)),
                        new Vec3(-s,0,c).scale(.34*h),UP.scale(h),JOINT_CORE,alpha*(1-tear));
            }
        }
        for (int i=0;i<65;i++){
            double f=(t-.7-4.46*noise(i+137))/(2.84+2.18*noise(i+7));
            if(f<=0||f>=1)continue;
            double ang=yaw+(2*noise(i+44)-1)*halfArc()*.992, v=Math.sin(Math.PI*f);
            double d=Math.min(range,r*(.66+.3*noise(i+87))+.85*f);
            double h=-.47+.39*noise(i)+v*(.13+.82*noise(i+61))-.51*f*f;
            shoveShard(Math.cos(ang)*d,h,Math.sin(ang)*d,.066,
                    .09+.16*noise(i),noise(i+82)*Math.PI+f*1.8,clamp(v*1.37)*clamp((10-t)/2));
        }
        highlightGold=false;
    }

    private void shoveShard(double cx,double cy,double cz,double width,double height,double spin,double opacity) {
        if (opacity<.01) return;
        double c=Math.cos(spin),s=Math.sin(spin);
        Vec3 center=new Vec3(cx,cy,cz);
        Vec3 wing=right.scale(c*width*.46).add(up.scale(s*width*.46));
        Vec3 tip=up.scale(c*height*.49).subtract(right.scale(s*height*.49));
        diamond(center,wing,tip,SHARD_CORE,opacity);
    }

    private void diamond(Vec3 center,Vec3 wing,Vec3 tip,double core,double opacity) {
        if(opacity<.01) return;
        outlinedKite(center,wing,center.add(tip),center.subtract(tip),core,opacity,false);
    }

    // Join the four facets directly to the ink core, with no transparent layer
    // over it. Split across the wings so a curved wake keeps its offset tail.
    private void outlinedKite(Vec3 center,Vec3 wing,Vec3 tip,Vec3 tail,double core,double opacity,boolean fadeTail) {
        int a=(int)(opacity*255), end=fadeTail?0:a;
        Vec3 inner=wing.scale(core);
        Vec3 il=center.add(inner),ir=center.subtract(inner),it=center.lerp(tip,core),ib=center.lerp(tail,core);
        facet(il,it,ir,ib,INK,a,a,a,end);

        // Soften only subpixel edges. A hard line thinner than a pixel breaks
        // into isolated dots as the camera moves. Keep the black core intact.
        double pixel=Math.abs(pixelStep.dot(center.add(x,y,z)))/wing.length();
        double feather=Math.min(.32,Math.max(0,pixel-(1-core)));
        double coverage=(1-core)/(1-core+feather);
        int rim=(int)(a*(.65+.35*clamp(2*coverage))), outer=(int)(a*clamp(2*coverage-1));
        Vec3 spread=wing.scale(1+feather);
        Vec3 l=center.add(spread),r=center.subtract(spread);
        if (!fadeTail) {
            Vec3 top=center.lerp(tip,1+feather), bottom=center.lerp(tail,1+feather);
            highlightFacet(bottom,ib,l,il,GOLD,MID_GOLD,outer,rim);
            highlightFacet(bottom,ib,r,ir,GOLD,MID_GOLD,outer,rim);
            highlightFacet(l,il,top,it,MID_GOLD,HIGHLIGHT,outer,rim);
            highlightFacet(r,ir,top,it,MID_GOLD,HIGHLIGHT,outer,rim);
            return;
        }
        // Widen only across long streaks, never along their travel direction.
        Vec3 offset=wing.scale(feather);
        facet(l,tip.add(offset),it,il,GOLD,outer,outer,rim,rim);
        facet(tip.subtract(offset),r,ir,it,GOLD,outer,outer,rim,rim);
        facet(r,tail.subtract(offset),ib,ir,GOLD,outer,0,0,rim);
        facet(tail.add(offset),l,il,ib,GOLD,0,outer,rim,0);
    }

    private void facet(Vec3 p,Vec3 q,Vec3 r,Vec3 s,int color,int a,int b,int c,int d) {
        float u=left(SOLID)+DU*.5f,v=top(SOLID)+DV*.5f;
        vertex(p.x,p.y,p.z,u,v,color,a);
        vertex(q.x,q.y,q.z,u,v,color,b);
        vertex(r.x,r.y,r.z,u,v,color,c);
        vertex(s.x,s.y,s.z,u,v,color,d);
    }

    private void rays(double yaw,double r,double t,double opacity) {
        double fade=opacity*(1-smooth((t-2.52)/3.30))*smooth((r-1.35)/2.15);
        if (fade<.01) return;
        for (int side=-1;side<=1;side+=2){
            for (int j=0;j<=9;j++){
                double angle=yaw+side*halfArc()*(j==9?.995:.133+.0945*j+noise(35+j)*.047);
                double c=Math.cos(angle),s=Math.sin(angle);
                double tip=j==9?r:r*(.62+.35*noise(76+j));
                double tail=Math.max(1.10,tip*(j==9?.14:.12+.58*noise(j+551)));
                if (tip-tail<.13)continue;
                double h0=j==9?-.11:-.47+.43*noise(j+12),h1=j==9?-.46:-.60+.36*noise(j+22);
                double mid=.66*tip+.34*tail, height=.66*h1+.34*h0;
                double width=j==9?.062:.02+.05*noise(j+4);
                double a=fade*(j==9?1:.45+.52*noise(j+71));
                double bias=Math.min(.42,.092*(tip-tail))*side;
                outlinedKite(new Vec3(c*mid,height,s*mid),new Vec3(-s*width,0,c*width),
                        new Vec3(c*tip,h1,s*tip),new Vec3(c*tail-s*bias,h0,s*tail+c*bias),
                        WAKE_CORE,a,true);
            }
        }
    }

    // The ink wash and octagon lie on the hit face. Each point is a separate
    // solid black diamond just in front of it, with a gold perimeter.
    void seal(Vec3 target,Vec3 contact,double lift,double age) {
        if (age<0 || age>=SEAL_TICKS) return;
        double t=fadeTime(age,2,6,SEAL_TICKS);
        Vec3 n=target.subtract(contact).multiply(1,0,1).normalize();
        if (n.lengthSqr()<.9) return;
        Vec3 tangent=new Vec3(n.z,0,-n.x);
        Vec3 origin=contact.add(n.scale(.045)).subtract(eye);
        x=origin.x; y=origin.y+lift; z=origin.z;
        double r=.52+.56*grow(t/2), opacity=1-smooth((t-2.25)/3.75);
        double outer=.977*r, inner=.747*r, rim=.023*r;
        double mid=(outer+inner)*.5*Math.cos(PART*.5);
        Vec3 offset=n.scale(.012);
        double pointRadius=r*(1.055+.12*smooth((t-2)/4));
        highlightGold=true;
        for(int j=0;j<8;j++){
            double a=(j+.5)*PART;
            double c=Math.cos(a),s=Math.sin(a);
            Amber.plane(pose,new Vec3(x,y,z).add(tangent.scale(c*pointRadius)).add(UP.scale(s*pointRadius)),right,up,0,.53,.53,.36*opacity);
            sideOfSeal(tangent,a,inner,0,INK,.42*opacity);
            sideOfSeal(tangent,a,outer,outer-rim,MID_GOLD,opacity);
            sideOfSeal(tangent,a,outer-rim,inner+rim,INK,opacity);
            sideOfSeal(tangent,a,inner+rim,inner,GOLD,opacity);
            // One solid gold rune at the midpoint of each chord. Its top faces
            // outwards and a small offset keeps the strokes clear of the band.
            double angle=a+PART*.5, dx=Math.cos(angle), dy=Math.sin(angle);
            Vec3 radial=tangent.scale(dx).add(0,dy,0);
            Vec3 at=radial.scale(mid).add(offset);
            sprite(SEAL_RUNES[j],at.x,at.y,at.z,tangent.scale(dy).add(0,-dx,0),radial,
                    .207*r,.194*r,0,WHITE,opacity);
            Vec3 axis=tangent.scale(c).add(0,s,0);
            Vec3 across=tangent.scale(s).add(0,-c,0);
            sealPoint(axis.scale(pointRadius).add(offset),axis,across,r,opacity);
        }
        double f=t/6;
        for(int j=0;j<19;j++){
            double a=j*Math.PI*2/19+.12, dist=.44+f*(.7+1.3*noise(j+11));
            double dx=dist*Math.cos(a),dy=dist*Math.sin(a)-f*f*.40,depth=.07+.35*f*noise(j+30);
            shoveShard(tangent.x*dx+n.x*depth,dy,tangent.z*dx+n.z*depth,
                    .065,.12+.18*noise(j),a+f*1.8,opacity);
        }
        highlightGold=false;
    }

    private void sealPoint(Vec3 center,Vec3 axis,Vec3 across,double r,double opacity) {
        Vec3 tip=center.add(axis.scale(.365*r)), root=center.subtract(axis.scale(.365*r));
        Vec3 wing=across.scale(.122*r);
        Vec3 it=center.lerp(tip,SEAL_CORE),ib=center.lerp(root,SEAL_CORE);
        Vec3 il=center.add(wing.scale(SEAL_CORE)),ir=center.subtract(wing.scale(SEAL_CORE));
        int alpha=(int)(255*opacity);
        facet(il,it,ir,ib,INK,alpha,alpha,alpha,alpha);
        // The highlight stays entirely inside the gold rim. No extra sprites
        // extend beyond the diamond or brighten its ink core.
        for(int side=-1;side<=1;side+=2) {
            Vec3 p=center.add(wing.scale(side)), q=side>0?il:ir;
            highlightFacet(root,ib,p,q,GOLD,MID_GOLD,alpha,alpha);
            highlightFacet(p,q,tip,it,MID_GOLD,HIGHLIGHT,alpha,alpha);
        }
    }

    private void highlightFacet(Vec3 from,Vec3 fromInner,Vec3 to,Vec3 toInner,int low,int high,int outer,int inner) {
        float u=left(SOLID)+DU*.5f,v=top(SOLID)+DV*.5f;
        vertex(from.x,from.y,from.z,u,v,low,outer);
        vertex(to.x,to.y,to.z,u,v,high,outer);
        vertex(toInner.x,toInner.y,toInner.z,u,v,high,inner);
        vertex(fromInner.x,fromInner.y,fromInner.z,u,v,low,inner);
    }

    private void sideOfSeal(Vec3 tangent,double angle,double outer,double inner,int color,double alpha) {
        double x0=Math.cos(angle),y0=Math.sin(angle),x1=Math.cos(angle+PART),y1=Math.sin(angle+PART);
        float u=left(SOLID)+DU*.5f,v=top(SOLID)+DV*.5f;
        int a=(int)(alpha*255);
        vertex(tangent.x*x0*outer,y0*outer,tangent.z*x0*outer,u,v,color,a);
        vertex(tangent.x*x0*inner,y0*inner,tangent.z*x0*inner,u,v,color,a);
        vertex(tangent.x*x1*inner,y1*inner,tangent.z*x1*inner,u,v,color,a);
        vertex(tangent.x*x1*outer,y1*outer,tangent.z*x1*outer,u,v,color,a);
    }

    private static double clamp(double x) { return Math.max(0,Math.min(1,x)); }
    private static double smooth(double t) { t=clamp(t); return t*t*(3-2*t); }
    private static double grow(double t) { t=1-clamp(t); return 1-t*t*t; }
    private static double noise(int i) {
        // A repeatable phase for each fragment, independent of frame rate and camera rotation.
        int n=(i+1)*0x9e3779b9;
        n=(n^(n>>>16))*0x85ebca6b;
        return ((n^(n>>>13)) & 0xffff)/65536.0;
    }

    static double reveal(double t) { return smooth((t-6.9)/3.1); }

    void draw(Vec3 at, double radius, boolean extra, double lift, double age, Vec3 anchor, double fieldRadius) {
        int duration=extra ? extraTicks(radius) : BURST_TICKS;
        if (age<0 || age>=duration || radius<=0 || !Double.isFinite(radius)) return;
        double t=fadeTime(age,4,extra ? 10 : 12,duration);
        x=at.x-eye.x; y=at.y-eye.y; z=at.z-eye.z;
        double dist=Math.max(.001,Math.sqrt(x*x+z*z));
        nearX=-x/dist; nearZ=-z/dist;
        levelView=1-smooth((Math.abs(y)/dist-.08)/.54);
        double scale=Math.min(1,radius/7);
        if (t<3.1) flash(t,scale*(extra?.75:1));
        if (!extra && t<8.76) inscriptions(t,radius,lift);
        fragments(t,radius,extra,scale);
        // Only a real gloom event can keep the outer rim alive. Reach the impact radius
        // first, then move to the actual projected floor and the rolled field radius.
        double r=radius*(.02+.98*grow(t/4));
        // The field draws the complementary opacity in real client ticks.
        double settle=anchor==null?0:smooth((age-4)/3.25);
        double alpha=anchor==null?1-smooth((t-4.88)/3.8):1-reveal(age);
        if (alpha<.01) return;
        if (anchor!=null) {
            x+=(anchor.x-at.x)*settle; y+=(anchor.y-at.y)*settle; z+=(anchor.z-at.z)*settle;
            r+=(fieldRadius-r)*settle;
        }
        Vec3 hub=new Vec3(x,y,z);
        double strength=alpha*(extra?.16:.32)*(1-.62*settle)*Math.min(1,hub.lengthSqr()/14);
        for(int i=0;i<48;i++){
            double a=i*Math.PI/24,c=Math.cos(a),s=Math.sin(a);
            Vec3 pt=hub.add(r*c,.06,r*s),span=new Vec3(-s,0,c);
            Amber.plane(pose,pt,span,UP,1,r*.244,.40,strength*visibility(c,s));
        }
        shock(t,r,extra,scale,anchor!=null,settle,alpha);
    }

    // Evaluate this at each end of a strip to avoid a sudden change between octants.
    private double visibility(double c, double s) {
        return 1-.61*levelView*smooth((c*nearX+s*nearZ-.27)/.59);
    }

    private void shock(double t,double r,boolean extra,double scale,boolean linked,double settle,double alpha) {
        double split=linked?0:smooth((t-4.78)/3.6);
        double width=Math.min(r*.22, Math.min(.76, Math.max(.24,r*(extra?.047:.038))));
        double edge=Math.max(.033,r*.0035);
        width+=(edge-width)*settle;
        double h=.032*(1-settle), a=alpha*(extra?.86:1);
        double fine=Math.max(.034*scale,Math.min(.14,r*.0048));
        for (int i=0;i<8;i++) {
            double start=i*PART+.245*split, end=(i+1)*PART-.245*split;
            // A horizontal blade, plus a fine vertical lip so an edge-on ring stays visible.
            strip(start,end,12,r,h,r-width,h,EDGE,WHITE,a*(extra?.93:.74)*(1-settle),!extra);
            // Retain a solid gold outline while the dark inlay thins into the gloom perimeter.
            if (settle>0) strip(start,end,8,r,h,r-edge,h,SOLID,GOLD,alpha*settle,false);
            strip(start,end,12,r,h+fine,r,h-.012,SOLID,GOLD,a*(1-settle*.34),!extra);
            if (extra && t<6.3) {
                strip(start+.052,end-.052,8,r*.905,h+.035,r*.905-fine,h+.035,
                        SOLID,IVORY,.77*a*(1-smooth((t-4.2)/2.1)),false);
            }
            if (settle<.96) {
                double c=Math.cos(start), s=Math.sin(start);
                sprite(SOLID,c*r,h+.12*scale,s*r,right,up,.031*scale,(.37+.23*(i%2))*scale,0,IVORY,
                        a*(1-settle)*visibility(c,s));
            }
        }
    }

    private void inscriptions(double t,double radius,double lift) {
        double grow=grow(t/4.3), r=radius*(.08+.795*grow);
        double fade=smooth((t-.64)/1.38)*(1-smooth((t-4.96)/3.8));
        if (fade<.01) return;
        double turn=-.29+.46*clamp(t/7.2);
        for (int i=0;i<8;i++) {
            double split=smooth((t-4.22-noise(i+18)*1.7)/3.18);
            double start=turn+i*PART+.018+.20*split, end=turn+(i+1)*PART-.018-.19*split;
            double ring=r+split*radius*.065, h=.78*grow*(1-.62*split);
            double center=(lift-.49)*grow+split*(.15+.52*noise(i));
            double bottom=center-.48*h, top=center+.52*h;
            double a=fade*(1-.85*split);
            // One face per inscription, aligned at its chord midpoint. Translucent
            // sorting then cannot put half of the face in front of its own glyph.
            strip(start,end,6,ring,top,ring,bottom,BAND,WHITE,.97*a,true);
            strip(start,end,6,ring,top,ring-.13,top,SOLID,COPPER,.87*a,true);
            strip(start+.04,end-.04,10,ring-.045,bottom-.088,ring-.045,bottom-.116,SOLID,GOLD,.55*a,true);
            for (int edge=0;edge<2;edge++) {
                double angle=edge==0?start:end;
                strip(angle-.0036,angle+.0036,1,ring,top,ring,bottom,SOLID,GOLD,a,true);
            }
            glyph(SEAL,start-.018,ring,center,h*.61,h*1.7,0,a);
            double middle=ring*Math.cos((end-start)/12);
            for (int j=0;j<6;j++) {
                int index=6*i+j;
                double angle=start+(j+.5)*(end-start)/6;
                double cut=smooth((t-4.32-noise(240+index)*1.6)/3.4);
                double opacity=fade*(j%3==1?.62:1)*(1-cut*cut);
                glyph(index%24,angle,middle+.49*cut,center+cut*(.63+.65*noise(j+i)),h*.87,h*.87,
                        cut*(noise(i*27+j)-.5)*2,opacity);
            }
        }
    }

    // Each rune lies tangent to its segment. Offset towards the visible face by a few
    // hundredths so the curved band cannot intersect it when viewed from inside.
    private void glyph(int id,double angle,double r,double height,double w,double h,double twist,double alpha) {
        double c=Math.cos(angle), s=Math.sin(angle);
        double side=x*c+z*s+r>0?-1:1;
        double radius=r+side*.036;
        sprite(id,c*radius,height,s*radius,new Vec3(s*side,0,-c*side),UP,
                w,h,twist,WHITE,alpha*visibility(c,s));
    }

    private void flash(double t,double scale) {
        double hit=1-smooth(t/3.1);
        double diameter=scale*(2.5+7.4*smooth(t/3.6));
        Vec3 p=new Vec3(x,y,z);
        Amber.plane(pose,p,right,up,0,diameter*1.17,diameter*1.17,.52*hit*scale*Math.min(1,p.lengthSqr()/20));
        sprite(GLOW,0,0,0,right,up,diameter,diameter,0,WHITE,.66*hit);
        for (int i=0;i<8;i++) {
            double a=i*PART+.15, length=scale*(.75+2.73*(1-hit))*(i%2==0?1:.53);
            double dx=.54*length*Math.cos(a), dy=.54*length*Math.sin(a);
            sprite(RAY,right.x*dx+up.x*dy,right.y*dx+up.y*dy,right.z*dx+up.z*dy,
                    right,up,length*.92,.13*scale,a,WHITE,hit);
        }
    }

    private void fragments(double t,double radius,boolean extra,double scale) {
        if (t<2 || (extra && t>=9.6)) return;
        int count=extra?17:54;
        for (int i=0;i<count;i++) {
            double rand=noise(i+36);
            double v=(t*(extra?1.24:1)-2.5-2.78*rand)/(4.1+2.4*noise(i+151));
            if (v<=0 || v>=1) continue;
            double angle=8*PART*(i+noise(3*i)*.8)/count+.16+.16*v;
            double r=radius*(.79+.11*rand+.11*v);
            double h=scale*(.08+v*(1.8+2.65*noise(i+49))-2.25*v*v)*(extra?.62:1);
            double len=scale*(.08+.30*noise(i+12))*(1-v*.62);
            Amber.plane(pose,new Vec3(x+r*Math.cos(angle),y+h,z+r*Math.sin(angle)),right,up,0,len*2,len*2,.41*Math.sin(v*Math.PI));
            sprite(i%3==0?FLAKE:CHIP,r*Math.cos(angle),h,r*Math.sin(angle),right,up,
                    .49*len,1.71*len,angle*2.3+v*3.1,WHITE,Math.pow(Math.sin(v*Math.PI),.69));
        }
    }

    // Slide the reflection along both rims in texture space. Its footprint
    // always ends at the blade edge, leaving the center and glyphs untouched.
    private void ribbon(double from,double to,int steps,double r0,double y0,double r1,double y1,
                        int tile,double opacity,double glint) {
        if (opacity<.01) return;
        double c=Math.cos(from),s=Math.sin(from);
        int a=(int)(255*opacity);
        float u=left(tile)+DU*(float)(.5-.48*glint),v=top(tile);
        for(int k=1;k<=steps;k++) {
            double f=(double)k/steps,angle=from+(to-from)*f;
            double nc=Math.cos(angle),ns=Math.sin(angle);
            float nu=left(tile)+DU*(float)(.5+.48*(f-glint));
            vertex(c*r0,y0,s*r0,u,v,WHITE,a);
            vertex(c*r1,y1,s*r1,u,v+DV,WHITE,a);
            vertex(nc*r1,y1,ns*r1,nu,v+DV,WHITE,a);
            vertex(nc*r0,y0,ns*r0,nu,v,WHITE,a);
            c=nc; s=ns; u=nu;
        }
    }

    /** Sweep a two-point section in the horizontal plane. UVs stay inside a single tile. */
    private void strip(double from,double to,int steps,double r0,double y0,double r1,double y1,
                       int tile,int color,double opacity,boolean soften) {
        if (opacity<.01) return;
        double c=Math.cos(from),s=Math.sin(from);
        int a=(int)(255*opacity*(soften?visibility(c,s):1));
        float u=left(tile)+.06f, v=top(tile);
        for (int k=1;k<=steps;k++) {
            double angle=from+(to-from)*k/steps;
            double nc=Math.cos(angle), ns=Math.sin(angle);
            int next=(int)(255*opacity*(soften?visibility(nc,ns):1));
            vertex(c*r0,y0,s*r0,u,v,color,a);
            vertex(c*r1,y1,s*r1,u,v+DV,color,a);
            vertex(nc*r1,y1,ns*r1,u,v+DV,color,next);
            vertex(nc*r0,y0,ns*r0,u,v,color,next);
            c=nc; s=ns; a=next;
        }
    }

    private void sprite(int tile,double cx,double cy,double cz,Vec3 axis,Vec3 vertical,
                        double w,double h,double spin,int color,double opacity) {
        if (opacity<.01) return;
        double c=Math.cos(spin), s=Math.sin(spin);
        double ax=(axis.x*c+vertical.x*s)*w*.5, ay=(axis.y*c+vertical.y*s)*w*.5, az=(axis.z*c+vertical.z*s)*w*.5;
        double bx=(vertical.x*c-axis.x*s)*h*.5, by=(vertical.y*c-axis.y*s)*h*.5, bz=(vertical.z*c-axis.z*s)*h*.5;
        int a=(int)(255*opacity);
        float u=left(tile),v=top(tile);
        vertex(cx-ax-bx,cy-ay-by,cz-az-bz,u,v+DV,color,a);
        vertex(cx+ax-bx,cy+ay-by,cz+az-bz,u+DU,v+DV,color,a);
        vertex(cx+ax+bx,cy+ay+by,cz+az+bz,u+DU,v,color,a);
        vertex(cx-ax+bx,cy-ay+by,cz-az+bz,u,v,color,a);
    }

    private static final float DU=63f/512, DV=63f/512;
    private static float left(int tile) { return ((tile%8)*64+.5f)/512; }
    private static float top(int tile) { return ((tile/8)*64+.5f)/512; }

    private void vertex(double dx,double dy,double dz,float u,float v,int color,int a) {
        vertices.vertex(pose,(float)(x+dx),(float)(y+dy),(float)(z+dz))
                .color(color>>16,(color>>8)&255,color&255,a).uv(u,v)
                // Even the emissive entity shader applies directional lighting.
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(0,highlightGold?1:0,highlightGold?0:1).endVertex();
    }
}
