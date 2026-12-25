package dev.toka.land.protection;

import cn.nukkit.block.*;
import cn.nukkit.event.block.*;
import cn.nukkit.level.Level;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import cn.nukkit.nbt.tag.CompoundTag;
import dev.toka.land.Main;
import dev.toka.land.ProtectionQueries;
import java.util.List;
import java.util.function.BiPredicate;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Changes reported without their source must still be stopped at a claim's edge, and nowhere else. */
public class NaturalCausesTest {
    /** Everything at x >= 10 is one claim. */
    private static final BiPredicate<Position, Position> SIDE = (from, to) -> from.getFloorX() < 10 != to.getFloorX() < 10;
    /** Everything at y >= 10 is one claim. */
    private static final BiPredicate<Position, Position> HEIGHT = (from, to) -> from.getFloorY() < 10 != to.getFloorY() < 10;

    private static <T extends Block> T at(T block, int x, int y) {
        block.x = x;
        block.y = y;
        return block;
    }

    private static <T extends Block> T beside(T block, Block target, BlockFace face) {
        var cell = NaturalCauses.beside(target, face);
        block.x = cell.x;
        block.y = cell.y;
        block.z = cell.z;
        return block;
    }

    @Test public void fireOutsideCannotBurnBlocksInside() {
        var planks = at(new BlockPlanks(), 10, 5);
        var outside = beside(new BlockFire(), planks, BlockFace.WEST);
        var inside = beside(new BlockFire(), planks, BlockFace.EAST);
        assertTrue(NaturalCauses.burnCrosses(planks, List.of(outside), SIDE));
        assertTrue("the outer fire may be the one that burns it", NaturalCauses.burnCrosses(planks, List.of(inside, outside), SIDE));
        assertFalse(NaturalCauses.burnCrosses(planks, List.of(inside), SIDE));
        assertFalse(NaturalCauses.burnCrosses(planks, List.of(beside(new BlockStone(), planks, BlockFace.WEST)), SIDE));
    }

    @Test public void liquidsHardenOnlyFromTheirOwnSide() {
        var lava = at(new BlockLava(), 10, 5);
        var outside = beside(new BlockWater(), lava, BlockFace.WEST);
        var inside = beside(new BlockWater(), lava, BlockFace.UP);
        assertTrue(NaturalCauses.hardenCrosses(lava, new BlockObsidian(), List.of(outside), SIDE));
        assertFalse(NaturalCauses.hardenCrosses(lava, new BlockObsidian(), List.of(outside, inside), SIDE));
        assertFalse("level change", NaturalCauses.hardenCrosses(lava, new BlockLava(3), List.of(outside), SIDE));
        assertFalse("drying up", NaturalCauses.hardenCrosses(lava, new BlockAir(), List.of(outside), SIDE));
        var ice = beside(new BlockBlueIce(), lava, BlockFace.WEST);
        assertTrue(NaturalCauses.hardenCrosses(lava, new BlockBasalt(), List.of(ice), SIDE));
        var water = at(new BlockWater(), 10, 5);
        assertTrue(NaturalCauses.hardenCrosses(water, new BlockStone(), List.of(beside(new BlockLava(), water, BlockFace.WEST)), SIDE));
        var below = beside(new BlockWater(), at(lava, 10, 10), BlockFace.DOWN);
        assertFalse("water below never hardens lava", NaturalCauses.hardenCrosses(lava, new BlockObsidian(), List.of(below), HEIGHT));
    }

    @Test public void powderHardensOnlyFromItsOwnSide() {
        var powder = at(new BlockConcretePowder(), 10, 5);
        assertTrue(NaturalCauses.powderCrosses(powder, List.of(beside(new BlockWater(), powder, BlockFace.WEST)), SIDE));
        assertFalse(NaturalCauses.powderCrosses(powder, List.of(beside(new BlockWater(), powder, BlockFace.EAST)), SIDE));
        assertFalse(NaturalCauses.powderCrosses(powder, List.of(), SIDE));
    }

