package dev.toka.land;

import cn.nukkit.Player;
import cn.nukkit.utils.Config;
import dev.toka.land.model.*;
import java.util.*;
import java.util.stream.Collectors;
import java.util.concurrent.CompletableFuture;

/** Roads, rails and other facility claims, created by administrators from the selection tool. */
public final class Facilities {
    private final Main plugin;
    private final LandService lands;
    private volatile FacilityTypes types;

    Facilities(Main plugin, LandService lands, Config config) {
        this.plugin = plugin;
        this.lands = lands;
        reload(config);
    }

    /** Reads the facility types again from the (re-read) config. */
    void reload(Config config) {
        Map<String, FacilityTypes.Reach> reach = new HashMap<>();
        var section = config.getSection("facility.types");
        for (String name : section.getKeys(false))
            reach.put(name, new FacilityTypes.Reach(section.getInt(name + ".below", 0), section.getInt(name + ".above", 0)));
        this.types = new FacilityTypes(reach);
    }

    public FacilityTypes types() { return types; }

    /** Completes with CREATED, or EXTENDED when a facility of the same name and type gained a part. */
    public CompletableFuture<String> save(Player player, String type, String name) {
        plugin.requirePrimaryThread();
        if (!Main.ownsLand() || plugin.maintenanceLocked()) throw new IllegalStateException("LAND_NOT_ACTIVE");
        if (!player.hasPermission("tokaland.admin")) throw new IllegalStateException("MANAGE_DENIED");
        if (!types.has(type)) throw new IllegalArgumentException("UNKNOWN_FACILITY_TYPE");
        var tool = plugin.selectionTool();
        var draft = tool == null ? null : tool.get(player.getUniqueId());
        if (draft == null || draft.first() == null || draft.second() == null || !draft.first().world().equals(draft.second().world()))
            throw new IllegalStateException("SELECTION_REQUIRED");
        String kind = type.toLowerCase(Locale.ROOT);
        var part = draft.exactBounds() ? draft.geometry() : types.select(kind, draft.first().world(), draft.first().x(), draft.first().y(), draft.first().z(),
                draft.second().x(), draft.second().y(), draft.second().z());
        var existing = name == null ? null : named(name);
        CompletableFuture<String> work;
        String status;
        if (existing != null) {
            if (!existing.type().equals(kind)) throw new IllegalStateException("FACILITY_TYPE_MISMATCH");
            if (existing.accessPolicy().locked()) throw new IllegalStateException("CLAIM_LOCKED");
            work = lands.edit(existing, ClaimEdits.addSelection(existing, part));
            status = "EXTENDED";
        } else {
            UUID id = UUID.randomUUID();
            String label = name == null || name.isBlank() ? kind + "-" + id.toString().substring(0, 8) : name.strip();
            if (ReservedNames.is(label)) throw new IllegalArgumentException("RESERVED_NAME");
            // PROTECT: only administrators and the registered external authority may build here.
            var claim = new LandClaim(id, label, ClaimKind.FACILITY, kind, null, null, false, false, List.of(part), List.of(),
                    new AccessPolicy(AccessPolicy.Mode.PROTECT, false), Map.of(), null, null,
                    new ClaimDetails(player.getUniqueId(), player.getName(), null, false));
            work = lands.create(claim);
            status = "CREATED";
        }
        return work.thenApply(revision -> { tool.forget(player.getUniqueId(), draft); return status; });
    }

    /** Console or administrator: creates the named facility from exact coordinates, or adds a part to it. The name "-" creates a new one with a random name. */
    public CompletableFuture<String> add(cn.nukkit.command.CommandSender sender, String type, String name, LandSelection part) {
        requireAdmin(sender);
        if (!types.has(type)) throw new IllegalArgumentException("UNKNOWN_FACILITY_TYPE");
        String kind = type.toLowerCase(Locale.ROOT);
        UUID id = UUID.randomUUID();
        String label = name.strip().equals("-") ? kind + "-" + id.toString().substring(0, 8) : name.strip();
        var existing = named(label);
        if (existing != null) {
            if (!existing.type().equals(kind)) throw new IllegalStateException("FACILITY_TYPE_MISMATCH");
            if (existing.accessPolicy().locked()) throw new IllegalStateException("CLAIM_LOCKED");
            return lands.edit(existing, ClaimEdits.addSelection(existing, part)).thenApply(revision -> "EXTENDED " + existing.name());
        }
        if (!name.strip().equals("-") && ReservedNames.isForFacility(label)) throw new IllegalArgumentException("RESERVED_NAME");
        var creator = sender instanceof Player p ? p.getUniqueId() : null;
        var claim = new LandClaim(id, label, ClaimKind.FACILITY, kind, null, null, false, false, List.of(part), List.of(),
                new AccessPolicy(AccessPolicy.Mode.PROTECT, false), Map.of(), null, null,
                new ClaimDetails(creator, sender.getName(), null, false));
        return lands.create(claim).thenApply(revision -> "CREATED " + label);
    }

