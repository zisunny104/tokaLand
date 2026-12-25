package dev.toka.land.protection;

import cn.nukkit.event.EventHandler;
import cn.nukkit.event.block.BlockPistonEvent;
import cn.nukkit.event.inventory.InventoryMoveItemEvent;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import java.util.List;
import java.util.function.BiPredicate;
import cn.nukkit.event.Listener;
import cn.nukkit.event.block.BlockIgniteEvent;
import cn.nukkit.event.block.BlockSpreadEvent;
import cn.nukkit.event.block.LiquidFlowEvent;
import cn.nukkit.event.entity.CreatureSpawnEvent;
import cn.nukkit.event.entity.EntityDamageEvent;
import cn.nukkit.event.entity.EntityInteractEvent;
import cn.nukkit.event.level.StructureGrowEvent;
import cn.nukkit.event.weather.LightningStrikeEvent;
import dev.toka.land.Main;

/**
 * Boundary-aware protection for non-player world changes.
 * World-wide rules outside claims (liquid, fire and piston clean-up, farmland trampling) belong to tokaProtect.
 */
public final class NaturalChangeListener implements Listener {
    private final Main plugin;
    public NaturalChangeListener(Main plugin){this.plugin=plugin;}

    @EventHandler(ignoreCancelled=true)
    public void onLiquidFlow(LiquidFlowEvent event){
        if(plugin.queries().crossesBoundary(event.getSource(),event.getTo(),"protection.liquids.prevent-boundary-flow"))event.setCancelled();
    }

    private static final String PISTONS="protection.pistons.prevent-boundary-crossing";
    private static final String FIRE="protection.fire.prevent-boundary-spread";
    private static final String HOPPERS="protection.hoppers.prevent-boundary-transfer";

    @EventHandler(ignoreCancelled=true)
    public void onPiston(BlockPistonEvent event){
        if(pistonCrosses(event.getBlock(),event.getDirection(),event.isExtending(),event.getBlocks(),event.getDestroyedBlocks(),
            (from,to)->plugin.queries().crossesBoundary(from,to,PISTONS)))event.setCancelled();
    }

    /** Whether the arm, anything it moves or breaks, or where that ends up, lies in other claims than the piston. */
    static boolean pistonCrosses(Position piston,BlockFace facing,boolean extending,List<? extends Position> moved,
                                 List<? extends Position> broken,BiPredicate<Position,Position> crosses){
        if(extending&&crosses.test(piston,new Position(piston.x+facing.getXOffset(),piston.y+facing.getYOffset(),piston.z+facing.getZOffset(),piston.level)))return true;
        var way=extending?facing:facing.getOpposite();
        for(var block:moved)
            if(crosses.test(piston,block)||crosses.test(piston,new Position(block.x+way.getXOffset(),block.y+way.getYOffset(),block.z+way.getZOffset(),block.level)))return true;
        for(var block:broken)if(crosses.test(piston,block))return true;
        return false;
    }

    /** Fire spreading by itself or from lava must not cross a claim's edge. */
    @EventHandler(ignoreCancelled=true)
    public void onFireSpread(BlockIgniteEvent event){
        if(event.getEntity()==null&&event.getSource()!=null
            &&plugin.queries().crossesBoundary(event.getSource(),event.getBlock(),FIRE))event.setCancelled();
    }

    /** Hoppers must not take from or push into a container across a claim's edge. */
    @EventHandler(ignoreCancelled=true)
    public void onHopper(InventoryMoveItemEvent event){
        if(event.getInventory()==null||event.getTargetInventory()==null)return;
        if(event.getInventory().getHolder() instanceof Position from&&event.getTargetInventory().getHolder() instanceof Position to
            &&plugin.queries().crossesBoundary(from,to,HOPPERS))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onBlockSpread(BlockSpreadEvent event){
        if(plugin.queries().crossesBoundary(event.getSource(),event.getBlock(),"protection.growth.prevent-boundary-crossing"))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onStructureGrow(StructureGrowEvent event){
        if(event.getBlockList()==null||event.getBlockList().isEmpty())return;
        for(var block:event.getBlockList()){
            if(plugin.queries().crossesBoundary(event.getBlock(),block,"protection.growth.prevent-boundary-crossing")){
                event.setCancelled();return;
            }
        }
    }

    @EventHandler(ignoreCancelled=true)
    public void onMobBlockInteract(EntityInteractEvent event){
        if(plugin.getConfig().getBoolean("protection.entities.block-mob-interactions",true)
            &&plugin.queries().protectedEnvironment(event.getBlock()))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onLightningStrike(LightningStrikeEvent event){
        if(event.getLightning() instanceof cn.nukkit.entity.Entity lightning
            &&plugin.getConfig().getBoolean("protection.lightning.protect-claims",true)
            &&plugin.queries().protectedEnvironment(lightning.getPosition()))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onLightningIgnite(BlockIgniteEvent event){
        if(event.getCause()==BlockIgniteEvent.BlockIgniteCause.LIGHTNING
            &&plugin.getConfig().getBoolean("protection.lightning.protect-claims",true)
            &&plugin.queries().protectedEnvironment(event.getBlock()))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onLightningDamage(EntityDamageEvent event){
        if(event.getCause()==EntityDamageEvent.DamageCause.LIGHTNING
            &&plugin.getConfig().getBoolean("protection.lightning.protect-claims",true)
            &&plugin.queries().protectedEnvironment(event.getEntity().getPosition()))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onLightningTransformation(CreatureSpawnEvent event){
        if(event.getReason()==CreatureSpawnEvent.SpawnReason.LIGHTNING
            &&plugin.getConfig().getBoolean("protection.lightning.protect-claims",true)
            &&plugin.queries().protectedEnvironment(event.getPosition()))event.setCancelled();
    }
}
