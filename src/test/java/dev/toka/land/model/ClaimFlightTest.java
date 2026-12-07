package dev.toka.land.model;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClaimFlightTest {
    private static LandClaim claim() {
        var part = new LandSelection(UUID.randomUUID(), "w", 0, 0, 0, 1, 1, 1, false);
        return new LandClaim(UUID.randomUUID(), "home", ClaimKind.PLAYER, "land", UUID.randomUUID(), null, false, false, List.of(part), List.of(),
                AccessPolicy.privateDefault(), Map.of(), null, "owner", ClaimDetails.privateDefaults());
    }

    @Test public void flightIsOffUntilSwitchedOnAndAnyOffWins() {
        var unset = claim();
        var on = ClaimEdits.fly(claim(), true);
        var off = ClaimEdits.fly(claim(), false);
        assertFalse(ClaimFlight.allows(List.of()));
        assertFalse(ClaimFlight.allows(List.of(unset)));
        assertTrue(ClaimFlight.allows(List.of(unset, on)));
        assertFalse(ClaimFlight.allows(List.of(on, off)));
    }

    @Test public void theSwitchSurvivesOtherEdits() {
        var on = ClaimEdits.fly(claim(), true);
        assertEquals(Boolean.TRUE, ClaimEdits.teleportAccess(on, TeleportAccess.OWNER).details().fly());
        assertNull(ClaimEdits.fly(on, null).details().fly());
    }
}
