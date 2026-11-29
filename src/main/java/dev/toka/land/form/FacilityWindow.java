package dev.toka.land.form;

import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.form.element.ElementDropdown;
import cn.nukkit.form.element.ElementHeader;
import cn.nukkit.form.element.ElementToggle;
import cn.nukkit.form.response.FormResponseCustom;
import cn.nukkit.form.window.FormWindow;
import cn.nukkit.form.window.FormWindowCustom;
import dev.toka.land.Main;
import dev.toka.land.model.AccessPolicy;
import dev.toka.land.model.LandClaim;
import dev.toka.land.model.UseFeature;
import java.util.*;

/** The window of one facility: its mode, and what USE mode lets people do. */
public final class FacilityWindow implements Listener {
    private static final List<AccessPolicy.Mode> MODES = List.of(AccessPolicy.Mode.values());

    private record Open(FormWindow window, UUID claim) {}

    private final Main plugin;
    private final Map<UUID, Open> open = new HashMap<>();

    public FacilityWindow(Main plugin) {
        this.plugin = plugin;
    }

    private String t(Player player, String key, Object... args) {
        return plugin.texts().text(player, key, args);
    }

    public void open(Player player, LandClaim claim) {
        if (!player.hasPermission("tokaland.admin")) return;
        var form = new FormWindowCustom(t(player, "facility.window.title", claim.name()));
        // Element positions: 1 mode, then one switch per feature.
        form.addElement(new ElementHeader(t(player, "facility.window.title", claim.name())));
        form.addElement(new ElementDropdown(t(player, "facility.window.mode"),
                MODES.stream().map(mode -> t(player, "facility.window.modes." + mode.name())).toList(),
                MODES.indexOf(claim.accessPolicy().mode())));
        var on = UseFeature.of(claim.details().useFeatures());
        for (var feature : UseFeature.values())
            form.addElement(new ElementToggle(t(player, "facility.window.features." + feature.name()), on.contains(feature)));
        open.put(player.getUniqueId(), new Open(form, claim.id()));
        player.showFormWindow(form);
    }

    @EventHandler
    public void answered(PlayerFormRespondedEvent event) {
        var player = event.getPlayer();
        Open waiting = open.get(player.getUniqueId());
        if (waiting == null || event.getWindow() != waiting.window()) return;
        open.remove(player.getUniqueId());
        if (event.wasClosed() || !(event.getResponse() instanceof FormResponseCustom answer)) return;
        if (!player.hasPermission("tokaland.admin")) return;
        var mode = MODES.get(answer.getDropdownResponse(1).getElementID());
        List<String> features = new ArrayList<>();
        for (var feature : UseFeature.values())
            if (answer.getToggleResponse(2 + feature.ordinal())) features.add(feature.name());
        try {
            plugin.facilities().settings(player, waiting.claim().toString(), mode, features).whenComplete((result, error) ->
                    player.sendMessage(t(player, error == null ? "facility.window.saved" : "facility.window.failed")));
        } catch (IllegalArgumentException | IllegalStateException error) {
            player.sendMessage(t(player, "facility.window.failed"));
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        open.remove(event.getPlayer().getUniqueId());
    }
}
