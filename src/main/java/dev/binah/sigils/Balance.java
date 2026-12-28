package dev.binah.sigils;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraft.world.entity.LivingEntity;

/** Per-save, server-authoritative base values. Never snapshot a config value at class load. */
final class Balance {
    private static final ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

    static { b.comment("妖灵效果。百分数填 1 表示 1%，时间按游戏刻填写（20 刻 = 1 秒）。").push("fairyEffect"); }
    static final ForgeConfigSpec.DoubleValue healthPercentPerLayer = b.comment("每层按最大生命值造成的伤害百分比，与每层最低伤害取较大值").defineInRange("healthPercentPerLayer", 1.0, 0, 100);
    static final ForgeConfigSpec.DoubleValue minimumPerLayer = b.comment("每层最低伤害（点）").defineInRange("minimumPerLayer", 1.0, 0, 100000);
    static final ForgeConfigSpec.IntValue maxLayers = b.comment("妖灵最大层数").defineInRange("maxLayers", 13, 1, 128);
    static final ForgeConfigSpec.IntValue halfLifeTicks = b.comment("基础减半间隔，向下取整，神化持续时间加成另算").defineInRange("halfLifeTicks", 140, 1, 72000);
    static final ForgeConfigSpec.DoubleValue rejectionPercent = b.comment("目标拒绝妖灵时的补偿伤害（最大生命百分比），概率未命中不触发").defineInRange("rejectionPercent", 2.5, 0, 100);
    static { b.pop(); }

