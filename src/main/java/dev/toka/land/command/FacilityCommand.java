package dev.toka.land.command;

import cn.nukkit.Player;
import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.*;
import dev.toka.land.Main;
import dev.toka.land.model.AccessPolicy;
import dev.toka.land.model.ClaimKind;
import dev.toka.land.model.ClaimTargets;
import dev.toka.land.model.LandClaim;
import dev.toka.land.model.FacilityTypes;
import dev.toka.land.model.LandSelection;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public final class FacilityCommand extends Command {
    private final Main plugin;
    private final HelpPages help;
    /** The last queued change; the next one starts after it, so commands sent back to back (tokaTerrain) see each other. */
    private CompletableFuture<?> tail = CompletableFuture.completedFuture(null);

    public FacilityCommand(Main plugin) {
        super("fac", plugin.texts().text(plugin.getServer().getConsoleSender(), "registration.fac.description"),
                plugin.texts().text(plugin.getServer().getConsoleSender(), "registration.fac.usage"));
        this.plugin = plugin;
        setPermission("tokaland.admin");
        help = new HelpPages("fac", List.of(new HelpPages.Section("facility", "tokaland.admin", false,
                List.of("facCreate", "facList", "facShow", "facInfo", "facSelect", "facExpand", "facAdd", "facResize", "facRename", "facDel", "facType", "facMode", "facMenu", "facLock"))),
                (sender, key, args) -> plugin.texts().text(sender, key, args));
        Map<String, CommandParameter[]> parameters = new HashMap<>();
        Set<String> actions = new TreeSet<>(FacilityTypes.SUBCOMMANDS);
        actions.addAll(plugin.facilities().types().names());
        parameters.put("action", new CommandParameter[]{
                CommandParameter.newEnum("action", new CommandEnum("TokaFacAction", actions.toArray(String[]::new))),
                CommandParameter.newType("arguments", true, CommandParamType.RAWTEXT)});
        var mode = CommandParameter.newEnum("action", new CommandEnum("TokaFacMode", new String[]{"mode"}));
        var modes = CommandParameter.newEnum("mode", new CommandEnum("TokaFacModes", new String[]{"open", "protect", "private", "use"}));
        parameters.put("mode", new CommandParameter[]{mode, modes});
        parameters.put("mode-named", new CommandParameter[]{mode, CommandParameter.newType("name", CommandParamType.STRING), modes});
        parameters.put("select-coordinates", SelectionCommand.parameters("TokaFac"));
        parameters.put("expand-coordinates", SelectionCommand.expandParameters("TokaFac"));
        parameters.put("add", new CommandParameter[]{
                CommandParameter.newEnum("action", new CommandEnum("TokaFacAdd", new String[]{"add"})),
                CommandParameter.newEnum("type", new CommandEnum("TokaFacTypes", plugin.facilities().types().names().toArray(String[]::new))),
                CommandParameter.newType("name", CommandParamType.STRING),
                CommandParameter.newType("A", CommandParamType.BLOCK_POSITION),
                CommandParameter.newType("B", CommandParamType.BLOCK_POSITION),
                CommandParameter.newType("world", CommandParamType.STRING)});
        parameters.put("list", new CommandParameter[]{word("list"),
                CommandParameter.newEnum("type", true, new CommandEnum("TokaFacTypes", types())),
                CommandParameter.newType("world", true, CommandParamType.STRING),
                CommandParameter.newType("page", true, CommandParamType.INT)});
        parameters.put("info-at", new CommandParameter[]{word("info"),
                CommandParameter.newType("position", CommandParamType.BLOCK_POSITION),
                CommandParameter.newType("world", CommandParamType.STRING)});
        for (String action : List.of("info", "show", "admin"))
            parameters.put(action, new CommandParameter[]{word(action), CommandParameter.newType("name", true, CommandParamType.STRING)});
        parameters.put("del", new CommandParameter[]{word("del"), CommandParameter.newType("name", true, CommandParamType.STRING), confirm()});
        parameters.put("resize", resizeParameters(CommandParameter.newType("name", CommandParamType.STRING),
                CommandParameter.newType("world", CommandParamType.STRING)));
        parameters.put("rename", new CommandParameter[]{word("rename"), CommandParameter.newType("name", CommandParamType.STRING),
                CommandParameter.newType("new", CommandParamType.STRING)});
        parameters.put("help", new CommandParameter[]{word("help"), CommandParameter.newType("page", true, CommandParamType.INT)});
        var type = CommandParameter.newEnum("type", new CommandEnum("TokaFacTypes", types()));
        parameters.put("set", new CommandParameter[]{word("set"), type, CommandParameter.newType("name", true, CommandParamType.STRING)});
        parameters.put("type", new CommandParameter[]{word("type"), type});
        parameters.put("type-named", new CommandParameter[]{word("type"), CommandParameter.newType("name", CommandParamType.STRING), type});
        parameters.put("lock", new CommandParameter[]{word("lock"),
                CommandParameter.newEnum("on", true, new CommandEnum("TokaFacSwitch", new String[]{"on", "off"}))});
        setCommandParameters(parameters);
    }

    private String[] types() { return plugin.facilities().types().names().toArray(String[]::new); }

    private static CommandParameter word(String action) {
        return CommandParameter.newEnum("action", new CommandEnum("TokaFacWord" + action, new String[]{action}));
    }

    private static CommandParameter confirm() {
        return CommandParameter.newEnum("confirm", true, new CommandEnum("TokaFacConfirm", new String[]{"confirm"}));
    }

    private static CommandParameter[] resizeParameters(CommandParameter name, CommandParameter world) {
        return new CommandParameter[]{word("resize"), name,
                CommandParameter.newType("A", CommandParamType.BLOCK_POSITION),
                CommandParameter.newType("B", CommandParamType.BLOCK_POSITION), world,
                CommandParameter.newType("index", true, CommandParamType.INT)};
    }

    /** Facility and world names for Tab; the free-text overloads stay for names the client cannot list. */
    @Override public CommandDataVersions generateCustomCommandData(Player player) {
        var data = super.generateCustomCommandData(player);
        if (data == null || !plugin.isReady()) return data;
        String[] worlds = plugin.getServer().getLevels().values().stream().map(level -> level.getFolderName())
                .filter(world -> !world.contains(" ") && world.equals(world.toLowerCase(Locale.ROOT))).sorted().toArray(String[]::new);
        String[] names = plugin.facilities().list().stream().map(LandClaim::name)
                .filter(name -> !name.contains(" ") && name.equals(name.toLowerCase(Locale.ROOT))).distinct().toArray(String[]::new);
        Map<String, CommandParameter[]> listed = new HashMap<>();
        var type = CommandParameter.newEnum("type", new CommandEnum("TokaFacTypes", types()));
        var world = CommandParameter.newEnum("world", new CommandEnum("TokaFacWorlds", worlds));
        var page = CommandParameter.newType("page", true, CommandParamType.INT);
        if (worlds.length > 0) {
            listed.put("list-world", new CommandParameter[]{word("list"), world, page});
            listed.put("list-type-world", new CommandParameter[]{word("list"), type, world, page});
            listed.put("info-at-world", new CommandParameter[]{word("info"),
                    CommandParameter.newType("position", CommandParamType.BLOCK_POSITION), world});
            listed.put("add-world", new CommandParameter[]{word("add"), type,
                    CommandParameter.newType("name", CommandParamType.STRING),
                    CommandParameter.newType("A", CommandParamType.BLOCK_POSITION),
                    CommandParameter.newType("B", CommandParamType.BLOCK_POSITION), world});
        }
        if (names.length > 0) {
            var name = CommandParameter.newEnum("name", new CommandEnum("TokaFacNames", names));
            for (String action : List.of("info", "show", "admin"))
                listed.put(action + "-listed", new CommandParameter[]{word(action), name});
            listed.put("del-listed", new CommandParameter[]{word("del"), name, confirm()});
            listed.put("rename-listed", new CommandParameter[]{word("rename"), name, CommandParameter.newType("new", CommandParamType.STRING)});
            listed.put("mode-listed", new CommandParameter[]{word("mode"), name,
                    CommandParameter.newEnum("mode", new CommandEnum("TokaFacModes", new String[]{"open", "protect", "private", "use"}))});
            listed.put("type-listed", new CommandParameter[]{word("type"), name, type});
            listed.put("lock-listed", new CommandParameter[]{word("lock"), name,
                    CommandParameter.newEnum("on", true, new CommandEnum("TokaFacSwitch", new String[]{"on", "off"}))});
            if (worlds.length > 0) listed.put("resize-listed", resizeParameters(name, world));
        }
        for (CommandData version : data.versions) listed.forEach((key, parameters) -> {
            var overload = new CommandOverload();
            overload.input.parameters = parameters;
            version.overloads.put(key, overload);
        });
        return data;
    }

    @Override public boolean execute(CommandSender sender, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("expand")) return SelectionCommand.expand(plugin, sender, args, ClaimKind.FACILITY);
        if (!sender.hasPermission("tokaland.admin")) {
            send(sender, "command.denied");
            return true;
        }
        if (args.length == 0) {
            send(sender,"facilityEntry.description");
            send(sender,"facilityEntry.help");
            if(sender instanceof Player)send(sender,"facilityEntry.admin");
            return true;
        }
        if(args[0].equalsIgnoreCase("admin")){args=args.clone();args[0]="menu";}
        if (args[0].equalsIgnoreCase("help")) {
            help.show(sender, Arrays.copyOfRange(args, Math.min(1, args.length), args.length));
            return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> { return add(sender, args); }
            case "list" -> { return list(sender, args); }
            case "info" -> { return info(sender, args); }
            case "del" -> { return delete(sender, args); }
            case "resize" -> { return resize(sender, args); }
            case "rename" -> { return rename(sender, args); }
            case "mode" -> { return mode(sender, args); }
        }
        // The rest works on where the player stands or what the player has selected.
        if (!(sender instanceof Player player)) {
            send(sender, "facility.playerOnly");
            return true;
        }
        if (action.equals("select")) return SelectionCommand.execute(plugin, player, args, "select.coordinatesFac");
        // "set" reads like /land set: the same as /fac <type> [name].
        if (action.equals("set")) {
            args = Arrays.copyOfRange(args, 1, args.length);
            if (args.length == 0) {
                help.showTopic(player, "facility");
                return true;
            }
            action = args[0].toLowerCase(Locale.ROOT);
            if (FacilityTypes.SUBCOMMANDS.contains(action)) {
                send(sender, "facility.unknownType", String.join(", ", plugin.facilities().types().names()));
                return true;
            }
        } else if (FacilityTypes.SUBCOMMANDS.contains(action)) return facilityMaintenance(player, args);
        if(args.length<1||args.length>2){help.showTopic(player,"facility");return true;}
        try{
            String type=args[0].toLowerCase(Locale.ROOT),name=args.length==2?args[1]:null;
            plugin.facilities().save(player,type,name).whenComplete((status,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                if(error!=null)send(sender,"purchase.unavailable",error.getClass().getSimpleName());
                else send(sender,status.equals("CREATED")?"facility.created":"facility.extended",name==null?type:name,type);
            }));
        }catch(ClaimTargets.Ambiguous ambiguous){
            ambiguous(sender,"facility.ambiguous",ambiguous);
        }catch(IllegalArgumentException unknown){
            if("UNKNOWN_FACILITY_TYPE".equals(unknown.getMessage()))send(sender,"facility.unknownType",String.join(", ",plugin.facilities().types().names()));
            else send(sender,"purchase.unavailable",unknown.getMessage());
        }catch(IllegalStateException failure){send(sender,"purchase.unavailable",failure.getMessage());}
        return true;
    }
    /** /fac add &lt;type&gt; &lt;name&gt; &lt;x1 y1 z1&gt; &lt;x2 y2 z2&gt; &lt;world&gt;; works from the console. */
    private boolean add(CommandSender sender, String[] args) {
        if (args.length != 10) { send(sender, "help.facAdd"); return true; }
        return change(sender, "help.facAdd", "facility.ambiguous", () -> {
            var part = part(sender, args, 3);
            if (part == null) return null;
            String type = args[1].toLowerCase(Locale.ROOT), name = args[2];
            var existing = name.equals("-") ? null : plugin.facilities().named(name);
            if (existing != null && existing.type().equals(type) && !existing.world().equals(part.world())) {
                send(sender, "select.wrongWorld", existing.world());
                return null;
            }
            return reply(sender, plugin.facilities().add(sender, type, name, part), status ->
                    send(sender, status.startsWith("CREATED ") ? "facility.created" : "facility.extended",
                            status.substring(status.indexOf(' ') + 1), type));
        });
    }

    /** /fac resize &lt;name&gt; &lt;x1 y1 z1&gt; &lt;x2 y2 z2&gt; &lt;world&gt; [index] */
    private boolean resize(CommandSender sender, String[] args) {
        if (args.length != 9 && args.length != 10) { send(sender, "help.facResize"); return true; }
        return change(sender, "help.facResize", "facility.ambiguous", () -> {
            var claim = ClaimTargets.resolve(plugin.facilities().list(), given(args[1]));
            int count = claim.selections().size();
            if (args.length == 9 && count > 1) { send(sender, "facility.needIndex", claim.name(), count); return null; }
            int index = args.length == 10 ? Integer.parseInt(args[9]) : 1;
            if (index < 1 || index > count) { send(sender, "facility.badIndex", count); return null; }
            var part = part(sender, args, 2);
            if (part == null) return null;
            if (!claim.world().equals(part.world())) { send(sender, "select.wrongWorld", claim.world()); return null; }
            return reply(sender, plugin.facilities().resize(sender, claim.id().toString(), index - 1, part),
                    done -> send(sender, "facility.resized", claim.name(), index));
        });
    }

    private boolean rename(CommandSender sender, String[] args) {
        if (args.length != 3) { send(sender, "help.facRename"); return true; }
        return change(sender, "help.facRename", "facility.ambiguous", () -> {
            var claim = ClaimTargets.resolve(plugin.facilities().list(), given(args[1]));
            return reply(sender, plugin.facilities().rename(sender, claim.id().toString(), args[2]),
                    done -> send(sender, "facility.renamed", claim.name(), args[2].strip()));
        });
    }

    private boolean delete(CommandSender sender, String[] args) {
        boolean confirmed = args.length >= 2 && args[args.length - 1].equalsIgnoreCase("confirm");
        int given = args.length - 1 - (confirmed ? 1 : 0);
        if (given > 1 || given == 0 && !(sender instanceof Player)) { send(sender, "help.facDel"); return true; }
        // Looked up now, so that "here" is where the command was typed.
        String here = given == 0 ? hereId(sender) : null;
        if (given == 0 && here == null) return true;
        return change(sender, "help.facDel", "management.ambiguous", () -> {
            var target = ClaimTargets.resolve(plugin.facilities().list(), given == 1 ? given(args[1]) : here);
            // Deleting is permanent and unrefunded, so it needs an explicit confirm after naming the target.
            if (!confirmed) { send(sender, "facility.deleteConfirm", target.name(), target.id()); return null; }
            return reply(sender, plugin.facilities().delete(sender, target.id().toString()),
                    done -> send(sender, "facility.deleted", target.name()));
        });
    }

    private boolean mode(CommandSender sender, String[] args) {
        if (args.length < 2 || args.length > 3 || args.length == 2 && !(sender instanceof Player)) { send(sender, "help.facMode"); return true; }
        AccessPolicy.Mode mode = switch (args[args.length - 1].toLowerCase(Locale.ROOT)) {
            case "open" -> AccessPolicy.Mode.OPEN;
            case "protect" -> AccessPolicy.Mode.PROTECT;
            case "private" -> AccessPolicy.Mode.PRIVATE;
            case "use" -> AccessPolicy.Mode.USE;
            default -> null;
        };
        if (mode == null) { send(sender, "help.facMode"); return true; }
        String here = args.length == 2 ? hereId(sender) : null;
        if (args.length == 2 && here == null) return true;
        return change(sender, "help.facMode", "management.ambiguous", () -> {
            var target = ClaimTargets.resolve(plugin.facilities().list(), args.length == 3 ? given(args[1]) : here);
            return reply(sender, plugin.facilities().mode(sender, target.id().toString(), mode),
                    done -> send(sender, "facility.moded", target.name(), mode));
        });
    }

    /** /fac list [type] [world] [page] */
    private boolean list(CommandSender sender, String[] args) {
        var all = plugin.facilities().list();
        var worlds = new HashSet<String>();
        plugin.getServer().getLevels().values().forEach(level -> worlds.add(level.getFolderName()));
        all.forEach(claim -> worlds.add(claim.world()));
        var types = new HashSet<>(plugin.facilities().types().names());
        all.forEach(claim -> types.add(claim.type()));
        var filter = FacilityListFilter.parse(Arrays.copyOfRange(args, 1, args.length), types, worlds);
        if (filter == null) { send(sender, "help.facList"); return true; }
        var rows = all.stream().filter(filter::matches).toList();
        int pages = rows.isEmpty() ? 1 : (rows.size() - 1) / 10 + 1, page = filter.page();
        if (page < 1 || page > pages) { send(sender, "command.invalidPage"); return true; }
        send(sender, "facility.listHeader", page, pages, rows.size());
        for (int i = (page - 1) * 10; i < Math.min(page * 10, rows.size()); i++) {
            var row = rows.get(i);
            send(sender, "facility.listRow", row.id(), row.name(), row.type(), row.accessPolicy().mode() + (row.accessPolicy().locked() ? "+LOCK" : ""));
        }
        return true;
    }

    /** /fac info [name or ID], or /fac info &lt;x y z&gt; &lt;world&gt;; without arguments the player's own position. */
    private boolean info(CommandSender sender, String[] args) {
        try {
            List<LandClaim> claims;
            if (args.length == 5) {
                var level = plugin.getServer().getLevelByName(args[4]);
                String world = level == null ? args[4] : level.getFolderName();
                claims = at(world, Integer.parseInt(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            } else if (args.length == 2) claims = List.of(ClaimTargets.resolve(plugin.facilities().list(), given(args[1])));
            else if (args.length == 1 && sender instanceof Player player) claims = at(player);
            else { send(sender, "help.facInfo"); return true; }
            if (claims.isEmpty()) { send(sender, args.length == 5 ? "facility.noneAt" : "tools.noneHere"); return true; }
            String language = plugin.texts().language(sender);
            for (var claim : claims) {
                sender.sendMessage(plugin.texts().claimInfo(claim, language));
                int index = 1;
                for (var part : claim.selections())
                    send(sender, "command.selection", index++, part.minX(), part.minY(), part.minZ(),
                            part.maxX(), part.maxY(), part.maxZ(), part.ignoreHeight());
            }
        } catch (NumberFormatException invalid) {
            send(sender, "help.facInfo");
        } catch (ClaimTargets.Ambiguous ambiguous) {
            ambiguous(sender, "management.ambiguous", ambiguous);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            send(sender, "purchase.unavailable", failure.getMessage());
        }
        return true;
    }

    /** The exact part given as six coordinates and a world from args[from]; null after telling the sender why not. */
    private LandSelection part(CommandSender sender, String[] args, int from) {
        var level = plugin.getServer().getLevelByName(args[from + 6]);
        if (level == null) { send(sender, "select.worldUnavailable", args[from + 6]); return null; }
        int[] v = new int[6];
        for (int i = 0; i < 6; i++) v[i] = Integer.parseInt(args[from + i]);
        if (Math.min(v[1], v[4]) < level.getMinBlockY() || Math.max(v[1], v[4]) > level.getMaxBlockY()) {
            send(sender, "select.outsideHeight", level.getMinBlockY(), level.getMaxBlockY());
            return null;
        }
        return new LandSelection(level.getFolderName(), v[0], v[1], v[2], v[3], v[4], v[5], false);
    }

    /** A blank name must not stand for "the only facility there is". */
    private static String given(String name) {
        if (name.isBlank()) throw new IllegalArgumentException("CLAIM_NOT_FOUND");
        return name.strip();
    }

    /** Runs a change after the earlier ones have been stored. The work returns null when it ended without writing. */
    private boolean change(CommandSender sender, String usage, String ambiguousKey, Supplier<CompletableFuture<?>> work) {
        Supplier<CompletableFuture<?>> guarded = () -> {
            try {
                var started = work.get();
                if (started != null) return started;
            } catch (NumberFormatException invalid) {
                send(sender, usage);
            } catch (ClaimTargets.Ambiguous ambiguous) {
                ambiguous(sender, ambiguousKey, ambiguous);
            } catch (IllegalArgumentException | IllegalStateException failure) {
                send(sender, "purchase.unavailable", failure.getMessage());
            }
            return CompletableFuture.completedFuture(null);
        };
        tail = tail.isDone() ? guarded.get() : tail.handle((result, error) -> null).thenComposeAsync(ignored -> guarded.get(),
                task -> plugin.getServer().getScheduler().scheduleTask(plugin, task));
        return true;
    }

    /** Answers on the server thread; the returned stage is done once the change is stored and the answer scheduled. */
    private <T> CompletableFuture<?> reply(CommandSender sender, CompletableFuture<T> work, java.util.function.Consumer<T> success) {
        return work.whenComplete((result, error) -> plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
            if (error == null) success.accept(result);
            else {
                Throwable cause = error;
                while (cause instanceof java.util.concurrent.CompletionException && cause.getCause() != null) cause = cause.getCause();
                send(sender, "purchase.unavailable", cause.getMessage());
            }
        }));
    }

    private void ambiguous(CommandSender sender, String key, ClaimTargets.Ambiguous ambiguous) {
        send(sender, key);
        for (var match : ambiguous.matches()) send(sender, "management.target", match.name(), match.id());
    }

    private List<LandClaim> at(String world, int x, int y, int z) {
        return plugin.findAllAt(world, x, y, z).stream().filter(claim -> claim.kind() == ClaimKind.FACILITY).toList();
    }

    private List<LandClaim> at(Player player) {
        return at(player.getLevel().getFolderName(), player.getFloorX(), player.getFloorY(), player.getFloorZ());
    }

    /** The ID of the one facility under the player's feet, or null after saying why there is none. */
    private String hereId(CommandSender sender) {
        try {
            return ClaimTargets.resolve(at((Player) sender), null).id().toString();
        } catch (ClaimTargets.Ambiguous ambiguous) {
            ambiguous(sender, "management.ambiguous", ambiguous);
        } catch (IllegalArgumentException none) {
            send(sender, "purchase.unavailable", none.getMessage());
        }
        return null;
    }

    private boolean facilityMaintenance(Player player,String[] args){
        var facilities=plugin.facilities();
        try{
            switch(args[0].toLowerCase(Locale.ROOT)){
                case "type" -> {
                    if (args.length < 2 || args.length > 3) { send(player, "command.usage"); return true; }
                    var target = target(player, args.length == 3 ? args[1] : null);
                    String type = args[args.length - 1];
                    facilities.retype(player, target.id().toString(), type).whenComplete((r, e) -> done(player, e, "facility.retyped", target.name(), type));
                }
                case "menu" -> {
                    if (args.length > 2) { send(player, "command.usage"); return true; }
                    if (args.length == 1) plugin.facilityWindow().list(player);
                    else plugin.facilityWindow().open(player, target(player, args[1]));
                }
                case "lock" -> {
                    if (args.length > 3) { send(player, "command.usage"); return true; }
                    String last = args.length >= 2 ? args[args.length - 1] : "";
                    boolean hasSwitch = args.length >= 2 && (last.equalsIgnoreCase("on") || last.equalsIgnoreCase("off"));
                    if (args.length == 3 && !hasSwitch) { send(player, "command.usage"); return true; }
                    boolean on = !hasSwitch || last.equalsIgnoreCase("on");
                    String name = args.length == 3 || args.length == 2 && !hasSwitch ? args[1] : null;
                    var target = target(player, name);
                    facilities.lock(player, target.id().toString(), on).whenComplete((r, e) -> done(player, e, on ? "facility.locked" : "facility.unlocked", target.name()));
                }
                case "show" -> show(player, args);
                default -> send(player,"command.usage");
            }
        }
        catch(ClaimTargets.Ambiguous ambiguous){
            send(player,"management.ambiguous");
            for(var match:ambiguous.matches())send(player,"management.target",match.name(),match.id());
        }
        catch(IllegalArgumentException|IllegalStateException failure){send(player,"purchase.unavailable",failure.getMessage());}
        return true;
    }

    /** Like the land commands: a name picks one facility, no name means the facility under the player's feet. */
    private LandClaim target(Player player, String name) {
        return ClaimTargets.resolve(name == null ? at(player) : plugin.facilities().list(), name == null ? null : given(name));
    }

    private void show(Player player, String[] args) {
        if (args.length > 2) {
            help.showTopic(player, "facility");
            return;
        }
        var claims = args.length == 2 ? List.of(target(player, args[1])) : at(player);
        if (claims.isEmpty()) {
            send(player, "tools.noneHere");
            return;
        }
        if (!dev.toka.land.BoundingBoxLink.available(plugin)) {
            send(player, "tools.boundsMissing");
            return;
        }
        claims.forEach(claim -> plugin.window().showBounds(player, claim));
    }

    private void send(CommandSender sender, String key, Object... args) {
        sender.sendMessage(plugin.texts().text(sender, key, args));
    }

    private void done(Player player, Throwable error, String key, Object... args) {
        plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
            if (error == null) send(player, key, args);
            else {
                Throwable cause = error;
                while (cause instanceof java.util.concurrent.CompletionException && cause.getCause() != null) cause = cause.getCause();
                send(player, "purchase.unavailable", cause.getMessage());
            }
        });
    }
}
