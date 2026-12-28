package dev.binah.sigils;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

record PrisonFrame(int kind,int id,int owner,ResourceLocation dimension,Vec3 center,float radius,float height,
                   float yaw,long start,long end,long tick,int target,Vec3 point,Vec3 normal,boolean barred){
    static final int FALL_TICKS=6;
    static final int FIELD=0,REMOVE=1,HIT=2,RAIN=3,LINK=4;
    private static Vec3 vec(FriendlyByteBuf b){return new Vec3(b.readDouble(),b.readDouble(),b.readDouble());}
    private static void put(FriendlyByteBuf b,Vec3 p){b.writeDouble(p.x);b.writeDouble(p.y);b.writeDouble(p.z);}
    void write(FriendlyByteBuf b){
        b.writeByte(kind);b.writeVarInt(id);b.writeVarInt(owner);b.writeResourceLocation(dimension);put(b,center);
        b.writeFloat(radius);b.writeFloat(height);b.writeFloat(yaw);b.writeLong(start);b.writeLong(end);b.writeLong(tick);
        b.writeVarInt(target);put(b,point);put(b,normal);b.writeBoolean(barred);
    }
    static PrisonFrame read(FriendlyByteBuf b){return new PrisonFrame(b.readUnsignedByte(),b.readVarInt(),b.readVarInt(),b.readResourceLocation(),vec(b),b.readFloat(),b.readFloat(),b.readFloat(),b.readLong(),b.readLong(),b.readLong(),b.readVarInt(),vec(b),vec(b),b.readBoolean());}
}
