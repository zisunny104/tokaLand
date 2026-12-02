package dev.toka.land.model;

import java.util.*;

/** Correctness-first spatial lookup. It deduplicates multiple matching pieces but returns every claim hit. */
public final class LandIndex {
    private static final long MAX_INDEX_CELLS_PER_SELECTION = 4096;
    private final Map<UUID, LandClaim> claims;
    private final Map<String, Grid> grids = new HashMap<>();
    private volatile Map<UUID, List<LandClaim>> byOwner;
    private volatile Map<UUID, List<LandClaim>> byMember;

    private static final LandClaim[] NONE = new LandClaim[0];
    /** The claims in a sort order that is by ID text, the order every answer has always had. */
    private static final Comparator<LandClaim> BY_ID_TEXT = Comparator.comparing(claim -> claim.id().toString());

    /**
     * One world's 16x16 columns: a long-keyed open-addressing table whose values are arrays already sorted by ID text, so a point
     * lookup allocates nothing but the answer. Claims too large to cut into columns wait in {@code broad} and are always tried.
     */
    private static final class Grid {
        long[] keys = new long[16];
        LandClaim[][] values = new LandClaim[16][];
        int size;
        LandClaim[] broad = NONE;

        static long key(int cellX, int cellZ) { return ((long) cellX << 32) ^ (cellZ & 0xffffffffL); }

        private static int slot(long key, int mask) {
            long h = key * 0x9E3779B97F4A7C15L;
            return (int) (h ^ (h >>> 32)) & mask;
        }

        LandClaim[] get(long key) {
            int mask = keys.length - 1;
            for (int i = slot(key, mask); ; i = (i + 1) & mask) {
                LandClaim[] found = values[i];
                if (found == null) return null;
                if (keys[i] == key) return found;
            }
        }

        void put(long key, LandClaim[] value) {
            if ((size + 1) * 2 > keys.length) grow();
            int mask = keys.length - 1;
            int i = slot(key, mask);
            while (values[i] != null) i = (i + 1) & mask;
            keys[i] = key;
            values[i] = value;
            size++;
        }

        private void grow() {
            long[] oldKeys = keys;
            LandClaim[][] oldValues = values;
            keys = new long[oldKeys.length * 2];
            values = new LandClaim[oldKeys.length * 2][];
            size = 0;
            for (int i = 0; i < oldKeys.length; i++) if (oldValues[i] != null) put(oldKeys[i], oldValues[i]);
        }
    }

    public LandIndex(Collection<LandClaim> claims) {
        Map<UUID, LandClaim> indexed = new HashMap<>();
        Set<UUID> selectionIds = new HashSet<>();
        for (LandClaim claim : claims) {
            if (indexed.putIfAbsent(claim.id(), claim) != null)
                throw new IllegalArgumentException("duplicate claim ID: " + claim.id());
            for (LandSelection selection : claim.selections())
                if (!selectionIds.add(selection.id()))
                    throw new IllegalArgumentException("duplicate selection ID: " + selection.id());
        }
        this.claims = Map.copyOf(indexed);
        validateParents();
        buildSpatialIndex();
    }

    public List<LandClaim> findAllAt(String world, int x, int y, int z) {
        Grid grid = grids.get(world);
        if (grid == null) return List.of();
        LandClaim[] column = grid.get(Grid.key(x >> 4, z >> 4));
        LandClaim[] broad = grid.broad;
        if (broad.length == 0) {
            if (column == null) return List.of();
            LandClaim first = null;
            ArrayList<LandClaim> hits = null;
            for (LandClaim claim : column) {
                if (!claim.contains(world, x, y, z)) continue;
                if (first == null) first = claim;
                else {
                    if (hits == null) { hits = new ArrayList<>(4); hits.add(first); }
                    hits.add(claim);
                }
            }
            if (first == null) return List.of();
            return hits == null ? List.of(first) : Collections.unmodifiableList(hits);
        }
        // Rare: a claim too large for columns takes part, so merge, deduplicate by identity and sort again.
        Set<LandClaim> candidates = Collections.newSetFromMap(new IdentityHashMap<>());
        if (column != null) candidates.addAll(Arrays.asList(column));
        candidates.addAll(Arrays.asList(broad));
        return candidates.stream().filter(claim -> claim.contains(world, x, y, z)).sorted(BY_ID_TEXT).toList();
    }

    /** Claims whose effective owner is the player, resolved once per immutable index. */
    public List<LandClaim> ownedBy(UUID owner) {
        Map<UUID, List<LandClaim>> map = byOwner;
        if (map == null) {
            Map<UUID, List<LandClaim>> built = new HashMap<>();
            for (LandClaim claim : claims.values())
                ClaimAccess.effectiveOwner(this, claim.id()).ifPresent(id -> built.computeIfAbsent(id, k -> new ArrayList<>()).add(claim));
            built.replaceAll((k, v) -> List.copyOf(v));
            byOwner = map = built;
        }
        return map.getOrDefault(owner, List.of());
    }

