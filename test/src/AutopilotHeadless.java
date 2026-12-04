import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.util.Time;
import colony.ColonyAutopilot;
import colony.ColonyBridgeMod;
import colony.ColonyControl;
import colony.ColonyMason;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.GameState.State;
import mindustry.core.Platform;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.net.Net;
import mindustry.type.ItemStack;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Carte type Ground Zero (cuivre, plomb, charbon, sable, cœur, spawn),
 * sans unité au départ. Mesure le placement, les flux et la production.
 */
public class AutopilotHeadless implements ApplicationListener{
    private final String mode;
    private final File resultFile;
    private boolean booted;
    private int frames;
    private String failure = "";
    private boolean finished;
    /** Mode « coeur » : identifiants des Alpha vus, et réapparitions du joueur. */
    private final Set<Integer> alphaIds = new HashSet<>();
    private int playerRespawns;
    private int lastPlayerUnit = -1;
    private int firstAlpha = -1;
    private int handedAt = -1;

    public static void main(String[] args){
        String mode = args.length > 0 ? args[0] : "flow";
        try{
            Vars.platform = new Platform(){};
            Vars.net = new Net(Vars.platform.getNet());
            new HeadlessApplication(new AutopilotHeadless(mode), t -> {
                t.printStackTrace();
                System.exit(1);
            });
        }catch(Throwable t){
            t.printStackTrace();
            System.exit(1);
        }
    }

    AutopilotHeadless(String mode){
        this.mode = mode;
        String path = System.getenv("COLONY_RESULT");
        if(path == null || path.isBlank()) path = "test/results/autopilot-" + mode + ".json";
        this.resultFile = new File(path);
    }

    @Override
    public void init(){
        try{
            String data = System.getenv("COLONY_DATA");
            if(data == null || data.isBlank()) data = "/tmp/colony-autopilot-" + mode;
            new File(data).mkdirs();
            Core.settings.setDataDirectory(Core.files.absolute(data));
            Vars.loadLocales = false;
            Vars.headless = true;
            Vars.loadSettings();
            Vars.init();
            mindustry.core.UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            Vars.content.createBaseContent();
            try{
                Vars.mods.loadScripts();
            }catch(Throwable t){
                System.out.println("loadScripts: " + t.getMessage());
            }
            Vars.content.createModContent();
            Vars.content.init();
            try{
                Vars.mods.loadModPatches();
            }catch(Throwable ignored){
            }
            try{
                Vars.bases.load();
            }catch(Throwable t){
                System.out.println("bases: " + t.getMessage());
            }
            Core.app.addListener(Vars.logic = new mindustry.core.Logic());
            Core.app.addListener(Vars.netServer = new mindustry.core.NetServer());
            new ColonyBridgeMod().init();
            setupWorld();
            float boost = alphaLike() ? 6f : 10f;
            Time.setDeltaProvider(() -> boost);
        }catch(Throwable t){
            t.printStackTrace();
            fail("init " + t);
        }
    }

