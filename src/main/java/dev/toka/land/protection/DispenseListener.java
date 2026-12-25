package dev.toka.land.protection;

import cn.nukkit.event.EventHandler;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockDispenseEvent;
import dev.toka.land.Main;

/**
 * Dispensers and droppers must not act across a claim's edge. Kept apart from the other listeners because the event
 * only exists on newer cores, where it is registered.
 */
public final class DispenseListener implements Listener {
    private final Main plugin;
    public DispenseListener(Main plugin){this.plugin=plugin;}

    @EventHandler(ignoreCancelled=true)
    public void onDispense(BlockDispenseEvent event){
        if(plugin.queries().crossesBoundary(event.getBlock(),event.getTarget(),"protection.dispensers.prevent-boundary-crossing"))
            event.setCancelled();
    }
}
