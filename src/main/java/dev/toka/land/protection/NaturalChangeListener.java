package dev.toka.land.protection;

import cn.nukkit.block.Block;
import cn.nukkit.block.BlockConcretePowder;
import cn.nukkit.block.BlockDragonEgg;
import cn.nukkit.block.BlockID;
import cn.nukkit.block.BlockLiquid;
import cn.nukkit.block.BlockWater;
import cn.nukkit.entity.item.EntityFallingBlock;
import cn.nukkit.event.EventHandler;
import cn.nukkit.event.block.BlockBurnEvent;
import cn.nukkit.event.block.BlockFormEvent;
import cn.nukkit.event.block.BlockFromToEvent;
import cn.nukkit.event.block.BlockGrowEvent;
import cn.nukkit.event.block.BlockPistonEvent;
import cn.nukkit.event.block.BlockUpdateEvent;
import cn.nukkit.event.entity.EntityBlockChangeEvent;
import cn.nukkit.event.entity.EntitySpawnEvent;
import cn.nukkit.event.inventory.InventoryMoveItemEvent;
import cn.nukkit.item.ItemBlock;
import cn.nukkit.level.GameRule;
import cn.nukkit.level.Position;
import cn.nukkit.math.BlockFace;
import java.util.ArrayList;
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
    private static final String GROWTH="protection.growth.prevent-boundary-crossing";
    private static final String HARDENING="protection.liquids.prevent-boundary-hardening";
    private static final String DRAGON_EGGS="protection.dragon-eggs.prevent-boundary-teleport";
    private static final String FALLING="protection.falling-blocks.prevent-boundary-landing";

    /** The changes of one kind that cross a claim's edge, in or out. */
    private BiPredicate<Position,Position> crossing(String configKey){
        return (from,to)->plugin.queries().crossesBoundary(from,to,configKey);
    }

    /** Only those that end inside a claim; what leaves a claim for open land is let through. */
    private BiPredicate<Position,Position> entering(String configKey){
        return (from,to)->plugin.queries().protectedEnvironment(to)&&plugin.queries().crossesBoundary(from,to,configKey);
    }

    /** The loaded blocks next to a cell, and the water inside waterlogged ones. */
    private static List<Block> around(Block block){
        var level=block.getLevel();
        if(level==null)return List.of();
        List<Block> found=new ArrayList<>();
        for(var face:BlockFace.values()){
            int x=block.getFloorX()+face.getXOffset(),y=block.getFloorY()+face.getYOffset(),z=block.getFloorZ()+face.getZOffset();
            found.add(level.getBlock(null,x,y,z,Block.LAYER_NORMAL,false));
            if(level.getBlock(null,x,y,z,Block.LAYER_WATERLOGGED,false) instanceof BlockWater water)found.add(water);
        }
        return found;
    }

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

    /** Fire must not burn away blocks across a claim's edge. */
    @EventHandler(ignoreCancelled=true)
    public void onBurn(BlockBurnEvent event){
        if(NaturalCauses.burnCrosses(event.getBlock(),around(event.getBlock()),crossing(FIRE)))event.setCancelled();
    }

    /** The core uses this event for dragon eggs, for liquids turning to stone, and for liquids changing their level. */
    @EventHandler(ignoreCancelled=true)
    public void onBlockFromTo(BlockFromToEvent event){
        var block=event.getBlock();
        if(block instanceof BlockDragonEgg){
            if(crossing(DRAGON_EGGS).test(block,event.getTo()))event.setCancelled();
        }else if(block instanceof BlockLiquid&&!(event.getTo() instanceof BlockLiquid)&&event.getTo().getId()!=BlockID.AIR
            &&NaturalCauses.hardenCrosses(block,event.getTo(),around(block),entering(HARDENING)))event.setCancelled();
    }

    /** Concrete powder hardens without an event of its own, so its update is stopped instead. */
    @EventHandler(ignoreCancelled=true)
    public void onPowderUpdate(BlockUpdateEvent event){
        if(event.getBlock() instanceof BlockConcretePowder powder
            &&NaturalCauses.powderCrosses(powder,around(powder),entering(HARDENING)))event.setCancelled();
    }

    @EventHandler
    public void onFallingBlockSpawn(EntitySpawnEvent event){
        if(event.getEntity() instanceof EntityFallingBlock falling&&falling.namedTag!=null)NaturalCauses.rememberOrigin(falling.namedTag,falling);
    }

    /** A falling block from elsewhere must not settle in a claim; it drops as an item instead of vanishing. */
    @EventHandler(ignoreCancelled=true)
    public void onFallingBlockLand(EntityBlockChangeEvent event){
        if(!(event.getEntity() instanceof EntityFallingBlock falling)||falling.namedTag==null)return;
        var origin=NaturalCauses.origin(falling.namedTag,falling);
        if(origin==null||!entering(FALLING).test(origin,event.getFrom()))return;
        event.setCancelled();
        // Snow is left out: its layers may settle in two steps, each with its own event.
        if(falling.getBlock()!=BlockID.SNOW_LAYER&&falling.getLevel().getGameRules().getBoolean(GameRule.DO_ENTITY_DROPS))
            falling.getLevel().dropItem(falling,new ItemBlock(Block.get(falling.getBlock(),falling.getDamage()),falling.getDamage(),1));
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
        if(crossing(GROWTH).test(event.getSource(),event.getBlock()))event.setCancelled();
    }

    /** Plants reaching into the next cell; {@link BlockSpreadEvent} and {@link BlockFormEvent} are delivered separately. */
    @EventHandler(ignoreCancelled=true)
    public void onGrow(BlockGrowEvent event){
        int grown=event.getNewState().getId();
        // Only fruit needs its neighbours looked up, to find the stem.
        var around=grown==BlockID.MELON_BLOCK||grown==BlockID.PUMPKIN?around(event.getBlock()):List.<Block>of();
        if(NaturalCauses.growthCrosses(event.getBlock(),event.getNewState(),around,crossing(GROWTH)))event.setCancelled();
    }

    /** Bubble columns, the only blocks the core forms this way, rise from the cell below. */
    @EventHandler(ignoreCancelled=true)
    public void onBubbleColumn(BlockFormEvent event){
        if(event.getNewState().getId()==BlockID.BUBBLE_COLUMN
            &&crossing(GROWTH).test(NaturalCauses.beside(event.getBlock(),BlockFace.DOWN),event.getBlock()))event.setCancelled();
    }

    @EventHandler(ignoreCancelled=true)
    public void onStructureGrow(StructureGrowEvent event){
        if(event.getBlockList()==null||event.getBlockList().isEmpty())return;
        var crosses=crossing(GROWTH);
        for(var block:event.getBlockList()){
            // The core lists these blocks without a level.
            if(crosses.test(event.getBlock(),new Position(block.x,block.y,block.z,event.getBlock().getLevel()))){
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