    /**
     * Claims where the player is an explicit member and not the owner, resolved like {@link ClaimAccess#isMember}. Like the owner map it is
     * built once per immutable index (which is replaced on every change), so the member list stays right without being maintained.
     */
    public List<LandClaim> memberOf(UUID player) {
        Map<UUID, List<LandClaim>> map = byMember;
        if (map == null) {
            Map<UUID, List<LandClaim>> built = new HashMap<>();
            for (LandClaim claim : claims.values())
                for (UUID candidate : ClaimAccess.granteeCandidates(this, claim))
                    if (ClaimAccess.isMember(this, claim.id(), candidate)) built.computeIfAbsent(candidate, k -> new ArrayList<>()).add(claim);
            built.replaceAll((k, v) -> List.copyOf(v));
            byMember = map = built;
        }
        return map.getOrDefault(player, List.of());
    }

    public Optional<LandClaim> get(UUID id) { return Optional.ofNullable(claims.get(id)); }
    public Collection<LandClaim> all() { return claims.values(); }

    private void buildSpatialIndex() {
        Map<String, Map<Long, Set<LandClaim>>> columns = new HashMap<>();
        Map<String, Set<LandClaim>> broadClaims = new HashMap<>();
        for (LandClaim claim : claims.values()) for (LandSelection part : claim.selections()) {
            int minCellX = Math.floorDiv(part.minX(), 16), maxCellX = Math.floorDiv(part.maxX(), 16);
            int minCellZ = Math.floorDiv(part.minZ(), 16), maxCellZ = Math.floorDiv(part.maxZ(), 16);
            long columnCount = (long) maxCellX - minCellX + 1;
            long rows = (long) maxCellZ - minCellZ + 1;
            if (columnCount * rows > MAX_INDEX_CELLS_PER_SELECTION) {
                broadClaims.computeIfAbsent(part.world(), ignored -> Collections.newSetFromMap(new IdentityHashMap<>())).add(claim);
                continue;
            }
            Map<Long, Set<LandClaim>> worldCells = columns.computeIfAbsent(part.world(), ignored -> new HashMap<>());
            for (int cellX = minCellX; cellX <= maxCellX; cellX++)
                for (int cellZ = minCellZ; cellZ <= maxCellZ; cellZ++)
                    worldCells.computeIfAbsent(Grid.key(cellX, cellZ), ignored -> Collections.newSetFromMap(new IdentityHashMap<>())).add(claim);
        }
        Set<String> worlds = new HashSet<>(columns.keySet());
        worlds.addAll(broadClaims.keySet());
        for (String world : worlds) {
            Grid grid = new Grid();
            columns.getOrDefault(world, Map.of()).forEach((key, set) -> grid.put(key, set.stream().sorted(BY_ID_TEXT).toArray(LandClaim[]::new)));
            grid.broad = broadClaims.getOrDefault(world, Set.of()).stream().sorted(BY_ID_TEXT).toArray(LandClaim[]::new);
            grids.put(world, grid);
        }
    }

    private void validateParents() {
        for (LandClaim claim : claims.values()) {
            Set<UUID> path = new HashSet<>();
            LandClaim current = claim;
            while (current.parentClaimId() != null) {
                if (!path.add(current.id())) throw new IllegalArgumentException("claim parent cycle at " + current.id());
                LandClaim parent = claims.get(current.parentClaimId());
                if (parent == null) throw new IllegalArgumentException("missing parent claim for " + claim.id());
                for (LandSelection childPart : current.selections()) {
                    if (!coveredByUnion(childPart, parent.selections()))
                        throw new IllegalArgumentException("child claim selection is outside parent: " + current.id());
                }
                current = parent;
            }
        }
    }

    /** Integer block volumes use half-open long bounds, including MAX_VALUE + 1. */
    private record Box(long x1,long y1,long z1,long x2,long y2,long z2) {
        static Box of(LandSelection s) {
            return new Box(s.minX(),s.ignoreHeight()?Integer.MIN_VALUE:s.minY(),s.minZ(),
                    (long)s.maxX()+1,s.ignoreHeight()?(long)Integer.MAX_VALUE+1:(long)s.maxY()+1,(long)s.maxZ()+1);
        }
        void subtract(Box cover,List<Box> remaining) {
            long a=Math.max(x1,cover.x1),b=Math.max(y1,cover.y1),c=Math.max(z1,cover.z1);
            long d=Math.min(x2,cover.x2),e=Math.min(y2,cover.y2),f=Math.min(z2,cover.z2);
            if(a>=d||b>=e||c>=f){remaining.add(this);return;}
            if(x1<a)remaining.add(new Box(x1,y1,z1,a,y2,z2));
            if(d<x2)remaining.add(new Box(d,y1,z1,x2,y2,z2));
            if(y1<b)remaining.add(new Box(a,y1,z1,d,b,z2));
            if(e<y2)remaining.add(new Box(a,e,z1,d,y2,z2));
            if(z1<c)remaining.add(new Box(a,b,z1,d,e,c));
            if(f<z2)remaining.add(new Box(a,b,f,d,e,z2));
        }
    }

    private static boolean coveredByUnion(LandSelection child,List<LandSelection> parents) {
        List<Box> uncovered=List.of(Box.of(child));
        for(LandSelection parent:parents) {
            if(!child.world().equals(parent.world()))continue;
            List<Box> next=new ArrayList<>();
            Box cover=Box.of(parent);
            for(Box piece:uncovered)piece.subtract(cover,next);
            if(next.isEmpty())return true;
            uncovered=next;
        }
        return false;
    }
}
