package dev.binah.sigils;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.SpellcasterIllager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingSwapItemsEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;

/** Server-owned action ledger. Never use position deltas as movement intent. */
public final class FairyActions {
    private static final String DATA = "binah_sigils:fairy";
    private static final String FRACTURE_READY = "binah_sigils:fracture_ready";
    private static final int DECAYS_TO_ZERO = 8; // At most 128 layers, hence at most eight halvings.
    private static final int HOLD = 10;
    private static final Map<LivingEntity, State> WATCHED = new IdentityHashMap<>();
    private static boolean resolving;

    private FairyActions() {}

    public static void register() {
        MinecraftForge.EVENT_BUS.register(FairyActions.class);
        if (ModList.get().isLoaded("irons_spellbooks")) IronSpells.install();
    }

    /** Keep both the dedicated server and clients independent of the optional spell mod. */
    private static final class IronSpells {
        private static final String API = "io.redspace.ironsspellbooks.api.";
        private static Method mobCasting, getData, casting, cancel;

        static void install() {
            try {
                ClassLoader loader = FairyActions.class.getClassLoader();
                Class<? extends PlayerEvent> pre = Class.forName(API + "events.SpellPreCastEvent", false, loader)
                        .asSubclass(PlayerEvent.class);
                Class<? extends PlayerEvent> release = Class.forName(API + "events.SpellOnCastEvent", false, loader)
                        .asSubclass(PlayerEvent.class);
                MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, pre, evt -> {
                    if (PlayerStun.active(evt.getEntity())) {
                        if (evt.isCancelable()) evt.setCanceled(true);
                        return;
                    }
                    State state = existing(evt.getEntity());
                    if (state != null) state.beginUse(evt.getEntity().level().getGameTime());
                });
                MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, true, release, evt -> {
                    State state = existing(evt.getEntity());
                    if (state != null) state.lastCharging = evt.getEntity().level().getGameTime();
                });
                Class<?> data = Class.forName(API + "magic.MagicData", false, loader);
                getData = data.getMethod("getPlayerMagicData", LivingEntity.class);
                casting = data.getMethod("isCasting");
                mobCasting = Class.forName(API + "entity.IMagicEntity", false, loader).getMethod("isCasting");
                cancel = Class.forName(API + "util.Utils",false,loader).getMethod("serverSideCancelCast",ServerPlayer.class);
            } catch (ReflectiveOperationException | LinkageError | ClassCastException ex) {
                System.getLogger("BinahSigils").log(System.Logger.Level.WARNING,
                        "Optional Iron's Spells integration unavailable", ex);
            }
        }

        static boolean active(LivingEntity actor) {
            try {
                if (actor instanceof ServerPlayer && casting != null && getData != null) {
                    Object magic = getData.invoke(null, actor);
                    return magic != null && Boolean.TRUE.equals(casting.invoke(magic));
                }
                return mobCasting != null && mobCasting.getDeclaringClass().isInstance(actor)
                        && Boolean.TRUE.equals(mobCasting.invoke(actor));
            } catch (ReflectiveOperationException | LinkageError ex) {
                mobCasting = getData = casting = null;
                System.getLogger("BinahSigils").log(System.Logger.Level.WARNING,
                        "Disabled optional spell polling after a mod API error", ex);
                return false;
            }
        }
    }

    static void interruptSpell(ServerPlayer p) {
        if (IronSpells.cancel==null || !IronSpells.active(p)) return;
        try { IronSpells.cancel.invoke(null,p); }
        catch (ReflectiveOperationException | LinkageError ex) {
            IronSpells.cancel=null;
            System.getLogger("BinahSigils").log(System.Logger.Level.WARNING,
                    "Unable to interrupt an optional Iron's Spells cast",ex);
        }
    }

    // These intentionally belong to the loaded effect, not its saved NBT. Neither
    // an unloaded target nor a disconnected source can bank a deferred attack.
    private record Fracture(ServerPlayer caster, long until, float multiplier) {}
    private record Action(int layers, Fracture fracture, double bonus, UUID owner) {}

    private static final class State {
        final Map<String, Long> counted = new HashMap<>();
        final Set<String> held = new HashSet<>();
        long nextDecay;
        int basePeriod=Balance.halfLifeTicks.get(), period=basePeriod;
        double bonus;
        boolean updating;
        UUID owner;
        int layers;
        final ArrayList<Action> due = new ArrayList<>();
        Fracture fracture;
        boolean legacy;
        long lastInput = -100, lastCharging = -100;
        boolean moving, mining, crouched, flying, swinging;
        float yaw, pitch;
        int slot, swingPhase;

        State(LivingEntity actor) {
            CompoundTag persisted = actor.getPersistentData().getCompound(DATA);
            // Old saves can contain the former 10-second period. Only new, explicitly
            // versioned marks may exceed the base period. A refill never moves Next.
            boolean scaled=persisted.contains("Backlash");
            if (scaled) {
                int oldBase=persisted.contains("BasePeriod")?Mth.clamp(persisted.getInt("BasePeriod"),1,72000):140;
                period=(int)Math.round(basePeriod*Mth.clamp(persisted.getInt("Period")/(double)oldBase,1,1.8));
                double saved=persisted.getDouble("Backlash");
                bonus=Double.isFinite(saved)?Mth.clamp(saved,0,.4):0;
            }
            long latest = actor.level().getGameTime() + period;
            nextDecay = persisted.contains("Next") ? Math.min(persisted.getLong("Next"), latest) : latest;
            legacy = persisted.contains("Next") && persisted.getInt("Period") != period;
            if (persisted.hasUUID("Source")) owner = persisted.getUUID("Source");
            MobEffectInstance effect = actor.getEffect(Sigils.FAIRY_EFFECT.get());
            layers = effect == null ? 0 : Mth.clamp(effect.getAmplifier() + 1, 1, Balance.maxLayers.get());
            crouched = actor.isShiftKeyDown();
            flying = actor.isFallFlying();
            yaw = actor instanceof ServerPlayer ? actor.getYRot() : actor.getYHeadRot();
            pitch = actor.getXRot();
            swinging = actor.swinging;
            swingPhase = actor.swingTime;
            if (actor instanceof ServerPlayer player) slot = player.getInventory().selected;
        }

        int layersAt(long tick) {
            int elapsed = tick < nextDecay ? 0 : (int) Math.min(DECAYS_TO_ZERO, 1 + (tick - nextDecay) / period);
            return layers >> elapsed;
        }

        void count(String key, long tick) {
            if (layers > 0 && counted.getOrDefault(key, Long.MIN_VALUE) != tick) {
                counted.put(key, tick);
                int current = layersAt(tick);
                // A new direct hit later in this tick must not empower an earlier action.
                if (current > 0) due.add(new Action(current, fracture, bonus, owner));
            }
        }

        void beginUse(long tick) {
            held.add("use");
            lastCharging = tick;
            count("use", tick);
        }

        void continuous(String key, boolean active, long tick) {
            if (!active) {
                held.remove(key);
            } else if (held.add(key) || tick - counted.getOrDefault(key, -100L) >= HOLD) {
                count(key, tick);
            }
        }

        void persist(LivingEntity target) {
            CompoundTag tag = new CompoundTag();
            tag.putLong("Next", nextDecay);
            tag.putInt("Period", period);
            tag.putInt("BasePeriod", basePeriod);
            tag.putDouble("Backlash",bonus);
            if (owner != null) tag.putUUID("Source", owner);
            target.getPersistentData().put(DATA, tag);
        }

        void signal(LivingEntity target) {
            Net.fx((ServerLevel) target.level(), 6, target.position(),
                    new Vec3(target.getId(), layers, Mth.clamp(nextDecay - target.level().getGameTime(), 1L, 129600L)),period);
        }

        void crackFx(LivingEntity target, long remaining) {
            Net.fx((ServerLevel) target.level(), 12, target.getBoundingBox().getCenter(),
                    new Vec3(target.getId(), remaining, 0));
        }

        void removeFracture(LivingEntity target) {
            if (fracture == null) return;
            fracture = null;
            if (!target.isRemoved()) crackFx(target, 0);
        }

        void expire(LivingEntity actor, long tick) {
            ServerLevel level = (ServerLevel) actor.level();
            if (fracture != null && (tick >= fracture.until || !FairyArts.active(level, fracture.caster, actor)))
                removeFracture(actor);
        }

        // Use a single effect instance. Vanilla's hidden weaker-effect stack would revive old layers.
        void update(LivingEntity target, LivingEntity source, int n) {
            if (n <= 0) {
                target.removeEffect(Sigils.FAIRY_EFFECT.get());
                if (!target.hasEffect(Sigils.FAIRY_EFFECT.get())) clear(target, this);
                return;
            }
            int until = (int) Mth.clamp(nextDecay - target.level().getGameTime(), 1L, 129600L);
            int steps = 31 - Integer.numberOfLeadingZeros(n);
            // Two ticks of slack let the server apply the final decay after entity ticking.
            MobEffectInstance mark = new MobEffectInstance(Sigils.FAIRY_EFFECT.get(),
                    until + period * steps + 2, n - 1, false, false, true);
            updating=true;
            try { target.forceAddEffect(mark, source); }
            finally { updating=false; }
            // forceAddEffect returns void. Another mod may copy the effect or cap its amplifier.
            MobEffectInstance actual = target.getEffect(Sigils.FAIRY_EFFECT.get());
            if (actual == null || !target.isAlive() || target.isRemoved()) return;
            int accepted = Mth.clamp(actual.getAmplifier() + 1, 1, Balance.maxLayers.get());
            if (accepted != n && (source == null || accepted <= layers)) return;
            legacy = false;
            layers = accepted;
            if (source != null) owner = source.getUUID();
            persist(target);
            signal(target);
        }

        void decay(LivingEntity target, long tick) {
            if (tick < nextDecay) return;
            int n = layers;
            do {
                n /= 2;
                nextDecay += period;
            } while (n > 0 && tick >= nextDecay);
            update(target, null, n);
        }

        void sample(LivingEntity target, long tick) {
            if (target instanceof ServerPlayer player && PlayerStun.active(player)) {
                // The stun cancels held input. Inventory and toss events are still real actions.
                moving=mining=false;
                held.clear();
                slot=player.getInventory().selected;
                yaw=player.getYRot();
                pitch=player.getXRot();
                crouched=player.isShiftKeyDown();
                flying=player.isFallFlying();
                return;
            }
            boolean suspended = target instanceof Mob mob && mob.isNoAi();
            if (suspended) {
                held.clear();
                yaw = target.getYHeadRot();
                pitch = target.getXRot();
                return;
            }
            boolean special = target instanceof SpellcasterIllager evoker && evoker.isCastingSpell()
                    || target instanceof Creeper creeper && creeper.getSwellDir() > 0
                    || target instanceof Ghast ghast && ghast.isCharging()
                    || target instanceof Guardian guardian && guardian.hasActiveAttackTarget();
            boolean using = target.isUsingItem() || special || IronSpells.active(target);
            if (using) lastCharging = tick;
            continuous("use", using, tick);
            if (target instanceof ServerPlayer player) {
                if (tick - lastInput > 10) moving = mining = false;
                continuous("move", moving, tick);
                continuous("mine", mining, tick);
                int selected = player.getInventory().selected;
                if (slot != selected) count("switch", tick);
                slot = selected;
            } else if (target instanceof Mob mob) {
                boolean walking = !mob.getNavigation().isDone() || mob.getMoveControl().hasWanted()
                        || Math.abs(mob.xxa) > 0.01f || Math.abs(mob.zza) > 0.01f || Math.abs(mob.yya) > 0.01f;
                if(BondControl.rooted(mob)){if(walking)struggle(mob,"move");}else continuous("move", walking, tick);
                if (target.swinging && (!swinging || target.swingTime < swingPhase)
                        && !using && tick - lastCharging > 1) count("attack", tick);
                swingPhase = target.swingTime;
                swinging = target.swinging;
            }
            if (target.isShiftKeyDown() != crouched) count("sneak", tick);
            if (target.isFallFlying() != flying) count("flight", tick);
            crouched = target.isShiftKeyDown();
            flying = target.isFallFlying();
            float head = target instanceof ServerPlayer ? target.getYRot() : target.getYHeadRot();
            if (tick - counted.getOrDefault("turn", -100L) >= HOLD
                    && Math.hypot(Mth.wrapDegrees(head - yaw), target.getXRot() - pitch) >= 30) {
                count("turn", tick);
                yaw = head;
                pitch = target.getXRot();
            }
        }
    }

    private static void clear(LivingEntity target, State state) {
        if (!WATCHED.remove(target, state)) return;
        state.removeFracture(target);
        target.getPersistentData().remove(DATA);
        state.layers = 0;
        if (!target.isRemoved()) state.signal(target);
    }

    private static State existing(LivingEntity actor) {
        if (!(actor.level() instanceof ServerLevel) || !actor.isAlive() || actor.isRemoved()
                || !actor.hasEffect(Sigils.FAIRY_EFFECT.get())) return null;
        return WATCHED.computeIfAbsent(actor, State::new);
    }

    private static int currentLayers(LivingEntity target) {
        State state = existing(target);
        if (state != null && target.level().getGameTime() >= state.nextDecay) {
            state.decay(target, target.level().getGameTime());
            state = existing(target);
        }
        return state == null ? 0 : state.layers;
    }

    /** Only a landed, primary Fairy attack may arm a fracture. */
    static void direct(LivingEntity target, ServerPlayer user, Arts arts) {
        if (!arts.has(2) || !Combat.autoTarget(user, target)) return;
        State state = existing(target);
        if (state == null) return;
        long now = target.level().getGameTime();
        state.expire(target, now);
        if (state.fracture == null && target.getPersistentData().getLong(FRACTURE_READY) <= now) {
            state.fracture = new Fracture(user, now + 80, (float) (1.25 + .75 * arts.s(2)));
            state.crackFx(target, 80);
        }
    }

    private static float backlash(float maxHealth, int layers, double bonus) {
        return (float) (Math.max(layers * Balance.minimumPerLayer.get(), (double) maxHealth * layers * Balance.healthPercentPerLayer.get() / 100.0)*(1+bonus));
    }

    private static float backlash(LivingEntity target,int layers) {
        State state=existing(target);
        return backlash(target.getMaxHealth(),layers,state==null?0:state.bonus);
    }

    static double echoRadius(double strength) { return 2 + 2 * strength; }

    // Snapshot before damage: an active Gloom field can add layers during hurt().
    static boolean hitWithBacklash(LivingEntity target, LivingEntity source, float damage, float rate) {
        int before = rate > 0 ? currentLayers(target) : 0;
        float oldDamage = before > 0 ? backlash(target, before) * rate : 0;
        if (!Combat.damage(target, source, damage)) return false;
        if (oldDamage > 0 && Combat.valid(source, target)) resolve(target, source, oldDamage);
        return true;
    }

    static boolean shoveHit(LivingEntity target, LivingEntity source, float baseDamage, Arts arts, Balance.Attack attack) {
        if (!hitWithBacklash(target, source, baseDamage, .5f)) return false;
        markHit(target, source, 1, arts, attack);
        return true;
    }

    static boolean burstHit(LivingEntity target, LivingEntity source, float baseDamage, boolean extra, Arts arts) {
        // Only the column's own terminal blast triggers backlash. Surge still adds layers.
        if (!hitWithBacklash(target, source, baseDamage, extra ? 0 : .5f)) return false;
        if (Combat.valid(source, target))
            markHit(target, source, (Balance.maxLayers.get() - currentLayers(target)) / 2, arts, extra ? Balance.Attack.SURGE : Balance.Attack.BURST);
        return true;
    }

    static boolean strike(LivingEntity target, ServerPlayer source, float baseDamage) {
        return strike(target, source, baseDamage, 0, Arts.read(source.getMainHandItem()));
    }

    /** Every landed slash (including a ricochet or second cut) can emit one pulse. */
    static boolean strike(LivingEntity target, ServerPlayer source, float baseDamage, double radius, Arts arts) {
        return strike(target,source,baseDamage,radius,arts,Balance.Attack.DIRECT);
    }
    static boolean strike(LivingEntity target, ServerPlayer source, float baseDamage, double radius, Arts arts, Balance.Attack attack) {
        ServerLevel level = source.serverLevel();
        Vec3 point = radius > 0 ? target.getBoundingBox().getCenter() : null;
        if (!hitWithBacklash(target, source, baseDamage, 1)) return false;
        markHit(target, source, 1, arts, attack);
        if (point != null && source.level() == level && source.isAlive() && !source.isRemoved())
            echo(level, source, target, point, radius, arts);
        return true;
    }

    private static void echo(ServerLevel level, ServerPlayer source, LivingEntity primary, Vec3 point, double radius, Arts arts) {
        Net.fx(level, 15, point, new Vec3(radius, 0, 0));
        AABB area = new AABB(point, point).inflate(radius + 1.e-6);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, area)) {
            if (!Combat.autoTarget(source, e) || e.isInvulnerable()
                    || e.getBoundingBox().distanceToSqr(point) > radius * radius) continue;
            // Include the primary hit's newly applied layer. Backlash never calls strike().
            int layers = currentLayers(e);
            if (layers > 0) resolve(e, source, backlash(e,layers));
            // An immune primary has already had one application attempt for this attack.
            else if (e != primary) markHit(e, source, 1, arts, Balance.Attack.ECHO);
        }
    }

    static void trigger(LivingEntity v,ServerPlayer caster){
        int layers=currentLayers(v);
        if(layers>0 && Combat.valid(caster,v))resolve(v,caster,backlash(v,layers));
    }
    static void struggle(LivingEntity v,String key){
        if(PlayerStun.active(v)||v instanceof Mob mob && mob.isNoAi())return;
        State s=existing(v);if(s==null)return;
        long now=v.level().getGameTime();
        if(now-s.counted.getOrDefault(key,-100L)>=HOLD)s.count(key,now);
    }
    static void stunPulse(Mob target, LivingEntity source) {
        int layers = currentLayers(target);
        if (layers > 0) resolve(target, source, backlash(target,layers) * .5f);
    }

    private static void resolve(LivingEntity target, LivingEntity source, float damage) {
        boolean previous = resolving;
        resolving = true;
        try {
            Combat.retaliate(target, source, damage);
        } finally {
            resolving = previous;
        }
    }

    public static void apply(LivingEntity target, LivingEntity source, int amount) {
        apply(target,source,amount,source==null ? Arts.EMPTY : Arts.read(source.getMainHandItem()));
    }

    // Only an attack that actually tries to add Fairy may deal rejection damage.
    // Passive field reactions and administrative applications never re-enter this path.
    static void markHit(LivingEntity target, LivingEntity source, int amount, Arts arts, Balance.Attack attack) {
        if (amount <= 0 || !Combat.valid(source, target) || !attack.rolls(target)) return;
        if (tryApply(target, source, amount, arts) == MarkResult.REJECTED) Combat.rejectedMark(target, source);
    }

    private enum MarkResult { SKIPPED, ADDED, REJECTED }

    static void apply(LivingEntity target, LivingEntity source, int amount, Arts arts) {
        tryApply(target, source, amount, arts);
    }

    private static MarkResult tryApply(LivingEntity target, LivingEntity source, int amount, Arts arts) {
        if (!(target.level() instanceof ServerLevel level) || !target.isAlive() || target.isRemoved() || amount <= 0)
            return MarkResult.SKIPPED;
        if (target instanceof Player && !Combat.valid(source,target)) return MarkResult.SKIPPED;
        State state = existing(target);
        if (state != null) {
            state.decay(target, level.getGameTime());
            if (!target.isAlive() || target.isRemoved() || target.level() != level) return MarkResult.SKIPPED;
            state = existing(target);
        }
        if (state == null) {
            State stale = WATCHED.get(target);
            if (stale != null) clear(target, stale);
            target.getPersistentData().remove(DATA);
            state = new State(target);
            WATCHED.put(target, state);
        }
        int before = state.layers;
        if (before >= Balance.maxLayers.get()) return MarkResult.SKIPPED;
        int n = before + Math.min(Balance.maxLayers.get() - before, amount);
        double chance = arts.stat(Stat.A05);
        if (n < Balance.maxLayers.get() && chance > 0 && level.random.nextDouble() < chance) n++;
        int oldPeriod = state.period;
        double oldBonus = state.bonus;
        state.period = arts.period();
        state.bonus = arts.stat(Stat.A03);
        if (before == 0) state.nextDecay = level.getGameTime() + state.period;
        state.update(target, source, n);
        if (state.layers > before) return MarkResult.ADDED;
        state.period = oldPeriod;
        state.bonus = oldBonus;
        if (!target.hasEffect(Sigils.FAIRY_EFFECT.get())) clear(target, state);
        return MarkResult.REJECTED;
    }

    public static void attempt(LivingEntity actor, String key) {
        if (resolving) return;
        State state = existing(actor);
        if (state != null) state.count(key, actor.level().getGameTime());
    }

    public static void input(ServerPlayer player, boolean moving, boolean mining) {
        State state = existing(player);
        if (state == null) return;
        state.lastInput = player.level().getGameTime();
        state.moving = moving;
        state.mining = mining;
        state.continuous("move", moving, state.lastInput);
        state.continuous("mine", mining, state.lastInput);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || WATCHED.isEmpty()) return;
        for (LivingEntity actor : new ArrayList<>(WATCHED.keySet())) {
            State state = WATCHED.get(actor);
            if (state == null) continue;
            if (actor.isRemoved()) {
                WATCHED.remove(actor);
                continue;
            }
            if (!actor.isAlive() || !actor.hasEffect(Sigils.FAIRY_EFFECT.get())) {
                clear(actor, state);
                continue;
            }
            ServerLevel level = (ServerLevel) actor.level();
            long tick = level.getGameTime();
            // A PvP rule or team can change after the mark lands. Never let an absent
            // source turn a protected player hit into anonymous environmental damage.
            if (actor instanceof Player && (state.owner == null
                    || !(level.getEntity(state.owner) instanceof ServerPlayer source)
                    || !Combat.valid(source,actor))) {
                actor.removeEffect(Sigils.FAIRY_EFFECT.get());
                if (!actor.hasEffect(Sigils.FAIRY_EFFECT.get())) clear(actor,state);
                else state.due.clear();
                continue;
            }
            state.layers = Math.min(state.layers, Balance.maxLayers.get());
            if (state.basePeriod != Balance.halfLifeTicks.get()) {
                state.period = (int)Math.round(Balance.halfLifeTicks.get() * Mth.clamp(state.period/(double)state.basePeriod,1,1.8));
                state.basePeriod = Balance.halfLifeTicks.get();
                state.nextDecay = Math.min(state.nextDecay,tick+state.period);
                state.legacy = true;
            }
            if (tick >= state.nextDecay) {
                state.decay(actor, tick);
                if (state.layers == 0 || WATCHED.get(actor) != state) continue;
            } else if (state.legacy || actor.getEffect(Sigils.FAIRY_EFFECT.get()).getAmplifier() >= Balance.maxLayers.get()) {
                // Replace old amplifier and duration together, including marks saved before this update.
                state.update(actor, null, state.layers);
            }
            state.expire(actor, tick);
            state.sample(actor, tick);
            if (state.due.isEmpty()) continue;
            // Independent actions each produce their own cancellable damage event.
            for (int i = 0, size = state.due.size(); i < size && actor.isAlive() && !actor.isRemoved(); i++) {
                if (WATCHED.get(actor) != state || !actor.hasEffect(Sigils.FAIRY_EFFECT.get())) break;
                Action action = state.due.get(i);
                LivingEntity owner = action.owner!=null && level.getEntity(action.owner) instanceof LivingEntity l?l:null;
                float amount = backlash(actor.getMaxHealth(), action.layers,action.bonus);
                Fracture crack = state.fracture;
                if (crack != null && crack == action.fracture && FairyArts.active(level, crack.caster, actor)) {
                    state.fracture = null;
                    actor.getPersistentData().putLong(FRACTURE_READY, tick + 60);
                    state.crackFx(actor, -1);
                    resolve(actor, crack.caster, amount * crack.multiplier);
                } else {
                    resolve(actor, owner, amount);
                }
            }
            state.due.clear();
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        WATCHED.clear();
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof LivingEntity actor)) return;
        WATCHED.remove(actor);
        if (actor instanceof ServerPlayer) WATCHED.forEach((target, state) -> {
            if (state.fracture != null && state.fracture.caster == actor) state.removeFracture(target);
        });
    }

    @SubscribeEvent
    public static void spawn(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (event.getEntity() instanceof LivingEntity actor) {
            existing(actor);
        } else if (event.getEntity() instanceof Projectile shot && !event.loadedFromDisk() && !WATCHED.isEmpty()
                && shot.getOwner() instanceof LivingEntity shooter) {
            State state = existing(shooter);
            if (state == null) return;
            long tick = level.getGameTime();
            if (shooter.isUsingItem() || tick - state.lastCharging <= 2
                    || tick - state.counted.getOrDefault("use", -100L) <= 1) return;
            state.count("attack", tick);
        }
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity().level() instanceof ServerLevel)) return;
        if (event.getTarget() instanceof LivingEntity actor) {
            State state = existing(actor);
            if (state != null) {
                state.signal(actor);
                if (state.fracture != null) state.crackFx(actor, Math.max(0, state.fracture.until - actor.level().getGameTime()));
            }
        }
    }

    @SubscribeEvent
    public static void externallyAdded(MobEffectEvent.Added event) {
        LivingEntity actor = event.getEntity();
        if (!(actor.level() instanceof ServerLevel level)
                || event.getEffectInstance().getEffect() != Sigils.FAIRY_EFFECT.get()) return;
        State stale = WATCHED.get(actor);
        if (stale!=null && stale.updating) return;
        if (event.getOldEffectInstance() == null && stale != null) clear(actor, stale);
        State state = WATCHED.computeIfAbsent(actor, State::new);
        if (event.getOldEffectInstance() == null) state.nextDecay = level.getGameTime() + state.period;
        state.layers = Math.max(state.layers, Mth.clamp(event.getEffectInstance().getAmplifier() + 1, 1, Balance.maxLayers.get()));
        if (event.getEffectSource() != null) state.owner = event.getEffectSource().getUUID();
        state.persist(actor);
        state.signal(actor);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void attack(AttackEntityEvent event) {
        if (PlayerStun.active(event.getEntity())) return;
        attempt(event.getEntity(), "attack");
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void melee(LivingAttackEvent event) {
        DamageSource hit = event.getSource();
        if (hit.getDirectEntity() instanceof Mob mob && hit.getEntity() == mob
                && (hit.is(DamageTypes.MOB_ATTACK) || hit.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                || hit.is(DamageTypes.STING))) attempt(mob, "attack");
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void interact(PlayerInteractEvent event) {
        if (PlayerStun.active(event.getEntity())) return;
        if (event instanceof PlayerInteractEvent.LeftClickBlock block) {
            if (!(event.getEntity().getMainHandItem().getItem() instanceof Sigils.Sigil) && block.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START)
                attempt(event.getEntity(), "mine");
        } else if (!(event instanceof PlayerInteractEvent.LeftClickEmpty) && !(event.getItemStack().getItem() instanceof Sigils.Sigil)) {
            attempt(event.getEntity(), "use");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void startUsing(LivingEntityUseItemEvent.Start event) {
        if (PlayerStun.active(event.getEntity())) return;
        State state = existing(event.getEntity());
        if (state != null) state.beginUse(event.getEntity().level().getGameTime());
    }

    @SubscribeEvent
    public static void jump(LivingEvent.LivingJumpEvent event) {
        attempt(event.getEntity(), "jump");
    }

    @SubscribeEvent
    public static void swap(LivingSwapItemsEvent.Hands event) {
        attempt(event.getEntity(), "swap");
    }

    @SubscribeEvent
    public static void toss(ItemTossEvent event) {
        attempt(event.getPlayer(), "drop");
    }

    @SubscribeEvent
    public static void mount(EntityMountEvent event) {
        if (event.getEntityMounting() instanceof LivingEntity living) attempt(living, "mount");
    }

    @SubscribeEvent
    public static void teleport(EntityTeleportEvent.EnderEntity event) {
        attempt(event.getEntityLiving(), "teleport");
    }
}