    private void setupWorld(){
        Vars.logic.reset();
        Rules rules = new Rules();
        Gamemode.survival.apply(rules);
        rules.infiniteResources = false;
        rules.waves = true;
        rules.waveTimer = false;
        rules.canGameOver = false;
        rules.attackMode = false;
        rules.unitCap = 48;
        rules.buildSpeedMultiplier = alphaLike() ? 50f : 1f;
        rules.waveSpacing = 60f * 600f;
        rules.defaultTeam = Team.sharded;
        rules.loadout.clear();
        rules.loadout.add(new ItemStack(Items.copper, 900));
        rules.loadout.add(new ItemStack(Items.lead, 600));
        Vars.state.rules = rules;

        Vars.world.loadGenerator(64, 64, this::paint);
        Vars.state.rules = rules;
        Vars.logic.play();
        Tile spawn = Vars.world.tile(32, 5);
        if(spawn != null) spawn.setOverlay(Blocks.spawn);

        CoreBlock.CoreBuild core = Team.sharded.core();
        System.out.println("core=" + (core == null ? "null" : core.tileX() + "," + core.tileY())
            + " cu=" + (core == null ? -1 : core.items.get(Items.copper))
            + " pb=" + (core == null ? -1 : core.items.get(Items.lead))
            + " playing=" + Vars.state.isPlaying());

        if("alpha".equals(mode)){
            if(core != null){
                UnitTypes.alpha.buildRange = Math.max(UnitTypes.alpha.buildRange, 220f);
                Unit u = UnitTypes.alpha.spawn(Team.sharded, core.x + 24f, core.y);
                System.out.println("alphaSpawn=" + (u != null));
            }
            ColonyAutopilot.engageFull();
            if(!ColonyAutopilot.alphaAllowed()){
                ColonyAutopilot.toggleAlpha();
            }
        }else if("coeur".equals(mode)){
            // Comme en jeu : le joueur est dans l'Alpha sorti du noyau
            // (spawnedByCore = true), puis il arme le bouton Cœur.
            if(core != null){
                UnitTypes.alpha.buildRange = Math.max(UnitTypes.alpha.buildRange, 220f);
                if(Vars.player == null) Vars.player = Player.create();
                // Sans Control (headless), GlobalVars.update plante dès que Vars.player existe :
                // on lui masque le joueur le temps de sa mise à jour.
                final mindustry.logic.GlobalVars base = Vars.logicVars;
                Vars.logicVars = new mindustry.logic.GlobalVars(){
                    @Override
                    public void update(){
                        Player p = Vars.player;
                        Vars.player = null;
                        try{
                            base.update();
                        }finally{
                            Vars.player = p;
                        }
                    }
                };
                Vars.player.team(Team.sharded);
                Vars.player.name = "val";
                Vars.player.add();
                core.requestSpawn(Vars.player);
                Unit u = Vars.player.unit();
                boolean ok = u != null && u.isValid() && u.type == UnitTypes.alpha;
                System.out.println("playerAlpha=" + ok + " spawnedByCore=" + (ok && u.spawnedByCore));
                if(ok){
                    firstAlpha = u.id;
                    lastPlayerUnit = u.id;
                }else{
                    fail("pas d'Alpha joueur au noyau");
                    return;
                }
            }
            ColonyAutopilot.engageFull();
            if(!ColonyAutopilot.alphaAllowed()){
                ColonyAutopilot.toggleAlpha();
            }
        }else{
            ColonyAutopilot.engageFull();
        }
        booted = true;
    }

    private void paint(Tiles tiles){
        tiles.fill();
        for(int y = 0; y < tiles.height; y++){
            for(int x = 0; x < tiles.width; x++){
                Tile t = tiles.get(x, y);
                boolean sand = x >= 46 && x <= 60 && y >= 40 && y <= 54;
                t.setFloor(sand ? (Floor)Blocks.sand : (Floor)Blocks.stone);
                if(sand){
                    t.setOverlay(Blocks.air);
                }else if(x >= 10 && x <= 26 && y >= 24 && y <= 42){
                    t.setOverlay(Blocks.oreCopper);
                }else if(x >= 16 && x <= 30 && y >= 44 && y <= 58){
                    t.setOverlay(Blocks.oreLead);
                }else if(x >= 44 && x <= 60 && y >= 16 && y <= 32){
                    t.setOverlay(Blocks.oreCoal);
                }else{
                    t.setOverlay(Blocks.air);
                }
            }
        }
        tiles.get(32, 32).setBlock(Blocks.coreShard, Team.sharded, 0);
    }

    @Override
    public void update(){
        if(finished || !booted) return;
        frames++;
        if("coeur".equals(mode)){
            trackAlpha();
            if(finished) return;
        }
        int limit = alphaLike() ? 60 * 100 : 60 * 150;
        String cap = System.getenv("COLONY_MAX_FRAMES");
        if(cap != null && !cap.isBlank()){
            try{
                limit = Integer.parseInt(cap.trim());
            }catch(NumberFormatException ignored){
            }
        }
        if(frames % 120 == 0){
            logProgress();
        }
        if(frames % 30 == 0 && success()){
            finish(true);
            return;
        }
        if(frames >= limit || (Vars.state != null && Vars.state.getState() == State.menu)){
            logProgress();
            finish(false);
        }
    }

