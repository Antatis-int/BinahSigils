package dev.binah.sigils;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.common.ForgeConfigSpec;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.io.IOException;

/** All effects share a small set of additive, depth-tested, color-only passes. */
final class Amber extends RenderType {
    private Amber(){super("amber",DefaultVertexFormat.POSITION_COLOR_TEX,VertexFormat.Mode.QUADS,256,false,false,()->{},()->{});}
    private static final ForgeConfigSpec.Builder CFG=new ForgeConfigSpec.Builder();
    private static final ForgeConfigSpec.BooleanValue enabled=CFG.comment("Warm gold effect layer").define("enableGlow",true);
    private static final ForgeConfigSpec.DoubleValue gain=CFG.defineInRange("glowIntensity",1d,0d,2d);
    static final ForgeConfigSpec.BooleanValue lights=CFG.comment("Update nearby block lighting on this client only. Disable for slower computers or incompatible renderers.").define("dynamicLighting",true);
    static final ForgeConfigSpec.BooleanValue adaptive=CFG.define("adaptiveEffects",true),lod=CFG.define("chainLOD",true),
        culling=CFG.define("effectCulling",true),cache=CFG.define("cacheChainGeometry",true);
    static final ForgeConfigSpec.IntValue distance=CFG.defineInRange("fullDetailChainDistance",8,1,64),
        detail=CFG.defineInRange("maxDetailedChains",8,1,128),budget=CFG.defineInRange("maxGlowVertices",120000,0,1000000);
    static final ForgeConfigSpec SPEC=CFG.build();
    private static ShaderInstance shader;
    static void reload(RegisterShadersEvent e){
        com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(SkyChains::reload);
        try{e.registerShader(new ShaderInstance(e.getResourceProvider(),Sigils.id("amber"),DefaultVertexFormat.POSITION_COLOR_TEX),s->shader=s);}
        catch(IOException err){shader=null;com.mojang.logging.LogUtils.getLogger().warn("Binah glow unavailable",err);}
    }
    static final int HALO=0,SLASH=1,PARTS=2,TIPS=3,BONDS=4,CHAIN=5,RIM=6;
    private static final String[] maps={"halo","sigils","sigil_parts","fairy_tips_4x4","bonds","bond_mesh","confinement"};
    private static final MultiBufferSource.BufferSource[] batches=new MultiBufferSource.BufferSource[maps.length];
    private static final VertexConsumer[] active=new VertexConsumer[maps.length];
    private static final RenderType[] passes=new RenderType[maps.length];
    private static final Vector3f tmp=new Vector3f();
    private static int count,meshCount;
    static boolean reserveMesh(int vertices,boolean accent){
        if(adaptive.get()&&meshCount+vertices>budget.get()*(accent?.91:.54))return false;
        return reserve(vertices);
    }
    static boolean reserve(int vertices){
        if(meshCount+vertices+4*count>budget.get())return false;
        meshCount+=vertices;return true;
    }
    static double intensity(){return shader!=null&&SPEC.isLoaded()&&enabled.get()?gain.get():0;}
    static VertexConsumer buffer(int i){
        if(active[i]!=null)return active[i];
        if(passes[i]==null){
            passes[i]=create("binah_amber_"+maps[i],DefaultVertexFormat.POSITION_COLOR_TEX,VertexFormat.Mode.QUADS,16384,false,false,
                CompositeState.builder().setShaderState(new ShaderStateShard(()->shader))
                .setTextureState(new TextureStateShard(Sigils.id("textures/fx/light/"+maps[i]+".png"),true,false))
                .setDepthTestState(LEQUAL_DEPTH_TEST).setCullState(NO_CULL).setTransparencyState(LIGHTNING_TRANSPARENCY)
                .setWriteMaskState(COLOR_WRITE).createCompositeState(false));
            batches[i]=MultiBufferSource.immediate(new BufferBuilder(16384));
        }
        return active[i]=batches[i].getBuffer(passes[i]);
    }
    static void finish(){
        count=meshCount=0;
        for(int i=0;i<active.length;i++)if(active[i]!=null){active[i]=null;batches[i].endBatch();}
    }
    static int alpha(double level){return (int)(255*Math.min(.92,level*intensity()));}
    static void vertex(VertexConsumer o,Matrix4f m,double x,double y,double z,float u,float v,int a){
        if((m.properties()&Matrix4f.PROPERTY_AFFINE)!=0)m.transformPosition((float)x,(float)y,(float)z,tmp);
        else m.transformProject((float)x,(float)y,(float)z,tmp);
        o.vertex(tmp.x,tmp.y,tmp.z).color(255,255,255,a).uv(u,v).endVertex();
    }
    static void quad(int id,Matrix4f m,Vec3 p,Vec3 x,Vec3 y,float u,float v,float w,float h,double power){
        if(power<.004||count>=5200||!SPEC.isLoaded()||meshCount+4*(count+1)>budget.get())return;
        int a=alpha(power*(count<900?1:Math.max(.24,900d/count)));if(a<1)return;
        count++;var o=buffer(id);
        vertex(o,m,p.x-x.x-y.x,p.y-x.y-y.y,p.z-x.z-y.z,u,v+h,a);
        vertex(o,m,p.x+x.x-y.x,p.y+x.y-y.y,p.z+x.z-y.z,u+w,v+h,a);
        vertex(o,m,p.x+x.x+y.x,p.y+x.y+y.y,p.z+x.z+y.z,u+w,v,a);
        vertex(o,m,p.x-x.x+y.x,p.y-x.y+y.y,p.z-x.z+y.z,u,v,a);
    }
    static void plane(Matrix4f m,Vec3 p,Vec3 x,Vec3 y,int tile,double w,double h,double a){
        if(a<=0||w<=0||h<=0)return;
        quad(HALO,m,p,x.scale(.5*w),y.scale(.5*h),(tile%3+.004f)/3,(tile/3+.004f)/2,.992f/3,.496f,a);
    }
    static void spot(Visuals.Batch b,Vec3 p,double size,double amount){
        Vec3 q=p.subtract(b.eye);double d=q.lengthSqr();
        plane(b.pose,q,b.right,b.up,0,size,size,amount*Math.min(1,d/2));
    }
    static void bar(Visuals.Batch b,Vec3 p,Vec3 axis,double len,double w,double a){
        Vec3 q=p.subtract(b.eye),side=axis.cross(q).normalize();
        plane(b.pose,q,axis,side,1,len,w,a*Math.min(1,q.lengthSqr()/2));
    }
}
