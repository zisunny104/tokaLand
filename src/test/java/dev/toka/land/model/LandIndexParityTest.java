package dev.toka.land.model;

import org.junit.Test;
import java.util.*;
import java.util.stream.Collectors;
import static org.junit.Assert.*;

/** The grid lookup must answer exactly like the first implementation (same claims, same order); the second test prints timings. */
public class LandIndexParityTest {
    /** The lookup as it was before the sorted column arrays, kept as the reference. */
    private static final class Reference {
        record Cell(int x, int z) {}
        final Map<UUID, LandClaim> claims = new HashMap<>();
        final Map<String, Map<Cell, Set<UUID>>> cells = new HashMap<>();
        final Map<String, Set<UUID>> broad = new HashMap<>();
        Reference(Collection<LandClaim> all) {
            for (LandClaim c : all) claims.put(c.id(), c);
            for (LandClaim claim : all) for (LandSelection part : claim.selections()) {
                int a = Math.floorDiv(part.minX(), 16), b = Math.floorDiv(part.maxX(), 16), c = Math.floorDiv(part.minZ(), 16), d = Math.floorDiv(part.maxZ(), 16);
                if ((long) (b - a + 1) * (d - c + 1) > 4096) { broad.computeIfAbsent(part.world(), w -> new HashSet<>()).add(claim.id()); continue; }
                var m = cells.computeIfAbsent(part.world(), w -> new HashMap<>());
                for (int i = a; i <= b; i++) for (int j = c; j <= d; j++) m.computeIfAbsent(new Cell(i, j), k -> new HashSet<>()).add(claim.id());
            }
        }
        List<LandClaim> findAllAt(String world, int x, int y, int z) {
            Set<UUID> candidates = new HashSet<>(broad.getOrDefault(world, Set.of()));
            candidates.addAll(cells.getOrDefault(world, Map.of()).getOrDefault(new Cell(Math.floorDiv(x, 16), Math.floorDiv(z, 16)), Set.of()));
            return candidates.stream().map(claims::get).filter(Objects::nonNull).filter(c -> c.contains(world, x, y, z))
                    .sorted(Comparator.comparing(c -> c.id().toString())).toList();
        }
    }

    private static LandClaim claim(Random r, String[] worlds, boolean forceBroad) {
        String world = worlds[r.nextInt(worlds.length)];
        int parts = r.nextInt(10) == 0 ? 2 + r.nextInt(2) : 1;
        List<LandSelection> sel = new ArrayList<>();
        for (int i = 0; i < parts; i++) {
            int x = r.nextInt(4000) - 2000, z = r.nextInt(4000) - 2000;
            int w = forceBroad ? 1100 + r.nextInt(300) : r.nextInt(8) == 0 ? 20 + r.nextInt(200) : 1 + r.nextInt(30);
            int d = forceBroad ? 1100 + r.nextInt(300) : r.nextInt(8) == 0 ? 20 + r.nextInt(200) : 1 + r.nextInt(30);
            boolean all = r.nextBoolean();
            int y = r.nextInt(100);
            sel.add(new LandSelection(world, x, y, z, x + w, y + r.nextInt(60), z + d, all));
        }
        ClaimKind kind = r.nextInt(8) == 0 ? ClaimKind.FACILITY : ClaimKind.PLAYER;
        return new LandClaim(UUID.randomUUID(), "n" + r.nextInt(), kind, kind == ClaimKind.FACILITY ? "road" : "land", UUID.randomUUID(), null,
                false, true, sel, List.of(), AccessPolicy.privateDefault(), Map.of(), null, null, ClaimDetails.privateDefaults());
    }

    private static List<LandClaim> claims(Random r, int n, int broad) {
        String[] worlds = {"chuklok", "sunhoi", "nether"};
        List<LandClaim> all = new ArrayList<>();
        for (int i = 0; i < n; i++) all.add(claim(r, worlds, i < broad));
        return all;
    }

