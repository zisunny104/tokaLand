package dev.toka.land.protection;

import cn.nukkit.Player;
import cn.nukkit.entity.Entity;
import cn.nukkit.entity.item.EntityBoat;
import cn.nukkit.entity.item.EntityChestBoat;
import cn.nukkit.entity.item.EntityMinecartEmpty;
import cn.nukkit.entity.projectile.EntityProjectile;
import cn.nukkit.event.*;
import cn.nukkit.event.block.*;
import cn.nukkit.event.entity.EntityDamageByEntityEvent;
import cn.nukkit.event.player.PlayerInteractEntityEvent;
import cn.nukkit.event.player.PlayerInteractEvent;
import cn.nukkit.level.Position;
import com.google.gson.JsonParser;
import dev.toka.land.Main;
import dev.toka.land.model.AccessPolicy;
import dev.toka.land.model.ClaimPermission;
import dev.toka.land.model.UseFeature;
import java.util.*;
import java.util.function.*;

/** Player and entity interaction boundary for Land protection. */
public final class PlayerProtectionListener implements Listener {
    record Decision(boolean allowed,String reason){}
    @FunctionalInterface interface Check {Decision evaluate(Player player,Position target,ClaimPermission action);}
    private final BooleanSupplier active;
    private final Check check;
    private final BiConsumer<Player,String> denied;
    private final Main plugin;
    /** The switches that are on where the position is in a USE mode facility; null anywhere else. */
    BiFunction<Player,Position,Set<UseFeature>> useArea=(player,target)->null;