    static { b.comment("妖灵法阵").push("fairy"); }
    static final ForgeConfigSpec.IntValue fairyCooldown = b.comment("连发冷却（刻）").defineInRange("fairyCooldown", 20, 1, 72000);
    static final ForgeConfigSpec.DoubleValue directDamage = b.comment("直击伤害（点）").defineInRange("directDamage", 4.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue slashRange = b.comment("直线射程（格）").defineInRange("slashRange", 30.0, 1, 128);
    static final ForgeConfigSpec.DoubleValue slashRadius = b.comment("斩击半径（格）").defineInRange("slashRadius", 2.0, 0.1, 12);
    static final ForgeConfigSpec.IntValue bounceCount = b.comment("弹射次数").defineInRange("bounceCount", 2, 0, 16);
    static final ForgeConfigSpec.DoubleValue bounceRange = b.comment("每跳距离（格）").defineInRange("bounceRange", 10.0, 1, 64);
    static final ForgeConfigSpec.DoubleValue bounceDamage = b.comment("弹射伤害（点）").defineInRange("bounceDamage", 2.0, 0.01, 100000);
    static { b.pop(); }

    static { b.comment("柱法阵").push("pillar"); }
    static final ForgeConfigSpec.IntValue shoveCooldown = b.comment("推击冷却（刻）").defineInRange("shoveCooldown", 120, 1, 72000);
    static final ForgeConfigSpec.DoubleValue shoveRange = b.comment("推击距离（格）").defineInRange("shoveRange", 9.0, 1, 48);
    static final ForgeConfigSpec.DoubleValue shoveAngle = b.comment("推击扇形角度（度）").defineInRange("shoveAngle", 150.0, 10, 360);
    static final ForgeConfigSpec.DoubleValue shoveDamage = b.comment("推击伤害（点）").defineInRange("shoveDamage", 2.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue shovePower = b.comment("推击水平速度（格/刻）").defineInRange("shovePower", 1.47, 0.01, 5);
    static final ForgeConfigSpec.DoubleValue wallDamage = b.comment("推击撞墙追加伤害（点）").defineInRange("wallDamage", 6.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue mobStun = b.comment("撞墙暂停生物 AI（刻）").defineInRange("mobStun", 100, 1, 72000);
    static final ForgeConfigSpec.IntValue playerStun = b.comment("撞墙击晕玩家（刻）").defineInRange("playerStun", 100, 1, 72000);
    static final ForgeConfigSpec.IntValue pillarCooldown = b.comment("右键冷却（刻）").defineInRange("pillarCooldown", 160, 1, 72000);
    static final ForgeConfigSpec.IntValue pillarCharge = b.comment("蓄力时间（刻）").defineInRange("pillarCharge", 50, 2, 1200);
    static final ForgeConfigSpec.DoubleValue pillarSpeed = b.comment("飞行速度（格/秒）").defineInRange("pillarSpeed", 20.0, 1, 60);
    static final ForgeConfigSpec.DoubleValue pillarRange = b.comment("最大飞行距离（格）").defineInRange("pillarRange", 100.0, 1, 256);
    static final ForgeConfigSpec.DoubleValue grabRadius = b.comment("吸附半径（格）").defineInRange("grabRadius", 1.25, 0.1, 8);
    static final ForgeConfigSpec.DoubleValue contactDamage = b.comment("接触伤害（点）").defineInRange("contactDamage", 4.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue dragDamage = b.comment("吸附伤害（点）").defineInRange("dragDamage", 1.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue dragInterval = b.comment("吸附伤害间隔（刻）").defineInRange("dragInterval", 5, 1, 200);
    static final ForgeConfigSpec.DoubleValue burstRadius = b.comment("终爆基础半径（格）").defineInRange("burstRadius", 7.0, 1, 24);
    static final ForgeConfigSpec.DoubleValue burstDamage = b.comment("终爆伤害（点）").defineInRange("burstDamage", 8.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue seekerCount = b.comment("追击数量").defineInRange("seekerCount", 3, 0, 24);
    static final ForgeConfigSpec.DoubleValue seekerRange = b.comment("追击索敌半径（格）").defineInRange("seekerRange", 15.0, 1, 48);
    static final ForgeConfigSpec.DoubleValue seekerDamage = b.comment("追击伤害（点）").defineInRange("seekerDamage", 4.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue gloomInterval = b.comment("黯胧周期伤害间隔（刻）").defineInRange("gloomInterval", 40, 1, 72000);
    static final ForgeConfigSpec.DoubleValue miniDamage = b.comment("暴虐之碑副柱伤害（点）").defineInRange("miniDamage", 4.0, 0.01, 100000.0);
    static final ForgeConfigSpec.DoubleValue gloomDamage = b.comment("黯胧周期伤害（点）").defineInRange("gloomDamage", 2.0, 0.01, 100000);
    static { b.pop(); }

    static { b.comment("锁法阵").push("lock"); }
    static final ForgeConfigSpec.DoubleValue lockRange = b.comment("左键距离（格）").defineInRange("lockRange", 40.0, 1, 128);
    static final ForgeConfigSpec.IntValue lockCooldown = b.comment("左键冷却（刻）").defineInRange("lockCooldown", 200, 1, 72000);
    static final ForgeConfigSpec.DoubleValue lockDamage = b.comment("首击伤害（点）").defineInRange("lockDamage", 12.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue claspDamage = b.comment("二段伤害（点）").defineInRange("claspDamage", 6.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue bindTicks = b.comment("束缚持续（刻）").defineInRange("bindTicks", 100, 1, 72000);
    static final ForgeConfigSpec.IntValue bindSlow = b.comment("束缚减速百分比").defineInRange("bindSlow", 40, 0, 100);
    static final ForgeConfigSpec.IntValue lockMobTicks = b.comment("生物锁定持续（刻）").defineInRange("lockMobTicks", 120, 1, 72000);
    static final ForgeConfigSpec.IntValue lockPlayerTicks = b.comment("玩家锁定持续（刻）").defineInRange("lockPlayerTicks", 80, 1, 72000);
    static final ForgeConfigSpec.DoubleValue healPenalty = b.comment("锁定治疗削减百分比").defineInRange("healPenalty", 80.0, 0, 100);
    static final ForgeConfigSpec.DoubleValue attackPenalty = b.comment("锁定玩家攻速削减百分比").defineInRange("attackPenalty", 50.0, 0, 99);
    static final ForgeConfigSpec.IntValue cooldownMultiplier = b.comment("锁定期间物品冷却倍数").defineInRange("cooldownMultiplier", 2, 1, 20);
    static final ForgeConfigSpec.IntValue zeroCooldown = b.comment("锁定期间零冷却物品附加冷却（刻）").defineInRange("zeroCooldown", 20, 1, 72000);
    static final ForgeConfigSpec.DoubleValue absorption = b.comment("吸收生命（点）").defineInRange("absorption", 4.0, 0, 10000);
    static final ForgeConfigSpec.DoubleValue fractureRadius = b.comment("裂解半径（格）").defineInRange("fractureRadius", 3.0, 0.1, 32);
    static final ForgeConfigSpec.DoubleValue fractureDamage = b.comment("裂解伤害（点）").defineInRange("fractureDamage", 6.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue fractureSplash = b.comment("裂解范围伤害（点）").defineInRange("fractureSplash", 4.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue combinePercent = b.comment("封缄伤害（最大生命百分比）").defineInRange("combinePercent", 15.0, 0.01, 100);
    static final ForgeConfigSpec.IntValue prisonCharge = b.comment("禁闭蓄力（刻）").defineInRange("prisonCharge", 30, 2, 1200);
    static final ForgeConfigSpec.IntValue prisonCooldown = b.comment("禁闭冷却（刻）").defineInRange("prisonCooldown", 600, 1, 72000);
    static final ForgeConfigSpec.DoubleValue prisonRange = b.comment("禁闭选点距离（格）").defineInRange("prisonRange", 40.0, 1, 128);
    static final ForgeConfigSpec.DoubleValue prisonRadius = b.comment("禁闭半径（格）").defineInRange("prisonRadius", 12.0, 4, 48);
    static final ForgeConfigSpec.DoubleValue prisonHeight = b.comment("禁闭上下各覆盖高度（格）").defineInRange("prisonHeight", 8.0, 2.0, 48.0);
    static final ForgeConfigSpec.IntValue prisonDuration = b.comment("禁闭持续（刻）").defineInRange("prisonDuration", 300, 8, 72000);
    static final ForgeConfigSpec.IntValue rainInterval = b.comment("天降间隔（刻），应用词条后至少 7 刻").defineInRange("rainInterval", 100, 7, 72000);
    static final ForgeConfigSpec.IntValue rainCount = b.comment("每轮选点数量，0 关闭天降").defineInRange("rainCount", 3, 0, 48);
    static final ForgeConfigSpec.DoubleValue rainRadius = b.comment("天降波及半径（格）").defineInRange("rainRadius", 1.5, 0.1, 12);
    static final ForgeConfigSpec.DoubleValue rainDamage = b.comment("天降伤害（点）").defineInRange("rainDamage", 4.0, 0.01, 100000);
    static { b.pop(); }

    static { b.comment("链法阵").push("chain"); }
    static final ForgeConfigSpec.DoubleValue snareRange = b.comment("缚链距离（格）").defineInRange("snareRange", 32.0, 1, 128);
    static final ForgeConfigSpec.DoubleValue snareRadius = b.comment("缚链判定半径（格）").defineInRange("snareRadius", 2.0, 0.1, 12);
    static final ForgeConfigSpec.IntValue snareCooldown = b.comment("缚链冷却（刻）").defineInRange("snareCooldown", 100, 1, 72000);
    static final ForgeConfigSpec.DoubleValue snareDamage = b.comment("缚链伤害（点）").defineInRange("snareDamage", 7.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue snareDuration = b.comment("缚链持续（刻）").defineInRange("snareDuration", 200, 1, 72000);
    static final ForgeConfigSpec.IntValue snareStun = b.comment("缚链暂停 AI（刻）").defineInRange("snareStun", 20, 1, 72000);
    static final ForgeConfigSpec.IntValue snareSlow = b.comment("缚链减速百分比").defineInRange("snareSlow", 30, 0, 100);
    static final ForgeConfigSpec.DoubleValue interruptDamage = b.comment("截断追伤（点）").defineInRange("interruptDamage", 4.0, 0.01, 100000);
    static final ForgeConfigSpec.IntValue sealCharge = b.comment("封锁蓄力（刻）").defineInRange("sealCharge", 100, 2, 1200);
    static final ForgeConfigSpec.IntValue markTicks = b.comment("标记时刻（刻），最晚在完成蓄力时标记").defineInRange("markTicks", 60, 1, 1200);
    static final ForgeConfigSpec.IntValue selfCharge = b.comment("潜行蓄力（刻），不超过普通封锁蓄力").defineInRange("selfCharge", 60, 1, 1200);
    static final ForgeConfigSpec.IntValue sealCooldown = b.comment("封锁独立冷却（刻）").defineInRange("sealCooldown", 800, 1, 72000);
    static final ForgeConfigSpec.DoubleValue sealRange = b.comment("选点距离（格）").defineInRange("sealRange", 35.0, 1, 128);
    static final ForgeConfigSpec.DoubleValue sealRadius = b.comment("封锁半径（格）").defineInRange("sealRadius", 24.0, 1, 64);
    static final ForgeConfigSpec.DoubleValue sealHeight = b.comment("上下各覆盖高度（格）").defineInRange("sealHeight", 12.0, 1, 64);
    static final ForgeConfigSpec.IntValue chainBudget = b.comment("基础链数，主目标占三股，潜行每人一股").defineInRange("chainBudget", 24, 3, 64);
    static final ForgeConfigSpec.IntValue sealDuration = b.comment("封锁持续（刻），四次脉冲按时长等比例分布，暂停 AI 另设").defineInRange("sealDuration", 160, 20, 72000);
    static final ForgeConfigSpec.IntValue sealStun = b.comment("封锁暂停 AI（刻）").defineInRange("sealStun", 160, 1, 72000);
    static final ForgeConfigSpec.DoubleValue landDistance = b.comment("强制落地距离（格），0 关闭").defineInRange("landDistance", 20.0, 0, 64);
    static final ForgeConfigSpec.DoubleValue mainHit = b.comment("主目标命中伤害（点）").defineInRange("mainHit", 12.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue otherHit = b.comment("副目标命中伤害（点）").defineInRange("otherHit", 8.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue mainPulse = b.comment("主目标脉冲伤害（点）").defineInRange("mainPulse", 3.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue otherPulse = b.comment("副目标脉冲伤害（点）").defineInRange("otherPulse", 2.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue mainFinish = b.comment("主目标终结伤害（点）").defineInRange("mainFinish", 16.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue otherFinish = b.comment("副目标终结伤害（点）").defineInRange("otherFinish", 8.0, 0.01, 100000);
    static final ForgeConfigSpec.DoubleValue breakDistance = b.comment("柱推移触发断链的距离（格）").defineInRange("breakDistance", 4.0, 0.1, 64.0);
    static final ForgeConfigSpec.DoubleValue breakWallDamage = b.comment("断链撞墙奖励（点）").defineInRange("breakWallDamage", 6.0, 0.01, 100000);
    static { b.pop(); }

    static { b.comment("天地合锁。合锁时重置禁闭阵，天链改为强化脉冲，取代阵内落斩。").push("jointSeal"); }
    static final ForgeConfigSpec.IntValue jointInterval = b.comment("强化脉冲间隔（刻），首次伤害在一个间隔后").defineInRange("pulseInterval",40,1,72000);
    static final ForgeConfigSpec.DoubleValue jointMultiplier = b.comment("基础天链脉冲伤害倍率").defineInRange("damageMultiplier",2.0,1.0,100.0);
    static final ForgeConfigSpec.IntValue snareExtension = b.comment("每次强化脉冲命中增加的缚链时间（刻），满层继续延长").defineInRange("snareExtension",200,1,72000);
    static final ForgeConfigSpec.IntValue snareCap = b.comment("每个目标的缚链层数上限，每层截断一次").defineInRange("snareCap",5,1,128);
    static { b.pop(); }

    enum Attack {
        DIRECT("妖灵直击"), BOUNCE("弹射"), SECOND("二重斩"), ECHO("回响补层"),
        SHOVE("柱推击"), CONTACT("柱接触"), BURST("柱首次终爆"), SURGE("怒涛追加"),
        SEEKER("柱追击"), GLOOM("黯胧周期"), GLOOM_HURT("黯胧场内受伤"),
        LOCK("锁首击"), CLASP("锁二段"), SNAP("碎锁"), RAIN("禁闭天降"),
        SNARE("缚链"), MAIN_HIT("封锁主目标命中"), OTHER_HIT("封锁副目标命中"),
        MAIN_PULSE("主目标脉冲"), OTHER_PULSE("副目标脉冲"), FINISH("联动终结"), BREAK_CHAIN("提前断链终结，含叠加的联动奖励");
        final String label;
        Attack(String label) { this.label = label; }
        boolean rolls(LivingEntity target) {
            double chance = chances.get(this).get();
            return chance >= 100 || (chance > 0 && target.level().random.nextDouble() * 100 < chance);
        }
    }
    private static final java.util.EnumMap<Attack, ForgeConfigSpec.DoubleValue> chances = new java.util.EnumMap<>(Attack.class);
    private static final ForgeConfigSpec spec;
    static {
        b.comment("每次攻击对每个目标独立判定一次。100 必定尝试，0 不叠层。通过后再判定神化额外层。未通过不触发免疫补偿。").push("stackChancePercent");
        for (Attack a : Attack.values()) chances.put(a, b.comment(a.label).defineInRange(a.name(), 100.0, 0.0, 100.0));
        b.pop();
        spec = b.build();
    }
    static void register(FMLJavaModLoadingContext context) { context.registerConfig(ModConfig.Type.SERVER, spec); }
    static int selfTicks() { return Math.min(selfCharge.get(), sealCharge.get()); }
    static int markAt() { return Math.min(markTicks.get(), sealCharge.get()); }
    private Balance() {}
}