    /** The one facility with this name or ID, or null when there is none; several of a name are never guessed between. */
    public LandClaim named(String idOrName) {
        if (idOrName.isBlank()) return null;
        try {
            return ClaimTargets.resolve(list(), idOrName.strip());
        } catch (ClaimTargets.Ambiguous ambiguous) {
            throw ambiguous;
        } catch (IllegalArgumentException none) {
            return null;
        }
    }

    /** Facilities by name, for paging. */
    public List<LandClaim> list() {
        return plugin.allClaims().stream().filter(c -> c.kind() == ClaimKind.FACILITY)
                .sorted(Comparator.comparing(LandClaim::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** Finds a facility by UUID or by a name that matches exactly one facility. */
    public LandClaim find(String idOrName) {
        List<LandClaim> all = list();
        try {
            UUID id = UUID.fromString(idOrName.strip());
            return all.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow(() -> new IllegalStateException("FACILITY_NOT_FOUND"));
        } catch (IllegalArgumentException notAnId) { /* fall through to the name lookup */ }
        List<LandClaim> matches = all.stream().filter(c -> c.name().equalsIgnoreCase(idOrName.strip())).toList();
        if (matches.size() > 1) throw new IllegalStateException("FACILITY_AMBIGUOUS");
        return matches.stream().findFirst().orElseThrow(() -> new IllegalStateException("FACILITY_NOT_FOUND"));
    }

    private void requireAdmin(cn.nukkit.command.CommandSender player) {
        plugin.requirePrimaryThread();
        if (!Main.ownsLand() || plugin.maintenanceLocked()) throw new IllegalStateException("LAND_NOT_ACTIVE");
        if (!player.hasPermission("tokaland.admin")) throw new IllegalStateException("MANAGE_DENIED");
    }

    /** A locked facility can only be unlocked; every other change waits for that. */
    private LandClaim editable(cn.nukkit.command.CommandSender player, String idOrName) {
        requireAdmin(player);
        LandClaim claim = find(idOrName);
        if (claim.accessPolicy().locked()) throw new IllegalStateException("CLAIM_LOCKED");
        return claim;
    }

    public CompletableFuture<String> delete(cn.nukkit.command.CommandSender player, String idOrName) {
        return lands.delete(editable(player, idOrName));
    }

    public CompletableFuture<String> expand(cn.nukkit.command.CommandSender player, String idOrName, LandSelection part) {
        LandClaim claim = editable(player, idOrName);
        return lands.edit(claim, ClaimEdits.addSelection(claim, part));
    }

    /** Replaces the part at the given index (from 0) by another in the same world. */
    public CompletableFuture<String> resize(cn.nukkit.command.CommandSender sender, String idOrName, int index, LandSelection part) {
        LandClaim claim = editable(sender, idOrName);
        return lands.edit(claim, ClaimEdits.replaceSelection(claim, index, part));
    }

    public CompletableFuture<String> rename(cn.nukkit.command.CommandSender sender, String idOrName, String name) {
        LandClaim claim = editable(sender, idOrName);
        String label = name.strip();
        if (ReservedNames.isForFacility(label)) throw new IllegalArgumentException("RESERVED_NAME");
        // Facility names are matched without case, so two that differ only in case would be ambiguous.
        if (list().stream().anyMatch(c -> !c.id().equals(claim.id()) && c.name().equalsIgnoreCase(label)))
            throw new IllegalStateException("NAME_CONFLICT");
        return lands.edit(claim, ClaimEdits.rename(claim, label));
    }

    public CompletableFuture<String> retype(Player player, String idOrName, String type) {
        if (!types.has(type)) throw new IllegalArgumentException("UNKNOWN_FACILITY_TYPE");
        LandClaim claim = editable(player, idOrName);
        return lands.edit(claim, ClaimEdits.facilityType(claim, type.toLowerCase(Locale.ROOT)));
    }

    /** Sets who may build: PRIVATE (administrators only), OPEN (anyone), PROTECT (administrators and the external authority) or USE (anyone may use and farm, administrators build). */
    public CompletableFuture<String> mode(cn.nukkit.command.CommandSender player, String idOrName, AccessPolicy.Mode mode) {
        LandClaim claim = editable(player, idOrName);
        return lands.edit(claim, ClaimEdits.policy(claim, new AccessPolicy(mode, false)));
    }

    /** The mode and the USE mode switches in one change, for the window. */
    public CompletableFuture<String> settings(Player player, String idOrName, AccessPolicy.Mode mode, java.util.List<String> useFeatures) {
        LandClaim claim = editable(player, idOrName);
        return lands.edit(claim, ClaimEdits.settings(claim, new AccessPolicy(mode, false), useFeatures));
    }

    public CompletableFuture<String> lock(Player player, String idOrName, boolean locked) {
        requireAdmin(player);
        LandClaim claim = find(idOrName);
        return lands.edit(claim, ClaimEdits.policy(claim, new AccessPolicy(claim.accessPolicy().mode(), locked)));
    }

    public String names() { return types.names().stream().collect(Collectors.joining(", ")); }
}
