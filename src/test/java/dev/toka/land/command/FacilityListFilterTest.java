package dev.toka.land.command;

import org.junit.Test;
import java.util.Set;
import static org.junit.Assert.*;

public class FacilityListFilterTest {
    private static FacilityListFilter parse(String... words) {
        return FacilityListFilter.parse(words, Set.of("road", "rail"), Set.of("world", "Chuklok"));
    }

    @Test public void typeWorldAndPageAreAllOptional() {
        assertEquals(new FacilityListFilter(null, null, 1), parse());
        assertEquals(new FacilityListFilter(null, null, 3), parse("3"));
        assertEquals(new FacilityListFilter("road", null, 1), parse("ROAD"));
        assertEquals(new FacilityListFilter(null, "Chuklok", 2), parse("chuklok", "2"));
        assertEquals(new FacilityListFilter("rail", "world", 2), parse("rail", "world", "2"));
    }

    @Test public void unknownOrMisorderedWordsAreRejected() {
        assertNull(parse("bridge"));
        assertNull(parse("world", "road"));
        assertNull(parse("road", "rail"));
    }
}