    @Test public void fruitStaysOnTheSideOfItsStem() {
        var cell = at(new BlockAir(), 10, 5);
        var outside = beside(new BlockStemMelon(7), cell, BlockFace.WEST);
        var inside = beside(new BlockStemMelon(7), cell, BlockFace.EAST);
        assertTrue(NaturalCauses.growthCrosses(cell, new BlockMelon(), List.of(outside), SIDE));
        assertFalse(NaturalCauses.growthCrosses(cell, new BlockMelon(), List.of(inside), SIDE));
        assertFalse("the inner stem may grow it", NaturalCauses.growthCrosses(cell, new BlockMelon(), List.of(outside, inside), SIDE));
        inside.setDamage(3);
        assertTrue("an unripe stem bears nothing", NaturalCauses.growthCrosses(cell, new BlockMelon(), List.of(outside, inside), SIDE));
        assertTrue("a leaning ripe stem still counts",
                NaturalCauses.growthCrosses(cell, new BlockPumpkin(), List.of(beside(new BlockStemPumpkin(7 | 4 << 3), cell, BlockFace.WEST)), SIDE));
    }

    @Test public void plantsReachingUpOrDownStopAtTheEdge() {
        assertTrue(NaturalCauses.growthCrosses(at(new BlockAir(), 0, 10), new BlockSugarcane(), List.of(), HEIGHT));
        assertTrue(NaturalCauses.growthCrosses(at(new BlockAir(), 0, 10), new BlockCactus(), List.of(), HEIGHT));
        assertFalse(NaturalCauses.growthCrosses(at(new BlockAir(), 0, 11), new BlockCactus(), List.of(), HEIGHT));
        assertTrue(NaturalCauses.growthCrosses(at(new BlockKelp(), 0, 9), new BlockKelp(2), List.of(), HEIGHT));
        assertFalse(NaturalCauses.growthCrosses(at(new BlockKelp(), 0, 10), new BlockKelp(2), List.of(), HEIGHT));
        assertTrue(NaturalCauses.growthCrosses(at(new BlockPointedDripstone(), 0, 10), new BlockPointedDripstone(), List.of(), HEIGHT));
        assertTrue(NaturalCauses.growthCrosses(at(new BlockChorusFlower(), 9, 5), at(new BlockChorusFlower(), 10, 5), List.of(), SIDE));
        assertFalse(NaturalCauses.growthCrosses(at(new BlockChorusFlower(), 10, 5), at(new BlockChorusFlower(), 11, 5), List.of(), SIDE));
    }

    @Test public void cropsRipenInPlace() {
        assertFalse(NaturalCauses.growthCrosses(at(new BlockWheat(), 10, 10), at(new BlockWheat(3), 10, 10), List.of(), (from, to) -> true));
    }

    @Test public void fallingBlocksRememberWhereTheyStarted() {
        var tag = new CompoundTag();
        assertNull(NaturalCauses.origin(tag, new Position(0, 0, 0)));
        NaturalCauses.rememberOrigin(tag, new Position(-3.5, 70, 8.5));
        NaturalCauses.rememberOrigin(tag, new Position(20, 20, 20));
        assertEquals(new Position(-4, 70, 8), NaturalCauses.origin(tag, new Position(0, 0, 0)));
    }

    /** A listener whose queries put everything at x >= 10 in one claim, and need a level as the real ones do. */
    private static NaturalChangeListener listener() {
        var main = mock(Main.class);
        var queries = mock(ProtectionQueries.class);
        when(main.queries()).thenReturn(queries);
        when(queries.crossesBoundary(any(), any(), anyString())).thenAnswer(call -> {
            Position from = call.getArgument(0), to = call.getArgument(1);
            return from.getLevel() != null && to.getLevel() != null && SIDE.test(from, to);
        });
        return new NaturalChangeListener(main);
    }

    @Test public void dragonEggsStayOnTheirSide() {
        var level = mock(Level.class);
        var egg = at(new BlockDragonEgg(), 9, 5);
        var near = at(new BlockAir(), 3, 5);
        var far = at(new BlockAir(), 12, 5);
        egg.level = near.level = far.level = level;
        var event = new BlockFromToEvent(egg, far);
        listener().onBlockFromTo(event);
        assertTrue(event.isCancelled());
        event = new BlockFromToEvent(egg, near);
        listener().onBlockFromTo(event);
        assertFalse(event.isCancelled());
    }

    @Test public void treesListedWithoutALevelAreStillChecked() {
        var level = mock(Level.class);
        var sapling = at(new BlockSapling(), 8, 5);
        sapling.level = level;
        var event = new cn.nukkit.event.level.StructureGrowEvent(sapling, List.of(at(new BlockWood(), 8, 6), at(new BlockLeaves(), 10, 8)));
        listener().onStructureGrow(event);
        assertTrue(event.isCancelled());
        event = new cn.nukkit.event.level.StructureGrowEvent(sapling, List.of(at(new BlockWood(), 8, 6), at(new BlockLeaves(), 9, 8)));
        listener().onStructureGrow(event);
        assertFalse(event.isCancelled());
    }
}
