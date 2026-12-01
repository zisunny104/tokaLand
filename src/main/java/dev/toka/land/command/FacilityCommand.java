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
import java.util.*;

public final class FacilityCommand extends Command {
    private final Main plugin;
    private final HelpPages help;

    public FacilityCommand(Main plugin) {
        super("fac", "設施管理", "/fac help");
        this.plugin = plugin;
        setPermission("tokaland.admin");
        help = new HelpPages("fac", List.of(new HelpPages.Section("facility", "tokaland.admin", false,
                List.of("facCreate", "facList", "facShow", "facInfo", "facSelect", "facExpand", "facAdd", "facDel", "facType", "facMode", "facMenu", "facLock"))),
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
        setCommandParameters(parameters);
    }

    @Override public boolean execute(CommandSender sender, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("add")) return add(sender, args);
        if (args.length > 0 && args[0].equalsIgnoreCase("expand")) return SelectionCommand.expand(plugin, sender, args, ClaimKind.FACILITY);
        if (!(sender instanceof Player player) || !sender.hasPermission("tokaland.admin")) {
            send(sender, "command.denied");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help.show(player, Arrays.copyOfRange(args, Math.min(1, args.length), args.length));
            return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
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
        }catch(IllegalArgumentException unknown){
            if("UNKNOWN_FACILITY_TYPE".equals(unknown.getMessage()))send(sender,"facility.unknownType",String.join(", ",plugin.facilities().types().names()));
            else send(sender,"purchase.unavailable",unknown.getMessage());
        }catch(IllegalStateException failure){send(sender,"purchase.unavailable",failure.getMessage());}
        return true;
    }
    /** /fac add <type> <name> <x1 y1 z1> <x2 y2 z2> <world>; works from the console. */
    private boolean add(CommandSender sender, String[] args) {
        if (!sender.hasPermission("tokaland.admin")) { send(sender, "command.denied"); return true; }
        if (args.length != 10) { send(sender, "help.facAdd"); return true; }
        try {
            var level = plugin.getServer().getLevelByName(args[9]);
            if (level == null) { send(sender, "select.worldUnavailable", args[9]); return true; }
            int[] v = new int[6];
            for (int i = 0; i < 6; i++) v[i] = Integer.parseInt(args[i + 3]);
            if (Math.min(v[1], v[4]) < level.getMinBlockY() || Math.max(v[1], v[4]) > level.getMaxBlockY()) {
                send(sender, "select.outsideHeight", level.getMinBlockY(), level.getMaxBlockY());
                return true;
            }
            var part = new dev.toka.land.model.LandSelection(level.getFolderName(), v[0], v[1], v[2], v[3], v[4], v[5], false);
            String type = args[1].toLowerCase(Locale.ROOT), name = args[2];
            plugin.facilities().add(sender, type, name, part).whenComplete((status, error) -> plugin.getServer().getScheduler().scheduleTask(plugin, () -> {
                if (error == null) send(sender, status.startsWith("CREATED ") ? "facility.created" : "facility.extended",
                        status.startsWith("CREATED ") ? status.substring(8) : name, type);
                else {
                    Throwable cause = error;
                    while (cause instanceof java.util.concurrent.CompletionException && cause.getCause() != null) cause = cause.getCause();
                    send(sender, "purchase.unavailable", cause.getMessage());
                }
            }));
        } catch (NumberFormatException invalid) {
            send(sender, "help.facAdd");
        } catch (IllegalArgumentException | IllegalStateException failure) {
            send(sender, "purchase.unavailable", failure.getMessage());
        }
        return true;
    }

