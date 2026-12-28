package dev.binah.sigils;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

/** The render workers read an immutable snapshot. No edits to the level or light engine. */
public final class PillarLight {
    private record Lamp(Vec3 at,int power,long expiry){}
    private static final Lamp[] NONE=new Lamp[0];
    private static volatile Lamp[] snapshot=NONE;
    private static final List<Lamp> blasts=new ArrayList<>();

    private static ClientLevel level;
    static void reset(ClientLevel l){snapshot=NONE;blasts.clear();level=l;}
    static void burst(Vec3 pos,boolean extra){
        if(level==null||!Amber.SPEC.isLoaded()||!Amber.lights.get())return;
        if(blasts.size()>=8)blasts.remove(0);
        blasts.add(new Lamp(pos,extra?11:15,level.getGameTime()+10));
    }
    static void update(Minecraft mc){
        if(level==null||mc.player==null)return;
        long now=level.getGameTime();if((now&1)!=0)return;
        blasts.removeIf(t->t.expiry<=now);
        List<Lamp> next=new ArrayList<>();
        if(Amber.SPEC.isLoaded()&&Amber.lights.get()){
            Vec3 eye=mc.gameRenderer.getMainCamera().getPosition();
            for(var l:blasts)if(l.at.distanceToSqr(eye)<40*40)next.add(new Lamp(l.at,(int)Math.min(l.power,2*(l.expiry-now)),0));
            for(var e:level.entitiesForRendering())if(e instanceof PillarEntity p && !p.isRemoved()&&p.distanceToSqr(eye)<40*40){
                if(next.size()>=8)break;
                next.add(new Lamp(p.position().subtract(p.getDeltaMovement().normalize().scale(1.3)),12,0));
            }
        }else blasts.clear();
        if(next.isEmpty()&&snapshot.length==0)return;
        Lamp[] old=snapshot,current=next.isEmpty()?NONE:next.toArray(Lamp[]::new);
        if(Arrays.equals(old,current))return;
        var sections=new HashSet<SectionPos>();
        for(var l:old)if(!next.contains(l))dirty(sections,l);
        for(var l:current)if(!Arrays.asList(old).contains(l))dirty(sections,l);
        snapshot=current;
        for(var s:sections)mc.levelRenderer.setSectionDirty(s.x(),s.y(),s.z());
    }
    private static void dirty(Set<SectionPos> sections,Lamp l){
            var p=l.at;double r=l.power/3.+1;
            for(int x=SectionPos.blockToSectionCoord(p.x-r);x<=SectionPos.blockToSectionCoord(p.x+r);x++)
            for(int y=SectionPos.blockToSectionCoord(p.y-r);y<=SectionPos.blockToSectionCoord(p.y+r);y++)
            for(int z=SectionPos.blockToSectionCoord(p.z-r);z<=SectionPos.blockToSectionCoord(p.z+r);z++)sections.add(SectionPos.of(x,y,z));

    }
    public static boolean active(){return snapshot.length!=0;}
    public static int apply(BlockPos p,int packed){
        Lamp[] current=snapshot;if(current.length==0)return packed;
        int block=packed&255;if(block>=240)return packed;
        for(var l:current){double d=l.at.distanceToSqr(p.getX()+.5,p.getY()+.5,p.getZ()+.5);
            if(d<25)block=Math.max(block,(int)(16*(l.power-3*Math.sqrt(d))));}
        return (packed&~255)|block;
    }
}
