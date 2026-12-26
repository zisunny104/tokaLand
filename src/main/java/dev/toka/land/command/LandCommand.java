package dev.toka.land.command;

import cn.nukkit.command.Command;
import cn.nukkit.command.CommandSender;
import cn.nukkit.command.data.*;
import cn.nukkit.Player;
import dev.toka.land.Main;
import dev.toka.land.model.LandClaim;
import dev.toka.land.model.ClaimEdits;
import dev.toka.land.model.ClaimTargets;
import dev.toka.land.model.AccessSubject;
import dev.toka.land.model.ClaimAccess;
import dev.toka.land.model.ClaimFlight;
import dev.toka.land.protection.FlightListener;
import dev.toka.land.model.ClaimKind;
import dev.toka.land.model.MemberLevel;
import dev.toka.land.model.TeleportAccess;
import java.util.*;

/** Legacy user commands are enabled only after verified ownership; inspection remains available in standby. */
public final class LandCommand extends Command {
    private final Main plugin;
    private final ClaimTools tools;
    private final HelpPages help;
    /** What each player was last asked to confirm ("action claim-id"), so a confirm typed somewhere else does nothing. */
    private final java.util.Map<UUID,String> asked=new java.util.HashMap<>();
    public LandCommand(Main plugin) {
        super("land", plugin.texts().text(plugin.getServer().getConsoleSender(),"registration.land.description"),
                plugin.texts().text(plugin.getServer().getConsoleSender(),"registration.land.usage"));
        this.plugin=plugin;
        this.tools=new ClaimTools(plugin);
        this.help=new HelpPages("land",List.of(
            new HelpPages.Section("basics","tokaland.use",false,List.of("menu","info","show","list","select","selectCoordinates","set","tpl","rename","del")),
            new HelpPages.Section("manage","tokaland.use",true,List.of("give","type","group","leave","tpaccess","fly","note")),
            new HelpPages.Section("sub","tokaland.use",true,List.of("sub","leaseMenu","leaseOffer","leaseSet","leaseCancel","leaseRent","leaseRelease","leaseInfo","leaseList")),
            new HelpPages.Section("auction","tokaland.use",true,List.of("auctionMenu","auctionStart","auctionBid","auctionCancel","auctionList","auctionInfo")),
            new HelpPages.Section("admin","tokaland.admin",true,List.of("grant","refund","reset","expand","clear","deleted","restore","settle","reload")),
            new HelpPages.Section("inspect","tokaland.inspect",true,List.of("status","adminList","adminInfo"))),(sender,key,args)->plugin.texts().text(sender,key,args));
        setPermission("tokaland.use;tokaland.inspect;tokaland.admin");
        // Built aside and swapped in whole: the network thread encodes the command list at any moment, and a half-built map would leave enum references dangling.
        var rebuiltParams = new java.util.HashMap<String, cn.nukkit.command.data.CommandParameter[]>();
        // One line in the usage list: the word, then the rest as free text. The words that follow are described by /land help.
        rebuiltParams.put("action",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandAction",new String[]{"help","menu","info","show","list","select","set","tpl","rename","del","give","type","group","leave","tpaccess","fly","sub","lease","auction","status","grant","refund","reset","expand","clear","deleted","restore","settle","reload","plan"})),
            CommandParameter.newType("arguments",true,CommandParamType.RAWTEXT)});
        // The words used most get a line of their own so that their arguments are hinted; the rest are described by /land help.
        for(String word:List.of("menu","info","show"))rebuiltParams.put(word,new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLand"+word,new String[]{word}))});
        rebuiltParams.put("help",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandhelp",new String[]{"help"})),CommandParameter.newType("page",true,CommandParamType.INT)});
        rebuiltParams.put("list",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandlist",new String[]{"list"})),CommandParameter.newType("page",true,CommandParamType.INT)});
        rebuiltParams.put("set",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandset",new String[]{"set"})),CommandParameter.newType("name",CommandParamType.STRING)});
        rebuiltParams.put("fly",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandfly",new String[]{"fly"})),CommandParameter.newEnum("value",true,new CommandEnum("TokaLandFlyValue",new String[]{"on","off"})),CommandParameter.newType("claim",true,cn.nukkit.command.data.CommandParamType.STRING)});
        rebuiltParams.put("del",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLanddel",new String[]{"del"})),CommandParameter.newEnum("option",true,new CommandEnum("TokaLandRemoveHere",new String[]{"confirm","norefund"})),CommandParameter.newEnum("option2",true,new CommandEnum("TokaLandRemoveHere2",new String[]{"confirm","norefund"}))});
        rebuiltParams.put("tpaccessHere",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandTpHere",new String[]{"tpaccess"})),CommandParameter.newEnum("access",new CommandEnum("TokaLandTpAccess",new String[]{"owner","member","all"}))});
        rebuiltParams.put("leaveHere",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandLeaveHere",new String[]{"leave"})),CommandParameter.newEnum("confirm",true,new CommandEnum("TokaLandConfirm",new String[]{"confirm"}))});
        rebuiltParams.put("clear",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandclear",new String[]{"clear"})),confirmHint()});
        rebuiltParams.put("releaseHere",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandlease",new String[]{"lease"})),CommandParameter.newEnum("what",new CommandEnum("TokaLandRelease",new String[]{"release"})),confirmHint()});
        rebuiltParams.put("select-draft",new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandSelectDraft",new String[]{"select"})),CommandParameter.newEnum("what",new CommandEnum("TokaLandDraft",new String[]{"vert","size"}))});
        rebuiltParams.put("select-coordinates", SelectionCommand.parameters("TokaLand"));
        rebuiltParams.put("expand-coordinates", SelectionCommand.expandParameters("TokaLand"));
        rebuiltParams.put("reload",new CommandParameter[]{word("reload")});
        rebuiltParams.put("status",new CommandParameter[]{word("status")});
        rebuiltParams.put("deleted",new CommandParameter[]{word("deleted"),number("page",true)});
        rebuiltParams.put("restore",new CommandParameter[]{word("restore"),text("id",true)});
        rebuiltParams.put("settle",new CommandParameter[]{word("settle"),text("id",false),number("percent",true)});
        rebuiltParams.put("grant",new CommandParameter[]{word("grant"),target(),text("name",false)});
        rebuiltParams.put("sub",new CommandParameter[]{word("sub"),text("name",false)});
        rebuiltParams.put("list-player",new CommandParameter[]{word("list"),target()});
        rebuiltParams.put("info-id",new CommandParameter[]{word("info"),text("id",false)});
        rebuiltParams.put("lease-list",new CommandParameter[]{word("lease"),word("list")});
        rebuiltParams.put("auction-list",new CommandParameter[]{word("auction"),word("list"),number("page",true)});
        rebuiltParams.putAll(claimParameters(text("claim",false),text("claim",true)));
        setCommandParameters(rebuiltParams);
    }
    /** The overloads that name a claim, built once with free text and once per player with the claims they own. */
    private static Map<String,CommandParameter[]> claimParameters(CommandParameter claim,CommandParameter optional){
        var parameters=new LinkedHashMap<String,CommandParameter[]>();
        parameters.put("rename",new CommandParameter[]{word("rename"),text("new",false),optional});
        parameters.put("give",new CommandParameter[]{word("give"),target(),optional});
        parameters.put("type",new CommandParameter[]{word("type"),choice("TokaLandType","type","land","pvp"),optional});
        parameters.put("group",new CommandParameter[]{word("group"),choice("TokaLandGroup","mode","add","visitor","del"),target(),optional});
        parameters.put("group-list",new CommandParameter[]{word("group"),word("list"),optional});
        parameters.put("tpaccess",new CommandParameter[]{word("tpaccess"),claim,choice("TokaLandTpAccess","access","owner","member","all")});
        parameters.put("tpl",new CommandParameter[]{word("tpl"),optional});
        parameters.put("reset",new CommandParameter[]{word("reset"),optional});
        parameters.put("refund",new CommandParameter[]{word("refund"),number("amount",false),optional});
        parameters.put("lease-offer",new CommandParameter[]{word("lease"),word("offer"),claim,number("rent",false),number("days",true)});
        parameters.put("lease-set",new CommandParameter[]{word("lease"),word("set"),claim,choice("TokaLandLeaseSet","item","max","grace","renew","discount","rent"),text("value",false)});
        parameters.put("lease-cancel",new CommandParameter[]{word("lease"),word("cancel"),optional});
        parameters.put("lease-rent",new CommandParameter[]{word("lease"),word("rent"),claim,CommandParameter.newType("options",true,CommandParamType.RAWTEXT)});
        parameters.put("lease-release",new CommandParameter[]{word("lease"),word("release"),claim,confirmHint()});
        parameters.put("lease-info",new CommandParameter[]{word("lease"),word("info"),optional});
        parameters.put("auction-start",new CommandParameter[]{word("auction"),word("start"),claim,number("price",false),number("hours",true)});
        parameters.put("auction-bid",new CommandParameter[]{word("auction"),word("bid"),claim,number("amount",false)});
        parameters.put("auction-cancel",new CommandParameter[]{word("auction"),word("cancel"),optional});
        parameters.put("auction-info",new CommandParameter[]{word("auction"),word("info"),optional});
        return parameters;
    }
    private static CommandParameter choice(String id,String name,String...values){return CommandParameter.newEnum(name,new CommandEnum(id,values));}
    private static CommandParameter word(String word){return choice("TokaLandWord"+word,"action",word);}
    private static CommandParameter text(String name,boolean optional){return CommandParameter.newType(name,optional,CommandParamType.STRING);}
    private static CommandParameter number(String name,boolean optional){return CommandParameter.newType(name,optional,CommandParamType.INT);}
    private static CommandParameter target(){return CommandParameter.newType("player",CommandParamType.TARGET);}
    private static CommandParameter confirmHint(){return CommandParameter.newEnum("confirm",true,new CommandEnum("TokaLandConfirm",new String[]{"confirm"}));}
    /** The claims the player is a member of are offered after "leave"; the free-text overload stays for names the client cannot list. */
    @Override public CommandDataVersions generateCustomCommandData(Player player){
        var data=super.generateCustomCommandData(player);
        if(data==null||!plugin.isReady())return data;
        var names=plugin.index().memberOf(player.getUniqueId()).stream().map(LandClaim::name).filter(name->name.equals(name.toLowerCase(Locale.ROOT))).distinct().sorted().toList();
        var owned=plugin.index().ownedBy(player.getUniqueId()).stream().map(LandClaim::name)
                .filter(name->!name.contains(" ")&&name.equals(name.toLowerCase(Locale.ROOT))).distinct().sorted().toList();
        if(!owned.isEmpty()){
            var claim=CommandParameter.newEnum("claim",new CommandEnum("TokaLandOwnClaims",owned));
            var optional=CommandParameter.newEnum("claim",true,new CommandEnum("TokaLandOwnClaims",owned));
            for(CommandData version:data.versions)claimParameters(claim,optional).forEach((key,parameters)->{
                var overload=new CommandOverload();
                overload.input.parameters=parameters;
                version.overloads.put(key+"-own",overload);
            });
        }
        if(names.isEmpty())return data;
        for(CommandData version:data.versions){
            var overload=new CommandOverload();
            overload.input.parameters=new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLandLeaveAction",new String[]{"leave"})),CommandParameter.newEnum("claim",new CommandEnum("TokaLandMemberClaims",names)),CommandParameter.newEnum("confirm",true,new CommandEnum("TokaLandConfirm",new String[]{"confirm"}))};
            version.overloads.put("leaveMember",overload);
            var delete=new CommandOverload();
            delete.input.parameters=new CommandParameter[]{CommandParameter.newEnum("action",new CommandEnum("TokaLanddel",new String[]{"del"})),CommandParameter.newEnum("claim",new CommandEnum("TokaLandMemberClaims",names)),CommandParameter.newEnum("option",true,new CommandEnum("TokaLandRemoveHere",new String[]{"confirm","norefund"})),CommandParameter.newEnum("option2",true,new CommandEnum("TokaLandRemoveHere2",new String[]{"confirm","norefund"}))};
            version.overloads.put("delMember",delete);
        }
        return data;
    }
    @Override public boolean execute(CommandSender sender,String label,String[] args) {
        if(!testPermissionSilent(sender)){send(sender,"command.denied");return true;}
        if (args.length == 0) {
            send(sender,"entry.description");
            if (sender instanceof cn.nukkit.Player && (sender.hasPermission("tokaland.use") || sender.hasPermission("tokaland.admin"))) send(sender,"entry.menu");
            send(sender,"entry.help");
            if(sender instanceof Player && sender.hasPermission("tokaland.admin"))send(sender,"entry.facilities");
            return true;
        }
        String action=args.length==0?"help":args[0].toLowerCase(Locale.ROOT);
        if(plugin.planControl()!=null&&plugin.planControl().command(sender,args,"tokaland.admin"))return true;
        if(action.equals("help")){help.show(sender,args.length>1?java.util.Arrays.copyOfRange(args,1,args.length):new String[0]);return true;}
        if(action.equals("reload")&&args.length==1){
            if(!sender.hasPermission("tokaland.admin")){send(sender,"command.denied");return true;}
            plugin.reloadSettings();send(sender,"command.reloaded");return true;
        }
        if(!plugin.isReady()){send(sender,"ui.unavailable","Land");return true;}
        if(Set.of("rename","give","type","group","grp","del").contains(action)
                ||action.equals("tpl")&&sender instanceof Player p&&(args.length>1||!plugin.management().claimsAround(p).isEmpty()))return manage(sender,action,args);
        if(action.equals("leave"))return leave(sender,args);
        if(action.equals("tpaccess"))return tpAccess(sender,args);
        if(action.equals("fly"))return fly(sender,args);
        if(action.equals("sub")||action.equals("lease")||action.equals("auction"))return lettings(sender,action,args);

        if(action.equals("expand"))return SelectionCommand.expand(plugin,sender,args,ClaimKind.PLAYER);
        if(Set.of("set","tpl","select","slt").contains(action))return purchaseCommand(sender,action,args);
        if(Set.of("deleted","restore","settle").contains(action))return adminTool(sender,action,args);
        if(sender instanceof Player menuPlayer && (action.equals("menu")||action.equals("gui")) && args.length==1
                && (sender.hasPermission("tokaland.use")||sender.hasPermission("tokaland.admin"))){plugin.window().open(menuPlayer);return true;}
        if(sender instanceof Player self&&sender.hasPermission("tokaland.use")){

            if(action.equals("info")&&args.length==1)return tools.localInfo(self);
            if(action.equals("show")&&args.length==1)return tools.showHere(self);
            if(action.equals("list")&&args.length==2&&!args[1].chars().allMatch(Character::isDigit))return tools.ownerList(sender,args[1]);
            if(action.equals("list")&&args.length==1&&!sender.hasPermission("tokaland.inspect"))return tools.ownerList(sender,self.getName());
            if(Set.of("reset","clear","grant","refund").contains(action))return adminTool(self,action,args);
        }
        if(!sender.hasPermission("tokaland.inspect")){send(sender,"command.denied");return true;}
        if(action.equals("status")&&args.length==1){send(sender,"command.status",Main.ownsLand()?"ACTIVE":"STANDBY",plugin.allClaims().size());return true;}
        if(action.equals("list")&&args.length<=2){
            int page=1;
            try{if(args.length==2)page=Integer.parseInt(args[1]);if(page<1)throw new NumberFormatException();}
            catch(NumberFormatException invalid){send(sender,"command.invalidPage");return true;}
            List<LandClaim> claims=plugin.allClaims().stream().sorted(Comparator.comparing(c->c.id().toString())).toList();
            int pages=claims.isEmpty()?1:(claims.size()-1)/10+1;
            if(page>pages){send(sender,"command.invalidPage");return true;}
            send(sender,"command.listHeader",page,pages,claims.size());
            for(int i=(page-1)*10;i<Math.min((long)page*10,claims.size());i++){
                LandClaim claim=claims.get(i);send(sender,"command.listRow",claim.id(),claim.displayName(plugin.texts().language(sender)),claim.kind());
            }
            return true;
        }
        if(action.equals("info")&&args.length==2){
            UUID id;try{id=UUID.fromString(args[1]);if(!id.toString().equalsIgnoreCase(args[1]))throw new IllegalArgumentException();}
            catch(IllegalArgumentException invalid){send(sender,"command.invalidId");return true;}
            var found=plugin.getClaim(id);
            if(found.isEmpty()){send(sender,"command.notFound",id);return true;}
            var claim=found.get();
            sender.sendMessage(plugin.texts().claimInfo(claim,plugin.texts().language(sender)));
            for(var part:claim.selections())send(sender,"command.selection",part.id(),part.minX(),part.minY(),part.minZ(),part.maxX(),part.maxY(),part.maxZ(),part.ignoreHeight());
            return true;
        }
        send(sender,"command.usage");return true;
    }
    private boolean purchaseCommand(CommandSender sender,String action,String[] args){
        if(!(sender instanceof Player player)||!sender.hasPermission("tokaland.use")){send(sender,"command.denied");return true;}
        if(!Main.ownsLand()){send(sender,"purchase.unavailable","LAND_NOT_ACTIVE");return true;}
        var tool=plugin.selectionTool();if(tool==null){send(sender,"purchase.unavailable","SELECTION_TOOL_DISABLED");return true;}
        try{
            if ((action.equals("select") || action.equals("slt")) && args.length > 2) {
                return SelectionCommand.execute(plugin, player, args, "select.coordinatesLand");
            }
            if(action.equals("tpl")&&args.length==1){
                var at=player.getLocation();tool.teleport(player.getUniqueId(),new dev.toka.land.model.ClaimDetails.TeleportPoint(at.getLevel().getFolderName(),at.x,at.y,at.z,(float)at.yaw,(float)at.pitch));
                send(sender,"purchase.teleportSet");return true;
            }
            if((action.equals("select")||action.equals("slt"))&&args.length==2){
                var draft=tool.get(player.getUniqueId());if(draft==null)throw new IllegalStateException("SELECTION_REQUIRED");
                if(args[1].equalsIgnoreCase("vert")){draft=tool.toggleHeight(player.getUniqueId());send(sender,"purchase.height",draft.ignoreHeight());return true;}
                if(args[1].equalsIgnoreCase("size")){
                    tool.announce(player,draft);return true;
                }
            }
            if(action.equals("set")&&args.length>=2){
                // Retain the old name parsing until any command-format change is explicitly agreed.
                StringBuilder name=new StringBuilder(args[1]);for(int i=2;i<args.length;i++)name.append(args[i]).append('_');
                var selected=tool.get(player.getUniqueId());
                var work=plugin.trading().purchase(player,name.toString());send(sender,"purchase.started");
                work.whenComplete((result,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                    if(error!=null){send(sender,"purchase.unavailable",error.getClass().getSimpleName());return;}
                    if(result.status().equals("COMPLETED"))tool.forget(player.getUniqueId(),selected);
                    send(sender,"purchase.result",result.status(),result.operation(),result.detail());
                }));return true;
            }
        }catch(RuntimeException failure){send(sender,"purchase.unavailable",failure.getMessage());return true;}
        send(sender,"command.usage");return true;
    }
    private boolean adminTool(CommandSender player,String action,String[] args){
        if(!(player instanceof Player)&&!Set.of("deleted","restore","settle").contains(action)){send(player,"command.usage");return true;}
        if(!player.hasPermission("tokaland.admin")){send(player,"command.denied");return true;}
        try{
            if(action.equals("clear")){
                if(args.length>2||args.length==2&&!args[1].equalsIgnoreCase("confirm")){send(player,"command.usage");return true;}
                return tools.clear((Player)player,args.length==2);
            }
            if(action.equals("deleted")){
                var all=plugin.trading().deleted();int page=1;
                if(args.length>2){send(player,"command.usage");return true;}
                if(args.length==2)page=Integer.parseInt(args[1]);
                int pages=all.isEmpty()?1:(all.size()-1)/10+1;
                if(page<1||page>pages){send(player,"command.invalidPage");return true;}
                send(player,"restore.listHeader",page,pages,all.size());
                for(int i=(page-1)*10;i<Math.min(page*10,all.size());i++){var d=all.get(i);send(player,"restore.listRow",d.id(),d.name(),dev.toka.land.lease.LeaseInput.money(d.amount()),d.currency());}
                return true;
            }
            if(action.equals("settle")){
                if(args.length<2||args.length>3){send(player,"command.usage");return true;}
                UUID id=UUID.fromString(args[1]);int percent=args.length==3?Integer.parseInt(args[2]):100;
                plugin.trading().settle(id,percent).whenComplete((result,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                    if(error!=null)send(player,"purchase.unavailable",rootMessage(error));
                    else send(player,"settle.result",result.status(),result.detail());
                }));
                return true;
            }
            if(action.equals("restore")){
                if(args.length>2){send(player,"command.usage");return true;}
                UUID who=player instanceof Player self?self.getUniqueId():new UUID(0,0);
                UUID id=args.length==2?UUID.fromString(args[1]):lastDeleted.get(who);
                if(id==null){send(player,"restore.nothing");return true;}
                plugin.trading().restore(id).whenComplete((result,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                    if(error!=null)send(player,"purchase.unavailable",rootMessage(error));
                    else if(result.status().equals("RESTORED"))send(player,"restore.done",result.operation(),result.detail());
                    else send(player,"restore.failed",result.status(),result.detail());
                }));
                return true;
            }
            if(action.equals("grant")){
                if(args.length!=3){send(player,"command.usage");return true;}
                UUID owner=plugin.management().resolvePlayer(args[1]);
                plugin.management().grant((Player)player,owner,args[2]).whenComplete((name,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                    if(error!=null)send(player,"purchase.unavailable",rootMessage(error));else send(player,"grant.done",args[1],name);
                }));
                return true;
            }
            if(action.equals("refund")){
                if(args.length<2||args.length>3){send(player,"command.usage");return true;}
                long amount=Long.parseLong(args[1]);
                var claim=ClaimTargets.resolve(plugin.management().claimsAround((Player)player),args.length==3?args[2]:null);
                plugin.management().setRefund((Player)player,claim,amount).whenComplete((revision,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                    if(error!=null)send(player,"purchase.unavailable",rootMessage(error));else send(player,"refund.done",claim.name(),dev.toka.land.lease.LeaseInput.money(amount));
                }));
                return true;
            }
            if(args.length>2){send(player,"command.usage");return true;}
            var target=ClaimTargets.resolve(plugin.management().claimsAround((Player)player),args.length==2?args[1]:null);
            plugin.management().check((Player)player,target);
            return tools.reset((Player)player,target);
        }catch(ClaimTargets.Ambiguous ambiguous){
            send(player,"management.ambiguous");
            return true;
        }catch(RuntimeException failure){send(player,"purchase.unavailable",failure.getMessage());return true;}
    }
    /** The claim each administrator (console: the zero id) deleted last, for a restore without an id. */
    private final java.util.Map<UUID,UUID> lastDeleted=new java.util.HashMap<>();
    private void deletedBy(CommandSender sender,UUID claim){
        if(!sender.hasPermission("tokaland.admin"))return;
        lastDeleted.put(sender instanceof Player player?player.getUniqueId():new UUID(0,0),claim);
        send(sender,"restore.hint");
    }
    /**
     * Whether to go ahead. A confirm that names the claim is enough (the window has already asked); one without a name
     * must be for the claim that was just shown. Otherwise the question is remembered for the next confirm.
     */
    private boolean confirmed(Player player,String action,LandClaim claim,boolean confirm,boolean named){
        String question=action+" "+claim.id(),before=asked.remove(player.getUniqueId());
        if(confirm&&(named||question.equals(before)))return true;
        asked.put(player.getUniqueId(),question);
        return false;
    }
    private static String[] withoutConfirm(String[] args){
        return args.length>1&&args[args.length-1].equalsIgnoreCase("confirm")?java.util.Arrays.copyOf(args,args.length-1):args;
    }
    /** The one claim underfoot that passes the filter. */
    private LandClaim underfoot(Player player,java.util.function.Predicate<LandClaim> filter){
        return ClaimTargets.resolve(plugin.management().claimsAround(player).stream().filter(filter).toList(),null);
    }
    /** "lease|auction info|cancel|release" without a claim means the sub-claim underfoot. */
    private boolean lettings(CommandSender sender,String action,String[] given){
        boolean lease=!action.equals("auction");
        String word=given.length>1?given[1].toLowerCase(Locale.ROOT):"";
        boolean release=lease&&(word.equals("release")||word.equals("leave"));
        String[] args=release?withoutConfirm(given):given;
        boolean confirm=args.length!=given.length;
        if(!action.equals("sub")&&sender instanceof Player player&&sender.hasPermission("tokaland.use")
                &&(release||word.equals("info")||word.equals("cancel"))&&(args.length==2||release&&args.length==3)){
            try{
                boolean named=args.length==3;
                LandClaim claim=named?null:underfoot(player,c->c.parentClaimId()!=null);
                if(release){
                    String typed=named?args[2]:null;
                    LandClaim target=named?plugin.allClaims().stream().filter(c->c.name().equalsIgnoreCase(typed)||c.id().toString().equalsIgnoreCase(typed)).findFirst().orElse(null):claim;
                    // A name that matches nothing goes through, for the usual answer.
                    if(target!=null&&!confirmed(player,"release",target,confirm,named)){send(sender,"lease.releaseConfirm",target.name(),named?target.name()+" ":"");return true;}
                    args=new String[]{args[0],args[1],target==null?args[2]:target.id().toString()};
                }else args=new String[]{args[0],args[1],claim.id().toString()};
            }catch(ClaimTargets.Ambiguous ambiguous){
                send(sender,"management.ambiguous");for(var match:ambiguous.matches())send(sender,"management.target",match.name(),match.id());return true;
            }catch(IllegalArgumentException none){send(sender,"lease.notHere");return true;}
        }
        return lease?plugin.leases().command(sender,args):plugin.auctions().command(sender,args);
    }
    /** Backs the claim up to a file, then deletes it for an owner who is not there. */
    private boolean remove(CommandSender sender,UUID id,boolean refund){
        var found=plugin.getClaim(id);
        if(found.isEmpty()||found.get().kind()!=ClaimKind.PLAYER){send(sender,"command.notFound",id);return true;}
        var claim=found.get();
        if(plugin.leases().leaseOf(id)!=null){send(sender,"purchase.unavailable","LEASED");return true;}
        if(plugin.allClaims().stream().anyMatch(c->id.equals(c.parentClaimId()))){send(sender,"purchase.unavailable","CHILD_CLAIMS_EXIST");return true;}
        try{
            var folder=plugin.getDataFolder().toPath().resolve("removed");
            java.nio.file.Files.createDirectories(folder);
            var backup=folder.resolve(id+"-"+System.currentTimeMillis()+".json");
            java.nio.file.Files.writeString(backup,Main.exportClaimsJson(List.of(id.toString())));
            var removal=plugin.trading().remove(claim,refund);
            removal.sale().whenComplete((result,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                if(error!=null)send(sender,"purchase.unavailable",rootMessage(error));
                else if(!result.status().equals("COMPLETED"))send(sender,"remove.failed",result.status(),result.detail());
                else{send(sender,removal.kept()?"remove.kept":"remove.done",claim.name(),dev.toka.land.lease.LeaseInput.money(removal.amount()),backup.getFileName());deletedBy(sender,id);}
            }));
        }catch(java.io.IOException failure){send(sender,"purchase.unavailable",failure.getClass().getSimpleName());}
        return true;
    }
    private static String rootMessage(Throwable error){
        Throwable root=error;while(root instanceof java.util.concurrent.CompletionException&&root.getCause()!=null)root=root.getCause();
        return root.getMessage()==null?root.getClass().getSimpleName():root.getMessage();
    }
    private void done(Player player,Throwable error,String key,Object...args){
        plugin.getServer().getScheduler().scheduleTask(plugin,()->{
            if(error==null)send(player,key,args);
            else{Throwable root=error;while(root instanceof java.util.concurrent.CompletionException&&root.getCause()!=null)root=root.getCause();
                send(player,"purchase.unavailable",root.getMessage()==null?root.getClass().getSimpleName():root.getMessage());}
        });
    }
    /** Whether the query names a claim the player owns (or rents); only then "leave" is answered with the owner message. */
    private boolean owns(UUID player,String query){
        try{ClaimTargets.resolve(plugin.index().ownedBy(player),query);return true;}catch(IllegalArgumentException none){return false;}
    }
    /** /land leave [claim] [confirm] */
    private boolean leave(CommandSender sender,String[] given){
        if(!(sender instanceof Player player)||!sender.hasPermission("tokaland.use")){send(sender,"command.denied");return true;}
        String[] args=withoutConfirm(given);
        if(args.length>2){send(sender,"command.usage");return true;}
        boolean named=args.length==2;
        UUID me=player.getUniqueId();
        try{
            if(named&&owns(me,args[1])){send(sender,"leave.owner");return true;}
            var mine=plugin.index().memberOf(me);
            var memberIds=mine.stream().map(LandClaim::id).collect(java.util.stream.Collectors.toSet());
            LandClaim claim=named?ClaimTargets.resolve(mine,args[1]):underfoot(player,c->memberIds.contains(c.id()));
            if(!confirmed(player,"leave",claim,args.length!=given.length,named)){send(sender,"leave.confirm",claim.name(),named?args[1]+" ":"");return true;}
            plugin.management().leave(player,claim).whenComplete((revision,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                if(error!=null){leaveFailed(sender,rootMessage(error));return;}
                send(sender,"leave.done",claim.name());
                player.sendCommandData();
                ClaimAccess.effectiveOwner(plugin.index(),claim.id()).flatMap(id->plugin.getServer().getPlayer(id))
                        .ifPresent(owner->owner.sendMessage(plugin.texts().text(owner,"leave.ownerTold",player.getName(),claim.name())));
            }));
        }catch(ClaimTargets.Ambiguous ambiguous){
            send(sender,"management.ambiguous");for(var match:ambiguous.matches())send(sender,"management.target",match.name(),match.id());
        }catch(RuntimeException failure){leaveFailed(sender,String.valueOf(failure.getMessage()));}
        return true;
    }
    private void leaveFailed(CommandSender sender,String code){
        switch(code){
            case "LEAVE_OWNER" -> send(sender,"leave.owner");
            case "LEAVE_VIA_PARENT" -> send(sender,"leave.viaParent");
            case "NOT_MEMBER","CLAIM_NOT_FOUND" -> send(sender,"leave.notMember");
            default -> send(sender,"purchase.unavailable",code);
        }
    }
    /** /land tpaccess &lt;claim&gt; owner|member|all: the claim's owner (or an administrator) chooses who may use its teleport point. */
    private boolean tpAccess(CommandSender sender,String[] args){
        if(!(sender instanceof Player player)||!sender.hasPermission("tokaland.use")){send(sender,"command.denied");return true;}
        var access=args.length==2||args.length==3?TeleportAccess.parse(args[args.length-1]):Optional.<TeleportAccess>empty();
        if(access.isEmpty()){send(sender,"command.usage");return true;}
        try{
            // The claims under the player's feet, like the other editing commands, and the ones they own, so the window can name any of them.
            Map<UUID,LandClaim> candidates=new LinkedHashMap<>();
            plugin.management().claimsAround(player).forEach(claim->candidates.put(claim.id(),claim));
            plugin.index().ownedBy(player.getUniqueId()).stream().filter(claim->claim.kind()==ClaimKind.PLAYER).forEach(claim->candidates.putIfAbsent(claim.id(),claim));
            LandClaim before=args.length==3?ClaimTargets.resolve(candidates.values(),args[1]):underfoot(player,c->true);
            plugin.management().check(player,before);
            plugin.management().edit(player,before,ClaimEdits.teleportAccess(before,access.get())).whenComplete((revision,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                if(error==null)send(sender,"tpaccess.done",before.name(),plugin.texts().text(sender,"window.tpaccess."+access.get().name()));
                else send(sender,"purchase.unavailable",rootMessage(error));
            }));
        }catch(ClaimTargets.Ambiguous ambiguous){
            send(sender,"management.ambiguous");for(var match:ambiguous.matches())send(sender,"management.target",match.name(),match.id());
        }catch(RuntimeException failure){send(sender,"purchase.unavailable",failure.getMessage());}
        return true;
    }
    /** /land fly [on|off] [claim]: the flight switch of the named claim, else of the claims at the player's feet; their own, an administrator's any. */
    private boolean fly(CommandSender sender,String[] args){
        if(!(sender instanceof Player player)||!sender.hasPermission("tokaland.use")){send(sender,"command.denied");return true;}
        boolean admin=flyAdmin(player);
        if(!admin&&!mayToggleFlight(player)){send(sender,"command.denied");return true;}
        String value=args.length>1?args[1].toLowerCase(Locale.ROOT):"";
        if(args.length>3||args.length>1&&!value.equals("on")&&!value.equals("off")){send(sender,"command.usage");return true;}
        String world=player.getLevel().getFolderName();
        int x=player.getFloorX(),y=player.getFloorY(),z=player.getFloorZ();
        Collection<LandClaim> here;
        if(args.length<3)here=plugin.findAllAt(world,x,y,z);
        else try{
            Map<UUID,LandClaim> candidates=new LinkedHashMap<>();
            plugin.findAllAt(world,x,y,z).forEach(claim->candidates.put(claim.id(),claim));
            plugin.index().ownedBy(player.getUniqueId()).forEach(claim->candidates.putIfAbsent(claim.id(),claim));
            here=List.of(ClaimTargets.resolve(candidates.values(),args[2]));
        }catch(ClaimTargets.Ambiguous ambiguous){
            send(sender,"management.ambiguous");for(var match:ambiguous.matches())send(sender,"management.target",match.name(),match.id());return true;
        }catch(IllegalArgumentException none){send(sender,"fly.notOwner");return true;}
        var own=here.stream().filter(claim->admin||ClaimAccess.effectiveOwner(plugin.index(),claim.id()).filter(player.getUniqueId()::equals).isPresent()).toList();
        if(own.isEmpty()){send(sender,"fly.notOwner");return true;}
        boolean on=args.length>1?value.equals("on"):!ClaimFlight.allows(here);
        boolean named=args.length==3;
        if(on&&own.stream().anyMatch(claim->named?lockedByProtect(claim):lockedByProtect(world,x,y,z,claim.id()))){send(sender,"fly.locked");return true;}
        try{
            var saved=own.stream().map(claim->Main.setClaimFly(claim.id().toString(),on)).toArray(java.util.concurrent.CompletableFuture[]::new);
            java.util.concurrent.CompletableFuture.allOf(saved).whenComplete((done,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                if(error!=null){send(sender,"purchase.unavailable",rootMessage(error));return;}
                send(sender,on?"fly.on":"fly.off");
                if(on&&!FlightListener.permitted(player))send(sender,"fly.noPermission");
            }));
        }catch(RuntimeException failure){send(sender,"purchase.unavailable",failure.getMessage());}
        return true;
    }
    public static boolean flyAdmin(Player player){
        return player.hasPermission("tokaland.admin")||player.hasPermission("toka.identity.admin");
    }
    public static boolean mayToggleFlight(Player player){
        return player.hasPermission("tokaland.fly.claim");
    }
    /** A claim named from elsewhere is checked at the middle of each of its parts. */
    private boolean lockedByProtect(LandClaim claim){
        return claim.selections().stream().anyMatch(part->lockedByProtect(part.world(),(part.minX()+part.maxX())/2,
                (part.minY()+part.maxY())/2,(part.minZ()+part.maxZ())/2,claim.id()));
    }
    /** tokaProtect's world and region settings can keep an owner from switching flight on. */
    private boolean lockedByProtect(String world,int x,int y,int z,UUID claim){
        var protect=plugin.getServer().getPluginManager().getPlugin("tokaProtect");
        if(protect==null||!protect.isEnabled())return false;
        try{
            return (Boolean)Class.forName("dev.toka.protect.Main",true,protect.getClass().getClassLoader())
                    .getMethod("claimFlightLocked",String.class,int.class,int.class,int.class,String.class).invoke(null,world,x,y,z,claim.toString());
        }catch(ReflectiveOperationException|LinkageError older){return false;}
    }
    /** Tells an added member in chat, if online; nothing is stored for a player who is away. */
    private void tellAdded(Player adder,LandClaim claim,UUID who,MemberLevel level){
        plugin.getServer().getPlayer(who).ifPresent(target->{
            target.sendMessage(plugin.texts().text(target,"management.added",claim.displayName(plugin.texts().language(target)),adder.getName(),plugin.texts().text(target,"window.level."+level.name()),claim.name()));
            target.sendCommandData();
        });
    }
    private void send(CommandSender sender,String key,Object...args){sender.sendMessage(plugin.texts().text(sender,key,args));}
    private static UUID claimId(String text){
        try{return text==null?null:UUID.fromString(text);}catch(IllegalArgumentException notAnId){return null;}
    }
    private boolean deleteFromConsole(CommandSender sender,String[] args){
        UUID id=args.length>=2?claimId(args[1]):null;
        boolean noRefund=args.length==3&&args[2].equalsIgnoreCase("norefund");
        if(id==null||args.length>(noRefund?3:2)){send(sender,"command.usage");return true;}
        return remove(sender,id,!noRefund);
    }
    private boolean manage(CommandSender sender,String action,String[] given){
        if(action.equals("del")&&!(sender instanceof Player))return deleteFromConsole(sender,given);
        if(!(sender instanceof Player player)||!sender.hasPermission("tokaland.use")){send(sender,"command.denied");return true;}
        // "norefund" accepts deleting without a refund when the treasury cannot cover it.
        boolean noRefund=action.equals("del")&&Arrays.stream(given).skip(1).anyMatch(a->a.equalsIgnoreCase("norefund"));
        boolean confirm=action.equals("del")&&Arrays.stream(given).skip(1).anyMatch(a->a.equalsIgnoreCase("confirm"));
        final String[] args=action.equals("del")?Arrays.stream(given).filter(a->!a.equalsIgnoreCase("norefund")&&!a.equalsIgnoreCase("confirm")).toArray(String[]::new):given;
        try{
            String target=null;
            if(action.equals("tpl")||action.equals("del")){if(args.length>2){send(sender,"command.usage");return true;}if(args.length==2)target=args[1];}
            else if(action.equals("group")||action.equals("grp")){
                boolean list=args.length>=2&&args[1].equalsIgnoreCase("list");int required=list?2:3;
                if(args.length<required||args.length>required+1){send(sender,"command.usage");return true;}
                if(args.length==required+1)target=args[required];
            }else{if(args.length<2||args.length>3){send(sender,"command.usage");return true;}if(args.length==3)target=args[2];}
            UUID typed=action.equals("del")?claimId(target):null;
            LandClaim before=typed!=null&&plugin.getClaim(typed).isPresent()?plugin.getClaim(typed).get():ClaimTargets.resolve(plugin.management().claimsAround(player),target);plugin.management().check(player,before);
            if(action.equals("del")){
                // Somebody else's claim: backed up, and the refund goes to its owner; only a non-administrator is asked first.
                if(!ClaimAccess.effectiveOwner(plugin.index(),before.id()).filter(player.getUniqueId()::equals).isPresent()){
                    if(!sender.hasPermission("tokaland.admin")&&!confirmed(player,"del",before,confirm,false)){
                        send(sender,"remove.confirm",before.name(),before.id(),(target==null?"":target+" ")+(noRefund?"norefund ":""));return true;
                    }
                    return remove(sender,before.id(),!noRefund);
                }
                plugin.trading().sell(player,before,noRefund).whenComplete((result,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                    if(error!=null)send(sender,"purchase.unavailable",error.getClass().getSimpleName());
                    else{send(sender,"management.saleResult",result.status(),result.operation(),result.detail());if(result.status().equals("COMPLETED"))deletedBy(sender,before.id());}
                }));send(sender,"management.saleStarted");return true;
            }
            LandClaim after;
            UUID notify=null;MemberLevel notifyLevel=null;
            switch(action){
                case "rename" -> after=ClaimEdits.rename(before,args[1]);
                case "give" -> {UUID person=plugin.management().resolvePlayer(args[1]);after=ClaimEdits.owner(before,person,plugin.management().playerName(person));}
                case "type" -> after=ClaimEdits.type(before,args[1].toLowerCase(Locale.ROOT));
                case "tpl" -> {var at=player.getLocation();after=ClaimEdits.teleport(before,new dev.toka.land.model.ClaimDetails.TeleportPoint(at.getLevel().getFolderName(),at.x,at.y,at.z,(float)at.yaw,(float)at.pitch));}
                case "group","grp" -> {
                    String mode=args[1].toLowerCase(Locale.ROOT);
                    if(mode.equals("list")){
                        send(sender,"management.groupHeader",before.id(),before.name());
                        before.accessGrants().stream().map(g->g.subject()).distinct().forEach(subject->send(sender,"management.member",subject.type(),subject.type()==AccessSubject.Type.PLAYER_UUID?plugin.management().playerName(UUID.fromString(subject.id())):subject.id(),subject.id(),
                            subject.type()==AccessSubject.Type.PLAYER_UUID&&MemberLevel.of(before,subject)!=null?plugin.texts().text(sender,"window.level."+MemberLevel.of(before,subject).name()):""));
                        return true;
                    }
                    if(!Set.of("add","visitor","del").contains(mode))throw new IllegalArgumentException("INVALID_GROUP_ACTION");
                    List<AccessSubject> legacy=before.accessGrants().stream().map(g->g.subject()).filter(s->s.type()==AccessSubject.Type.LEGACY_NAME&&s.id().equalsIgnoreCase(args[2])).distinct().toList();
                    UUID resolved=null;
                    try{resolved=plugin.management().resolvePlayer(args[2]);}catch(IllegalArgumentException unresolved){if(mode.equals("add")||legacy.isEmpty())throw unresolved;}
                    after=before;
                    MemberLevel level=mode.equals("add")?MemberLevel.MEMBER:mode.equals("visitor")?MemberLevel.VISITOR:null;
                    if(resolved!=null)after=ClaimEdits.member(after,AccessSubject.player(resolved),level);
                    if(resolved!=null&&level!=null&&!resolved.equals(player.getUniqueId())&&MemberLevel.of(before,AccessSubject.player(resolved))!=level){notify=resolved;notifyLevel=level;}
                    if(mode.equals("del"))for(var subject:legacy)after=ClaimEdits.member(after,subject,false);
                }
                default -> throw new IllegalArgumentException("UNKNOWN_ACTION");
            }
            final UUID told=notify;final MemberLevel toldLevel=notifyLevel;
            plugin.management().edit(player,before,after).whenComplete((revision,error)->plugin.getServer().getScheduler().scheduleTask(plugin,()->{
                if(error==null){send(sender,"management.saved",before.id());if(told!=null)tellAdded(player,before,told,toldLevel);}
                else {Throwable cause=error;while(cause.getCause()!=null)cause=cause.getCause();send(sender,"purchase.unavailable",cause.getMessage());}
            }));
        }catch(ClaimTargets.Ambiguous ambiguous){
            send(sender,"management.ambiguous");for(var match:ambiguous.matches())send(sender,"management.target",match.name(),match.id());
        }catch(RuntimeException failure){send(sender,"TREASURY_INSUFFICIENT".equals(failure.getMessage())?"management.treasuryShort":"purchase.unavailable",failure.getMessage());}
        return true;
    }
}
