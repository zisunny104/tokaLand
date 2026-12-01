package dev.toka.land.command;

import dev.toka.land.model.LandClaim;
import java.util.Set;

/** The arguments of /fac list: [type] [world] [page]; null type or world means any. */
record FacilityListFilter(String type, String world, int page) {
    /** @return null when the words are not a type, a world and a page in that order */
    static FacilityListFilter parse(String[] words, Set<String> types, Set<String> worlds) {
        String type = null, world = null;
        int page = 1, end = words.length;
        if (end > 0 && words[end - 1].matches("-?\\d{1,9}")) page = Integer.parseInt(words[--end]);
        for (int i = 0; i < end; i++) {
            String word = words[i];
            String asType = types.stream().filter(word::equalsIgnoreCase).findFirst().orElse(null);
            String asWorld = worlds.stream().filter(word::equalsIgnoreCase).findFirst().orElse(null);
            if (type == null && world == null && asType != null) type = asType;
            else if (world == null && asWorld != null) world = asWorld;
            else return null;
        }
        return new FacilityListFilter(type, world, page);
    }

    boolean matches(LandClaim claim) {
        return (type == null || claim.type().equals(type)) && (world == null || claim.world().equals(world));
    }
}
