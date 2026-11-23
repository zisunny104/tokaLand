package dev.toka.land.model;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class ClaimResetTest {
    private static final UUID OWNER = UUID.randomUUID();

    private static LandClaim claim() {
        return new LandClaim(UUID.randomUUID(), "a", ClaimKind.PLAYER, "land", OWNER, null, false, false,
                List.of(new LandSelection("world", 0, 0, 0, 3, 20, 3, false)), List.of(), AccessPolicy.privateDefault(), Map.of(), null, null,
                new ClaimDetails(OWNER, "o", new ClaimDetails.TeleportPoint("world", 1, 2, 1, 0, 0), true));
    }

    @Test public void newTeleportPointReplacesTheOldOne() {
        var shape = new LandSelection("world", 50, 0, 50, 53, 20, 53, false);
        var point = new ClaimDetails.TeleportPoint("world", 51, 2, 51, 0, 0);
        var reset = ClaimEdits.reshape(claim(), shape, point);
        assertEquals(point, reset.details().teleport());
    }

    @Test public void withoutANewPointTheOldOneStays() {
        var shape = new LandSelection("world", 0, 0, 0, 5, 20, 5, false);
        var reset = ClaimEdits.reshape(claim(), shape, null);
        assertEquals(claim().details().teleport(), reset.details().teleport());
    }

    @Test(expected = IllegalArgumentException.class) public void oldPointOutsideTheNewShapeIsRejectedByTheClaim() {
        ClaimEdits.reshape(claim(), new LandSelection("world", 50, 0, 50, 53, 20, 53, false), null);
    }
}
