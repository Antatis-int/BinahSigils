package dev.binah.sigils;

import com.mojang.blaze3d.vertex.*;
import java.util.Arrays;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Camera-space quads, far to near. Reuse primitive storage instead of one sorting object per face. */
final class ChainBatch extends RenderType {
    private ChainBatch(){super("binah_chain",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,false,false,()->{},()->{});}
    static final RenderType PASS=create("binah_chain",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,262144,false,false,
        CompositeState.builder().setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
        .setTextureState(new TextureStateShard(Sigils.id("textures/fx/bond_mesh.png"),false,false))
        .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE)
        .setOverlayState(OVERLAY).createCompositeState(false));
    private static float[] points=new float[0];
    private static int[] order=new int[0],tmp=new int[0],keys=new int[0],alpha=new int[0];
    private static final int[] bins=new int[256];
    private static final Vector3f transformed=new Vector3f();
    private static int size;
    static void clear(){points=new float[0];order=tmp=keys=alpha=new int[0];size=0;}
    static void begin(){size=0;}
    static void prepare(int faces,VertexConsumer out){
        // Bound retained memory on exceptionally dense modded servers.
        if(size+faces>131072)flush(out);
        if(size+faces<=keys.length)return;
        int n=Math.min(131072,Math.max(size+faces,Math.max(4096,keys.length*2)));
        points=Arrays.copyOf(points,n*20);keys=Arrays.copyOf(keys,n);alpha=Arrays.copyOf(alpha,n);
        order=new int[n];tmp=new int[n];
    }
    static void put(Matrix4f pose,int corner,float x,float y,float z,float u,float v,int opacity){
        if((pose.properties()&Matrix4f.PROPERTY_AFFINE)!=0)pose.transformPosition(x,y,z,transformed);
        else pose.transformProject(x,y,z,transformed);
        int start=size*20,i=start+5*corner;
        points[i]=transformed.x;points[i+1]=transformed.y;points[i+2]=transformed.z;points[i+3]=u;points[i+4]=v;
        if(corner==3){
            float dx=points[start]+points[start+10],dy=points[start+1]+points[start+11],dz=points[start+2]+points[start+12];
            keys[size]=~Float.floatToRawIntBits(dx*dx+dy*dy+dz*dz);alpha[size++]=opacity;
        }
    }
    static void flush(VertexConsumer out){
        if(size==0)return;
        for(int i=0;i<size;i++)order[i]=i;
        for(int shift=0;shift<32;shift+=8){
            Arrays.fill(bins,0);
            for(int i=0;i<size;i++)bins[(keys[i]>>>shift)&255]++;
            int sum=0;
            for(int i=0;i<256;i++){int n=bins[i];bins[i]=sum;sum+=n;}
            for(int i=0;i<size;i++){int q=order[i];tmp[bins[(keys[q]>>>shift)&255]++]=q;}
            int[] swap=tmp;tmp=order;order=swap;
        }
        for(int i=0;i<size;i++){
            int q=order[i],end=q*20+20;float a=alpha[q]/255f;
            for(int k=end-20;k<end;k+=5)out.vertex(points[k],points[k+1],points[k+2],1,1,1,a,
                points[k+3],points[k+4],OverlayTexture.NO_OVERLAY,LightTexture.FULL_BRIGHT,0,1,0);
        }
        size=0;
    }
}
