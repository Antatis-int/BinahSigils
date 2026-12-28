package dev.binah.sigils;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

/** Camera-relative, full-bright quads with a separate font batch for large stack counts. */
public final class Visuals {
    private static final ResourceLocation ATLAS = new ResourceLocation("binah_sigils", "textures/fx/sigils.png");
    private static final ResourceLocation PARTS = Sigils.id("textures/fx/sigil_parts.png");
    private static final ResourceLocation BONDS=Sigils.id("textures/fx/bonds.png");
    private static final ResourceLocation TIPS = Sigils.id("textures/fx/fairy_tips_4x4.png");
    private static final int FAIRY_RING=0, FAIRY_DIAMOND=1, PILLAR_RING=4, PILLAR_INNER=5, PILLAR_CORE=6;
    // The last atlas row contains the cut, status marker, impact and trail silhouettes.
    static final int FAIRY_CUT=8, FAIRY_MARK=9, IMPACT=10, FAIRY_TRAIL=11;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final int MAX_BURSTS = 256, MAX_MARKS = 256;
    private static final int INDIVIDUAL_MARKS = 6;
    private static final ArrayDeque<Burst> bursts = new ArrayDeque<>();
    private static final Map<Integer, Burst> cracks = new LinkedHashMap<>(), charges = new LinkedHashMap<>(), fields = new LinkedHashMap<>();
    private static final Vec3 EAST = new Vec3(1,0,0), SOUTH = new Vec3(0,0,1);
    private static final double[][] HUD_ARCH={{-1.4,.25},{1.4,.25},{-1.15,1.05},{1.15,1.05},{-.65,1.65},{.65,1.65},{0,1.9}};
    private static final Map<Integer, Mark> marks = new LinkedHashMap<>();
    private static MultiBufferSource.BufferSource buffers, labelBuffers, miniBuffers;
    // Keep the three co-planar layers in painter's order, independently of
    // the legacy combat atlas and the transparent quad distance sorter.
    // Two different textures occupy the middle plane. Give each its own
    // buffer so another player's item cannot trigger an early flush.
    private static final MultiBufferSource.BufferSource[] layers = new MultiBufferSource.BufferSource[8];
    private static ClientLevel world;
    private static long clock;
    private static final double HAND_DISTANCE_SCALE = .875;
    private static final double FLOAT_AMPLITUDE = .0055, SPRINT_BONUS = .25;
    private static final int FLOAT_PERIOD = 80, SPRINT_BLEND = 8;
    private static double previousSprint, sprint;

    private record Burst(int kind, Vec3 start, Vec3 end, long born, int duration, float scale,
                         SlashPattern.Blade[] blades, Burst source, double lift) {
        Burst(int kind, Vec3 start, Vec3 end, long born, int duration, float scale) {
            this(kind, start, end, born, duration, scale, null, null, 0);
        }
    }
    private record Mark(LivingEntity target, int count, long next, int period, String label) {
        Mark(LivingEntity target, int count, long next, int period) {
            this(target, count, next, period, count > INDIVIDUAL_MARKS ? Integer.toString(count) : null);
        }
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(Visuals::tick);
        MinecraftForge.EVENT_BUS.addListener(Visuals::render);
    }

    private static void resetIfChanged(ClientLevel level) {
        if (world == level) return;
        bursts.clear();
        cracks.clear();
        charges.clear();
        fields.clear();
        marks.clear();
        HandSigil.clear();
        PillarRenderer.clear();PillarLight.reset(level);
        world = level;
        clock = 0;
        previousSprint = sprint = 0;
    }

    private static void tickSprint(Player p) {
        previousSprint = sprint;
        boolean running = p != null && p.isSprinting();
        sprint = Math.min(1, Math.max(0, sprint + (running ? 1.0 : -1.0) / SPRINT_BLEND));
    }

    private static double handFloat(double time, float partial) {
        // The phase never follows steps or restarts when the player starts or stops sprinting.
        double t = previousSprint + (sprint - previousSprint) * partial;
        double amplitude = FLOAT_AMPLITUDE * (1 + SPRINT_BONUS * t*t*(3-2*t));
        return Math.sin(time * (2*Math.PI / FLOAT_PERIOD)) * amplitude;
    }

