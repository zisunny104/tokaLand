package dev.toka.land.command;

import cn.nukkit.Player;
import cn.nukkit.Server;
import dev.toka.land.Main;
import dev.toka.land.Texts;
import dev.toka.land.form.LandWindow;
import org.junit.Test;
import java.util.Set;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LandMenuPermissionTest {
    @Test public void useAndAdminCanOpenTheMenuButInspectionAloneCannot() {
        for (var permissions : java.util.List.of(Set.of("tokaland.use"), Set.of("tokaland.admin"), Set.of("tokaland.inspect"), Set.<String>of())) {
            Main main = mock(Main.class); Server server = mock(Server.class);
            Texts texts = mock(Texts.class, call -> call.getMethod().getName().equals("text") ? call.getArgument(1) : RETURNS_DEFAULTS.answer(call));
            LandWindow window = mock(LandWindow.class);
            when(main.getServer()).thenReturn(server); when(main.texts()).thenReturn(texts); when(main.isReady()).thenReturn(true); when(main.window()).thenReturn(window);
            Player player = mock(Player.class);
            when(player.hasPermission(anyString())).thenAnswer(call -> permissions.contains(call.getArgument(0)));
            assertTrue(new LandCommand(main).execute(player, "land", new String[]{"menu"}));
            if (permissions.contains("tokaland.use") || permissions.contains("tokaland.admin")) verify(window).open(player);
            else verifyNoInteractions(window);
        }
    }
}
