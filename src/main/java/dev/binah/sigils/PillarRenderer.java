package dev.binah.sigils;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The supplied pillar.flight clip, shared by full pillars and the scaled pursuit effect. */
final class PillarRenderer extends EntityRenderer<PillarEntity> {
    private static final ResourceLocation MODEL = Sigils.id("models/entity/pillar.bin");
    private static final ResourceLocation SKIN = Sigils.id("textures/entity/pillar.png");
    private static final ResourceLocation RUNES = Sigils.id("textures/entity/pillar_glow.png");
    private static final ResourceLocation WAVES = Sigils.id("textures/entity/wave_shatter.png");
    private static final int FRAMES = 36, TICKS = 12, QUAD = 4 * 5;
    private static final double LENGTH = 4.5, REACH = 1.04;
    private static final Map<PillarEntity, Launch> LAUNCHES = new WeakHashMap<>();
    private static Flight flight;

    private record Launch(Vec3 hand, Vec3 forward, double room) {
        Vec3 at(double distance) { return hand.add(forward.scale(distance)); }
    }

    private static Launch pose(Player p, Vec3 hand, Vec3 axis) {
        Vec3 end = hand.add(axis.scale(REACH+LENGTH));
        var hit = p.level().clip(new ClipContext(hand,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p));
        double room = hit.getType() == HitResult.Type.MISS ? Double.POSITIVE_INFINITY
                : Math.max(0, hand.distanceTo(hit.getLocation()) - .03);
        return new Launch(hand,axis,room);
    }

    static void clear() { LAUNCHES.clear(); }

    static void launch(PillarEntity shot, Player user) {
        Vec3 axis=shot.getDeltaMovement().normalize();
        Vec3 hand=shot.position().subtract(axis.scale(PillarEntity.MUZZLE));
        LAUNCHES.put(shot,pose(user,hand,axis));
    }

    static void charge(PoseStack ps, MultiBufferSource buffers, Player p, Vec3 eye, Vec3 axis,
                       float partial, float scale, float age) {
        Vec3 hand = p.getPosition(partial).add(0,Math.min(1.23,p.getEyeHeight()-.10),0);
        Launch form=pose(p,hand,axis);
        scale=(float)Math.min(scale,(form.room-REACH)/LENGTH);
        if (scale>.005f) forming(ps,buffers,form.at(REACH).subtract(eye),axis,scale,age);
    }

    // Let the server's front collision disk catch up to the fully formed column.
    // The whole transition stays on the same centerline as the real projectile.
    private static double travel(PillarEntity shot, Launch launch, float partial) {
        return shot.getPosition(partial).subtract(launch.hand).dot(launch.forward);
    }

    static double rearClearance(PillarEntity shot,float partial) {
        Launch launch=LAUNCHES.get(shot);
        if (launch==null) return Double.NaN;
        double tip=travel(shot,launch,partial);
        return Math.max(tip-LENGTH, REACH + Math.max(0,tip-PillarEntity.MUZZLE)*.20);
    }

    private record Flight(float[] body, float[] runes, Bone[] bones) {}

    private record Bone(float[] poses, float[] vertices) {
        void transform(Matrix4f matrix, int frame, float partial) {
            // Each interval has independent endpoints. Never interpolate across a reset.
            int i = frame * 8;
            float z = Mth.lerp(partial, poses[i], poses[i+4]);
            float angle = Mth.lerp(partial, poses[i+1], poses[i+5]);
            float radial = Mth.lerp(partial, poses[i+2], poses[i+6]);
            float axial = Mth.lerp(partial, poses[i+3], poses[i+7]);
            matrix.translate(0, 0, z).rotateZ(angle).scale(radial, radial, axial);
        }
    }

    PillarRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        shadowRadius = 0;
        // One load per resource reload. Geometry and pose data are immutable during playback.
        try (var in = new DataInputStream(new BufferedInputStream(ctx.getResourceManager().open(MODEL)))) {
            if (in.readInt() != 0x42504D32 || in.readInt() != FRAMES) throw new IOException("Invalid BPM2 header");
            float[] body = read(in, 120 * QUAD), runes = read(in, 8 * QUAD);
            Bone[] bones = new Bone[6];
            for (int i = 0; i < bones.length; i++) {
                int faces = i % 2 == 0 ? 662 : 184; // Wave_1, Shards_1, Wave_2, ...
                bones[i] = new Bone(read(in, FRAMES * 8), read(in, faces * QUAD));
            }
            if (in.read() != -1) throw new IOException("Trailing geometry");
            flight = new Flight(body, runes, bones);
        } catch (IOException ex) {
            throw new UncheckedIOException("Cannot read " + MODEL, ex);
        }
    }

    private static float[] read(DataInputStream in, int size) throws IOException {
        float[] values = new float[size];
        for (int i = 0; i < size; i++) {
            values[i] = in.readFloat();
            if (!Float.isFinite(values[i])) throw new IOException("Invalid mesh or animation data at " + i);
        }
        return values;
    }

    @Override public ResourceLocation getTextureLocation(PillarEntity shot) { return SKIN; }

    @Override public boolean shouldRender(PillarEntity shot, Frustum frustum, double x, double y, double z) {
        // Include the last flying shards (6.352 blocks aft, 1.608 radial) only for visual culling.
        if (shot.distanceToSqr(x, y, z) > 144 * 144) return false;
        Vec3 tail = shot.getDeltaMovement().normalize().scale(-6.4);
        AABB swept = new AABB(shot.position(), new Vec3(shot.xOld, shot.yOld, shot.zOld));
        if (shot.tickCount < 8 && LAUNCHES.containsKey(shot)) swept=swept.expandTowards(tail.scale(-.7));
        return shot.noCulling || frustum.isVisible(swept.expandTowards(tail).inflate(1.65));
    }

    private static final Vec3 X=new Vec3(1,0,0),Y=new Vec3(0,1,0),Z=new Vec3(0,0,1);
    private static double approach(PillarEntity shot){
        if(Amber.intensity()==0)return 0;
        Vec3 p=shot.position();var hit=shot.level().clip(new ClipContext(p,p.add(shot.getDeltaMovement().normalize().scale(4)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,shot));
        return Math.max(hit.getType()==HitResult.Type.BLOCK?1-p.distanceTo(hit.getLocation())/4:0,Math.min(1,Math.max(0,(shot.tickCount-96)/4.)));
    }
    private static void inlay(Matrix4f m,double time,double power){
        if(Amber.intensity()==0)return;
        Amber.plane(m,new Vec3(0,0,.004),X,Y,2,1.15,1.15,power);
        Amber.plane(m,new Vec3(0,0,.006),X,Y,5,1.19,1.19,.52*power);
        for(int j=0;j<8;j++){
            double a=(j+.5)*Math.PI/4;Vec3 n=new Vec3(Math.cos(a),Math.sin(a),0),t=Z.cross(n);
            double u=(time/6+j%2*.15)%1;
            Vec3 q=n.scale(.505);
            Amber.plane(m,q.add(0,0,-2.25),Z,t,1,4.48,.115,.32*power);
            Amber.plane(m,q.add(0,0,-4.42+4.35*u),Z,t,4,1.24,.107,power*.94);
            Amber.plane(m,q.add(0,0,-4.42+4.35*u),Z,n,4,1.19,.16,power*.42);
        }
    }
    @Override public void render(PillarEntity shot, float yaw, float partial, PoseStack ps, MultiBufferSource buffers, int light) {
        Launch launch=LAUNCHES.get(shot);
        if (launch!=null) {
            double tip=travel(shot,launch,partial);
            double rear=rearClearance(shot,partial);
            var camera=Minecraft.getInstance().gameRenderer.getMainCamera();
            if (tip >= rear+LENGTH-.0001) {
                if (shot.tickCount > 5) LAUNCHES.remove(shot);
            }
            else if (camera.getEntity()!=shot.getOwner() || camera.isDetached()) {
                float scale=(float)Math.min(1,(launch.room-rear)/LENGTH);
                if (scale>.005f) {
                    Vec3 modelTip=launch.at(rear+LENGTH*scale);
                    Vec3 offset=modelTip.subtract(shot.getPosition(partial));
                    ps.pushPose();
                    try {
                        ps.translate(offset.x,offset.y,offset.z);
                        draw(ps,buffers,launch.forward,scale,shot.tickCount % TICKS + partial,true,approach(shot));
                    } finally { ps.popPose(); }
                }
                return;
            }
        }
        draw(ps, buffers, shot.getDeltaMovement(), 1, shot.tickCount % TICKS + partial,true,approach(shot));
    }

    static void draw(PoseStack ps, MultiBufferSource buffers, Vec3 v, float scale, float ageTicks) {
        draw(ps, buffers, v, scale, ageTicks, true,0);
    }

    /** Render the growing column from its rear cap. No world entity, hitbox or flight trails. */
    static void forming(PoseStack ps, MultiBufferSource buffers, Vec3 rear, Vec3 forward, float scale,
                        float ageTicks) {
        Vec3 tip = rear.add(forward.scale(LENGTH * scale));
        ps.pushPose();
        try {
            ps.translate(tip.x, tip.y, tip.z);
            draw(ps, buffers, forward, scale, ageTicks, false,0);
        } finally {
            ps.popPose();
        }
    }

    private static void draw(PoseStack ps, MultiBufferSource buffers, Vec3 v, float scale, float ageTicks,
                             boolean flying,double near) {
        Flight model = flight;
        if (model == null || v.lengthSqr() < 1.0e-10) return;
        // Minecraft advances 20 ticks per second. Bones are continuous and the sheets step at 60 Hz.
        float time = (ageTicks % TICKS) * (FRAMES / TICKS);
        int frame = (int)time % FRAMES;
        float partial = time - (int)time;
        ps.pushPose();
        try {
            ps.scale(scale, scale, scale);
            ps.mulPose(Axis.YP.rotation((float)Math.atan2(v.x, v.z)));
            ps.mulPose(Axis.XP.rotation((float)Math.atan2(-v.y, v.horizontalDistance())));
            Matrix4f base = ps.last().pose();
            Vector3f point = new Vector3f();
            emit(buffers.getBuffer(RenderType.entityCutout(SKIN)), base, model.body, 0, 0, point);
            // The translucent beam shader preserves the full alpha range with backface culling,
            // depth testing and no depth writes. Rune faces sit just above the painted octagon.
            float u = (frame % 3) / 3f;
            emit(buffers.getBuffer(RenderType.beaconBeam(RUNES, true)), base, model.runes,
                    u, ((frame % 12) / 3) / 4f, point);
            inlay(base,ageTicks,flying?.66+.31*near:.24+.49*scale);
            if (!flying) return;
            VertexConsumer waves = buffers.getBuffer(RenderType.beaconBeam(WAVES, true));
            float row = (frame / 3) / 12f;
            Matrix4f local = new Matrix4f();
            int k=0;
            for (Bone bone : model.bones) {
                bone.transform(local.set(base), frame, partial);
                emit(waves, local, bone.vertices, u, row, point);
                if((k&1)==0){
                    double r=k==0?.607:k==2?.728:.85;
                    double fade=Math.min(1,Math.max(0,(bone.poses[frame*8]+4.66)/.9));
                    fade*=Math.min(1,.12+.22*(local.m30()*local.m30()+local.m31()*local.m31()+local.m32()*local.m32()));
                    Amber.plane(local,Vec3.ZERO,X,Y,3,2*r/.78,2*r/.78,fade*(.34+.17*near));
                    Amber.plane(local,Vec3.ZERO,X,Y,5,2*(r+.055)/.78,2*(r+.055)/.78,.39*fade);
                }
                k++;
            }
        } finally {
            ps.popPose();
        }
    }

    private static void emit(VertexConsumer out, Matrix4f pose, float[] data, float u, float v, Vector3f p) {
        // Shading is painted into the source. Use the same neutral light on all eight sides.
        for (int j = 0; j < data.length; j += 5) {
            pose.transformPosition(data[j], data[j+1], data[j+2], p);
            out.vertex(p.x, p.y, p.z, 1f, 1f, 1f, 1f, data[j+3] + u, data[j+4] + v,
                    OverlayTexture.NO_OVERLAY, LightTexture.FULL_BRIGHT, 0, 1, 0);
        }
    }
}