    private boolean alphaLike(){
        return "alpha".equals(mode) || "coeur".equals(mode);
    }

    /** Détecte la boucle : chaque nouvel Alpha ou chaque réapparition du joueur au noyau. */
    private void trackAlpha(){
        if(Groups.unit != null){
            for(Unit u : Groups.unit){
                if(u != null && !u.dead && u.team == Team.sharded && u.type == UnitTypes.alpha) alphaIds.add(u.id);
            }
        }
        Unit pu = Vars.player == null ? null : Vars.player.unit();
        if(pu != null && pu.isValid() && pu.id != lastPlayerUnit){
            if(lastPlayerUnit != -1) playerRespawns++;
            lastPlayerUnit = pu.id;
        }
        if(alphaIds.size() > 3 || playerRespawns > 2){
            failure = "boucle : " + alphaIds.size() + " Alpha différents, " + playerRespawns + " réapparitions au noyau";
            logProgress();
            finish(false);
        }
    }

    private boolean success(){
        if("coeur".equals(mode)){
            Unit pu = Vars.player == null ? null : Vars.player.unit();
            int drills = ColonyMason.count(Blocks.mechanicalDrill);
            if(ColonyAutopilot.alphaHandedBack() && handedAt < 0) handedAt = frames;
            // Après le retour, Alpha doit rester au joueur (ni repris, ni despawné) quelques secondes.
            if(handedAt < 0 || frames - handedAt < 300) return false;
            return ColonyAutopilot.everDriven()
                && ColonyAutopilot.alphaHandedBack()
                && !ColonyAutopilot.alphaDriving()
                && drills >= 1
                && alphaIds.size() == 1
                && playerRespawns == 0
                && pu != null && pu.isValid() && pu.id == firstAlpha
                && pu.controller() == Vars.player
                && pu.spawnedByCore;
        }
        if("alpha".equals(mode)){
            int drills = ColonyMason.count(Blocks.mechanicalDrill);
            return ColonyAutopilot.everDriven()
                && ColonyAutopilot.alphaHandedBack()
                && !ColonyAutopilot.alphaDriving()
                && drills >= 1
                && ColonyMason.plansQueued() > 0;
        }
        if(ColonyAutopilot.everDriven() || ColonyAutopilot.alphaDriving()){
            failure = "Alpha a été piloté sans le bouton";
            return false;
        }
        int copper = ColonyMason.countDrillsFor(Items.copper);
        int lead = ColonyMason.countDrillsFor(Items.lead);
        if(copper < 2 || lead < 1) return false;
        if(!flowOk(Items.copper) || !flowOk(Items.lead)) return false;
        if(ColonyMason.count(Blocks.graphitePress) < 1) return false;
        if(ColonyMason.count(Blocks.siliconSmelter) < 1) return false;
        if(ColonyMason.count(Blocks.combustionGenerator) < 1) return false;
        if(ColonyMason.count(Blocks.powerNode) < 1) return false;
        if(ColonyMason.count(Blocks.duo) < 1) return false;
        if(!duoFacesSpawn()) return false;
        if(ColonyMason.configuredFactories() < 1) return false;
        if(ColonyAutopilot.perMinute(Items.copper) < 8f) return false;
        if(ColonyAutopilot.perMinute(Items.lead) < 4f) return false;
        if(stock(Items.silicon) < 15 && ColonyAutopilot.perMinute(Items.silicon) < 1f) return false;
        if(countProduced() < 1) return false;
        return true;
    }

    private boolean flowOk(mindustry.type.Item item){
        for(ColonyMason.FlowLine line : ColonyMason.audit()){
            if(!item.name.equals(line.item)) continue;
            if(line.reachesCore && line.length > 0 && line.length <= 40 && !line.mixed) return true;
        }
        return false;
    }

    private boolean duoFacesSpawn(){
        CoreBlock.CoreBuild core = Team.sharded.core();
        if(core == null || Groups.build == null) return false;
        for(Building b : Groups.build){
            if(b == null || b.block != Blocks.duo) continue;
            int vx = b.tileX() - core.tileX();
            int vy = b.tileY() - core.tileY();
            // spawn en (32, 5) : au sud du cœur (32, 32)
            if(vy < 0 && Math.abs(vy) >= Math.abs(vx)) return true;
        }
        return false;
    }

