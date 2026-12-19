package dev.toka.land.form;

import cn.nukkit.Player;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.form.window.FormWindow;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.level.Level;
import dev.toka.land.*;
import dev.toka.land.model.*;
import org.junit.Test;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class FacilityNavigationTest {
    @Test public void facilitiesCanBeSelectedWithoutStandingInOne() {
        Fixture f = new Fixture();
        when(f.service.list()).thenReturn(List.of(f.claim));
        f.facilities.list(f.player);
        FormWindowSimple list = (FormWindowSimple) f.shown.getLast();
        assertEquals(4, list.getButtons().size());
        f.answer("3");
        assertTrue(((FormWindowSimple) f.shown.getLast()).getButtons().size() >= 2);
        verify(f.main, never()).findAllAt(anyString(), anyInt(), anyInt(), anyInt());
    }

    @Test public void positionIncludesTheSupportingBlockAndKeepsOverlappingFacilities() {
        Fixture f = new Fixture();
        Level level = mock(Level.class);
        when(level.getFolderName()).thenReturn("world");
        when(f.player.getLevel()).thenReturn(level);
        when(f.player.getFloorY()).thenReturn(65);
        var other = mock(LandClaim.class);
        when(other.id()).thenReturn(UUID.randomUUID()); when(other.kind()).thenReturn(ClaimKind.FACILITY);
        var privateClaim = mock(LandClaim.class); when(privateClaim.kind()).thenReturn(ClaimKind.PLAYER);
        when(f.main.findAllAt("world", 0, 65, 0)).thenReturn(List.of(f.claim, privateClaim));
        when(f.main.findAllAt("world", 0, 64, 0)).thenReturn(List.of(f.claim, other));
        assertEquals(List.of(f.claim, other), f.facilities.nearby(f.player));
    }

    @Test public void settingsReadTheActualFormFields() {
        Fixture f = new Fixture();
        f.facilities.open(f.player, f.claim); f.answer("1");
        f.answer("[null,null,3,true,false,true,false,false,false,false]");
        verify(f.service).settings(f.player, f.claim.id().toString(), AccessPolicy.Mode.USE, List.of("CONTAINERS", "PLANT"));
    }

    @Test public void revokedPermissionAndChangedRecordsPreventSaving() {
        Fixture denied = new Fixture();
        denied.facilities.open(denied.player, denied.claim); denied.answer("1");
        when(denied.player.hasPermission("tokaland.admin")).thenReturn(false);
        denied.answer("[null,null,3,true,false,true,false,false,false,false]");
        verify(denied.service, never()).settings(any(), anyString(), any(), anyList());
        Fixture stale = new Fixture();
        stale.facilities.open(stale.player, stale.claim); stale.answer("1");
        when(stale.main.getClaim(stale.claim.id())).thenReturn(Optional.empty());
        stale.answer("[null,null,3,true,false,true,false,false,false,false]");
        verify(stale.service, never()).settings(any(), anyString(), any(), anyList());
    }

    @Test public void aRejectedWindowPreservesTheVisibleCallback() {
        Fixture f = new Fixture(); AtomicCounter count = new AtomicCounter();
        var visible = new FormWindowSimple("first", "");
        when(f.player.showFormWindow(any())).thenReturn(1, -1);
        f.host.show(f.player, visible, response -> count.value++);
        f.host.show(f.player, new FormWindowSimple("rejected", ""), response -> count.value += 10);
        visible.setResponse("0");
        f.host.onResponse(new PlayerFormRespondedEvent(f.player, 1, visible));
        assertEquals(1, count.value);
    }

    @Test public void lockedFacilitiesRemainViewableWithoutAnEditButton() {
        Fixture f = new Fixture();
        when(f.claim.accessPolicy()).thenReturn(new AccessPolicy(AccessPolicy.Mode.PROTECT, true));
        f.facilities.open(f.player, f.claim);
        var detail = (FormWindowSimple) f.shown.getLast();
        assertEquals(2, detail.getButtons().size());
        assertFalse(detail.getButtons().stream().anyMatch(button -> button.getText().equals("facility.window.edit")));
        verify(f.service, never()).settings(any(), anyString(), any(), anyList());
    }
    private static class AtomicCounter { int value; }
    private static class Fixture {
        final Main main = mock(Main.class);
        final Player player = mock(Player.class);
        final Facilities service = mock(Facilities.class);
        final LandClaim claim = mock(LandClaim.class);
        final List<FormWindow> shown = new ArrayList<>();
        final LandWindow host;
        final FacilityWindow facilities;
        Fixture() {
            Texts texts = mock(Texts.class, call -> call.getMethod().getName().equals("text") ? call.getArgument(1) : RETURNS_DEFAULTS.answer(call));
            when(main.texts()).thenReturn(texts); when(main.isReady()).thenReturn(true);
            when(main.facilities()).thenReturn(service);
            when(player.getUniqueId()).thenReturn(UUID.randomUUID());
            when(player.hasPermission("tokaland.admin")).thenReturn(true);
            when(player.showFormWindow(any())).thenAnswer(call -> { shown.add(call.getArgument(0)); return shown.size(); });
            when(claim.id()).thenReturn(UUID.randomUUID()); when(claim.kind()).thenReturn(ClaimKind.FACILITY);
            when(claim.name()).thenReturn("road"); when(claim.type()).thenReturn("road");
            when(claim.accessPolicy()).thenReturn(new AccessPolicy(AccessPolicy.Mode.PROTECT, false));
            when(claim.details()).thenReturn(ClaimDetails.privateDefaults());
            when(main.getClaim(claim.id())).thenReturn(Optional.of(claim));
            when(service.settings(any(), anyString(), any(), anyList())).thenReturn(new CompletableFuture<>());
            host = new LandWindow(main); when(main.window()).thenReturn(host);
            facilities = new FacilityWindow(main);
        }
        void answer(String response) {
            var current = shown.getLast(); int id = shown.size(); current.setResponse(response);
            host.onResponse(new PlayerFormRespondedEvent(player, id, current));
        }
    }
}