    private static void compare(Random r, List<LandClaim> all, int probes) {
        LandIndex index = new LandIndex(all);
        Reference ref = new Reference(all);
        String[] worlds = {"chuklok", "sunhoi", "nether", "missing"};
        int nonEmpty = 0;
        for (int i = 0; i < probes; i++) {
            String world = worlds[r.nextInt(worlds.length)];
            int x, z, y = r.nextInt(160) - 10;
            if (r.nextInt(3) == 0) { // on or beside an edge of a claim
                LandSelection s = all.get(r.nextInt(all.size())).selections().get(0);
                x = (r.nextBoolean() ? s.minX() : s.maxX()) + r.nextInt(3) - 1;
                z = (r.nextBoolean() ? s.minZ() : s.maxZ()) + r.nextInt(3) - 1;
                world = s.world();
            } else { x = r.nextInt(4400) - 2200; z = r.nextInt(4400) - 2200; }
            List<LandClaim> want = ref.findAllAt(world, x, y, z), got = index.findAllAt(world, x, y, z);
            assertEquals(want.stream().map(c -> c.id().toString()).collect(Collectors.toList()), got.stream().map(c -> c.id().toString()).collect(Collectors.toList()));
            if (!want.isEmpty()) nonEmpty++;
        }
        assertTrue("probes should hit claims", nonEmpty > probes / 50);
    }

    @Test public void sameAnswersAsReferenceWithoutBroadClaims() {
        for (int seed = 1; seed <= 5; seed++) compare(new Random(seed), claims(new Random(seed * 31), 1500, 0), 40_000);
    }

    @Test public void sameAnswersAsReferenceWithBroadClaims() {
        for (int seed = 1; seed <= 3; seed++) compare(new Random(seed), claims(new Random(seed * 17), 800, 3), 30_000);
    }

    @Test public void sameAnswersWithOverlapNegativeAndColumnBoundaries() {
        List<LandClaim> all = new ArrayList<>();
        for (int i = -3; i <= 3; i++) all.add(new LandClaim(UUID.randomUUID(), "b" + i, ClaimKind.PLAYER, "land", UUID.randomUUID(), null, false, true,
                List.of(new LandSelection("w", i * 16 - 1, 0, i * 16 - 1, i * 16 + 16, 10, i * 16 + 16, i % 2 == 0)), List.of(), AccessPolicy.privateDefault(), Map.of(), null, null, ClaimDetails.privateDefaults()));
        LandIndex index = new LandIndex(all);
        Reference ref = new Reference(all);
        for (int x = -70; x <= 70; x++) for (int z = -70; z <= 70; z += 3) for (int y : new int[]{-1, 0, 10, 11})
            assertEquals(ref.findAllAt("w", x, y, z), index.findAllAt("w", x, y, z));
    }

    @Test public void benchmarkAgainstReference() {
        // shaped like the live data: ~4600 claims, ~90% small, most in one world
        Random r = new Random(7);
        String[] worlds = {"chuklok", "chuklok", "chuklok", "chuklok", "sunhoi"};
        List<LandClaim> all = new ArrayList<>();
        for (int i = 0; i < 4600; i++) all.add(claim(r, worlds, false));
        LandIndex index = new LandIndex(all);
        Reference ref = new Reference(all);
        int n = 100_000;
        String[] w = new String[n]; int[] xs = new int[n], ys = new int[n], zs = new int[n];
        for (int i = 0; i < n; i++) { w[i] = worlds[r.nextInt(worlds.length)]; xs[i] = r.nextInt(4000) - 2000; zs[i] = r.nextInt(4000) - 2000; ys[i] = 40 + r.nextInt(60); }
        long sink = 0, oldNs = 0, newNs = 0;
        for (int round = 0; round < 6; round++) {
            long t = System.nanoTime();
            for (int i = 0; i < n; i++) sink += ref.findAllAt(w[i], xs[i], ys[i], zs[i]).size();
            long a = System.nanoTime() - t;
            t = System.nanoTime();
            for (int i = 0; i < n; i++) sink += index.findAllAt(w[i], xs[i], ys[i], zs[i]).size();
            long b = System.nanoTime() - t;
            if (round >= 3) { oldNs += a; newNs += b; }
        }
        System.out.printf("BENCH findAllAt 100k random points: old %.1f ms, new %.1f ms (%.0f ns vs %.0f ns per query), sink=%d%n",
                oldNs / 3e6, newNs / 3e6, oldNs / 3e5, newNs / 3e5, sink);
    }
}
