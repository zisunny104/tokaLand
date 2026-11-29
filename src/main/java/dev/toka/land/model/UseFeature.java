package dev.toka.land.model;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/** What a facility in USE mode may switch on for people who cannot build there. */
public enum UseFeature {
    CONTAINERS, INTERACT, PLANT, HARVEST, TOOLS, LIQUID, DECOR;

    public static final Set<UseFeature> DEFAULTS = Set.of(CONTAINERS, INTERACT, PLANT, HARVEST);

    /** The saved names; null means the facility never changed them. */
    public static Set<UseFeature> of(Collection<String> saved) {
        if (saved == null) return DEFAULTS;
        var set = EnumSet.noneOf(UseFeature.class);
        for (var feature : values())
            if (saved.contains(feature.name())) set.add(feature);
        return set;
    }
}
