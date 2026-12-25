package dev.toka.land.protection;

import cn.nukkit.Player;
import cn.nukkit.block.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.player.PlayerBucketEmptyEvent;
import cn.nukkit.event.player.PlayerBucketFillEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.item.ItemArmorStand;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import java.util.List;
import java.util.function.BiPredicate;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Actions that change a cell other than the one the event is about must be asked about that cell too. */
public class BoundaryReachTest {
    /** Everything at x >= 10 is somebody else's claim. */
    private static PlayerProtectionListener listener() {
        return new PlayerProtectionListener(() -> true,
                (p, target, action) -> new PlayerProtectionListener.Decision(target.getFloorX() < 10, "CLAIM_DENIED"), (p, r) -> {});
    }

    private static <T extends Block> T at(T block, int x, int damage) {
        block.x = x;
        block.setDamage(damage);
        return block;
    }

    @Test public void bucketCannotPourAcrossTheEdge() {
        var event = new PlayerBucketEmptyEvent(null, at(new BlockAir(), 10, 0), BlockFace.EAST, null, null, true);
        listener().onBucketEmpty(event);
        assertTrue(event.isCancelled());
        event = new PlayerBucketEmptyEvent(null, at(new BlockAir(), 9, 0), BlockFace.WEST, null, null, true);
        listener().onBucketEmpty(event);
        assertFalse(event.isCancelled());
    }

    @Test public void fillingChecksTheClickedSourceToo() {
        // The player clicked the source at x=10 on its west face; the cell beside it is free.
        var event = new PlayerBucketFillEvent(null, at(new BlockAir(), 9, 0), BlockFace.WEST, null, null);
        listener().onBucketFill(event);
        assertTrue(event.isCancelled());
    }

    @Test public void fireCannotBeLitAcrossTheEdge() {
        var event = new BlockIgniteEvent(at(new BlockAir(), 10, 0), null, mock(Player.class), BlockIgniteEvent.BlockIgniteCause.FLINT_AND_STEEL);
        listener().onIgnite(event);
        assertTrue(event.isCancelled());
    }

    @Test public void entityItemsCannotBeSetDownAcrossTheEdge() {
        var event = new PlayerInteractEvent(null, new ItemArmorStand(), at(new BlockAir(), 9, 0), BlockFace.EAST, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK);
        listener().onInteract(event);
        assertTrue(event.isCancelled());
    }

    @Test public void secondHalvesAreChecked() {
        var player = mock(Player.class);
        when(player.getHorizontalFacing()).thenReturn(BlockFace.EAST);
        var place = new BlockPlaceEvent(player, at(new BlockBed(), 9, 0), null, null, null);
        listener().onPlace(place);
        assertTrue("bed head lands in the claim", place.isCancelled());
        // foot of a bed facing east (horizontal index 3): its head is at x=10
        var broken = new BlockBreakEvent(null, at(new BlockBed(), 9, 3), null, new cn.nukkit.item.Item[0]);
        listener().onBreak(broken);
        assertTrue("breaking the foot takes the head", broken.isCancelled());
        // head of the same bed facing west: the foot is east of it
        broken = new BlockBreakEvent(null, at(new BlockBed(), 9, 8 | 1), null, new cn.nukkit.item.Item[0]);
        listener().onBreak(broken);
        assertTrue(broken.isCancelled());
    }

    @Test public void pistonsStayOnTheirSide() {
        BiPredicate<Position, Position> crosses = (from, to) -> from.getFloorX() < 10 != to.getFloorX() < 10;
        var piston = new Position(8, 0, 0);
        var near = new Position(9, 0, 0);
        assertTrue("pushed block ends in the claim", NaturalChangeListener.pistonCrosses(piston, BlockFace.EAST, true, List.of(near), List.of(), crosses));
        assertTrue("arm reaches into the claim", NaturalChangeListener.pistonCrosses(near, BlockFace.EAST, true, List.of(), List.of(), crosses));
        assertTrue("sticky piston pulls out of the claim",
                NaturalChangeListener.pistonCrosses(piston, BlockFace.EAST, false, List.of(new Position(10, 0, 0)), List.of(), crosses));
        assertFalse(NaturalChangeListener.pistonCrosses(piston, BlockFace.WEST, true, List.of(new Position(7, 0, 0)), List.of(), crosses));
    }
}
