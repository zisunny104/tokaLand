package dev.toka.land.form;

import cn.nukkit.Player;
import cn.nukkit.form.element.ElementDropdown;
import cn.nukkit.form.element.ElementHeader;
import cn.nukkit.form.element.ElementLabel;
import cn.nukkit.form.element.ElementToggle;
import cn.nukkit.form.window.FormWindowCustom;
import dev.toka.land.Main;
import dev.toka.land.model.AccessPolicy;
import dev.toka.land.model.ClaimKind;
import dev.toka.land.model.LandClaim;
import dev.toka.land.model.UseFeature;
import java.util.*;

/** Facility selection and settings, hosted by the shared land window dispatcher. */
public final class FacilityWindow {
    private static final List<AccessPolicy.Mode> MODES = List.of(AccessPolicy.Mode.values());
    private final Main plugin;

    public FacilityWindow(Main plugin) { this.plugin = plugin; }

    private String t(Player player, String key, Object... args) {
        return plugin.texts().text(player, key, args);
    }

    private boolean allowed(Player player) {
        if (player.hasPermission("tokaland.admin")) {
            if (plugin.isReady()) return true;
            player.sendMessage(t(player, "ui.unavailable", "tokaLand"));
            return false;
        }
        player.sendMessage(t(player, "command.denied"));
        return false;
    }

    public void list(Player player) { list(player, "", 0, false); }

    private void list(Player player, String query, int page, boolean nearby) {
        if (!allowed(player)) return;
        var host = plugin.window();
        var source = nearby ? nearby(player) : plugin.facilities().list();
        var duplicates = new HashMap<String, Integer>();
        source.forEach(claim -> duplicates.merge(claim.name().toLowerCase(Locale.ROOT), 1, Integer::sum));
        String needle = query.strip().toLowerCase(Locale.ROOT);
        var rows = source.stream().filter(claim -> claim.name().toLowerCase(Locale.ROOT).contains(needle)
                        || claim.type().toLowerCase(Locale.ROOT).contains(needle) || claim.id().toString().contains(needle))
                .sorted(Comparator.comparing(LandClaim::name, String.CASE_INSENSITIVE_ORDER).thenComparing(LandClaim::id))
                .map(claim -> new LandWindow.Row(claim.name() + " (" + claim.type() + ")"
                        + (duplicates.get(claim.name().toLowerCase(Locale.ROOT)) > 1 ? " [" + claim.id().toString().substring(0, 8) + "]" : ""), "textures/items/minecart_normal",
                        () -> open(player, claim, () -> list(player, query, page, nearby)))).toList();
        var fixed = List.of(
                new LandWindow.Row(t(player, "window.search"), "textures/ui/magnifyingGlass",
                        () -> host.searchForm(player, query, value -> list(player, value, 0, nearby))),
                new LandWindow.Row(t(player, nearby ? "facility.window.all" : "facility.window.nearby"), "textures/items/compass_item",
                        () -> list(player, query, 0, !nearby)));
        host.paged(player, t(player, "facility.window.listTitle"),
                t(player, nearby ? "facility.window.nearbyHint" : "facility.window.listHint", rows.size()),
                fixed, rows, page, p -> list(player, query, p, nearby), () -> host.open(player));
    }

    /** Include the block supporting the player without scanning unrelated levels below them. */
    List<LandClaim> nearby(Player player) {
        var hits = new LinkedHashMap<UUID, LandClaim>();
        for (int y : new int[]{player.getFloorY(), player.getFloorY() - 1})
            for (var claim : plugin.findAllAt(player.getLevel().getFolderName(), player.getFloorX(), y, player.getFloorZ()))
                if (claim.kind() == ClaimKind.FACILITY) hits.putIfAbsent(claim.id(), claim);
        return List.copyOf(hits.values());
    }

    public void open(Player player, LandClaim claim) { open(player, claim, () -> list(player)); }

    private void open(Player player, LandClaim selected, Runnable back) {
        if (!allowed(player)) return;
        var found = plugin.getClaim(selected.id()).filter(claim -> claim.kind() == ClaimKind.FACILITY);
        if (found.isEmpty()) { player.sendMessage(t(player, "facility.window.changed")); back.run(); return; }
        var claim = found.get();
        var host = plugin.window();
        String content = t(player, "facility.window.detail", claim.type(), claim.id());
        if (claim.accessPolicy().locked()) content += "\n" + t(player, "facility.window.locked");
        var menu = host.menu(player, t(player, "facility.window.title", claim.name()), content)
                .button(t(player, "window.back"), "textures/ui/arrow_left", back);
        if (!claim.accessPolicy().locked())
            menu.button(t(player, "facility.window.edit"), "textures/ui/icon_setting", () -> edit(player, claim, back));
        menu.button(t(player, "window.showBounds"), "textures/items/map_filled", () -> {
            if (!allowed(player)) return;
            plugin.getClaim(claim.id()).ifPresent(current -> host.showBounds(player, current));
        }).show();
    }
    private void edit(Player player, LandClaim claim, Runnable back) {
        if (!allowed(player)) return;
        var form = new FormWindowCustom(t(player, "facility.window.title", claim.name()));
        form.addElement(new ElementHeader(t(player, "facility.window.title", claim.name())));
        form.addElement(new ElementLabel(t(player, "facility.window.useHint")));
        form.addElement(new ElementDropdown(t(player, "facility.window.mode"),
                MODES.stream().map(mode -> t(player, "facility.window.modes." + mode.name())).toList(),
                MODES.indexOf(claim.accessPolicy().mode())));
        var on = UseFeature.of(claim.details().useFeatures());
        for (var feature : UseFeature.values())
            form.addElement(new ElementToggle(t(player, "facility.window.features." + feature.name()), on.contains(feature)));
        plugin.window().show(player, form, response -> {
            if (!(response instanceof cn.nukkit.form.response.FormResponseCustom answer) || !allowed(player)) return;
            if (plugin.getClaim(claim.id()).filter(claim::equals).isEmpty()) {
                player.sendMessage(t(player, "facility.window.changed")); back.run(); return;
            }
            var picked = answer.getDropdownResponse(2);
            if (picked == null || picked.getElementID() < 0 || picked.getElementID() >= MODES.size()) return;
            List<String> features = new ArrayList<>();
            for (var feature : UseFeature.values())
                if (answer.getToggleResponse(3 + feature.ordinal())) features.add(feature.name());
            try {
                plugin.facilities().settings(player, claim.id().toString(), MODES.get(picked.getElementID()), features)
                        .whenComplete((result, error) -> plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                            if (!player.isOnline()) return;
                            player.sendMessage(t(player, error == null ? "facility.window.saved" : "facility.window.failed"));
                            back.run();
                        }));
            } catch (IllegalArgumentException | IllegalStateException error) {
                player.sendMessage(t(player, "facility.window.failed"));
            }
        });
    }
}
