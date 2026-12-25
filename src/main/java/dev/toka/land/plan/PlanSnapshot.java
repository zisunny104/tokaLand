package dev.toka.land.plan;
import java.util.*;

/** Produced on the main thread; published atomically and read by Plan's background providers. Counts only, no places. */
public record PlanSnapshot(long playerClaims, long publicClaims, long facilities, long subClaims,
                           long leased, long forRent, long auctions, Map<UUID, Long> holdings, List<Holder> largest) {
    public record Holder(String name, long claims) { }
    public PlanSnapshot { holdings = Map.copyOf(holdings); largest = List.copyOf(largest); }
}
