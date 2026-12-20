package dev.toka.land.command;
import cn.nukkit.Player;
import dev.toka.land.Main;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
public class FacilityEntryTest {
 @Test public void adminAliasPreservesCallerArgumentsAndRequiresPermission() throws Exception {
  Main plugin=mock(Main.class,RETURNS_DEEP_STUBS);
  FacilityCommand command=mock(FacilityCommand.class,CALLS_REAL_METHODS);
  var field=FacilityCommand.class.getDeclaredField("plugin");field.setAccessible(true);field.set(command,plugin);
  Player player=mock(Player.class);when(player.hasPermission("tokaland.admin")).thenReturn(true);
  command.execute(player,"fac",new String[0]);verify(plugin,never()).facilityWindow();
  String[] arguments={"admin"};command.execute(player,"fac",arguments);
  verify(plugin.facilityWindow()).list(player);assertEquals("admin",arguments[0]);
  when(player.hasPermission("tokaland.admin")).thenReturn(false);
  command.execute(player,"fac",arguments);verify(plugin.facilityWindow(),times(1)).list(player);
 }
}