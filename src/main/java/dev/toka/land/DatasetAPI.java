package dev.toka.land;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.toka.land.model.LandClaim;
import dev.toka.land.storage.DatasetRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Dataset operations for other plugins (world rename). */
final class DatasetAPI {
    private final LandService lands;
    private final Trading trading;

    DatasetAPI(LandService lands, Trading trading) {
        this.lands = lands;
        this.trading = trading;
    }

    /** The claims with these ids plus every claim below them, parents before children. */
    List<LandClaim> withChildren(List<String> ids) {
        var all = lands.snapshot().index().all();
        Map<UUID, LandClaim> picked = new LinkedHashMap<>();
        for (String id : ids) lands.snapshot().index().get(UUID.fromString(id)).ifPresent(c -> picked.put(c.id(), c));
        boolean grown = true;
        while (grown) {
            grown = false;
            for (LandClaim claim : all)
                if (claim.parentClaimId() != null && picked.containsKey(claim.parentClaimId()) && picked.putIfAbsent(claim.id(), claim) == null) grown = true;
        }
        return new ArrayList<>(picked.values());
    }

    static String json(List<LandClaim> claims) {
        JsonArray rows = new JsonArray();
        for (LandClaim claim : claims) rows.add(DatasetRepository.encode(claim));
        return rows.toString();
    }

    /** Removes the claims and their sub-claims in one commit; refused while any of them has an unfinished sale or a lease. */
    CompletableFuture<Integer> remove(List<LandClaim> claims, java.util.function.Predicate<UUID> leased) {
        for (LandClaim claim : claims) {
            if (trading.hasPending(claim.id())) throw new IllegalStateException("CLAIM_HAS_PENDING_TRADE");
            if (leased.test(claim.id())) throw new IllegalStateException("CLAIM_HAS_LEASE");
        }
        return lands.deleteAll(claims).thenApply(revision -> claims.size());
    }

    CompletableFuture<Integer> restore(String claimsJson) {
        List<LandClaim> claims = new ArrayList<>();
        for (JsonElement row : JsonParser.parseString(claimsJson).getAsJsonArray()) claims.add(DatasetRepository.decode(row.getAsJsonObject()));
        return lands.restoreAll(claims);
    }

    /** For tokaWorlds after a world was renamed; refused while a transaction is unfinished, since it still names the old world. */
    CompletableFuture<Integer> renameWorld(String from, String to) {
        if (trading.hasPending()) throw new IllegalStateException("Unfinished land transactions must be recovered before renaming a world");
        return lands.renameWorld(from, to);
    }
}
