package dev.toka.land;

import cn.nukkit.Player;
import cn.nukkit.plugin.PluginBase;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.toka.land.command.LandCommand;
import dev.toka.land.form.LandWindow;
import dev.toka.land.model.LandClaim;
import dev.toka.land.model.LandIndex;
import dev.toka.land.protection.*;
import dev.toka.land.storage.DatasetRepository;
import dev.toka.storage.Backend;
import dev.toka.storage.DocumentStore;
import dev.toka.storage.StoreConfig;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

/**
 * Switchboard: builds the services, registers listeners and the command, and exposes the entry points other
 * plugins call by reflection. The work itself lives in the service classes of this package.
 */
public final class Main extends PluginBase {
    private static volatile Main instance;

    private DocumentStore store;
    private LandService lands;
    private LegacyLink legacyLink;
    public LandService lands() { return lands; }
    private Providers providers;
    private ProtectionQueries queries;
    private Trading trading;
    private dev.toka.land.lease.Leases leases;
    private dev.toka.land.lease.Auctions auctions;
    private Management management;
    private dev.toka.land.protection.FlightListener flight;
    private Facilities facilities;
    private DatasetAPI dataset;
    private Texts texts;
    private TopbarService topbar;
    private LandWindow window;
    private PlayerNames playerNames;
    private ExplosionRules explosionRules;
    private SelectionToolListener selectionTool;
    private LandCommand command;
    private dev.toka.land.command.FacilityCommand facilityCommand;
    private volatile boolean ready;
    private volatile boolean ownership;
    private volatile boolean maintenanceLocked;

    private StatusFile statusFile;

    private java.util.Map<String, Object> statusFields() {
        var m = new java.util.LinkedHashMap<String, Object>();
        m.put("online", getServer().getOnlinePlayers().size());
        return m;
    }

