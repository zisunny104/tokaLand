package dev.toka.land.protection;

import cn.nukkit.block.*;
import cn.nukkit.event.block.*;
import dev.toka.land.model.ClaimPermission;
import org.junit.Test;
import static org.junit.Assert.*;

public class UseModeTest {
    private static PlayerProtectionListener visitor(boolean useArea){
        var listener=new PlayerProtectionListener(()->true,
            (p,target,action)->new PlayerProtectionListener.Decision(action==ClaimPermission.INTERACT,"DENIED"),(p,r)->{});
        listener.useArea=(p,target)->useArea?dev.toka.land.model.UseFeature.DEFAULTS:null;
        return listener;
    }
    private static boolean placeCancelled(PlayerProtectionListener listener,Block block){
        var event=new BlockPlaceEvent(null,block,new BlockAir(),null,null);
        listener.onPlace(event);
        return event.isCancelled();
    }
    @Test public void plantingIsAllowedOnlyInAUseArea(){
        assertFalse(placeCancelled(visitor(true),new BlockSapling()));
        assertTrue(placeCancelled(visitor(false),new BlockSapling()));
        assertTrue(placeCancelled(visitor(true),new BlockPlanks()));
    }
    @Test public void onlyGrownCropsAreHarvestedAndLogsStay(){
        assertTrue(UseRules.mayHarvest(new BlockWheat(7)));
        assertFalse(UseRules.mayHarvest(new BlockWheat(3)));
        assertFalse(UseRules.mayHarvest(new BlockWood()));
    }
}