    public PlayerProtectionListener(Main plugin){
        this(plugin,Main::ownsLand,(player,target,action)->{
            if(target==null||target.getLevel()==null)return new Decision(false,"INVALID_TARGET");
            var answer=JsonParser.parseString(Main.queryProtectionJson(player,target.getLevel().getFolderName(),
                target.getFloorX(),target.getFloorY(),target.getFloorZ(),action.name())).getAsJsonObject();
            return new Decision(answer.get("status").getAsString().equals("ALLOW")&&answer.get("allowed").getAsBoolean(),answer.get("reason").getAsString());
        },(player,reason)->{if(player!=null)player.sendMessage(plugin.texts().text(player,"ui.denied",reason));});
        useArea=(player,target)->featuresAt(plugin,target);
    }
    PlayerProtectionListener(BooleanSupplier active,Check check,BiConsumer<Player,String> denied){
        this(null,active,check,denied);
    }
    private PlayerProtectionListener(Main plugin,BooleanSupplier active,Check check,BiConsumer<Player,String> denied){
        this.plugin=plugin;this.active=active;this.check=check;this.denied=denied;
    }
    private void enforce(Event event,Player player,Position target,ClaimPermission action){
        if(event.isCancelled()||!active.getAsBoolean())return;
        Decision result=check.evaluate(player,target,action);
        if(!result.allowed()){event.setCancelled();denied.accept(player,result.reason());}
    }
    private static Set<UseFeature> featuresAt(Main plugin,Position target){
        if(target==null||target.getLevel()==null)return null;
        Set<UseFeature> on=null;
        for(var claim:plugin.index().findAllAt(target.getLevel().getFolderName(),target.getFloorX(),target.getFloorY(),target.getFloorZ())){
            if(claim.accessPolicy().mode()!=AccessPolicy.Mode.USE)continue;
            var own=UseFeature.of(claim.details().useFeatures());
            if(on==null)on=new HashSet<>(own);else on.retainAll(own);
        }
        return on;
    }
    @EventHandler(ignoreCancelled=true)
    public void onBreak(BlockBreakEvent event){build(event,event.getPlayer(),event.getBlock(),()->UseRules.mayHarvest(event.getBlock())?UseFeature.HARVEST:null);}
    @EventHandler(ignoreCancelled=true)
    public void onPlace(BlockPlaceEvent event){build(event,event.getPlayer(),event.getBlock(),()->UseRules.mayPlant(event.getBlock())?UseFeature.PLANT:null);}
    /** Building, with the planting and harvesting a facility in USE mode may let anyone do. */
    private void build(Event event,Player player,Position target,Supplier<UseFeature> farming){
        if(event.isCancelled()||!active.getAsBoolean())return;
        Decision result=check.evaluate(player,target,ClaimPermission.BUILD);
        if(result.allowed())return;
        var on=useArea.apply(player,target);
        if(on!=null){
            var needed=farming.get();
            if(needed!=null&&on.contains(needed)&&check.evaluate(player,target,ClaimPermission.INTERACT).allowed())return;
        }
        event.setCancelled();denied.accept(player,result.reason());
    }
    /** In a facility in USE mode, what is switched off still takes the right to build. */
    private void guard(Event event,Player player,Position target,Supplier<UseFeature> needed){
        if(event.isCancelled()||!active.getAsBoolean())return;
        var on=useArea.apply(player,target);
        if(on==null)return;
        var feature=needed.get();
        // null: never switchable, such as trampling farmland.
        if(feature!=null&&on.contains(feature))return;
        enforce(event,player,target,ClaimPermission.BUILD);
    }
    @EventHandler(ignoreCancelled=true)
    public void onSignChange(SignChangeEvent event){guard(event,event.getPlayer(),event.getBlock(),()->UseFeature.DECOR);}
    @EventHandler(ignoreCancelled=true)
    public void onInteract(PlayerInteractEvent event){
        var action=event.getAction();
        // Nukkit supplies a placeholder block at 0,0,0 for air clicks. It is not the action target.
        if(action==PlayerInteractEvent.Action.LEFT_CLICK_AIR||action==PlayerInteractEvent.Action.RIGHT_CLICK_AIR)return;
        var block=event.getBlock();
        enforce(event,event.getPlayer(),block,ClaimPermission.INTERACT);
        if(action==PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK)
            guard(event,event.getPlayer(),block,()->UseRules.needed(block,event.getItem(),
                block.getLevel()!=null&&block.getLevel().getBlockEntity(block) instanceof cn.nukkit.inventory.InventoryHolder));
        else if(action==PlayerInteractEvent.Action.PHYSICAL)
            guard(event,event.getPlayer(),block,()->block.getId()==cn.nukkit.block.Block.FARMLAND?null:UseFeature.INTERACT);
    }
    @EventHandler(ignoreCancelled=true)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event){
        // Boarding a boat or an empty minecart is not an interaction with the land; the ones that hold items stay protected
        if(event.getEntity() instanceof EntityMinecartEmpty||(event.getEntity() instanceof EntityBoat&&!(event.getEntity() instanceof EntityChestBoat)))return;
        var entity=event.getEntity();
        if(entity!=null){
            enforce(event,event.getPlayer(),entity.getPosition(),ClaimPermission.INTERACT);
            guard(event,event.getPlayer(),entity.getPosition(),()->entity instanceof cn.nukkit.entity.item.EntityArmorStand?UseFeature.DECOR
                :entity instanceof cn.nukkit.inventory.InventoryHolder?UseFeature.CONTAINERS:UseFeature.INTERACT);
        }
    }
    @EventHandler(ignoreCancelled=true)
    public void onEntityDamage(EntityDamageByEntityEvent event){
        if(event.getEntity() instanceof Player)return; // PvP is governed by its own server policy.
        Player actor=null;
        Entity damager=event.getDamager();
        if(damager instanceof Player player)actor=player;
        else if(plugin!=null&&damager instanceof EntityProjectile){
            var attribution=ExplosionAttribution.resolve(damager,32);
            if(attribution.confirmed())actor=plugin.getServer().getOnlinePlayers().values().stream()
                .filter(candidate->candidate.getUniqueId().equals(attribution.playerId())).findFirst().orElse(null);
        }
        if(actor!=null){
            enforce(event,actor,event.getEntity().getPosition(),ClaimPermission.BUILD);
            return;
        }
        // Never infer an owner for mobs, offline shooters or unresolved projectile sources.
        if(plugin!=null&&plugin.getConfig().getBoolean("protection.entities.prevent-unattributed-damage",true)
            &&plugin.queries().protectedEnvironment(event.getEntity().getPosition()))event.setCancelled();
    }
    @EventHandler(ignoreCancelled=true)
    public void onFrameDrop(ItemFrameDropItemEvent event){
        Position target=event.getItemFrame()!=null?event.getItemFrame():event.getBlock();
        enforce(event,event.getPlayer(),target,ClaimPermission.INTERACT);
        guard(event,event.getPlayer(),target,()->UseFeature.DECOR);
    }
}
