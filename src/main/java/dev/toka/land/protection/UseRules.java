package dev.toka.land.protection;

import cn.nukkit.block.*;
import cn.nukkit.item.*;
import cn.nukkit.math.BlockFace;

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

    /** Right clicks that would change the building or what decorates it. */
    static boolean changesBuilding(Block target, Item item) {
        if (target instanceof BlockItemFrame || target instanceof BlockFlowerPot || target instanceof BlockCake) return true;
        if (item == null) return false;
        if (item.isAxe() || item.isShovel() || item instanceof ItemBucket || item instanceof ItemSpawnEgg) return true;
        int id = item.getId();
        if (id == Item.FLINT_AND_STEEL || id == Item.FIRE_CHARGE || id == Item.HONEYCOMB) return true;
        return target.getName().contains("Sign")
                && (item instanceof ItemDye || item.getName().contains("Ink Sac"));
    }
}
