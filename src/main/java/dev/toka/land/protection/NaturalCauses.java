package dev.toka.land.protection;

import cn.nukkit.block.*;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import cn.nukkit.nbt.tag.CompoundTag;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Works out where a natural change came from, for core events that name only the block that changes.
 * {@code around} always holds the blocks next to it; {@code crosses} tells whether two cells lie in different claims.
 */
final class NaturalCauses {
    private NaturalCauses() {}

    private static final int RIPE_STEM = 7;
    private static final String ORIGIN_X = "tokaLandOriginX", ORIGIN_Y = "tokaLandOriginY", ORIGIN_Z = "tokaLandOriginZ";

    static Position beside(Position cell, BlockFace face) {
        return new Position(cell.x + face.getXOffset(), cell.y + face.getYOffset(), cell.z + face.getZOffset(), cell.level);
    }

    /** Fire burns what touches it. Which of several fires did it is unknown, so one across the edge is enough. */
    static boolean burnCrosses(Block burnt, List<Block> around, BiPredicate<Position, Position> crosses) {
        return around.stream().anyMatch(block -> block instanceof BlockFire && crosses.test(block, burnt));
    }

    /** Lava and water turning to stone, or lava to basalt by blue ice; a liquid only changing its level is not meant. */
    static boolean hardenCrosses(Block liquid, Block result, List<Block> around, BiPredicate<Position, Position> crosses) {
        if (result instanceof BlockLiquid || result.getId() == BlockID.AIR) return false;
        Predicate<Block> cause;
        if (liquid instanceof BlockWater) cause = BlockLava.class::isInstance;
        else if (!(liquid instanceof BlockLava)) return false;
        else if (result.getId() == BlockID.BASALT) cause = BlockBlueIce.class::isInstance;
        else cause = BlockWater.class::isInstance;
        return onlyFromAcross(liquid, notBelow(liquid, around), cause, crosses);
    }

    /** Concrete powder is hardened by water above or beside it. */
    static boolean powderCrosses(Block powder, List<Block> around, BiPredicate<Position, Position> crosses) {
        return onlyFromAcross(powder, notBelow(powder, around), BlockWater.class::isInstance, crosses);
    }

    /** Growth into another cell. Some plants report the new cell, others the plant itself; growing in place never crosses. */
    static boolean growthCrosses(Block block, Block grown, List<Block> around, BiPredicate<Position, Position> crosses) {
        // These carry the position they grow to.
        if (grown instanceof BlockChorusFlower || grown instanceof BlockVinesNether || grown instanceof BlockCaveVines)
            return crosses.test(block, new Position(grown.x, grown.y, grown.z, block.level));
        return switch (grown.getId()) {
            case BlockID.BLOCK_KELP -> crosses.test(block, beside(block, BlockFace.UP));
            case BlockID.POINTED_DRIPSTONE -> crosses.test(block, beside(block, BlockFace.DOWN));
            case BlockID.CACTUS, BlockID.SUGARCANE_BLOCK, BlockID.BAMBOO -> crosses.test(beside(block, BlockFace.DOWN), block);
            case BlockID.HANGING_ROOTS -> crosses.test(beside(block, BlockFace.UP), block);
            case BlockID.MELON_BLOCK -> onlyFromAcross(block, around, near -> near instanceof BlockStemMelon && ripe(near), crosses);
            case BlockID.PUMPKIN -> onlyFromAcross(block, around, near -> near instanceof BlockStemPumpkin && ripe(near), crosses);
            default -> false;
        };
    }

    private static boolean ripe(Block stem) { return (stem.getDamage() & RIPE_STEM) == RIPE_STEM; }

    /** A cause on the same side would have done the same, so the change is only refused when every cause is across the edge. */
    private static boolean onlyFromAcross(Block target, List<Block> around, Predicate<Block> cause, BiPredicate<Position, Position> crosses) {
        var causes = around.stream().filter(cause).toList();
        return !causes.isEmpty() && causes.stream().allMatch(block -> crosses.test(block, target));
    }

    private static List<Block> notBelow(Block target, List<Block> around) {
        return around.stream().filter(block -> block.y >= target.y).toList();
    }

    /** Kept with the falling block, so it survives the chunk being unloaded in mid-fall. */
    static void rememberOrigin(CompoundTag tag, Position start) {
        if (tag.contains(ORIGIN_X)) return;
        tag.putInt(ORIGIN_X, start.getFloorX()).putInt(ORIGIN_Y, start.getFloorY()).putInt(ORIGIN_Z, start.getFloorZ());
    }

    /** Where the block began to fall, or null when that was never recorded. */
    static Position origin(CompoundTag tag, Position now) {
        return tag.contains(ORIGIN_X) ? new Position(tag.getInt(ORIGIN_X), tag.getInt(ORIGIN_Y), tag.getInt(ORIGIN_Z), now.level) : null;
    }
}
