package com.example.casino;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Цены: базовые заданы вручную, крафтовые считаются по рецептам (чтобы нельзя было фармить деньги крафтом). */
public class Prices {
    private static MinecraftServer cachedFor;
    private static final Map<Item, Long> CACHE = new LinkedHashMap<>();

    private static final String BASE =
        "dirt=2 cobblestone=4 stone=6 cobbled_deepslate=5 sand=5 red_sand=6 gravel=5 netherrack=2 end_stone=10 "
      + "oak_log=32 spruce_log=32 birch_log=32 jungle_log=32 acacia_log=32 dark_oak_log=32 mangrove_log=32 cherry_log=32 "
      + "crimson_stem=36 warped_stem=36 bamboo=4 coal=30 charcoal=28 raw_iron=55 iron_ingot=60 raw_gold=90 gold_ingot=100 "
      + "raw_copper=18 copper_ingot=20 redstone=20 lapis_lazuli=30 quartz=25 diamond=400 emerald=250 "
      + "ancient_debris=2000 netherite_scrap=2100 amethyst_shard=25 flint=8 obsidian=80 clay_ball=8 "
      + "glowstone_dust=20 wheat=12 wheat_seeds=2 carrot=10 potato=10 beetroot=10 apple=20 sugar_cane=10 "
      + "melon_slice=4 pumpkin=20 cactus=8 kelp=4 egg=8 feather=10 leather=30 string=12 bone=12 gunpowder=30 "
      + "rotten_flesh=4 spider_eye=12 ender_pearl=120 blaze_rod=150 ghast_tear=300 slime_ball=40 magma_cream=60 "
      + "phantom_membrane=120 prismarine_shard=30 prismarine_crystals=40 ink_sac=12 glow_ink_sac=30 "
      + "beef=25 porkchop=25 chicken=18 mutton=22 rabbit=20 cod=18 salmon=22 white_wool=30 honeycomb=30 "
      + "nether_wart=20 chorus_fruit=20 shulker_shell=1500 nautilus_shell=300 heart_of_the_sea=5000 "
      + "nether_star=25000 dragon_egg=150000 dragon_breath=200 elytra=30000 totem_of_undying=8000 trident=10000 "
      + "enchanted_golden_apple=12000 echo_shard=800 disc_fragment_5=600 heavy_core=15000 breeze_rod=150 "
      + "saddle=500 name_tag=400 sponge=600 experience_bottle=100 dragon_head=20000 wither_skeleton_skull=5000 "
      + "netherite_upgrade_smithing_template=5000 "
      // только для креатива
      + "bedrock=100000 barrier=80000 light=40000 command_block=500000 chain_command_block=600000 "
      + "repeating_command_block=600000 command_block_minecart=550000 structure_block=300000 structure_void=100000 "
      + "jigsaw=300000 debug_stick=750000 knowledge_book=50000 spawner=80000 trial_spawner=100000 vault=60000 "
      + "end_portal_frame=120000 reinforced_deepslate=50000 budding_amethyst=20000 petrified_oak_slab=10000";

    public static Map<Item, Long> get(MinecraftServer server) {
        if (cachedFor == server) return CACHE;
        CACHE.clear();
        for (String s : BASE.split(" ")) {
            String[] kv = s.split("=");
            Item item = BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(kv[0]));
            if (item != Items.AIR) CACHE.put(item, Long.parseLong(kv[1]));
        }
        Map<Item, Long> derived = new HashMap<>();
        for (int pass = 0; pass < 8; pass++) {
            for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
                ItemStack out = holder.value().getResultItem(server.registryAccess());
                if (out.isEmpty() || CACHE.containsKey(out.getItem())) continue;
                long sum = 0;
                boolean known = true, any = false;
                for (Ingredient ing : holder.value().getIngredients()) {
                    if (ing.isEmpty()) continue;
                    long best = Long.MAX_VALUE;
                    for (ItemStack in : ing.getItems()) {
                        Long p = CACHE.containsKey(in.getItem()) ? CACHE.get(in.getItem()) : derived.get(in.getItem());
                        if (p != null) best = Math.min(best, p);
                    }
                    if (best == Long.MAX_VALUE) { known = false; break; }
                    sum += best;
                    any = true;
                }
                if (known && any) derived.merge(out.getItem(), Math.max(1, sum / out.getCount()), Math::min);
            }
        }
        for (Item item : BuiltInRegistries.ITEM) {
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (item == Items.AIR || !id.getNamespace().equals("minecraft") || CACHE.containsKey(item)) continue;
            Long p = derived.get(item);
            if (p == null) p = guess(id.getPath());
            CACHE.put(item, p);
        }
        cachedFor = server;
        return CACHE;
    }

    private static long guess(String n) {
        if (n.endsWith("_spawn_egg")) return 5000;
        if (n.startsWith("netherite_")) return 10000;
        if (n.endsWith("_smithing_template")) return 2000;
        if (n.startsWith("music_disc")) return 1500;
        if (n.endsWith("_head") || n.endsWith("_skull")) return 3000;
        if (n.endsWith("_ore")) return n.contains("diamond") || n.contains("emerald") ? 450 : 80;
        if (n.endsWith("_bucket")) return 250;
        if (n.startsWith("infested_")) return 1000;
        if (n.endsWith("_pottery_sherd") || n.endsWith("_banner_pattern")) return 500;
        if (n.equals("enchanted_book")) return 500;
        return 20;
    }
}