    private static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        resetIfChanged(mc.level);
        if (world == null || mc.isPaused()) return;
        clock++;PillarLight.update(mc);
        tickSprint(mc.player);
        HandSigil.tick(world, clock);
        bursts.removeIf(b -> clock > b.born + b.duration);
        fields.values().removeIf(b -> clock >= b.born+b.duration);
        cracks.values().removeIf(Visuals::ended);
        charges.values().removeIf(fx->clock-fx.born>fx.duration*2+5 || clock-fx.born>4 && (!(world.getEntity((int)fx.end.x) instanceof Player p)||!HandSigil.charging(p)));
        var it = marks.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            Mark m = entry.getValue();
            if (!m.target.isAlive() || m.target.isRemoved() || world.getEntity(entry.getKey()) != m.target) {
                it.remove();
            } else if (clock >= m.next) {
                if (m.count < 2) it.remove();
                else entry.setValue(new Mark(m.target, m.count / 2, clock + m.period, m.period));
            }
        }
    }

    private static boolean ended(Burst b) {
        if (clock >= b.born+b.duration) return true;
        Entity e=world.getEntity((int)b.end.x);
        return e==null ? clock>b.born+3 : !e.isAlive() || e.isRemoved();
    }
    private static void keep(Map<Integer,Burst> map,int id,Burst burst) {
        if (!map.containsKey(id) && map.size()>=MAX_MARKS) map.remove(map.keySet().iterator().next());
        map.put(id,burst);
    }

    // A field follows its own burst in the ordered packet stream. Use the original
    // double-precision coordinates, never the floor projection or a nearby explosion.
    private static Burst fieldSource(Vec3 at, double radius) {
        var it = bursts.descendingIterator();
        while (it.hasNext()) {
            Burst b = it.next();
            if (clock - b.born > 2) break;
            if ((b.kind != 3 && b.kind != 19) || !at.equals(b.start)) continue;
            // FX 19 also carries the 3-block pursuit splash, which cannot create a field.
            if (b.end.x < Balance.burstRadius.get() || radius < b.end.x*.8-1e-6 || radius > b.end.x*1.5+1e-6) continue;
            boolean claimed = false;
            for (Burst field : fields.values()) if (field.source == b) { claimed=true; break; }
            if (!claimed) return b;
        }
        return null;
    }

    /** Visual packet 6 carries the subject's id, stack count and ticks to next decay in end. */
    static void play(int type, Vec3 start, Vec3 end, float scale, SlashPattern.Style style) {
        Minecraft mc = Minecraft.getInstance();
        resetIfChanged(mc.level);
        if (world == null) return;
        if (type == Net.HAND) {
            if (world.getEntity((int)end.x) instanceof Player caster) {
                if ((int)end.y == Net.HAND_FIRE && world.getEntity((int)start.x) instanceof PillarEntity shot
                        && shot.getOwner() == caster) PillarRenderer.launch(shot,caster);
                // Only the local player knows their actual selected hotbar slot.
                if (caster == mc.player && caster.getInventory().selected != (int)end.z) return;
                HandSigil.trigger(caster, (int)end.y, clock + mc.getFrameTime(), caster == mc.player);
            }
            return;
        }
        if (type == 6) {
            int id = (int)end.x;
            Entity e = world.getEntity(id);
            if (end.y < 1 || !(e instanceof LivingEntity living)) {
                marks.remove(id);
                return;
            }
            if (marks.size() >= MAX_MARKS && !marks.containsKey(id)) marks.remove(marks.keySet().iterator().next());
            marks.put(id, new Mark(living, Math.min(Balance.maxLayers.get(), (int)end.y),
                    clock + Math.max(1, (int)end.z), Math.max(1,(int)scale)));
            return;
        }
        if (type == 12 || type == 18) {
            var map=type==12?cracks:charges;
            if (end.y>0) {
                keep(map,(int)end.x,new Burst(type,start,end,clock,(int)Math.min(80,end.y),scale));
                return;
            }
            map.remove((int)end.x);
            if (type==18 || end.y>=0) return;
        } else if (type == 21 || type == 22) {
            if (type==22) fields.remove((int)end.z);
            else if (mc.player!=null && world.hasChunkAt(BlockPos.containing(start))) {
                var floor=world.clip(new ClipContext(start,start.add(0,-end.x,0),
                        ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
                Vec3 anchor=floor.getType()==HitResult.Type.BLOCK?floor.getLocation().add(0,.045,0):start;
                keep(fields,(int)end.z,new Burst(type,anchor,end,clock,(int)Math.min(PillarEffects.gloomDuration(1),end.y),
                        scale,null,fieldSource(start,end.x),0));
            }
            return;
        }
        if (type < 0 || type > 20) return;
        int duration = switch (type) {
            case 2 -> PillarBurstRenderer.SHOVE_TICKS;
            case 3 -> PillarBurstRenderer.BURST_TICKS;
            case 5 -> scale == Net.SHOVE_WALL ? PillarBurstRenderer.SEAL_TICKS : 6;
            case 19 -> PillarBurstRenderer.extraTicks(end.x);
            case 0,1,13 -> 12; case 15 -> 10; case 4,10,14,16 -> 7;
            case 7,8,9 -> 4; case 20 -> 1; case 11,12,17 -> 8; default -> 6; };
        SlashPattern.Blade[] blades = null;
        if (type == 0 || type == 1) {
            blades = SlashPattern.build(style, type == 1, start.distanceTo(end), scale * Sigils.SLASH_RADIUS);
            if (blades.length == 0) return;
        }
        double lift=0;
        if (type==3 && mc.player!=null && world.hasChunkAt(BlockPos.containing(start))) {
            // A downward impact can sit only .03 blocks above the floor.
            var floor=world.clip(new ClipContext(start,start.add(0,-1,0),
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
            if (floor.getType()==HitResult.Type.BLOCK) lift=Math.max(0,.99-(start.y-floor.getLocation().y));
        } else if (type==5 && scale==Net.SHOVE_WALL && mc.player!=null && world.hasChunkAt(BlockPos.containing(end))) {
            // Sample just outside the wall, on the side that the mob struck.
            Vec3 face=end.add(start.subtract(end).normalize().scale(.05));
            var floor=world.clip(new ClipContext(face,face.add(0,-1.55,0),
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,mc.player));
            if (floor.getType()==HitResult.Type.BLOCK) lift=Math.max(0,1.55-(face.y-floor.getLocation().y));
        }
        if (bursts.size() >= MAX_BURSTS) bursts.removeFirst();
        if(type==3||type==19&&end.x>=Balance.burstRadius.get())PillarLight.burst(start,type==19);
        bursts.addLast(new Burst(type, start, end, clock, duration, scale, blades, null, lift));
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        resetIfChanged(mc.level);
        if (world == null || mc.player == null) return;
        Camera camera = event.getCamera();
        Vec3 eye = camera.getPosition();
        float partial = event.getPartialTick();
        double time = clock + partial;
        if (buffers == null) buffers = MultiBufferSource.immediate(new BufferBuilder(65536));
        Batch b = new Batch(event.getPoseStack().last().pose(), eye,
                new Vec3(camera.getLeftVector()).scale(-1), new Vec3(camera.getUpVector()));
        b.frustum=Amber.culling.get()?event.getFrustum():null;
        Batch hand = null;
        // Limit fog build-up when several columns burst at the same point. Each
        // field still displays its own pulse at the corresponding damage tick.
        for (Burst field:fields.values()) {
            if (field.start.distanceToSqr(eye)>=140*140) continue;
            int overlaps=1;
            for (Burst other:fields.values()) {
                if (other!=field && other.start.distanceToSqr(field.start)<.25 && Math.abs(other.end.x-field.end.x)<.1) overlaps++;
            }
            field(b,field,time-field.born,overlaps);
        }
        for (Burst crack:cracks.values()) {
            Entity e=world.getEntity((int)crack.end.x);
            if (e==null || e.isInvisibleTo(mc.player) || e==camera.getEntity() || e.distanceToSqr(eye)>80*80) continue;
            Vec3 center=e.getPosition(partial).add(0,e.getBbHeight()*.55,0);
            Vec3 at=center.add(eye.subtract(center).normalize().scale(e.getBbWidth()*.64+.06));
            double glow=.86+.13*Math.cos(time*.35), h=Math.min(2,e.getBbHeight()*.72);
            b.tile(FAIRY_CUT,at,b.right,b.up,h,.21,1.19,glow);
            b.tile(IMPACT,at.add(b.up.scale(.13)),b.right,b.up,h*.53,.13,2.26,glow);
            b.tile(FAIRY_MARK,at,b.right,b.up,.17,.32,.1,glow);
        }
        boolean minis=false;
        for (Burst arch:charges.values()) {
            Entity e=world.getEntity((int)arch.end.x);
            if (!(e instanceof Player p) || p.isInvisibleTo(mc.player) || p.distanceToSqr(eye)>80*80) continue;
            double age=(HandSigil.charging(p)?p.getTicksUsingItem()+partial:time-arch.born)*Sigils.CHARGE_TICKS/arch.duration;
            boolean local=e==camera.getEntity()&&!camera.isDetached();
            if (local && mc.options.hideGui) continue;
            if (local && hand==null) hand=Batch.firstPerson(mc);
            MonumentFormation formation=local?null:new MonumentFormation(p,partial,age);
            double halfHeight=local?.62*Math.tan(Math.toRadians(mc.options.fov().get()*.5)):0;
            for(int i=0;i<HUD_ARCH.length;i++){
                double pop=MonumentFormation.growth(age,i);
                if(pop<=0)break;
                if (local) {
                    // Keep the original stable screen positions, independent of terrain and head pitch.
                    Vec3 at=new Vec3(HUD_ARCH[i][0]*halfHeight*.59,
                            (HUD_ARCH[i][1]-.24*(1-pop))*halfHeight*.39,-.62);
                    double w=halfHeight*.235*pop;
                    hand.sigil(at,EAST,UP,w,age*.042+i,.72,true,0);
                } else {
                    var pose=formation.pose(i,pop);
                    if (pose==null) continue;
                    if (miniBuffers==null) miniBuffers=MultiBufferSource.immediate(new BufferBuilder(16384));
                    PillarRenderer.forming(event.getPoseStack(),miniBuffers,pose.rear().subtract(eye),pose.axis(),
                            pose.scale(),clock % 12 + partial);
                    minis=true;
                }
            }
        }
        for (Player p : world.players()) {
            if (!p.isAlive() || p.isSpectator() || p.isInvisibleTo(mc.player) || p.distanceToSqr(eye) > 64*64) continue;
            ItemStack held = p.getMainHandItem();
            boolean pillar = held.is(Sigils.PILLAR.get());
            boolean bond=Sigils.bond(held);
            if (!pillar && !bond && !held.is(Sigils.FAIRY.get())) continue;
            boolean localView = p == camera.getEntity() && !camera.isDetached();
            if (localView && (mc.options.hideGui || p.isScoping() || p.isSleeping())) continue;
            double opacity = localView ? 1 : HandSigil.opacity(p, time);
            if(bond && p.isUsingItem() && p.getUseItem().is(held.getItem()))opacity=Math.max(opacity,Math.min(1,(p.getTicksUsingItem()+partial)/4));
            double forming = !localView && pillar ? HandSigil.pillarScale(p,time) : 0;
            if (opacity <= .01 && forming <= .01) continue;
            if (localView && hand==null) hand=Batch.firstPerson(mc);
            Batch sigil=localView ? hand : b;
            Vec3 forward = p.getViewVector(partial);
            Vec3 right = localView ? EAST : Vec3.directionFromRotation(0, p.getViewYRot(partial)+90);
            Vec3 up = localView ? UP : right.cross(forward).normalize();
            double side = p.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
            if (forming > .01) {
                if (miniBuffers==null) miniBuffers=MultiBufferSource.immediate(new BufferBuilder(16384));
                PillarRenderer.charge(event.getPoseStack(),miniBuffers,p,eye,forward,partial,
                        (float)forming,clock % 12 + partial);
                minis=true;
                continue;
            }
            boolean charging = (bond||pillar) && p.isUsingItem() && p.getUsedItemHand() == InteractionHand.MAIN_HAND;
            double charge = (localView||bond) && charging ? Math.min(1, (p.getTicksUsingItem()+partial)/Math.max(1,BondRenderer.duration(p))) : 0;
            double swing = Math.sin(Math.PI * p.getAttackAnim(partial));
            Vec3 center;
            double size;
            if (localView) {
                // Pull the center along its camera ray, preserving the screen
                // anchor and float motion while leaving the sigil's size intact.
                center = new Vec3(side*(.215-.068*charge-.036*swing),
                        -.135 + .027*charge + .025*swing + handFloat(time,partial)*(1-charge)*(1-swing),
                        -.39-.035*swing).scale(HAND_DISTANCE_SCALE);
                size = .152+.059*charge+.052*swing;
            } else {
                double bob = Math.sin((time + p.getId()) * .137) * .008;
                center = inFrontOfHand(p,partial,forward,right,side,.96+.10*swing,.46,-.47+.06*swing+bob);
                size = (.58+.12*swing) * (.52+.48*opacity);
            }
            double spin = time*.026 + charge*charge*5.2;
            sigil.glow=charging?.25+.45*charge:.1+.7*swing;
            if(!pillar&&!bond){int tip=HandSigil.tipFrame(p,time);if(tip>0)sigil.glow=.1+.9*Math.max(0,1-tip/12.);}
            if(bond){
                HandSigil.bond(sigil,p,time,center,right,up,size,opacity,charge);
                continue;
            }
            sigil.sigil(center,right,up,size,spin,opacity,pillar,pillar ? 0 : HandSigil.tipFrame(p,time));
            if (charge > 0) {
                for (int i=0; i<8*charge; i++) {
                    double a = i*Math.PI/4 + spin;
                    Vec3 q = center.add(right.scale(Math.cos(a)*size*.524)).add(up.scale(Math.sin(a)*size*.524));
                    sigil.tile(6, q, right, up, size*.063, size*.105, a-Math.PI/2, .9);
                }
            }
        }
        b.glow=.1;
        PillarBurstRenderer rings = null;
        for (Burst fx : bursts) {
            if (fx.start.distanceToSqr(eye) >= 140*140) continue;
            if(b.frustum!=null&&(fx.kind==0||fx.kind==1||fx.kind==20||fx.kind==10||fx.kind==14)
                    &&!b.frustum.isVisible(new net.minecraft.world.phys.AABB(fx.start,fx.end).inflate(fx.kind==20?3:8)))continue;
            if (fx.kind==2 || (fx.kind==5 && fx.scale==Net.SHOVE_WALL)) {
                if (rings==null) rings=new PillarBurstRenderer(b.pose,eye,b.right,b.up);
                if (fx.kind==2) rings.shove(fx.start,fx.end,time-fx.born);
                else rings.seal(fx.start,fx.end,fx.lift,time-fx.born);
            } else if (fx.kind==3 || fx.kind==19) {
                if (rings==null) rings=new PillarBurstRenderer(b.pose,eye,b.right,b.up);
                Burst target=null;
                for (Burst field:fields.values()) if (field.source==fx) { target=field; break; }
                rings.draw(fx.start,fx.end.x,fx.kind==19,fx.lift,time-fx.born,
                        target==null?null:target.start,target==null?0:target.end.x);
            } else if (fx.kind==20) {
                Vec3 delta=fx.end.subtract(fx.start);
                if (delta.lengthSqr()<1e-8 || time-fx.born>1) continue;
                if (miniBuffers==null) miniBuffers=MultiBufferSource.immediate(new BufferBuilder(16384));
                var pose=event.getPoseStack();
                Vec3 tip=fx.start.lerp(fx.end,Math.max(0,time-fx.born)).subtract(eye);
                pose.pushPose();
                pose.translate(tip.x,tip.y,tip.z);
                // Each pursuit packet describes only one tick. Keep animation continuous between packets.
                PillarRenderer.draw(pose,miniBuffers,delta.normalize(),.34f,clock % 12 + partial);
                pose.popPose();
                minis=true;
            } else burst(b, fx, time-fx.born);
        }
        BondRenderer.render(b,partial);
        PrisonView.render(b,partial);
        if (minis) miniBuffers.endBatch();
        if (rings!=null) rings.finish();
        Matrix4f labelPose = null;
        for (Mark mark : marks.values()) {
            LivingEntity e = mark.target;
            if (!e.isAlive() || e.isInvisibleTo(mc.player) || e == camera.getEntity() || e.distanceToSqr(eye)>48*48) continue;
            Vec3 head = e.getPosition(partial).add(0, e.getBbHeight()+.29+.03*Math.sin(time*.16), 0);
            double distance = head.distanceTo(eye);
            if (mark.label != null) {
                // A dedicated buffer keeps glyph texture changes out of the main atlas batch.
                if (labelBuffers == null) labelBuffers = MultiBufferSource.immediate(new BufferBuilder(32768));
                if (labelPose == null) labelPose = new Matrix4f();
                float pixel = (float)Math.max(.020, Math.min(.086, distance*.0029));
                float width = mc.font.width(mark.label);
                Vec3 icon = head.subtract(b.right.scale((width+2)*pixel*.5));
                b.tile(FAIRY_MARK, icon, b.right, b.up, pixel*7, pixel*10, 0, .98);
                Vec3 pos = head.subtract(eye);
                labelPose.set(b.pose).translate((float)pos.x, (float)pos.y, (float)pos.z)
                        .rotate(camera.rotation()).scale(-pixel,-pixel,pixel);
                mc.font.drawInBatch(mark.label, (9-width)*.5f, -4, 0xFFFFD35D, true, labelPose,
                        labelBuffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
                continue;
            }
            double scale = Math.max(.1, Math.min(.23, distance*.007));
            for (int i=0; i<mark.count; ++i) {
                Vec3 at = head.add(b.right.scale((i-(mark.count-1)*.5)*scale*.76));
                b.tile(FAIRY_MARK, at, b.right, b.up, scale, scale*1.45, 0, .98);
            }
        }
        if (b.vertices != null || hand != null && hand.vertices != null) buffers.endBatch();
        for (var layer : layers) if (layer != null) layer.endBatch();
        if (labelPose != null) labelBuffers.endBatch();
        Amber.finish();
    }

    /** Keep the casting plane beyond the extended wrist, also when aiming straight up or down. */
    private static Vec3 inFrontOfHand(Player player,float partial,Vec3 forward,Vec3 right,double side,
                                      double reach,double lateral,double height) {
        Vec3 horizontal = UP.cross(right);
        double extra = Math.max(0,.46+.43*Math.abs(forward.y)-reach*forward.horizontalDistance());
        return player.getEyePosition(partial).add(0,height,0).add(right.scale(side*lateral))
                .add(forward.scale(reach)).add(horizontal.scale(extra));
    }

    private static void field(Batch b,Burst fx,double age,int overlaps) {
        double r=fx.end.x, t=(age%Balance.gloomInterval.get())/Balance.gloomInterval.get();
        double f=Math.min(1,Math.min(age/5,(fx.duration-age)/4));
        // Keep the damage/pulse clock, only cross-fade the artwork as the rim settles.
        if (fx.source!=null) f*=PillarBurstRenderer.reveal(age+(fx.born-fx.source.born));
        if (f<=.001) return;
        double density=f/overlaps;
        Vec3 p=fx.start;
        // A dark annulus with a gently moving inner edge and an exact gold perimeter.
        b.ring(p,r,.26*r,.42*density,false);
        b.ring(p,r,Math.max(.033,r*.0035),.98*f/Math.sqrt(overlaps),true);
        double pulse=r*(1-t);
        if (pulse>.06) b.ring(p.add(0,.016,0),pulse,Math.max(.058,r*.004),Math.sin(Math.PI*t)*.86*f,true);
        int accents=Math.min(48,Math.max(12,2*(int)Math.ceil(r/2)));
        for(int i=0;i<accents;i++){
            double a=2*i*Math.PI/accents+age*.008;
            Vec3 dir=EAST.scale(Math.cos(a)).add(SOUTH.scale(Math.sin(a)));
            Vec3 q=p.add(dir.scale(r*(.70+.17*Math.sin(age*.055+2.3*i)))).add(0,.055+.04*Math.sin(a*4+age*.13),0);
            b.tile(FAIRY_TRAIL,q,EAST,SOUTH,r*8.28/accents,r*.18,a+Math.PI*.5,.28*density);
            if (i%2==0) b.tile(6,p.add(dir.scale(r)).add(0,.14,0),b.right,b.up,.14,.38,0,.92*f);
        }
    }

    private static void burst(Batch b, Burst fx, double age) {
        double fraction = Math.min(1, Math.max(0, age/fx.duration));
        double fade = (1-fraction)*(1-fraction);
        Vec3 p = fx.start;
        if (fx.kind == 0 || fx.kind == 1) {
            Vec3 delta = fx.end.subtract(p);
            double length = delta.length();
            Vec3 f = delta.normalize();
            Vec3 right = f.cross(UP);
            right = (right.lengthSqr() < 1e-6 ? f.cross(SOUTH) : right).normalize();
            Vec3 up = right.cross(f).normalize();
            for (SlashPattern.Blade blade : fx.blades) {
                double t = age - 4*blade.distance()/Math.max(30,length);
                if (t < 0 || t > 8) continue;
                Vec3 at = p.add(f.scale(blade.distance())).add(right.scale(blade.x())).add(up.scale(blade.y()));
                double w = blade.width() * (.5 + .5 * Math.min(1,t*1.75));
                double opacity = Math.min(1,(8-t)/4.5);
                // Keep the sight line readable when several blades overlap close to the camera.
                // Only alpha depends on the observer. The complete layout stays in world space.
                opacity *= Math.min(1, .34 + .66 * at.distanceToSqr(b.eye) / 16);
                if(t<2.5)Amber.spot(b,at,Math.min(w,1.25),opacity*.072*(1-t/2.5));
                b.tile(FAIRY_CUT, at, right, up, w, blade.height(), blade.angle(), opacity);
                if (blade.trail() > 0) {
                    Vec3 along = right.scale(Math.cos(blade.angle())).add(up.scale(Math.sin(blade.angle())));
                    b.tile(FAIRY_TRAIL, at, f, along, blade.trail(), blade.height()*.68, 0, opacity*.94);
                }
            }
        } else if (fx.kind == 4) {
            for (int i=-1;i<=1;i++) b.tile(5, p.add(0,i*.25,0), b.right,b.up, 1.3-.35*fraction,.32,.16*i,1-fraction);
        } else if (fx.kind == 5) {
            Vec3 face = p.add(b.eye.subtract(p).normalize().scale(.39));
            double opacity = Math.min(1,(1-fraction)*1.65);
            if(age<4){Vec3 axis=b.right.scale(.71).add(b.up.scale(.704));
                Amber.bar(b,face,axis,1.86,.15,.58*(1-age/4));Amber.spot(b,face,1.1,.19*(1-age/4));}
            for (int i=-1; i<=1; i+=2) b.tile(IMPACT,face,b.right,b.up,1.7+fraction*.55,.55,i*.79,opacity);
        } else if (fx.kind >= 7 && fx.kind <= 9) {
            // Each packet describes one segment of an independently homing fairy.
            // Interpolate its head for one tick, retaining the fading trail for three more.
            Vec3 delta = fx.end.subtract(p);
            double len = delta.length();
            if (len < .001) return;
            Vec3 forward = delta.scale(1/len);
            double phase = (fx.kind-7)*Math.PI*2/3 + .61*(fx.born+age);
            Vec3 head = p.lerp(fx.end, Math.min(1,age));
            Vec3 tail = p.lerp(fx.end, Math.max(0,(age-1)/3));
            Vec3 across = forward.cross(b.eye.subtract(head));
            across = across.lengthSqr() < 1e-6 ? side(forward) : across.normalize();
            double visibility = Math.min(1.65,1+head.distanceTo(b.eye)*.016);
            b.tile(FAIRY_TRAIL,tail.lerp(head,.5),forward,across,head.distanceTo(tail)*1.16,.46*visibility,0,Math.min(1,(1-fraction)*1.5));
            if (age < 1.5) {
                double shine = Math.min(1,(1.5-age)*2);
                Amber.spot(b,head,.93,.49*shine);
                b.tile(FAIRY_MARK,head,b.right,b.up,.21*visibility,.40*visibility,phase,shine);
                for (int wing=-1; wing<=1; wing+=2)
                    b.tile(IMPACT,head,b.right,b.up,.89*visibility,.29*visibility,phase+wing*.59,shine);
            }
        } else if (fx.kind==15) {
            // Two thin shock fronts. The outer one reaches the exact server radius.
            double radius=fx.end.x*(1-Math.pow(1-Math.min(1,1.58*fraction),3));
            double opacity=Math.min(1,(1-fraction)*1.6);
            b.ring(p,radius,.075,opacity,false);
            b.ring(p,radius,.028,opacity,true);
            b.tile(5,p,EAST,SOUTH,1.55*radius,1.55*radius,-age*.085,.74*opacity);
            b.tile(FAIRY_MARK,p,b.right,b.up,.32+.65*fraction,.51+fraction,-age*.07,fade);
            for(int i=0;i<8;i++) {
                double a=i*Math.PI/4+age*.043;
                Vec3 at=p.add(EAST.scale(Math.cos(a)*radius)).add(SOUTH.scale(Math.sin(a)*radius));
                b.tile(6,at,b.right,b.up,.1,.42+.15*(i%2),i%2==0?.22:-.22,opacity);
            }
        } else if (fx.kind==12 || fx.kind==17) {
            double radius=(fx.kind==12?1.4:1)*(1-Math.pow(1-fraction,3));
            for(int i=0;i<12;i++) {
                double a=i*Math.PI/6+age*.042;
                Vec3 at=p.add(b.right.scale(Math.cos(a)*radius)).add(b.up.scale(Math.sin(a)*radius));
                b.tile(fx.kind==17?4:IMPACT,at,b.right,b.up,fx.kind==17?.32:.83,.13,a+.19,1-fraction);
            }
        } else if(fx.kind==13) {
            Vec3 shift=fx.end.subtract(p).normalize().scale(.055);
            for (Vec3 at:new Vec3[]{p.subtract(shift),fx.end.add(shift)}) {
                b.tile(FAIRY_CUT,at,b.right,b.up,1.72,.24,1.08,1-fraction);
                b.tile(FAIRY_MARK,at,b.right,b.up,.21,.43,-.44,1-fraction);
            }
        } else if (fx.kind==16) {
            Vec3 dir=p.subtract(fx.end).multiply(1,0,1).normalize();
            if (dir.lengthSqr()<.1) dir=SOUTH;
            b.fan(p,side(dir),dir,2.7*(1-fade),1-fraction);
        } else if (fx.kind == 10 || fx.kind==11 || fx.kind==14) {
            Vec3 ray = fx.end.subtract(p);
            double len = ray.length();
            if (len < .001) return;
            Vec3 along = ray.scale(1/len);
            Vec3 across = along.cross(b.eye.subtract(p));
            across = across.lengthSqr() < 1e-6 ? side(along) : across.normalize();
            double progress = Math.min(1,age/1.45);
            Vec3 head = p.lerp(fx.end,progress);
            Vec3 middle = p.lerp(head,.5);
            double size = Math.min(1.75,1+middle.distanceTo(b.eye)*.017);
            if(fx.kind==14)size*=.56;
            double opacity = Math.min(1,(1-fraction)*1.65);
            b.tile(FAIRY_CUT,middle,along,across,len*progress*1.03,.91*size,0,opacity);
            b.tile(FAIRY_TRAIL,middle.add(across.scale(.105*size)),along,across,len*progress*.86,.34*size,-.045,opacity*.92);
            Vec3 glint = head.add(b.eye.subtract(head).normalize().scale(.34));
            Amber.plane(b.pose,middle.subtract(b.eye),along,across,4,len*progress,.54*size,.55*opacity);
            Amber.spot(b,glint,1.05*size,.65*opacity);
            b.tile(FAIRY_MARK,glint,b.right,b.up,.23*size,.55*size,.49,opacity);
            b.tile(IMPACT,glint,b.right,b.up,1.26*size,.33*size,-.89,opacity);
        }
    }

    private static Vec3 side(Vec3 axis) {
        Vec3 r = axis.cross(UP);
        return r.lengthSqr() < 1e-6 ? new Vec3(1,0,0) : r.normalize();
    }

    // Vanilla's emissive entity pass forces nearest sampling on every bind,
    // even for a texture marked "blur". Filter only the two rotating atlases.
    private static final class SigilPass extends RenderType {
        static final RenderType PARTS_PASS = filtered(PARTS), TIPS_PASS = filtered(TIPS);

        private SigilPass() {
            super("binah_sigil", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS,
                    256, false, true, () -> {}, () -> {});
        }

        private static final RenderType BOND_PASS=filtered(BONDS);
        private static RenderType filtered(ResourceLocation texture) {
            return create("binah_sigil", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, true,
                    CompositeState.builder().setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                            .setTextureState(new TextureStateShard(texture, true, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE).setOverlayState(OVERLAY).createCompositeState(false));
        }
    }

    static final class Batch {
        net.minecraft.client.renderer.culling.Frustum frustum;
        final Vec3 eye,right,up;
        final Matrix4f pose;
        private Vector3f projected;
        VertexConsumer vertices;
        double glow=.1;
        Batch(Matrix4f pose, Vec3 eye, Vec3 right, Vec3 up) {
            this.pose=pose; this.eye=eye; this.right=right; this.up=up;
        }
        static Batch firstPerson(Minecraft mc) {
            // The world shader still applies the live projection, including bob and sprint FOV.
            // Compensate only these camera-space vertices, leaving the world matrices untouched.
            Matrix4f correction = new Matrix4f(RenderSystem.getProjectionMatrix())
                    .mul(RenderSystem.getModelViewMatrix()).invert()
                    .mul(mc.gameRenderer.getProjectionMatrix(mc.options.fov().get()));
            if (!correction.isFinite()) correction.identity();
            Batch hand = new Batch(correction, Vec3.ZERO, EAST, UP);
            hand.projected = new Vector3f();
            return hand;
        }
        void sigil(Vec3 center,Vec3 x,Vec3 y,double size,double spin,double opacity,boolean pillar,int frame) {
            if (opacity<=.01 || size<=0) return;
            // The approved art is already registered to a common 256 px
            // canvas. Do not stretch the pillar core or dim the inner ring.
            Vec3 origin=center.subtract(eye);
            int alpha=(int)(255*Math.min(1,opacity));
            layer(0,PARTS,pillar?PILLAR_RING:FAIRY_RING,origin,x,y,size,spin,alpha);
            layer(1,pillar?PARTS:TIPS,pillar?PILLAR_INNER:frame,origin,x,y,size,pillar?-spin*1.34:0,alpha);
            layer(2,PARTS,pillar?PILLAR_CORE:FAIRY_DIAMOND,origin,x,y,size,0,alpha);
        }
        void bond(int tile, Vec3 c,Vec3 x,Vec3 y,double size,double spin,double opacity,int order){
            if(opacity>.01)layer(order,BONDS,tile,c.subtract(eye),x,y,size,spin,(int)(Math.min(1,opacity)*255));
        }
        private void layer(int order,ResourceLocation atlas,int index,Vec3 origin,Vec3 x,Vec3 y,
                           double size,double angle,int alpha) {
            int batch=atlas==BONDS?4+order:order==0 ? 0 : order==2 ? 3 : atlas==PARTS ? 1 : 2;
            if (layers[batch]==null) layers[batch]=MultiBufferSource.immediate(new BufferBuilder(8192));
            VertexConsumer out=layers[batch].getBuffer(atlas==BONDS?SigilPass.BOND_PASS:atlas==PARTS ? SigilPass.PARTS_PASS : SigilPass.TIPS_PASS);
            double c=Math.cos(angle)*size*.5,s=Math.sin(angle)*size*.5;
            // Move each plane slightly towards the eye without changing its
            // projected center or diameter. This avoids depth noise on rotation.
            double depth=1-order*.00025;
            Vec3 o=origin.scale(depth);
            Vec3 dx=x.scale(c).add(y.scale(s)).scale(depth);
            Vec3 dy=y.scale(c).subtract(x.scale(s)).scale(depth);
            int height=atlas==PARTS?512:1024;
            float u=((index%4)*256+.5f)/1024, v=((index/4)*256+.5f)/height;
            float du=255f/1024,dv=255f/height;
            double pulse=atlas==BONDS&&index>=12?.23+.1*Math.sin(clock*.19):glow;
            Amber.quad(atlas==BONDS?Amber.BONDS:atlas==PARTS?Amber.PARTS:Amber.TIPS,pose,o,dx,dy,u,v,du,dv,alpha/255.*pulse*(order==0?.42:.86));
            emit(out,o.subtract(dx).subtract(dy),u,v+dv,alpha,true);
            emit(out,o.add(dx).subtract(dy),u+du,v+dv,alpha,true);
            emit(out,o.add(dx).add(dy),u+du,v,alpha,true);
            emit(out,o.subtract(dx).add(dy),u,v,alpha,true);
        }
        void ring(Vec3 center,double radius,double width,double opacity,boolean gold) {
            if(radius<.01 || opacity<.01) return;
            if(vertices==null) vertices=buffers.getBuffer(RenderType.entityTranslucentEmissive(ATLAS,false));
            // Sample the solid center or the gold border of the black diamond in tile 6.
            float u=gold?.5566f:.625f;
            Vec3 origin=center.subtract(eye);
            int alpha=(int)(255*opacity);
            double inner=Math.max(0,radius-width);
            Vec3 prev=EAST;
            for(int i=1;i<=64;i++){
                double a=i*Math.PI/32;
                Vec3 dir=new Vec3(Math.cos(a),0,Math.sin(a));
                emit(origin.add(prev.scale(inner)),u,.5f,gold?alpha:0);
                emit(origin.add(prev.scale(radius)),u,.5f,alpha);
                emit(origin.add(dir.scale(radius)),u,.5f,alpha);
                emit(origin.add(dir.scale(inner)),u,.5f,gold?alpha:0);
                prev=dir;
            }
        }
        /** Remap the atlas's 100-degree arc to a true 120-degree circular sector. */
        void fan(Vec3 center, Vec3 right, Vec3 forward, double radius, double opacity) {
            if (opacity <= .01) return;
            if (vertices == null) vertices = buffers.getBuffer(RenderType.entityTranslucentEmissive(ATLAS, false));
            Vec3 origin = center.subtract(eye);
            int alpha = (int)(255*opacity);
            for (int i=-10; i<10; i++) {
                for (int corner=0; corner<4; ++corner) {
                    int step = i + ((corner==1 || corner==2) ? 1 : 0);
                    double yaw = Math.toRadians(step*6);
                    double angle = Math.toRadians(step*5);
                    double r = corner < 2 ? .31 : 1;
                    Vec3 position = origin.add(forward.scale(Math.cos(yaw)*r*radius))
                            .add(right.scale(Math.sin(yaw)*r*radius));
                    float u = (float)(.875 + r*122*Math.sin(angle)/1024);
                    float v = (float)((384 - r*122*Math.cos(angle))/768);
                    emit(position,u,v,alpha);
                }
            }
        }
        void tile(int index, Vec3 center, Vec3 x, Vec3 y, double width, double height, double rotation, double opacity) {
            if (opacity <= .01 || width <= 0 || height <= 0) return;
            if (vertices == null) vertices = buffers.getBuffer(RenderType.entityTranslucentEmissive(ATLAS, false));
            Vec3 origin = center.subtract(eye);
            double c = Math.cos(rotation), s = Math.sin(rotation);
            Vec3 dx = x.scale(c*width*.5).add(y.scale(s*width*.5));
            Vec3 dy = y.scale(c*height*.5).subtract(x.scale(s*height*.5));
            float u = (index%4)*.25f, v = (index/4)/3f;
            int alpha = Math.min(255,(int)(opacity*255));
            if(index>=FAIRY_CUT){
                double dist=origin.lengthSqr();
                double strength=(index==FAIRY_TRAIL?.31:index==FAIRY_CUT?.48:.25)*Math.min(1,.18+dist/8)*Math.min(1.32,1+dist/4800);
                Amber.quad(Amber.SLASH,pose,origin,dx,dy,u+.001f,v+.004f/3,.248f,.992f/3,opacity*strength);
            }
            emit(origin.subtract(dx).subtract(dy),u+.001f,v+.996f/3,alpha);
            emit(origin.add(dx).subtract(dy),u+.249f,v+.996f/3,alpha);
            emit(origin.add(dx).add(dy),u+.249f,v+.004f/3,alpha);
            emit(origin.subtract(dx).add(dy),u+.001f,v+.004f/3,alpha);
        }
        void emit(Vec3 v, float u, float t, int alpha) {
            emit(vertices,v,u,t,alpha,false);
        }
        private void emit(VertexConsumer out,Vec3 v,float u,float t,int alpha,boolean sigil) {
            if (projected == null) out.vertex(pose, (float)v.x, (float)v.y, (float)v.z);
            else {
                pose.transformProject((float)v.x, (float)v.y, (float)v.z, projected);
                out.vertex(projected.x, projected.y, projected.z);
            }
            out.color(255,255,255,alpha)
                    .uv(u,t).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(0,sigil?1:0,sigil?0:1).endVertex();
        }
    }
}
