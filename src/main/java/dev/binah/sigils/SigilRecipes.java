package dev.binah.sigils;

import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.minecraftforge.common.crafting.conditions.IConditionSerializer;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Use the same server-side data condition for crafting and the recipe book unlocks. */
enum SigilRecipes implements ICondition {
    ENABLED;

    private static final ResourceLocation ID = Sigils.id("recipes_enabled");
    private static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue ENABLE_RECIPES;

    static {
        var builder = new ForgeConfigSpec.Builder();
        ENABLE_RECIPES = builder.comment(
                "开启妖灵、柱、锁、链四个法阵的工作台合成及配方书解锁。默认开启。修改后重启游戏或服务器。",
                "Enable crafting and recipe book unlocks for all four sigils. Restart the game or server after editing.")
                .worldRestart().define("enableRecipes", true);
        SPEC = builder.build();
    }

    static void register(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, SPEC);
        context.getModEventBus().addListener(SigilRecipes::setup);
    }

    private static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> CraftingHelper.register(new IConditionSerializer<SigilRecipes>() {
            @Override public ResourceLocation getID() { return ID; }
            @Override public SigilRecipes read(JsonObject json) { return ENABLED; }
            @Override public void write(JsonObject json, SigilRecipes condition) {}
        }));
    }

    @Override public ResourceLocation getID() { return ID; }
    @Override public boolean test(IContext context) { return ENABLE_RECIPES.get(); }
}
