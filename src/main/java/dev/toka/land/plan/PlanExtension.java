package dev.toka.land.plan;
import com.djrapitops.plan.capability.CapabilityService;
import com.djrapitops.plan.extension.*;
import com.djrapitops.plan.extension.annotation.*;
import com.djrapitops.plan.extension.builder.ExtensionDataBuilder;
import com.djrapitops.plan.extension.icon.Color;
import com.djrapitops.plan.extension.icon.Family;
import com.djrapitops.plan.extension.icon.Icon;
import com.djrapitops.plan.extension.table.Table;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

@PluginInfo(name = "tokaLand", iconName = "map", color = Color.GREEN)
public final class PlanExtension implements DataExtension, AutoCloseable {
    private final Set<String> fields;
    private final Supplier<PlanSnapshot> snapshots;
    private final Function<String, String> text;
    private volatile boolean active = true;
    private ExtensionService registered;
    public PlanExtension(Set<String> fields, Supplier<PlanSnapshot> snapshots, Function<String, String> text) {
        this.fields = Set.copyOf(fields); this.snapshots = snapshots; this.text = text;
    }
    public boolean register() {
        if (!CapabilityService.getInstance().hasCapability("DATA_EXTENSION_BUILDER_API")) return false;
        ExtensionService service = ExtensionService.getInstance();
        if (service.register(this).isEmpty()) return false;
        registered = service;
        return true;
    }
    public PlanSnapshot snapshot() {
        PlanSnapshot value = snapshots.get();
        if (!active || value == null) throw new NotReadyException();
        return value;
    }
    @Override public CallEvents[] callExtensionMethodsOn() {
        return new CallEvents[]{CallEvents.PLAYER_JOIN, CallEvents.PLAYER_LEAVE, CallEvents.PLAYER_PERIODICAL,
                CallEvents.SERVER_EXTENSION_REGISTER, CallEvents.SERVER_PERIODICAL};
    }
    @Override public void close() {
        active = false;
        if (registered != null) { registered.unregister(this); registered = null; }
    }
    private void count(ExtensionDataBuilder builder, String key, String icon, Color color, int priority, long value) {
        builder.addValue(Long.class, builder.valueBuilder(text.apply(key)).icon(icon, Family.SOLID, color).priority(priority).buildNumber(value));
    }
    @DataBuilderProvider public ExtensionDataBuilder player(UUID id) {
        PlanSnapshot value = snapshot();
        ExtensionDataBuilder builder = newExtensionDataBuilder();
        if (fields.contains("holdings")) builder.addValue(Long.class, builder.valueBuilder(text.apply("plan.holdings"))
                .icon("map", Family.SOLID, Color.GREEN).priority(100).showInPlayerTable().buildNumber(value.holdings().getOrDefault(id, 0L)));
        return builder;
    }
    @DataBuilderProvider public ExtensionDataBuilder server() {
        PlanSnapshot value = snapshot();
        ExtensionDataBuilder builder = newExtensionDataBuilder();
        if (fields.contains("claims")) {
            count(builder, "plan.playerClaims", "house", Color.GREEN, 100, value.playerClaims());
            count(builder, "plan.publicClaims", "tree", Color.TEAL, 90, value.publicClaims());
            count(builder, "plan.facilities", "building", Color.BLUE, 80, value.facilities());
            count(builder, "plan.subClaims", "object-group", Color.BLUE_GREY, 70, value.subClaims());
        }
        if (fields.contains("lettings")) {
            count(builder, "plan.leased", "key", Color.AMBER, 60, value.leased());
            count(builder, "plan.forRent", "sign-hanging", Color.ORANGE, 50, value.forRent());
            count(builder, "plan.auctions", "gavel", Color.DEEP_ORANGE, 40, value.auctions());
        }
        if (fields.contains("holdings") && !value.largest().isEmpty()) {
            Table.Factory table = Table.builder().columnOne(text.apply("plan.column.player"), Icon.called("user").build())
                    .columnTwo(text.apply("plan.holdings"), Icon.called("map").build());
            for (PlanSnapshot.Holder holder : value.largest()) table.addRow(holder.name(), holder.claims());
            builder.addTable("holders", table.build(), Color.GREEN);
        }
        return builder;
    }
}
