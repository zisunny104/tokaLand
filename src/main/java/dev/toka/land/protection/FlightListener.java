package dev.toka.land.protection;

import cn.nukkit.AdventureSettings;
import cn.nukkit.Player;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.EventPriority;
import cn.nukkit.event.Listener;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.player.PlayerGameModeChangeEvent;
import cn.nukkit.event.player.PlayerMoveEvent;
import cn.nukkit.event.player.PlayerQuitEvent;
import cn.nukkit.event.player.PlayerTeleportEvent;
import cn.nukkit.level.Location;
import cn.nukkit.plugin.Plugin;
import dev.toka.land.Main;
import dev.toka.land.model.ClaimFlight;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Flight inside claims that switched it on, for players with the permission. Works on its own; when tokaProtect is running
 * its flight rule it owns the decision (it adds world and region settings), so this steps aside, and takes over again if
 * tokaProtect stops or its flight feature trips. It only takes back flight it gave. Survival and adventure only.
 */
public final class FlightListener implements Listener {
    private static final long LANDING_MILLIS = 30_000L;

    private final Main plugin;
    private final Set<UUID> granted = new HashSet<>();
    /** Players who lost flight in the air: their next fall damage is waived until the time shown. */
    private final Map<UUID, Long> landing = new HashMap<>();
    private volatile Plugin seen;
    private volatile Method protectHandlesFlight;

    public FlightListener(Main plugin) { this.plugin = plugin; }

    /** Whether the player may fly where flight is allowed. The tokaprotect node is the earlier name and still counts. */
    public static boolean permitted(Player player) {
        return player.hasPermission("tokaland.fly") || player.hasPermission("tokaprotect.fly");
    }

    private boolean protectHandles() {
        Plugin protect = plugin.getServer().getPluginManager().getPlugin("tokaProtect");
        if (protect == null || !protect.isEnabled()) return false;
        if (seen != protect) {
            try { protectHandlesFlight = Class.forName("dev.toka.protect.Main", true, protect.getClass().getClassLoader()).getMethod("handlesFlight"); }
            catch (ReflectiveOperationException | LinkageError older) { protectHandlesFlight = null; }
            seen = protect;
        }
        Method check = protectHandlesFlight;
        // A tokaProtect too old to say runs flight by itself: leave it alone.
        if (check == null) return true;
        try { return (Boolean) check.invoke(null); }
        catch (ReflectiveOperationException | LinkageError gone) { return false; }
    }

    private void apply(Player player, Location at) {
        if (player.isCreative() || player.isSpectator()) return;
        boolean has = granted.contains(player.getUniqueId());
        boolean permitted = permitted(player);
        if (!has && !permitted) return;
        boolean want = permitted && at.getLevel() != null && !protectHandles() && Main.ownsLand()
                && ClaimFlight.allows(plugin.findAllAt(at.getLevel().getFolderName(), at.getFloorX(), at.getFloorY(), at.getFloorZ()));
        if (!want) {
            if (has) revoke(player);
            return;
        }
        AdventureSettings settings = player.getAdventureSettings();
        // Checked again even when given before: the other side of a handover may have switched it off.
        if (has && settings.get(AdventureSettings.Type.ALLOW_FLIGHT)) return;
        granted.add(player.getUniqueId());
        settings.set(AdventureSettings.Type.ALLOW_FLIGHT, true);
        settings.update();
    }

    private void revoke(Player player) {
        if (!granted.remove(player.getUniqueId())) return;
        AdventureSettings settings = player.getAdventureSettings();
        if (settings.get(AdventureSettings.Type.FLYING)) landing.put(player.getUniqueId(), System.currentTimeMillis() + LANDING_MILLIS);
        settings.set(AdventureSettings.Type.ALLOW_FLIGHT, false);
        settings.set(AdventureSettings.Type.FLYING, false);
        settings.update();
    }

    /** For when the plugin stops. */
    public void release() {
        for (Player player : plugin.getServer().getOnlinePlayers().values()) if (granted.contains(player.getUniqueId())) revoke(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location from = event.getFrom(), to = event.getTo();
        if (from.getFloorX() == to.getFloorX() && from.getFloorY() == to.getFloorY() && from.getFloorZ() == to.getFloorZ() && from.getLevel() == to.getLevel()) return;
        apply(event.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) { apply(event.getPlayer(), event.getTo()); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL || !(event.getEntity() instanceof Player player)) return;
        Long until = landing.remove(player.getUniqueId());
        if (until != null && until >= System.currentTimeMillis()) event.setCancelled();
    }

    @EventHandler public void onGameMode(PlayerGameModeChangeEvent event) { granted.remove(event.getPlayer().getUniqueId()); }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        granted.remove(event.getPlayer().getUniqueId());
        landing.remove(event.getPlayer().getUniqueId());
    }
}