    @Override public void onEnable() {
        statusFile = StatusFile.start(this, this::statusFields);
        instance = this;
        saveDefaultConfig();
        playerNames = new PlayerNames(getServer());
        texts = new Texts(this, playerNames);
        try {
            var config = getConfig();
            explosionRules = ExplosionRules.parse(config.getString("protection.explosions.mode", "cancel-whole"),
                    config.getBoolean("protection.explosions.environment-protection", true),
                    config.getInt("protection.explosions.attribution-max-depth", 32));
            Backend backend = Backend.valueOf(config.getString("storage.backend", "SQLITE").strip().toUpperCase(Locale.ROOT));
            Path pluginDirectory = getDataFolder().toPath().toAbsolutePath().normalize();
            Path directory = pluginDirectory.resolve(config.getString("storage.directory", "storage")).normalize();
            if (!directory.startsWith(pluginDirectory)) throw new IllegalArgumentException("storage.directory must remain inside the plugin data folder");
            store = DocumentStore.open(new StoreConfig(backend, directory, config.getInt("storage.schema-version", 1)));
            lands = new LandService(new DatasetRepository(store));
            // ownership.active is switched on by hand only after the previous manager is disabled; Land never probes other plugins.
            ownership = config.getBoolean("ownership.active", false);

            providers = new Providers(this);
            queries = new ProtectionQueries(this);
            trading = new Trading(this, lands, store);
            management = new Management(this, lands, trading, playerNames);
            leases = new dev.toka.land.lease.Leases(this, new dev.toka.land.lease.LeaseBook(store));
            auctions = new dev.toka.land.lease.Auctions(this, leases, new dev.toka.land.lease.AuctionBook(store));
            facilities = new Facilities(this, lands, config);
            dataset = new DatasetAPI(lands, trading);
            topbar = new TopbarService(this);
            window = new LandWindow(this);
            registerListeners();
            ready = true;
            trading.connectEconomy();
            legacyLink.connect();
            registerCommand();
            startPlan();
            getServer().getScheduler().scheduleRepeatingTask(this, () -> {
                if (!lands.healthy()) lands.recover().thenAccept(ok -> { if (ok) texts.info("log.recovered"); });
                trading.maintain();
                if (leases != null && ownership) leases.maintain();
            }, 200);
            getServer().getScheduler().scheduleRepeatingTask(this, () -> { if (auctions != null && ownership) auctions.tick(); }, 20);
            texts.info("log.loaded", lands.snapshot().index().all().size());
        } catch (Exception error) {
            ready = false;
            texts.error("log.loadFailed", error);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private void registerListeners() {
        var plugins = getServer().getPluginManager();
        legacyLink = new LegacyLink(this);
        plugins.registerEvents(legacyLink, this);
        var tracker = new ClaimTracker(this);
        plugins.registerEvents(tracker, this);
        getServer().getScheduler().scheduleRepeatingTask(this, tracker::reconcile, 20);
        getServer().getScheduler().scheduleRepeatingTask(this, () -> topbar.refresh(), 20);
        plugins.registerEvents(topbar, this);
        plugins.registerEvents(window, this);
        facilityWindow = new dev.toka.land.form.FacilityWindow(this);
        plugins.registerEvents(trading, this);
        plugins.registerEvents(management, this);
        plugins.registerEvents(new PlayerProtectionListener(this), this);
        plugins.registerEvents(new PvpListener(this), this);
        flight = new dev.toka.land.protection.FlightListener(this);
        plugins.registerEvents(flight, this);
        plugins.registerEvents(new NaturalChangeListener(this), this);
        try {
            Class.forName("cn.nukkit.event.block.BlockDispenseEvent", false, getClass().getClassLoader());
            plugins.registerEvents(new dev.toka.land.protection.DispenseListener(this), this);
        } catch (ClassNotFoundException ignored) {
            // older cores have no dispense event
        }
        var explosions = new ExplosionProtectionListener(Main::ownsLand, queries::cancelUnknownBlastRange,
                queries::cancelEntityExplosion, () -> getServer().getTick(), key -> texts.warn(key));
        plugins.registerEvents(explosions, this);
        getServer().getScheduler().scheduleRepeatingTask(this, explosions::prune, 20);
        if (!getConfig().getBoolean("selection.enabled", true)) return;
        var item = cn.nukkit.item.Item.fromString(getConfig().getString("selection.tool", "290:0"));
        if (item.getId() == 0) { texts.warn("log.selectionToolInvalid"); return; }
        selectionTool = new SelectionToolListener(this, item);
        plugins.registerEvents(selectionTool, this);
    }

    /** /land is only registered when no other plugin owns it, so two managers never answer the same command. */
    private void registerCommand() {
        command = new LandCommand(this);
        var commands = getServer().getCommandMap();
        var existing = commands.getCommand("land");
        if (existing != null && existing != command) {
            texts.warn("log.commandTaken");
            command = null;
        } else if (!(commands.register("tokaLand", command) && commands.getCommand("land") == command)) {
            texts.warn("log.commandFailed");
            command = null;
        }
        if (commands.getCommand("fac") == null) {
            facilityCommand = new dev.toka.land.command.FacilityCommand(this);
            commands.register("tokaLand", facilityCommand);
        } else {
            getLogger().warning("/fac is already registered by another plugin");
        }
    }

    @Override public void onDisable() {
        ready = false;
        closePlan();
        if (flight != null) flight.release();
        if (legacyLink != null) legacyLink.disconnect();
        try {
            closeAll();
        } finally {
            if (instance == this) instance = null;
        }
    }

    private void closeAll() {
        if (facilityCommand != null) {
            var commands = getServer().getCommandMap();
            commands.getCommands().entrySet().removeIf(entry -> entry.getValue() == facilityCommand);
            facilityCommand.unregister(commands);
        }
        if (command != null) {
            var commands = getServer().getCommandMap();
            commands.getCommands().entrySet().removeIf(entry -> entry.getValue() == command);
            command.unregister(commands);
        }
        if (topbar != null) topbar.removeAll();
        // Leases first: a rent still in flight must not write into a store that is closing.
        if (auctions != null) auctions.close();
        if (leases != null) leases.close();
        try {
            if (trading != null) trading.close();
            if (lands != null) lands.close();
        } catch (IOException error) {
            texts.error("log.writePending", error);
            return;
        }
        if (store != null) try { store.close(); } catch (IOException error) { texts.error("log.storeCloseFailed", error); }
    }

    private AutoCloseable plan;
    private dev.toka.land.plan.PlanControl planControl;
    private volatile dev.toka.land.plan.PlanSnapshot planSnapshot;
    private static final Set<String> PLAN_FIELDS = Set.of("claims", "lettings", "holdings");

    public dev.toka.land.plan.PlanControl planControl() { return planControl; }

    private void startPlan() {
        planControl = new dev.toka.land.plan.PlanControl(this, this::refreshPlan, () -> PLAN_FIELDS,
                (key, args) -> texts.message(getConfig().getString("language", "zh-TW"), key, args), "land");
        getServer().getPluginManager().registerEvents(new cn.nukkit.event.Listener() {
            @cn.nukkit.event.EventHandler public void enabled(cn.nukkit.event.plugin.PluginEnableEvent event) {
                if ("Plan".equals(event.getPlugin().getName())) refreshPlan();
            }
            @cn.nukkit.event.EventHandler public void disabled(cn.nukkit.event.plugin.PluginDisableEvent event) {
                if ("Plan".equals(event.getPlugin().getName())) closePlan();
            }
        }, this);
        getServer().getScheduler().scheduleRepeatingTask(this, this::publishPlan, 20 * 60);
        refreshPlan();
    }

    private void refreshPlan() {
        closePlan();
        try {
            if (!planControl.shouldRegister()) return;
            publishPlan();
            Set<String> fields = new java.util.HashSet<>();
            for (String field : PLAN_FIELDS) if (planControl.options().has(field)) fields.add(field);
            var extension = new dev.toka.land.plan.PlanExtension(fields, () -> planSnapshot, key -> texts.message(getConfig().getString("language", "zh-TW"), key));
            if (extension.register()) { plan = extension; planControl.registered(true); texts.info("plan.ready"); }
            else texts.warn("plan.unsupported");
        } catch (RuntimeException | LinkageError error) {
            texts.warn("plan.unavailable", error.getClass().getSimpleName());
        }
    }

    private void closePlan() {
        if (planControl != null) planControl.registered(false);
        if (plan == null) return;
        try { plan.close(); }
        catch (Exception | LinkageError error) { texts.warn("plan.unavailable", error.getClass().getSimpleName()); }
        finally { plan = null; }
    }

    /** Counts on the main thread, where claims and leases may be read. */
    private void publishPlan() {
        if (!isReady() || leases == null || auctions == null) return;
        long players = 0, open = 0, facilities = 0, subs = 0;
        var holdings = new java.util.HashMap<UUID, Long>();
        var names = new java.util.HashMap<UUID, String>();
        for (LandClaim claim : allClaims()) {
            if (claim.parentClaimId() != null) { subs++; continue; }
            switch (claim.kind()) {
                case PLAYER -> players++;
                case PUBLIC -> open++;
                case FACILITY -> facilities++;
            }
            if (claim.showsPersonalTopbar() && claim.ownerId() != null) {
                holdings.merge(claim.ownerId(), 1L, Long::sum);
                if (claim.ownerNameSnapshot() != null) names.put(claim.ownerId(), claim.ownerNameSnapshot());
            }
        }
        long leased = 0, forRent = 0;
        for (var lease : leases.allLeases()) {
            if (dev.toka.land.lease.Lease.LEASED.equals(lease.state) || dev.toka.land.lease.Lease.GRACE.equals(lease.state)) leased++;
            else if (dev.toka.land.lease.Lease.VACANT.equals(lease.state)) forRent++;
        }
        long running = auctions.allAuctions().stream().filter(dev.toka.land.lease.Auction::active).count();
        var largest = holdings.entrySet().stream().filter(entry -> names.containsKey(entry.getKey()))
                .sorted(java.util.Map.Entry.<UUID, Long>comparingByValue().reversed()).limit(10)
                .map(entry -> new dev.toka.land.plan.PlanSnapshot.Holder(names.get(entry.getKey()), entry.getValue())).toList();
        planSnapshot = new dev.toka.land.plan.PlanSnapshot(players, open, facilities, subs, leased, forRent, running, holdings, largest);
    }

    /** /land reload: reads config and language files again and rebuilds what was built from them. */
    public void reloadSettings() {
        reloadConfig();
        var config = getConfig();
        explosionRules = ExplosionRules.parse(config.getString("protection.explosions.mode", "cancel-whole"),
                config.getBoolean("protection.explosions.environment-protection", true),
                config.getInt("protection.explosions.attribution-max-depth", 32));
        ownership = config.getBoolean("ownership.active", false);
        trading.reloadPricing();
        facilities.reload(config);
        texts.clear();
        if (planControl != null) refreshPlan();
    }

    // ---- State and internal accessors -------------------------------------------------------------------------

    public static Main instance() { return instance; }
    public boolean isReady() { return ready && lands != null && lands.healthy(); }
    /** True only when Land is healthy and has taken over protection. */
    public static boolean ownsLand() { return instance != null && instance.isReady() && instance.ownership; }
    public boolean maintenanceLocked() { return maintenanceLocked; }
    public Providers providers() { return providers; }
    public LandIndex index() { return lands.snapshot().index(); }
    public ExplosionRules explosionRules() { return explosionRules; }
    void requirePrimaryThread() { if (!getServer().isPrimaryThread()) throw new IllegalStateException("Land protection API requires server thread"); }
    private static Main available() {
        Main main = instance;
        if (main == null || !main.isReady()) throw new IllegalStateException("Land unavailable");
        main.requirePrimaryThread();
        return main;
    }

    // ---- Entry points for commands and listeners --------------------------------------------------------------

    public List<LandClaim> findAllAt(String world, int x, int y, int z) { return index().findAllAt(world, x, y, z); }
    public Optional<LandClaim> getClaim(UUID id) { return index().get(id); }
    public Collection<LandClaim> allClaims() { return index().all(); }
    public SelectionToolListener selectionTool() { return selectionTool; }
    public Management management() { return management; }
    public Trading trading() { return trading; }
    public dev.toka.land.lease.Leases leases() { return leases; }
    public dev.toka.land.lease.Auctions auctions() { return auctions; }
    public Facilities facilities() { return facilities; }
    public Texts texts() { return texts; }
    public ProtectionQueries queries() { return queries; }
    public LandWindow window() { return window; }

    // ---- Entry points other plugins call by reflection; names and signatures are a contract --------------------

    /** Main-thread API. UNAVAILABLE must never be interpreted as permission to edit. */
    private dev.toka.land.form.FacilityWindow facilityWindow;
    public dev.toka.land.form.FacilityWindow facilityWindow() { return facilityWindow; }

    /** Whether the player is the owner of the claim, counting an owner inherited from the claim around it. */
    public static boolean ownsClaim(java.util.UUID player, String claimId) {
        if (!ownsLand()) return false;
        return dev.toka.land.model.ClaimAccess.effectiveOwner(instance().index(), java.util.UUID.fromString(claimId)).filter(player::equals).isPresent();
    }

    // API: tokaProtect
    /** The claim's flight switch; null when it was never set, the claim is unknown or Land is not ready. Safe from any thread. */
    public static Boolean claimFly(String claimId) {
        Main main = instance;
        if (main == null || !main.isReady()) return null;
        return main.getClaim(java.util.UUID.fromString(claimId)).map(claim -> claim.details().fly()).orElse(null);
    }

    // API: tokaProtect
    /** Stores the claim's flight switch, null clearing it. Server thread; the caller checks who asks. */
    public static java.util.concurrent.CompletableFuture<String> setClaimFly(String claimId, Boolean value) {
        Main main = instance;
        if (main == null || !ownsLand()) throw new IllegalStateException("LAND_NOT_ACTIVE");
        var claim = main.getClaim(java.util.UUID.fromString(claimId)).orElseThrow(() -> new IllegalStateException("CLAIM_NOT_FOUND"));
        return main.management.fly(claim, value);
    }

    public static String queryProtectionJson(Player player, String world, int x, int y, int z, String action) {
        Main main = instance;
        if (main == null || !ownsLand()) return ProtectionQueries.notActive();
        main.requirePrimaryThread();
        return main.queries.query(player, world, x, y, z, action);
    }

    /** Main-thread, owner-only list for the player's /tpl menu. */
    public static String queryTeleportTargetsJson(Player player) {
        Main main = instance;
        if (main == null || !main.isReady()) return TeleportQueries.reply("UNAVAILABLE", new JsonArray());
        main.requirePrimaryThread();
        return TeleportQueries.targets(main.index(), player);
    }

    /** Stable UUID lookup; names are accepted only when unique among targets the player may use. */
    public static String queryTeleportTargetJson(Player player, String idOrName) {
        Main main = instance;
        if (main == null || !main.isReady()) return TeleportQueries.reply("UNAVAILABLE", new JsonArray());
        main.requirePrimaryThread();
        return TeleportQueries.target(main.index(), player, idOrName);
    }

    /** Public, minimal label lookup for a configured sign; exposes no coordinates or permission data. */
    public static String queryTeleportDisplayJson(String idOrName) {
        Main main = instance;
        if (main == null || !main.isReady()) return TeleportQueries.reply("UNAVAILABLE", new JsonArray());
        main.requirePrimaryThread();
        return TeleportQueries.display(main.index(), idOrName);
    }

    /** The last map answer; the index is replaced on every change, so the same index and language give the same text. */
    private Object mapLayerIndex;
    private String mapLayerLanguage, mapLayerRows;

    // API: tokaWorlds draws these on its web map
    /** Every claim as name, kind, type, world and flat boxes [x1, z1, x2, z2]; with the owner's name where it is known, as the game shows it to anyone. */
    public static String mapLayerJson() {
        Main main = instance;
        var rows = new com.google.gson.JsonArray();
        if (main == null || !main.isReady()) return rows.toString();
        main.requirePrimaryThread();
        String language = main.getConfig().getString("language", "zh-TW");
        var index = main.index();
        if (index == main.mapLayerIndex && language.equals(main.mapLayerLanguage)) return main.mapLayerRows;
        for (var claim : index.all()) {
            var row = new com.google.gson.JsonObject();
            row.addProperty("name", claim.displayName(language));
            row.addProperty("kind", claim.kind().name());
            row.addProperty("type", claim.type());
            row.addProperty("world", claim.world());
            String owner = claim.ownerNameSnapshot() != null ? claim.ownerNameSnapshot() : claim.legacyOwnerName();
            if (owner != null && !owner.isBlank()) row.addProperty("owner", owner);
            var boxes = new com.google.gson.JsonArray();
            for (var part : claim.selections()) {
                var box = new com.google.gson.JsonArray();
                box.add(part.minX());
                box.add(part.minZ());
                box.add(part.maxX());
                box.add(part.maxZ());
                boxes.add(box);
            }
            row.add("boxes", boxes);
            rows.add(row);
        }
        main.mapLayerRows = rows.toString();
        main.mapLayerLanguage = language;
        main.mapLayerIndex = index;
        return main.mapLayerRows;
    }

    // API: other plugins register their callbacks here
    /** See {@link Providers}: callbacks and JSON keep Land model classes out of other plugins' loaders. */
    public static void registerProtectedAuthority(String providerName, BiPredicate<Player, String> callback) { available().providers.registerAuthority(providerName, callback); }
    public static void unregisterProtectedAuthority(String providerName) { Main main = instance; if (main != null) { main.requirePrimaryThread(); main.providers.unregisterAuthority(providerName); } }
    public static void registerAccessSubjectProvider(String providerId, String pluginName, BiPredicate<Player, String> resolver) { available().providers.registerGroups(providerId, pluginName, resolver); }
    public static void unregisterAccessSubjectProvider(String providerId) { Main main = instance; if (main != null) { main.requirePrimaryThread(); main.providers.unregisterGroups(providerId); } }
    /** Region rules and price adjustments (SELECT, ADJUST). */
    public static void registerPurchasePolicy(String pluginName, BiFunction<Player, String, String> callback) { available().providers.registerPricing(pluginName, callback); }
    public static void unregisterPurchasePolicy(String pluginName) { if (instance != null && instance.providers != null) instance.providers.unregisterPricing(pluginName); }

    // API: trusted plugins (administration)
    /** Trusted plugin administration API; a maintenance lock always defeats player privileges. */
    public static void setMaintenanceLocked(boolean locked) {
        Main main = instance;
        if (main == null) throw new IllegalStateException("Land unavailable");
        main.requirePrimaryThread();
        main.maintenanceLocked = locked;
    }

    /** Called by tokaWorlds after renaming a world; claims and teleport points follow. Completes with the number of claims changed. */
    public static CompletableFuture<Integer> renameWorld(String from, String to) {
        Main main = instance;
        if (main == null || !main.isReady()) throw new IllegalStateException("Land unavailable");
        main.requirePrimaryThread();
        return main.dataset.renameWorld(from, to);
    }

    private static Main primary() {
        Main main = instance;
        if (main == null || !main.isReady()) throw new IllegalStateException("Land unavailable");
        main.requirePrimaryThread();
        return main;
    }

    /** For tokaWorlds regeneration: the claims with these ids and all their sub-claims, as the dataset stores them. */
    public static String exportClaimsJson(java.util.List<String> ids) {
        return DatasetAPI.json(primary().dataset.withChildren(ids));
    }

    /** Removes those claims and sub-claims; export them first to be able to restore. Completes with the number removed. */
    public static CompletableFuture<Integer> removeClaims(java.util.List<String> ids) {
        Main main = primary();
        return main.dataset.remove(main.dataset.withChildren(ids), id -> main.leases != null && main.leases.leaseOf(id) != null);
    }

    /** Puts claims from {@link #exportClaimsJson} back. Completes with the number restored. */
    public static CompletableFuture<Integer> restoreClaims(String claimsJson) {
        return primary().dataset.restore(claimsJson);
    }

    /** Number of claims in a world, so tokaWorlds can report what a rename will change. */
    public static int countClaimsInWorld(String world) {
        Main main = instance;
        if (main == null || !main.isReady()) throw new IllegalStateException("Land unavailable");
        main.requirePrimaryThread();
        return (int) main.index().all().stream().filter(claim -> claim.world().equals(world)).count();
    }

    /**
     * The claims at a point as a JSON array of {id, kind, type}, "[]" when there are none, or null when Land is not ready
     * (so a caller never mistakes "unknown" for "unclaimed"). Safe from any thread: it reads an immutable snapshot.
     */
    public static String claimsAtJson(String world, int x, int y, int z) {
        Main main = instance;
        if (main == null || !main.isReady()) return null;
        JsonArray rows = new JsonArray();
        for (var claim : main.index().findAllAt(world, x, y, z)) {
            JsonObject row = new JsonObject();
            row.addProperty("id", claim.id().toString());
            row.addProperty("kind", claim.kind().name());
            row.addProperty("type", claim.type());
            rows.add(row);
        }
        return rows.toString();
    }

    /** Whether any claim covers the point; null when Land is not ready. Same thread rules as {@link #claimsAtJson}, without the JSON. */
    public static Boolean claimedAt(String world, int x, int y, int z) {
        Main main = instance;
        if (main == null || !main.isReady()) return null;
        return !main.index().findAllAt(world, x, y, z).isEmpty();
    }

    /** The claims at a point as {id, kind, type} rows, empty when there are none, or null when Land is not ready. Safe from any thread. */
    public static String[][] claimRowsAt(String world, int x, int y, int z) {
        Main main = instance;
        if (main == null || !main.isReady()) return null;
        var hits = main.index().findAllAt(world, x, y, z);
        String[][] rows = new String[hits.size()][];
        for (int i = 0; i < rows.length; i++) rows[i] = new String[]{hits.get(i).id().toString(), hits.get(i).kind().name(), hits.get(i).type()};
        return rows;
    }

    /**
     * The claims that reach into a chunk (at any height) as a JSON array of {id, name, kind}, "[]" when there are none, or null
     * when Land is not ready. Safe from any thread.
     */
    public static String claimsInChunkJson(String world, int chunkX, int chunkZ) {
        Main main = instance;
        if (main == null || !main.isReady()) return null;
        int minX = chunkX << 4, minZ = chunkZ << 4, maxX = minX + 15, maxZ = minZ + 15;
        JsonArray rows = new JsonArray();
        for (var claim : main.index().all()) {
            if (claim.selections().stream().noneMatch(part -> part.world().equals(world)
                    && part.minX() <= maxX && part.maxX() >= minX && part.minZ() <= maxZ && part.maxZ() >= minZ)) continue;
            JsonObject row = new JsonObject();
            row.addProperty("id", claim.id().toString());
            row.addProperty("name", claim.name());
            row.addProperty("kind", claim.kind().name());
            rows.add(row);
        }
        return rows.toString();
    }

    /** Whether the player owns at least one claim; false while Land is not ready. Thread-safe. */
    public static boolean ownsAnyClaim(UUID player) {
        Main main = instance;
        return main != null && main.isReady() && !main.index().ownedBy(player).isEmpty();
    }
}
