package dev.binah.sigils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A moving disk at the front of the column. The old YSM adapter resolves the owner on spawn. */
public final class PillarEntity extends Projectile {
    public static final double SPEED = 20.0 / 20.0;
    public static final double RANGE = 100.0;
    private static final double RADIUS = Sigils.WALL_RADIUS;
    static final double MUZZLE = 1.5;
    static final double GRAB = 1.25;
    static final double BURST = 7.0;
    private static final double EPS = 1.0e-6;
    private static final int PULSE = 5;

    private record Contact(LivingEntity target, Vec3 point) {}
    private record Grip(Vec3 offset, int since) {}

    // Only one column may move each victim. Other overlapping columns keep their own damage clocks.
    private static final Map<UUID, PillarEntity> DRIVERS = new HashMap<>();
    private final Map<UUID, Grip> carried = new HashMap<>();
    private final Set<UUID> attempted = new HashSet<>();
    private final Set<UUID> slammed = new HashSet<>();
    private Vec3 direction = Vec3.ZERO;
    private Vec3 origin = Vec3.ZERO;
    private Vec3 rim = Vec3.ZERO;
    private Arts arts = Arts.EMPTY;
    private double speed = SPEED;
    private double grabRadius = GRAB;
    private int steps;

    public PillarEntity(EntityType<? extends PillarEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    public static void fire(ServerPlayer player) {
        Vec3 hand = Barrage.hand(player);
        Vec3 look = player.getLookAngle().normalize();
        Arts snapshot = Arts.read(player.getMainHandItem());
        PillarEntity main = spawn(player, hand, look, snapshot, true);
        if (main != null) {
            Net.hand(player, Net.HAND_FIRE, main.getId());
            SigilSounds.cast(player, SigilSounds.FIRE, .36f);
        }
        // Subsidiary launches never re-enter the charge/volley code.
        Barrage.release(player, snapshot, main != null);
    }

    static boolean launch(ServerPlayer player, Vec3 hand, Vec3 look, Arts snapshot, boolean useMuzzle) {
        return spawn(player, hand, look, snapshot, useMuzzle) != null;
    }

    private static PillarEntity spawn(ServerPlayer player, Vec3 hand, Vec3 look, Arts snapshot, boolean useMuzzle) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isRemoved() || player.isSpectator() || look.lengthSqr() < .9
                || !level.hasChunkAt(BlockPos.containing(hand))) return null;
        PillarEntity shot = new PillarEntity(Sigils.PILLAR_ENTITY.get(), level);
        shot.arts = snapshot;
        shot.speed = Balance.pillarSpeed.get() / 20.0 * (1 + snapshot.stat(Stat.C02));
        // C03 only changes creature capture. Solid collisions and Interception
        // keep their independent 0.30 and 1.25 block radii.
        shot.grabRadius = snapshot.grabRadius();
        shot.setOwner(player);
        shot.setPos(hand);
        shot.shoot(look.x, look.y, look.z, (float) shot.speed, 0.0F);
        shot.setDeltaMovement(look.scale(shot.speed));
        shot.direction = look;
        shot.rim = rim(look);
        // Check the entire muzzle offset before spawning so a close wall is never bypassed.
        // This sweep also collects nearby enemies, without charging the offset to flight range.
        Vec3 muzzle = useMuzzle ? hand.add(look.scale(MUZZLE)) : hand;
        if (!level.hasChunkAt(BlockPos.containing(muzzle))) return null;
        Vec3 wall = useMuzzle ? shot.firstWall(level, hand, muzzle) : null;
        shot.origin = wall == null ? muzzle : wall;
        shot.setPos(shot.origin);
        if (!level.addFreshEntity(shot)) return null;
        if (snapshot.has(6)) Interception.arm(shot, player, hand, shot.origin);
        shot.contact(level, player, hand, shot.origin);
        if (wall != null) shot.finish(level, player, wall.subtract(look.scale(.03)));
        return shot;
    }

    // Extent of a disk perpendicular to the flight direction on each world axis.
    private static Vec3 rim(Vec3 look) {
        return new Vec3(extent(look.x), extent(look.y), extent(look.z));
    }

    private static double extent(double component) {
        return RADIUS * Math.sqrt(Math.max(0, 1 - component * component));
    }

    @Override protected void defineSynchedData() {}
    @Override public boolean isPushedByFluid() { return false; }
    @Override protected AABB makeBoundingBox() {
        return AABB.ofSize(position(), 2 * RADIUS, 2 * RADIUS, 2 * RADIUS);
    }

    @Override public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        // Projectile's vanilla packet also carries the owner ID, unlike a generic spawn packet.
        super.recreateFromPacket(packet);
        Vec3 velocity = new Vec3(packet.getXa(), packet.getYa(), packet.getZa());
        direction = velocity.normalize();
        speed = velocity.length();
        setDeltaMovement(velocity);
        yRotO = getYRot();
        xRotO = getXRot();
    }

    @Override public void tick() {
        super.tick();
        if (isRemoved()) return;
        Vec3 velocity = direction.scale(speed);
        setDeltaMovement(velocity);
        if (level().isClientSide) {
            setPos(position().add(velocity));
            return;
        }
        if (!(getOwner() instanceof LivingEntity owner) || !owner.isAlive() || owner.isRemoved() || owner.isSpectator()
                || owner.level() != level() || direction.lengthSqr() < 0.9) {
            discard();
            return;
        }
        ServerLevel level = (ServerLevel) level();
        double travel = Math.min(Balance.pillarRange.get(), ++steps * speed);
        Vec3 from = position();
        Vec3 next = origin.add(direction.scale(travel));
        if (!level.hasChunkAt(BlockPos.containing(next))) {
            discard();
            return;
        }
        // A small endpoint tolerance admits a wall exactly on the 100-block limit.
        Vec3 wall = firstWall(level, from, next);
        Vec3 end = wall == null ? next : wall;
        if (arts.has(6) && owner instanceof ServerPlayer player) Interception.sweep(this, player, from, end);
        setPos(end);
        carry(level, owner, from, end);
        contact(level, owner, from, end);
        if (wall != null || travel >= Balance.pillarRange.get())
            finish(level, owner, wall == null ? end : end.subtract(direction.scale(.03)));
    }

    /** Sweep the transverse bounds against the actual solid shapes, not the fluid state. */
    private Vec3 firstWall(ServerLevel level, Vec3 from, Vec3 to) {
        return firstWall(level, this, from, to, direction, rim);
    }

    // Used by Forge projectile impacts which can run earlier in this level tick than this pillar.
    Vec3 shieldEnd(ServerLevel level) {
        Vec3 from = position(), to = origin.add(direction.scale(Math.min(Balance.pillarRange.get(), (steps + 1) * speed)));
        if (!level.hasChunkAt(BlockPos.containing(to))) return null;
        Vec3 wall = firstWall(level, from, to);
        return wall == null ? to : wall;
    }

    static boolean clearRoute(ServerLevel level, Entity owner, Vec3 from, Vec3 to) {
        if (!level.hasChunksAt(BlockPos.containing(from), BlockPos.containing(to))) return false;
        Vec3 look = to.subtract(from).normalize();
        return firstWall(level, owner, from, to, look, rim(look)) == null;
    }

    private static Vec3 firstWall(ServerLevel level, Entity context, Vec3 from, Vec3 to, Vec3 direction, Vec3 rim) {
        AABB area = new AABB(from, to).inflate(RADIUS + EPS);
        Vec3 beyond = to.add(direction.scale(EPS));
        Vec3 nearest = null;
        for (var shape : level.getBlockCollisions(context, area)) {
            for (var box : shape.toAabbs()) {
                AABB expanded = box.inflate(rim.x, rim.y, rim.z);
                Vec3 p = entry(expanded, from, beyond);
                if (p != null && (nearest == null || p.distanceToSqr(from) < nearest.distanceToSqr(from))) {
                    nearest = p;
                }
            }
        }
        return nearest;
    }

    private static Vec3 entry(AABB bounds, Vec3 from, Vec3 to) {
        if (bounds.contains(from)) return from;
        return bounds.clip(from, to).orElse(null);
    }

    /** Minimise distance to the hitbox over the swept segment. The first intersection with
     * a square expanded box can be outside the round grab radius on a glancing hit. */
    private static Vec3 closest(AABB box, Vec3 from, Vec3 end) {
        if (box.distanceToSqr(from) <= EPS) return from;
        Vec3 hit = box.clip(from, end).orElse(null);
        if (hit != null) return hit;
        Vec3 delta = end.subtract(from);
        double lo = 0, hi = 1;
        for (int i = 0; i < 15; ++i) {
            double mid = (lo + hi) * 0.5;
            Vec3 p = from.add(delta.scale(mid));
            Vec3 q = new Vec3(Mth.clamp(p.x, box.minX, box.maxX),
                    Mth.clamp(p.y, box.minY, box.maxY), Mth.clamp(p.z, box.minZ, box.maxZ));
            if (p.subtract(q).dot(delta) < 0) lo = mid;
            else hi = mid;
        }
        Vec3 nearest = from.add(delta.scale((hi + lo) * .5));
        if (box.distanceToSqr(from) <= box.distanceToSqr(nearest)) nearest = from;
        return box.distanceToSqr(end) < box.distanceToSqr(nearest) ? end : nearest;
    }

    private void contact(ServerLevel level, LivingEntity owner, Vec3 from, Vec3 end) {
        List<Contact> contacts = new ArrayList<>();
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, end).inflate(grabRadius + 3))) {
            if (owner == target || attempted.contains(target.getUUID()) || !Combat.valid(owner, target)) continue;
            AABB box = target.getBoundingBox();
            if (box.getCenter().subtract(origin).dot(direction) < -MUZZLE - EPS) continue;
            Vec3 point = closest(box, from, end);
            if (box.distanceToSqr(point) > grabRadius * grabRadius + EPS) {
                // Relative motion catches fast crossing mobs. Don't bridge independent teleports.
                Vec3 motion = target.position().subtract(target.xo, target.yo, target.zo);
                if (steps == 0 || motion.lengthSqr() > 9 || motion.lengthSqr() < EPS) continue;
                Vec3 relativeStart = from.add(motion);
                Vec3 near = closest(box, relativeStart, end);
                if (box.distanceToSqr(near) > grabRadius * grabRadius + EPS) continue;
                double t = near.distanceTo(relativeStart) / Math.max(EPS, relativeStart.distanceTo(end));
                point = from.lerp(end, Mth.clamp(t, 0, 1));
            }
            // A creature sharing the broad-phase bounds may be on the other side of a thin wall.
            if (level.clip(new ClipContext(point.subtract(direction.scale(.002)), box.getCenter(), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS) continue;
            contacts.add(new Contact(target, point));
        }
        contacts.sort(Comparator.comparingDouble(c -> c.point().distanceToSqr(from)));
        for (Contact c : contacts) {
            LivingEntity target = c.target();
            // Don't keep retrying a blocked contact. A subsequent valid burst is still a new hit.
            if (!Combat.valid(owner, target) || !attempted.add(target.getUUID())) continue;
            if (!Combat.damage(target, owner, arts.damage(Balance.contactDamage.get(), Stat.C04)) || !target.isAlive()) continue;
            FairyActions.markHit(target, owner, 3, arts, Balance.Attack.CONTACT);
            if (!Combat.valid(owner, target) || !canGrip(target)) continue;
            // Pull onto the moving face immediately, especially for the hand-to-muzzle sweep.
            // Retain a little lateral spacing so multiple passengers don't all converge to one dot.
            Vec3 rel = target.getBoundingBox().getCenter().subtract(end);
            Vec3 side = rel.subtract(direction.scale(rel.dot(direction))).scale(.38);
            if (side.lengthSqr() > .36) side = side.normalize().scale(.6);
            Grip grip = new Grip(side.add(0, -target.getBbHeight() * .5, 0), steps);
            if (!hold(level, owner, target, from, end, grip)) continue;
            carried.put(target.getUUID(), grip);
            Vec3 at = target.getBoundingBox().getCenter();
            Net.fx(level, 4, at, at);
            SigilSounds.impact(level, owner, at, .14f);
        }
    }

    private static boolean canGrip(LivingEntity target) {
        return !target.noPhysics && !target.isPassenger() && !target.isVehicle()
                && target.getBbWidth() <= 5.0F && target.getBbHeight() <= 7.0F;
    }

    /** Only the carried body's leading faces count. A tangential floor, the impact
     * of the projectile itself, or a solid merely inside the burst radius cannot stun. */
    private boolean pressedIntoSolid(ServerLevel level, LivingEntity target, AABB body, Vec3 requested) {
        // Each probe is tiny and axis-specific, so a diagonal slide cannot pick up
        // an unrelated face on the other side of the entity. Ignore alignment corrections
        // perpendicular to the actual direction of travel.
        final double touch = 1.0e-5;
        double x = requested.x * direction.x > EPS ? Math.copySign(touch, requested.x) : 0;
        double y = requested.y * direction.y > EPS ? Math.copySign(touch, requested.y) : 0;
        double z = requested.z * direction.z > EPS ? Math.copySign(touch, requested.z) : 0;
        if (x == 0 && y == 0 && z == 0) return false;
        AABB probe = body.deflate(EPS);
        for (var shape : level.getBlockCollisions(target, body.expandTowards(x, y, z))) {
            for (AABB solid : shape.toAabbs()) {
                if (solid.intersects(probe)) continue;
                if ((x != 0 && solid.intersects(probe.move(x, 0, 0)))
                        || (y != 0 && solid.intersects(probe.move(0, y, 0)))
                        || (z != 0 && solid.intersects(probe.move(0, 0, z)))) return true;
            }
        }
        return false;
    }

    private boolean follow(ServerLevel level, LivingEntity owner, LivingEntity target, Vec3 end, Grip grip) {
        Vec3 delta = end.add(grip.offset()).subtract(target.position());
        if (delta.lengthSqr() > 25) return false;
        AABB body = target.getBoundingBox();
        // Small substeps preserve collision even after a lateral shove or a skipped movement tick.
        int count = Math.max(1, (int) Math.ceil(delta.length() / .34));
        Vec3 part = delta.scale(1.0 / count);
        Vec3 moved = Vec3.ZERO;
        boolean impact = slammed.contains(target.getUUID());
        for (int i = 0; i < count; ++i) {
            AABB current = body.move(moved);
            Vec3 step = Entity.collideBoundingBox(target, part, current, level, List.of());
            if (step.horizontalDistanceSqr() + EPS < part.horizontalDistanceSqr()) {
                // Allow sliding over a slab, but never teleport through an obstacle.
                Vec3 rise = Entity.collideBoundingBox(target, new Vec3(0, .61, 0), current, level, List.of());
                Vec3 over = Entity.collideBoundingBox(target, part.multiply(1, 0, 1),
                        current.move(rise), level, List.of());
                if (over.horizontalDistanceSqr() > step.horizontalDistanceSqr() + EPS) {
                    Vec3 settle = Entity.collideBoundingBox(target, new Vec3(0, part.y - rise.y, 0),
                            current.move(rise).move(over), level, List.of());
                    step = rise.add(over).add(settle);
                }
            }
            if (!level.noCollision(target, current.move(step).deflate(EPS))) break;
            moved = moved.add(step);
            // Detect a clipped move before the body clears the edge. The last move
            // can also end exactly flush, including on a terminal projectile impact.
            if (!impact && (i == count - 1 || step.distanceToSqr(part) > EPS * EPS)
                    && pressedIntoSolid(level, target, current.move(step), part)) impact = true;
            if (step.lengthSqr() < EPS * EPS) break;
        }
        Vec3 beforeMove=target.position();
        Vec3 bounded=Prisons.limit(target,moved,true);
        boolean boundary=bounded!=moved;
        if(boundary){moved=bounded;impact=true;}
        Vec3 dest = beforeMove.add(moved);
        if (target instanceof ServerPlayer player) {
            if (moved.lengthSqr() > EPS) player.teleportTo(dest.x, dest.y, dest.z);
        } else target.setPos(dest);
        target.setDeltaMovement(Vec3.ZERO);
        target.hurtMarked = true;
        target.fallDistance = 0;
        boolean freshImpact=impact && slammed.add(target.getUUID());
        Bonds.moved(target,owner,this,beforeMove,freshImpact,true);
        if(freshImpact) Combat.stun(target,owner,arts);
        if(boundary)return false;
        // Do not drop for a small residual caused by the floor, ceiling or another mob.
        // A wall blocking the victim while the column clears it must break the tether.
        return delta.distanceToSqr(moved) <= 2.25 && level.clip(new ClipContext(
                end.subtract(direction.scale(.002)), target.getBoundingBox().getCenter(),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    private boolean touching(ServerLevel level, LivingEntity target, Vec3 from, Vec3 end) {
        AABB box = target.getBoundingBox();
        Vec3 point = closest(box, from, end);
        return box.distanceToSqr(point) <= grabRadius * grabRadius + EPS
                && level.clip(new ClipContext(point.subtract(direction.scale(.002)), box.getCenter(),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS;
    }

    private boolean hold(ServerLevel level, LivingEntity owner, LivingEntity target, Vec3 from, Vec3 end, Grip grip) {
        UUID id = target.getUUID();
        PillarEntity driver = DRIVERS.get(id);
        if (driver != this) {
            // Only an overlapping standby grip can take over, never a remote or expired one.
            if (driver != null && driver.level() == level && !driver.isRemoved()) return true;
            DRIVERS.put(id, this);
        }
        if (follow(level, owner, target, end, grip)) return true;
        DRIVERS.remove(id, this);
        return false;
    }

    static void detach(Entity entity) {
        if (entity instanceof PillarEntity shot) shot.releaseGrips();
        else if (entity instanceof LivingEntity) DRIVERS.remove(entity.getUUID());
    }

    static void stop() { DRIVERS.clear(); }

    private void releaseGrips() {
        for (UUID id : carried.keySet()) DRIVERS.remove(id, this);
    }

    private void carry(ServerLevel level, LivingEntity owner, Vec3 from, Vec3 end) {
        var entries = carried.entrySet().iterator();
        while (entries.hasNext()) {
            var e = entries.next();
            Grip grip = e.getValue();
            if (!(level.getEntity(e.getKey()) instanceof LivingEntity target)
                    || !target.isAlive() || !Combat.valid(owner, target) || !canGrip(target)
                    || end.add(grip.offset()).distanceToSqr(target.position()) > 25
                    || (DRIVERS.get(e.getKey()) != this && !touching(level, target, from, end))) {
                DRIVERS.remove(e.getKey(), this);
                entries.remove();
                continue;
            }
            boolean pulse = (steps - grip.since()) % Balance.dragInterval.get() == 0;
            if ((pulse && (!Combat.damage(target, owner, arts.damage(Balance.dragDamage.get(), Stat.C04)) || !target.isAlive()))
                    || !hold(level, owner, target, from, end, grip)) {
                DRIVERS.remove(e.getKey(), this);
                entries.remove();
                continue;
            }
            if (pulse) {
                Vec3 at = target.getBoundingBox().getCenter();
                Net.fx(level, 4, at, at);
            }
            if (!target.isAlive()) { DRIVERS.remove(e.getKey(), this); entries.remove(); }
        }
    }

    private void finish(ServerLevel level, LivingEntity owner, Vec3 at) {
        if (isRemoved()) return;
        releaseGrips();
        carried.clear();
        burst(level, owner, at, direction, PillarEffects.surgeRadius(0, arts), false, arts);
        if (owner instanceof ServerPlayer user) PillarEffects.afterBurst(level, user, at, direction, arts);
        discard();
    }

    static void burst(ServerLevel level, LivingEntity owner, Vec3 at, Vec3 direction, double radius, boolean extra, Arts arts) {
        // Snapshot before knockback. There is no vanilla explosion damage, fire or terrain damage.
        List<LivingEntity> targets = level.getEntitiesOfClass(LivingEntity.class,
                new AABB(at, at).inflate(radius + EPS),
                t -> (extra ? Combat.autoTarget(owner, t) : Combat.valid(owner, t))
                        && t.getBoundingBox().distanceToSqr(at) <= radius * radius);
        Net.fx(level, extra ? 19 : 3, at, new Vec3(radius, 0, 0));
        SigilSounds.impact(level, owner, at, extra ? .32f : .47f);
        float damage = arts.damage(Balance.burstDamage.get(), Stat.C06);
        for (LivingEntity target : targets) {
            PillarEffects.defer(target);
            try {
                if (!FairyActions.burstHit(target, owner, damage, extra, arts)) continue;
            } finally {
                PillarEffects.flush(target);
            }
            if (!Combat.valid(owner, target)) continue;
            Vec3 offset = target.getBoundingBox().getCenter().subtract(at);
            Vec3 away = offset.horizontalDistanceSqr() > EPS ? offset : direction.reverse();
            if (away.horizontalDistanceSqr() < EPS) away = new Vec3(0, 0, 1);
            double strength = Mth.lerp(Mth.clamp(offset.length() / radius, 0, 1), 1.16, 0.32);
            Vec3 before = target.getDeltaMovement();
            target.knockback(strength, -away.x, -away.z);
            Vec3 velocity = target.getDeltaMovement().multiply(1, 0, 1);
            if (velocity.distanceToSqr(before.multiply(1, 0, 1)) < EPS * EPS
                    || velocity.dot(away) <= EPS) continue;
            Combat.trackBlast(target, owner, velocity.normalize(), arts);
            Combat.carryInert(target);
            target.hurtMarked = true;
        }
        if (!extra) FairySeekers.launch(level, owner, at, arts);
    }
}
