package dev.binah.sigils;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/** Server snapshots. No client-supplied target, timestamps or coordinates. */
record BondFrame(int id,int type,int caster,int target,long tick,int age,int duration,Vec3 center,
                 float yaw,float radius,int value,int reason) {
    static final int AIM=0, PREVIEW=1, LOCK=2, SNARE=3, MAIN=4, GATE=5, CLASP=6, CUT=7,
            FRACTURE=8, COMBINE=9, SNAP=10, WALL=11, RELEASE=12, CONTROL=13, TIMER=14,
            CHARGE=15, CLOSE=16, TETHER=17, SPELL=18;
    static final int DESCENT=4, TETHER_TRAVEL=3, STRIKE_TICKS=DESCENT+11;
    static final int LIVE=0, CANCEL=1, FINISH=2, BREAK=3, CLEAR=4;
    void write(FriendlyByteBuf b){
        b.writeVarInt(id); b.writeByte(type); b.writeVarInt(caster); b.writeVarInt(target); b.writeLong(tick);
        b.writeVarInt(age); b.writeVarInt(duration); b.writeDouble(center.x); b.writeDouble(center.y); b.writeDouble(center.z);
        b.writeFloat(yaw); b.writeFloat(radius); b.writeVarInt(value); b.writeByte(reason);
    }
    static BondFrame read(FriendlyByteBuf b){
        return new BondFrame(b.readVarInt(),b.readUnsignedByte(),b.readVarInt(),b.readVarInt(),b.readLong(),
                b.readVarInt(),b.readVarInt(),new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),
                b.readFloat(),b.readFloat(),b.readVarInt(),b.readUnsignedByte());
    }
}