    private int countProduced(){
        if(Groups.unit == null) return 0;
        int n = 0;
        for(Unit u : Groups.unit){
            if(u == null || u.dead || u.team != Team.sharded || u.type == null) continue;
            if(ColonyControl.isCoreUnit(u.type)) continue;
            if(u.type == UnitTypes.flare || u.type == UnitTypes.mono || u.type == UnitTypes.dagger) n++;
        }
        return n;
    }

    private int stock(mindustry.type.Item item){
        CoreBlock.CoreBuild core = Team.sharded.core();
        if(core == null || core.items == null || item == null) return 0;
        return core.items.get(item);
    }

    private void logProgress(){
        Building smelter = ColonyMason.first(Blocks.siliconSmelter);
        float power = smelter != null && smelter.power != null ? smelter.power.status : -1f;
        Building gen = ColonyMason.first(Blocks.combustionGenerator);
        Building node = ColonyMason.first(Blocks.powerNode);
        int genCoal = gen != null && gen.items != null ? gen.items.get(Items.coal) : -1;
        int links = node != null && node.power != null ? node.power.links.size : -1;
        int smeltSand = smelter != null && smelter.items != null ? smelter.items.get(Items.sand) : -1;
        int smeltCoal = smelter != null && smelter.items != null ? smelter.items.get(Items.coal) : -1;
        int smeltSi = smelter != null && smelter.items != null ? smelter.items.get(Items.silicon) : -1;
        System.out.println(String.format(Locale.US,
            "t=%d phase=%s cu=%.1f/min pb=%.1f/min coal=%d graph=%d sand=%d si=%d units=%d drills=%d/%d fac=%d power=%.2f genCoal=%d links=%d smSand=%d smCoal=%d smSi=%d alpha=%s/%s mixed=%d",
            frames, ColonyAutopilot.phase(),
            ColonyAutopilot.perMinute(Items.copper), ColonyAutopilot.perMinute(Items.lead),
            stock(Items.coal), stock(Items.graphite), stock(Items.sand), stock(Items.silicon),
            ColonyAutopilot.unitsCreated(),
            ColonyMason.countDrillsFor(Items.copper), ColonyMason.countDrillsFor(Items.lead),
            ColonyMason.configuredFactories(), power, genCoal, links, smeltSand, smeltCoal, smeltSi,
            ColonyAutopilot.alphaDriving(), ColonyAutopilot.alphaHandedBack(),
            ColonyMason.mixedBelts()));
    }

    private void finish(boolean ok){
        if(finished) return;
        finished = true;
        if(!ok && failure.isEmpty()) failure = "critères non atteints";
        String audit = "{}";
        String status = "{}";
        try{
            audit = ColonyMason.auditJson();
        }catch(Throwable t){
            audit = "{\"error\":\"" + t.getMessage() + "\"}";
        }
        try{
            status = ColonyAutopilot.statusJson();
        }catch(Throwable t){
            status = "{\"error\":\"" + t.getMessage() + "\"}";
        }
        String json = "{\"ok\":" + ok
            + ",\"mode\":\"" + mode + "\""
            + ",\"frames\":" + frames
            + ",\"failure\":" + quote(ok ? "" : failure)
            + ",\"unitsAlive\":" + countProduced()
            + ",\"alphaDistinct\":" + alphaIds.size()
            + ",\"playerRespawns\":" + playerRespawns
            + ",\"status\":" + status
            + ",\"audit\":" + audit
            + "}";
        try{
            resultFile.getParentFile().mkdirs();
            Files.writeString(resultFile.toPath(), json, StandardCharsets.UTF_8);
        }catch(Exception e){
            e.printStackTrace();
        }
        System.out.println("RESULT " + (ok ? "OK" : "FAIL") + " " + resultFile.getAbsolutePath());
        System.exit(ok ? 0 : 1);
    }

    private void fail(String msg){
        failure = msg;
        finish(false);
    }

    private static String quote(String s){
        if(s == null) return "null";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
