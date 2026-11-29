package dev.toka.land.protection;

import cn.nukkit.block.*;
import cn.nukkit.item.*;
import cn.nukkit.math.BlockFace;
import dev.toka.land.model.UseFeature;

/**
 * What someone who may not build can still do in a facility in USE mode: plant and harvest, and use things without
 * changing the building. Felling trees is not included, as a log of a tree and a log of a house are the same block.
 */
final class UseRules {
    private UseRules() {
    }

    static boolean mayPlant(Block placed) {
        return placed instanceof BlockCrops || placed instanceof BlockSapling || placed instanceof BlockNetherWart
                || placed instanceof BlockCocoa || placed instanceof BlockSweetBerryBush || placed instanceof BlockSugarcane;
    }

    static boolean mayHarvest(Block block) {
        // Stems stay: only the fruit beside them is taken.
        if (block instanceof BlockStemMelon || block instanceof BlockStemPumpkin) return false;
        if (block instanceof BlockCrops) return block.getDamage() >= 7;
        if (block instanceof BlockNetherWart) return block.getDamage() >= 3;
        if (block instanceof BlockCocoa) return block.getDamage() >> 2 >= 2;
        // The lowest piece of a stack stays so it grows again.
        if (block instanceof BlockSugarcane || block instanceof BlockCactus || block instanceof BlockBamboo)
            return block.getSide(BlockFace.DOWN).getId() == block.getId();
        if (block.getId() == Block.MELON_BLOCK) return beside(block, Block.MELON_STEM);
        if (block.getId() == Block.PUMPKIN) return beside(block, Block.PUMPKIN_STEM);
        return false;
    }

    private static boolean beside(Block block, int stem) {
        for (BlockFace face : BlockFace.Plane.HORIZONTAL)
            if (block.getSide(face).getId() == stem) return true;
        return false;
    }

    /** The switch a right click needs: what it would do to the block, or else what kind of block is used. */
    static UseFeature needed(Block target, Item item, boolean container) {
        if (target instanceof BlockItemFrame || target instanceof BlockFlowerPot || target instanceof BlockCake) return UseFeature.DECOR;
        if (item != null) {
            int id = item.getId();
            if (target.getName().contains("Sign") && (item instanceof ItemDye || item.getName().contains("Ink Sac"))) return UseFeature.DECOR;
            if (item instanceof ItemBucket || item instanceof ItemSpawnEgg || id == Item.FLINT_AND_STEEL || id == Item.FIRE_CHARGE) return UseFeature.LIQUID;
            if (item.isAxe() || item.isShovel() || id == Item.HONEYCOMB) return UseFeature.TOOLS;
            if (item.isHoe()) return UseFeature.PLANT;
        }
        return container ? UseFeature.CONTAINERS : UseFeature.INTERACT;
    }
}
