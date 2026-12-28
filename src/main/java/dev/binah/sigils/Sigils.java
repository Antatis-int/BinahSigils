package dev.binah.sigils;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.*;
import java.util.List;

@Mod(Sigils.ID)
public final class Sigils {
    public static final String ID = "binah_sigils";
    public static final String LOOT_CATEGORY = "binah_sigil";
    public static final int CHARGE_TICKS = 50;
    public static final int FAIRY_COOLDOWN = 20;
    public static final int MAX_LAYERS = 13;
    public static final int DECAY_TICKS = 140;
    public static final int FAIRY_BOUNCES = 2;
    public static final double SLASH_RADIUS = 2.0;
    public static final float WALL_RADIUS = .30f;
    static ResourceLocation id(String path) { return new ResourceLocation(ID, path); }
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ID);
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, ID);
    public static final RegistryObject<Item> FAIRY = ITEMS.register("fairy", () -> new Sigil(Kind.FAIRY));
    public static final RegistryObject<Item> PILLAR = ITEMS.register("pillar", () -> new Sigil(Kind.PILLAR));
    public static final RegistryObject<Item> LOCK=ITEMS.register("lock",()->new Sigil(Kind.LOCK));
    public static final RegistryObject<Item> CHAIN=ITEMS.register("chain",()->new Sigil(Kind.CHAIN));
    public enum Kind { FAIRY,PILLAR,LOCK,CHAIN;
        public boolean bond(){return this==LOCK || this==CHAIN;}
        String key(){return name().toLowerCase(java.util.Locale.ROOT);}
    }
    public static Kind kind(ItemStack stack){return stack.getItem() instanceof Sigil s?s.kind:null;}
    public static boolean bond(ItemStack stack){var kind=kind(stack);return kind!=null && kind.bond();}
    private static RegistryObject<MobEffect> control(String id,int color){
        return EFFECTS.register(id,()->new MobEffect(MobEffectCategory.HARMFUL,color){});
    }
    public static final RegistryObject<MobEffect> LOCKDOWN=EFFECTS.register("lockdown",()->new MobEffect(MobEffectCategory.HARMFUL,0xFFA83A){
        private static final java.util.UUID SPEED=java.util.UUID.fromString("f37031a6-3c20-461d-935b-30d6cc9fdc4e");
        @Override public void addAttributeModifiers(LivingEntity v,net.minecraft.world.entity.ai.attributes.AttributeMap attributes,int amplifier){
            if(v instanceof Player){
                var speed=v.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);
                if(speed!=null && speed.getModifier(SPEED)==null)speed.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(SPEED,"Lockdown attack speed",-Balance.attackPenalty.get()/100,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
        }
        @Override public void removeAttributeModifiers(LivingEntity v,net.minecraft.world.entity.ai.attributes.AttributeMap attributes,int amplifier){
            if(v instanceof Player){var speed=v.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED);if(speed!=null)speed.removeModifier(SPEED);}
        }
    }), BIND=control("bind",0xBF832D),
            SNARE=control("chain_snare",0xDAB265), SEAL=control("seal",0xFFE58B), SILENCE=control("silence",0x987240);
    public static final RegistryObject<MobEffect> FAIRY_EFFECT = EFFECTS.register("fairy", () -> new MobEffect(MobEffectCategory.HARMFUL, 0xE4AE46) {});
    public static final RegistryObject<MobEffect> STUN_EFFECT = EFFECTS.register("stun", () -> new MobEffect(MobEffectCategory.HARMFUL, 0xFFCC63) {});
    public static final RegistryObject<EntityType<PillarEntity>> PILLAR_ENTITY = ENTITIES.register("pillar", () -> EntityType.Builder.<PillarEntity>of(PillarEntity::new, MobCategory.MISC)
            .sized(2 * WALL_RADIUS, 2 * WALL_RADIUS).fireImmune().noSave().clientTrackingRange(10).updateInterval(1).build(ID+":pillar"));
    public Sigils() {
        var context = FMLJavaModLoadingContext.get();
        IEventBus bus = context.getModEventBus();
        SigilRecipes.register(context);
        Balance.register(context);
        ITEMS.register(bus); EFFECTS.register(bus); ENTITIES.register(bus);
        SigilSounds.register(bus);
        bus.addListener(this::tab);
        Arts.register(bus);
        Net.init(); MinecraftForge.EVENT_BUS.register(PlayerStun.class);
        FairyActions.register(); MinecraftForge.EVENT_BUS.register(Combat.class);
        MinecraftForge.EVENT_BUS.register(FairyArts.class);
        MinecraftForge.EVENT_BUS.register(Barrage.class);
        MinecraftForge.EVENT_BUS.register(Interception.class);
        MinecraftForge.EVENT_BUS.register(PillarEffects.class);
        MinecraftForge.EVENT_BUS.register(FairySeekers.class);
        Bonds.register();
        if (FMLEnvironment.dist == Dist.CLIENT) SigilClient.register(bus);
    }
    private void tab(BuildCreativeModeTabContentsEvent e) {
        if (e.getTabKey().equals(CreativeModeTabs.COMBAT)) { e.accept(FAIRY.get()); e.accept(PILLAR.get()); e.accept(LOCK.get()); e.accept(CHAIN.get()); }
    }
    static final class Sigil extends Item {
        final Kind kind;
        Sigil(Kind kind) { super(new Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()); this.kind=kind; }
        @Override public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) { return false; }
        @Override public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) { return true; }
        @Override public int getUseDuration(ItemStack stack) { return switch(kind){case FAIRY -> 0; case PILLAR -> Arts.read(stack).charge(); case LOCK -> Arts.read(stack).lockCharge(); case CHAIN -> Balance.sealCharge.get();}; }
        @Override public UseAnim getUseAnimation(ItemStack stack) { return kind==Kind.FAIRY ? UseAnim.NONE : UseAnim.BOW; }
        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (hand != InteractionHand.MAIN_HAND || player.isSpectator() || !player.isAlive() || PlayerStun.active(player)
                    || player.isUsingItem() || player.getCooldowns().isOnCooldown(this))
                return InteractionResultHolder.fail(stack);
            if (kind!=Kind.FAIRY && level.isClientSide && BondClient.cooling(stack,true))return InteractionResultHolder.fail(stack);
            if (kind.bond()) return Bonds.start(player,stack,kind);
            if (kind==Kind.PILLAR) {
                if(player instanceof ServerPlayer sp && Bonds.left(sp,Bonds.PILLAR_RIGHT)>0)return InteractionResultHolder.fail(stack);
                if (player instanceof ServerPlayer sp) FairyActions.attempt(sp, "use");
                player.startUsingItem(hand);
                if (player instanceof ServerPlayer sp && sp.isUsingItem()) Barrage.begin(sp,stack);
            } else if (player instanceof ServerPlayer sp) Combat.slash(sp, true);
            // Swing is acknowledged from the server. Holding RMB must not duplicate a cast.
            return InteractionResultHolder.consume(stack);
        }
        @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
            if (kind.bond() && entity instanceof ServerPlayer caster) Bonds.finish(caster,stack);
            if (kind==Kind.PILLAR && entity instanceof ServerPlayer p && p.isAlive() && !p.isSpectator() && !PlayerStun.active(p) && p.getMainHandItem()==stack
                    && p.getUseItem()==stack && p.getUseItemRemainingTicks()<=0 && !p.getCooldowns().isOnCooldown(this) && Bonds.left(p,Bonds.PILLAR_RIGHT)==0) {
                Bonds.timer(p,Bonds.PILLAR_RIGHT,BondCooldown.custom(p,Arts.read(stack).cooldown(Balance.pillarCooldown.get())));
                PillarEntity.fire(p);
                Combat.afterRelease(p);
            }
            return stack;
        }
        private Component hint(int number,double... values) {
            Object[] args=new Object[values.length];
            for (int i=0;i<values.length;i++) args[i]=java.math.BigDecimal.valueOf(Math.round(values[i]*10000),4)
                    .stripTrailingZeros().toPlainString();
            return Component.translatable(getDescriptionId()+".hint"+number,args)
                    .withStyle(number==1?net.minecraft.ChatFormatting.GOLD:net.minecraft.ChatFormatting.GRAY);
        }
        @Override public void appendHoverText(ItemStack stack, Level world, List<Component> lines, TooltipFlag flags) {
            Arts a=Arts.read(stack);
            if(kind==Kind.LOCK){
                lines.add(hint(1,a.leftRange(kind),a.damage(Balance.lockDamage.get(),Stat.D03),a.damage(Balance.claspDamage.get(),Stat.D03),a.cooldown(Balance.lockCooldown.get())/20d,a.bindPercent()));
                lines.add(hint(2,Balance.prisonRange.get(),a.lockCharge()/20d,a.fieldRadius(),Balance.prisonHeight.get(),a.fieldDuration()/20d,a.cooldown(Balance.prisonCooldown.get())/20d));
                lines.add(hint(6,a.fieldPeriod()/20d,Balance.rainCount.get(),Balance.rainRadius.get(),a.damage(Balance.rainDamage.get(),Stat.D10)));
                lines.add(hint(9,Balance.jointInterval.get()/20d,Balance.jointMultiplier.get(),Balance.snareExtension.get()/20d,Balance.snareCap.get()));
                lines.add(hint(3,a.lockDuration(false)/20d,a.lockDuration(true)/20d,a.absorption()));
                lines.add(hint(7,Balance.bindTicks.get()/20d,Balance.healPenalty.get(),Balance.attackPenalty.get()));lines.add(hint(8,Balance.cooldownMultiplier.get(),Balance.zeroCooldown.get()/20d));
                lines.add(hint(4,a.fractureRadius()));
                lines.add(hint(5,Balance.combinePercent.get()));
            } else if(kind==Kind.CHAIN){
                lines.add(hint(1,a.leftRange(kind),Balance.snareRadius.get(),a.damage(Balance.snareDamage.get()),a.snareDuration(false)/20d,a.snareDuration(true)/20d,a.cooldown(Balance.snareCooldown.get())/20d));
                lines.add(hint(2,Balance.snareStun.get()/20d,a.damage(Balance.interruptDamage.get(),Stat.E03),Balance.snareCap.get()));
                lines.add(hint(8,Balance.sealRange.get(),Balance.sealCharge.get()/20d,Balance.markAt()/20d));
                lines.add(hint(3,a.sealRadius(),Balance.sealHeight.get(),a.sealCount(),Balance.sealCooldown.get()/20d));
                lines.add(hint(6,Balance.selfTicks()/20d,a.chainBudget()));
                lines.add(hint(7,Balance.sealStun.get()/20d,Balance.landDistance.get()));
                lines.add(hint(4,a.damage(Balance.mainHit.get()),a.damage(Balance.mainPulse.get(),Stat.E06),a.damage(Balance.mainFinish.get(),Stat.E07),a.damage(Balance.otherHit.get()),a.damage(Balance.otherPulse.get(),Stat.E06),a.damage(Balance.otherFinish.get(),Stat.E07),Balance.sealDuration.get()/20d));
                lines.add(hint(5,Balance.breakDistance.get(),a.damage(Balance.breakWallDamage.get(),Stat.E08)));
            } else if (kind==Kind.PILLAR) {
                lines.add(hint(1,a.shoveRange(),Balance.shoveAngle.get(),a.cooldown(Balance.shoveCooldown.get())/20d));
                lines.add(hint(2,a.charge()/20d,Balance.pillarSpeed.get()*(1+a.stat(Stat.C02)),Balance.pillarRange.get(),a.cooldown(Balance.pillarCooldown.get())/20d));
                lines.add(hint(8,a.grabRadius()));
                lines.add(hint(3,PillarEffects.surgeRadius(0,a),a.seekers(),Balance.seekerRange.get()));
                lines.add(hint(7));
                lines.add(hint(4,Balance.maxLayers.get()));
                lines.add(hint(5,a.stun()/20d));
                lines.add(hint(9,Balance.playerStun.get()/20d));
                lines.add(hint(6,a.damage(Balance.contactDamage.get(),Stat.C04),a.damage(Balance.dragDamage.get(),Stat.C04),a.damage(Balance.burstDamage.get(),Stat.C06),a.damage(Balance.seekerDamage.get()),Balance.dragInterval.get()));
            } else {
                lines.add(hint(1,a.cooldown(Balance.fairyCooldown.get())/20d,a.range(),2*a.slashRadius(),a.damage(Balance.directDamage.get(),Stat.B01)));
                lines.add(hint(2,a.bounces(),a.hop(),a.damage(Balance.bounceDamage.get(),Stat.B04)));
                lines.add(hint(3,Balance.maxLayers.get(),a.period()/20d));
                lines.add(hint(4,Balance.healthPercentPerLayer.get()*(1+a.stat(Stat.A03)),Balance.minimumPerLayer.get()*(1+a.stat(Stat.A03))));
            }
            lines.add(Component.translatable("item.binah_sigils.damage").withStyle(net.minecraft.ChatFormatting.GOLD));
            lines.add(Component.translatable("item.binah_sigils.rejected",Balance.rejectionPercent.get()).withStyle(net.minecraft.ChatFormatting.GRAY));
            lines.add(Component.translatable("item.binah_sigils.common").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        }
    }
}
