package dev.toka.land.model;

import java.util.Collection;

/** Whether the claims at one spot allow flight: some claim switched it on and none switched it off. */
public final class ClaimFlight {
    private ClaimFlight() {}

    public static boolean allows(Collection<LandClaim> claims) {
        boolean on = false;
        for (LandClaim claim : claims) {
            Boolean value = claim.details().fly();
            if (Boolean.FALSE.equals(value)) return false;
            if (value != null) on = true;
        }
        return on;
    }
}