    private boolean facilityMaintenance(Player player,String[] args){
        var facilities=plugin.facilities();
        try{
            switch(args[0].toLowerCase(Locale.ROOT)){
                case "list" -> {
                    if (args.length > 2) { help.showTopic(player, "facility"); return true; }
                    var all=facilities.list();int page=1;
                    if(args.length==2)page=Integer.parseInt(args[1]);
                    int pages=all.isEmpty()?1:(all.size()-1)/10+1;
                    if(page<1||page>pages){send(player,"command.invalidPage");return true;}
                    send(player,"facility.listHeader",page,pages,all.size());
                    for(int i=(page-1)*10;i<Math.min(page*10,all.size());i++)send(player,"facility.listRow",all.get(i).id(),all.get(i).name(),all.get(i).type(),all.get(i).accessPolicy().mode()+(all.get(i).accessPolicy().locked()?"+LOCK":""));
                }
                case "del" -> {
                    boolean confirmed = args.length >= 2 && args[args.length - 1].equalsIgnoreCase("confirm");
                    int given = args.length - 1 - (confirmed ? 1 : 0);
                    if (given > 1) { send(player, "command.usage"); return true; }
                    var target = target(player, given == 1 ? args[1] : null);
                    // Deleting is permanent and unrefunded, so it needs an explicit confirm after naming the target.
                    if (!confirmed) { send(player, "facility.deleteConfirm", target.name(), target.id()); return true; }
                    facilities.delete(player, target.id().toString()).whenComplete((r, e) -> done(player, e, "facility.deleted", target.name()));
                }
                case "type" -> {
                    if (args.length < 2 || args.length > 3) { send(player, "command.usage"); return true; }
                    var target = target(player, args.length == 3 ? args[1] : null);
                    String type = args[args.length - 1];
                    facilities.retype(player, target.id().toString(), type).whenComplete((r, e) -> done(player, e, "facility.retyped", target.name(), type));
                }
                case "menu" -> {
                    if (args.length > 2) { send(player, "command.usage"); return true; }
                    plugin.facilityWindow().open(player, target(player, args.length == 2 ? args[1] : null));
                }
                case "mode" -> {
                    if (args.length < 2 || args.length > 3) { send(player, "command.usage"); return true; }
                    var mode = switch (args[args.length - 1].toLowerCase(Locale.ROOT)) {
                        case "open" -> AccessPolicy.Mode.OPEN;
                        case "protect" -> AccessPolicy.Mode.PROTECT;
                        case "private" -> AccessPolicy.Mode.PRIVATE;
                        case "use" -> AccessPolicy.Mode.USE;
                        default -> null;
                    };
                    if (mode == null) { send(player, "command.usage"); return true; }
                    var target = target(player, args.length == 3 ? args[1] : null);
                    facilities.mode(player, target.id().toString(), mode).whenComplete((r, e) -> done(player, e, "facility.moded", target.name(), mode));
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
                case "show", "info" -> showOrInfo(player, args);
                default -> send(player,"command.usage");
            }
        }catch(NumberFormatException invalid){send(player,"command.invalidPage");}
        catch(ClaimTargets.Ambiguous ambiguous){
            send(player,"management.ambiguous");
            for(var match:ambiguous.matches())send(player,"management.target",match.name(),match.id());
        }
        catch(IllegalArgumentException|IllegalStateException failure){send(player,"purchase.unavailable",failure.getMessage());}
        return true;
    }

    /** Like the land commands: a name picks one facility, no name means the facility under the player's feet. */
    private LandClaim target(Player player, String name) {
        var candidates = name == null
                ? plugin.findAllAt(player.getLevel().getFolderName(), player.getFloorX(), player.getFloorY(), player.getFloorZ())
                        .stream().filter(claim -> claim.kind() == ClaimKind.FACILITY).toList()
                : plugin.facilities().list();
        return ClaimTargets.resolve(candidates, name);
    }

    private void showOrInfo(Player player, String[] args) {
        if (args.length > 2) {
            help.showTopic(player, "facility");
            return;
        }
        var claims = args.length == 2 ? List.of(plugin.facilities().find(args[1]))
                : plugin.findAllAt(player.getLevel().getFolderName(), player.getFloorX(), player.getFloorY(), player.getFloorZ())
                        .stream().filter(claim -> claim.kind() == ClaimKind.FACILITY).toList();
        if (claims.isEmpty()) {
            send(player, "tools.noneHere");
            return;
        }
        if (args[0].equalsIgnoreCase("show")) {
            if (!dev.toka.land.BoundingBoxLink.available(plugin)) {
                send(player, "tools.boundsMissing");
                return;
            }
            claims.forEach(claim -> plugin.window().showBounds(player, claim));
        } else {
            String language = plugin.texts().language(player);
            claims.forEach(claim -> player.sendMessage(plugin.texts().claimInfo(claim, language)));
        }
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
