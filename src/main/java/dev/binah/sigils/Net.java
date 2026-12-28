package dev.binah.sigils;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;

/** Clients only send inputs. Targets, movement, hits and cooldowns are resolved server-side. */
final class Net {
    private static final String VERSION="9";
    static final int FAIRY_LEFT=9, FAIRY_RIGHT=10;
    static final int HAND=23, HAND_SLASH=0, HAND_SHOVE=1, HAND_FIRE=2, HAND_LOCK=3,HAND_CHAIN=4,HAND_CLOSE=5,HAND_RELEASE=6;
    // A discriminator in the previously unused scale of FX 5. The wire format stays unchanged.
    static final float SHOVE_WALL=-1f;
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(Sigils.id("events"),()->VERSION,VERSION::equals,VERSION::equals);
    private record Action(int kind,int slot) {}
    private record Effect(int kind, Vec3 from, Vec3 to, float scale, SlashPattern.Style style) {
        void encode(FriendlyByteBuf buf) {
            buf.writeByte(kind);
            put(buf, from);
            put(buf, to);
            buf.writeFloat(scale);
            if (kind == 0 || kind == 1) {
                buf.writeLong(style.seed());
                buf.writeShort(style.shape() * 360 + style.heading());
            }
        }
        static Effect decode(FriendlyByteBuf buf) {
            int kind = buf.readUnsignedByte();
            Vec3 from = get(buf), to = get(buf);
            float scale = buf.readFloat();
            SlashPattern.Style style = null;
            if (kind == 0 || kind == 1) {
                long seed = buf.readLong();
                int start = buf.readUnsignedShort();
                style = new SlashPattern.Style(seed, start / 360, start % 360);
            }
            return new Effect(kind, from, to, scale, style);
        }
    }
    static void init() {
        CHANNEL.messageBuilder(Action.class,0,NetworkDirection.PLAY_TO_SERVER)
            .encoder((m,b)->b.writeByte(m.kind).writeByte(m.slot))
            .decoder(b->new Action(b.readUnsignedByte(),b.readUnsignedByte()))
            .consumerMainThread((m,ctx)->{
                ServerPlayer p=ctx.get().getSender();
                if (p==null || !p.isAlive() || p.isSpectator() || p.isRemoved()) return;
                if (PlayerStun.active(p) && m.kind!=8) return;
                if (m.kind==0) {
                    if (p.containerMenu==p.inventoryMenu && m.slot==p.getInventory().selected && p.getMainHandItem().getItem() instanceof Sigils.Sigil) Combat.left(p);
                } else if (m.kind==FAIRY_LEFT || m.kind==FAIRY_RIGHT) {
                    if (m.slot==p.getInventory().selected && p.containerMenu==p.inventoryMenu)
                        Combat.slash(p,m.kind==FAIRY_RIGHT);
                } else if(m.kind==11 && m.slot==p.getInventory().selected && Bonds.root(p)){
                    FairyActions.struggle(p,"jump");
                } else if (p.hasEffect(Sigils.FAIRY_EFFECT.get())) {
                    switch (m.kind) {
                        case 1 -> FairyActions.attempt(p,"attack");
                        case 2 -> FairyActions.attempt(p,"use");
                        case 3 -> FairyActions.attempt(p,"jump");
                        case 4,5,6,7 -> FairyActions.input(p,(m.kind&1)!=0,(m.kind&2)!=0);
                        case 8 -> FairyActions.attempt(p,"container");
                    }
                }
            }).add();
        CHANNEL.messageBuilder(PrisonFrame.class,3,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PrisonFrame::write).decoder(PrisonFrame::read)
                .consumerMainThread((m,ctx)->PrisonView.receive(m)).add();
        CHANNEL.messageBuilder(BondFrame.class,2,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BondFrame::write).decoder(BondFrame::read)
                .consumerMainThread((m,ctx)->BondClient.receive(m)).add();
        CHANNEL.messageBuilder(Effect.class,1,NetworkDirection.PLAY_TO_CLIENT)
            .encoder(Effect::encode)
            .decoder(Effect::decode)
            .consumerMainThread((m,ctx)->Visuals.play(m.kind,m.from,m.to,m.scale,m.style)).add();
    }
    static void to(ServerPlayer p,PrisonFrame frame){
        if(p.connection!=null && !p.isRemoved())CHANNEL.send(PacketDistributor.PLAYER.with(()->p),frame);
    }
    static void to(ServerPlayer p,BondFrame frame){
        if(p.connection!=null && !p.isRemoved())CHANNEL.send(PacketDistributor.PLAYER.with(()->p),frame);
    }
    static void follow(net.minecraft.world.entity.LivingEntity v,BondFrame frame){
        if(v instanceof ServerPlayer p && p.connection==null)return;
        if(!v.isRemoved())CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->v),frame);
    }
    private static void put(FriendlyByteBuf buf,Vec3 p){buf.writeDouble(p.x).writeDouble(p.y).writeDouble(p.z);}
    private static Vec3 get(FriendlyByteBuf b){return new Vec3(b.readDouble(),b.readDouble(),b.readDouble());}
    static void input(int kind,int slot) { CHANNEL.sendToServer(new Action(kind,slot)); }
    static void hand(ServerPlayer user, int action) {
        hand(user,action,0);
    }
    static void hand(ServerPlayer user, int action, int projectile) {
        // The confirmed main projectile is the only one that inherits the charge pose.
        Vec3 owner = new Vec3(user.getId(), action, user.getInventory().selected);
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->user),
                new Effect(HAND, new Vec3(projectile,0,0), owner, 1, null));
    }
    static void fx(ServerLevel level,int type,Vec3 start,Vec3 end) {
        fx(level,type,start,end,1);
    }
    static void slash(ServerLevel level, boolean mirror, Vec3 start, Vec3 end, double scale, SlashPattern.Style style) {
        broadcast(level, new Effect(mirror ? 1 : 0, start, end, (float)scale, style));
    }
    static void fx(ServerLevel level,int type,Vec3 start,Vec3 end,double scale) {
        broadcast(level, new Effect(type,start,end,(float)scale,null));
    }
    private static void broadcast(ServerLevel level, Effect fx) {
        Vec3 start = fx.from;
        CHANNEL.send(PacketDistributor.NEAR.with(()->new PacketDistributor.TargetPoint(start.x,start.y,start.z,128,level.dimension())),fx);
    }
}
