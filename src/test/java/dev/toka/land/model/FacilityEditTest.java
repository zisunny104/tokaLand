package dev.toka.land.model;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class FacilityEditTest {
    @Test public void replacingAPartKeepsItsIdAndTheOtherParts() {
        var first = new LandSelection("w", 0, 0, 0, 1, 1, 1, false);
        var second = new LandSelection("w", 5, 0, 5, 6, 1, 6, false);
        var claim = new LandClaim(UUID.randomUUID(), "main", ClaimKind.FACILITY, "road", null, null, false, false,
                List.of(first, second), List.of(), AccessPolicy.privateDefault(), Map.of(), null, null, ClaimDetails.privateDefaults());
        var changed = ClaimEdits.replaceSelection(claim, 1, new LandSelection("w", 10, 0, 10, 20, 4, 20, false));
        assertEquals(first, changed.selections().get(0));
        assertEquals(second.id(), changed.selections().get(1).id());
        assertEquals(20, changed.selections().get(1).maxX());
        assertEquals(claim.id(), changed.id());
    }

    @Test public void namesThatCommandsCannotAddressAreRejected() {
        for (String name : List.of("confirm", "-", "del", " ", UUID.randomUUID().toString()))
            assertTrue(name, ReservedNames.isForFacility(name));
        assertFalse(ReservedNames.isForFacility("road-1a2b3c4d"));
        assertFalse(ReservedNames.isForFacility("中山路"));
    }
}
