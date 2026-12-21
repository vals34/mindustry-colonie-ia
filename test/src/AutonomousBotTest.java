import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.util.Time;
import colony.ColonyAutopilot;
import colony.ColonyBridgeMod;
import colony.ColonyControl;
import colony.ColonyMason;
import colony.ColonyQueen;
import mindustry.Vars;
import mindustry.core.Platform;
import mindustry.net.Net;
import java.io.File;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.type.ItemStack;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.storage.CoreBlock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Banc de test headless 100 % autonome (ZERO clic / ZERO appel engage* / ZERO intervention).
 * Scénario "survival" : économie + défense + survie à 3 vagues ennemies + production d'unités.
 * Scénario "attack"   : économie + usines + raid automatique + destruction du cœur ennemi (victoire).
 */
public final class AutonomousBotTest implements ApplicationListener{
    private final Path resultPath;
    private final String scenario;
    private int frames;
    private boolean booted;
    private boolean finished;
    private int wavesSpawned;
    private int enemiesSpawned;
    private int enemiesKilled;
    private int initialCu, initialPb;
    private int maxUnitsAlive;
    private boolean raided;
    private boolean enemyCoreDestroyed;
    private int victoryFrame = -1;
    private String failure = "";

    private AutonomousBotTest(Path resultPath, String scenario){
        this.resultPath = resultPath;
        this.scenario = scenario;
    }

    public static void main(String[] args){
        Path out = Path.of(args.length > 0 ? args[0] : "test/results/autonomous-test.json");
        String sc = args.length > 1 ? args[1] : "survival";
        Vars.platform = new Platform(){};
        Vars.net = new Net(Vars.platform.getNet());
        new HeadlessApplication(new AutonomousBotTest(out, sc), t -> {
            t.printStackTrace();
            System.exit(1);
        });
    }

    @Override
    public void init(){
        try{
            String data = "/tmp/colony-autonomous-" + scenario;
            new File(data).mkdirs();
            Core.settings.setDataDirectory(Core.files.absolute(data));
            Vars.loadLocales = false;
            Vars.headless = true;
            Vars.loadSettings();
            Vars.init();
            mindustry.core.UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            Vars.content.createBaseContent();
            try{ Vars.mods.loadScripts(); }catch(Throwable ignored){}
            Vars.content.createModContent();
            Vars.content.init();
            try{ Vars.mods.loadModPatches(); }catch(Throwable ignored){}
            try{ Vars.bases.load(); }catch(Throwable ignored){}
            Core.app.addListener(Vars.logic = new mindustry.core.Logic());
            Core.app.addListener(Vars.netServer = new mindustry.core.NetServer());

            // Init mod — ZERO appel à engageAutonomous/engageFull/toggleAlpha !
            new ColonyBridgeMod().init();
            setupWorld();

            Time.setDeltaProvider(() -> 4f);
            booted = true;
        }catch(Throwable t){
            t.printStackTrace();
            failure = "init: " + t;
            finish(false);
        }
    }

    private void setupWorld(){
        Vars.logic.reset();
        Rules rules = new Rules();
        Gamemode.survival.apply(rules);
        rules.infiniteResources = false;
        rules.waves = false;
        rules.waveTimer = false;
        rules.canGameOver = false;
        rules.attackMode = "attack".equals(scenario);
        rules.unitCap = 48;
        rules.buildSpeedMultiplier = 2.0f;
        rules.defaultTeam = Team.sharded;
        rules.loadout.clear();
        rules.loadout.add(new ItemStack(Items.copper, "attack".equals(scenario) ? 350 : 250));
        rules.loadout.add(new ItemStack(Items.lead, "attack".equals(scenario) ? 250 : 150));
        Vars.state.rules = rules;

        Vars.world.loadGenerator("attack".equals(scenario) ? 104 : 72, 72, this::paint);
        Vars.state.rules = rules;
        Vars.logic.play();

        if("survival".equals(scenario)){
            Tile spawn = Vars.world.tile(36, 8);
            if(spawn != null) spawn.setOverlay(Blocks.spawn);
        }else{
            Tile ec = Vars.world.tile(80, 36);
            if(ec != null) ec.setBlock(Blocks.coreShard, Team.crux, 0);
            Tile w1 = Vars.world.tile(76, 35);
            Tile w2 = Vars.world.tile(76, 36);
            Tile w3 = Vars.world.tile(76, 37);
            if(w1 != null) w1.setBlock(Blocks.copperWall, Team.crux, 0);
            if(w2 != null) w2.setBlock(Blocks.copperWall, Team.crux, 0);
            if(w3 != null) w3.setBlock(Blocks.copperWall, Team.crux, 0);
            Tile dt = Vars.world.tile(77, 36);
            if(dt != null){
                dt.setBlock(Blocks.duo, Team.crux, 2);
                if(dt.build instanceof ItemTurret.ItemTurretBuild){
                    ((ItemTurret.ItemTurretBuild)dt.build).handleStack(Items.copper, 15, null);
                }
            }
        }

        CoreBlock.CoreBuild core = Team.sharded.core();
        if(core != null){
            initialCu = core.items.get(Items.copper);
            initialPb = core.items.get(Items.lead);
            if(Vars.player == null) Vars.player = Player.create();
            final mindustry.logic.GlobalVars base = Vars.logicVars;
            Vars.logicVars = new mindustry.logic.GlobalVars(){
                @Override
                public void update(){
                    Player p = Vars.player;
                    Vars.player = null;
                    try{ base.update(); }finally{ Vars.player = p; }
                }
            };
            Vars.player.team(Team.sharded);
            Vars.player.name = "val";
            Vars.player.add();
            core.requestSpawn(Vars.player);
        }
        System.out.println("[REQS] airFactory=" + java.util.Arrays.toString(Blocks.airFactory.requirements) + " groundFactory=" + java.util.Arrays.toString(Blocks.groundFactory.requirements));
        System.out.println("[TEST " + scenario + "] core=" + (core == null ? "null" : core.tileX() + "," + core.tileY())
            + " cu=" + initialCu + " pb=" + initialPb + " enemyCores=" + Team.crux.cores().size);
    }

    private void paint(Tiles tiles){
        tiles.fill();
        int cx = "attack".equals(scenario) ? 20 : 36;
        int cy = 36;
        for(int y = 0; y < tiles.height; y++){
            for(int x = 0; x < tiles.width; x++){
                Tile t = tiles.get(x, y);
                boolean sand = x >= cx + 10 && x <= cx + 20 && y >= cy + 8 && y <= cy + 18;
                t.setFloor(sand ? (Floor)Blocks.sand : (Floor)Blocks.stone);
                if(sand){
                    t.setOverlay(Blocks.air);
                }else if(x >= cx - 14 && x <= cx - 6 && y >= cy - 6 && y <= cy + 6){
                    t.setOverlay(Blocks.oreCopper);
                }else if(x >= cx - 8 && x <= cx + 4 && y >= cy + 8 && y <= cy + 18){
                    t.setOverlay(Blocks.oreLead);
                }else if(x >= cx + 8 && x <= cx + 18 && y >= cy - 14 && y <= cy - 4){
                    t.setOverlay(Blocks.oreCoal);
                }else{
                    t.setOverlay(Blocks.air);
                }
            }
        }
        tiles.get(cx, cy).setBlock(Blocks.coreShard, Team.sharded, 0);
    }

    @Override
    public void update(){
        if(finished || !booted) return;
        frames++;

        CoreBlock.CoreBuild core = Team.sharded.core();
        if(core == null || core.dead()){
            failure = "notre cœur a été détruit au frame " + frames;
            finish(false);
            return;
        }

        if(ColonyControl.queen.stance == ColonyQueen.STANCE_RAID){
            raided = true;
        }

        int aliveCombat = countCombatUnits();
        if(aliveCombat > maxUnitsAlive) maxUnitsAlive = aliveCombat;

        if("survival".equals(scenario)){
            if(frames == 1200){
                Vars.state.wave = 1;
                spawnWave(2, 0);
            }else if(frames == 2600){
                Vars.state.wave = 2;
                spawnWave(3, 1);
            }else if(frames == 4200){
                Vars.state.wave = 3;
                spawnWave(4, 2);
            }
            int aliveEnemies = countEnemyUnits();
            enemiesKilled = Math.max(enemiesKilled, enemiesSpawned - aliveEnemies);
        }else if("attack".equals(scenario)){
            if(Team.crux.cores().isEmpty()){
                enemyCoreDestroyed = true;
                victoryFrame = frames;
                logProgress();
                finish(true);
                return;
            }
        }

        if(frames % 400 == 0){
            logProgress();
        }

        int maxFrames = "attack".equals(scenario) ? 10000 : 7500;
        if("survival".equals(scenario) && frames >= 5200 && countEnemyUnits() == 0 && survivalOk()){
            logProgress();
            finish(true);
            return;
        }
        if(frames >= maxFrames){
            logProgress();
            boolean ok = "survival".equals(scenario) ? survivalOk() : enemyCoreDestroyed;
            if(!ok && failure.isEmpty()){
                failure = "objectif non atteint après " + frames + " frames";
            }
            finish(ok);
        }
    }

    private void spawnWave(int daggers, int flares){
        wavesSpawned++;
        float sx = 36 * 8f, sy = 8 * 8f;
        for(int i = 0; i < daggers; i++){
            Unit u = UnitTypes.dagger.spawn(Team.crux, sx + (i - 1) * 16f, sy);
            if(u != null) enemiesSpawned++;
        }
        for(int i = 0; i < flares; i++){
            Unit u = UnitTypes.flare.spawn(Team.crux, sx + i * 20f, sy + 16f);
            if(u != null) enemiesSpawned++;
        }
        System.out.println("[WAVE " + wavesSpawned + " @f=" + frames + "] spawned daggers=" + daggers + " flares=" + flares);
    }

    private boolean survivalOk(){
        CoreBlock.CoreBuild core = Team.sharded.core();
        if(core == null || core.dead()) return false;
        return ColonyAutopilot.isAutonomous()
            && ColonyAutopilot.everDriven()
            && ColonyMason.plansQueued() > 15
            && ColonyMason.countDrillsFor(Items.copper) >= 2
            && ColonyMason.countDrillsFor(Items.lead) >= 1
            && ColonyMason.count(Blocks.duo) >= 2
            && ColonyMason.count(Blocks.copperWall) >= 2
            && wavesSpawned >= 3
            && countEnemyUnits() == 0
            && enemiesKilled >= enemiesSpawned
            && ColonyAutopilot.unitsCreated() >= 1;
    }

    private int countCombatUnits(){
        int n = 0;
        if(Groups.unit == null) return 0;
        for(Unit u : Groups.unit){
            if(u != null && !u.dead && u.team == Team.sharded && u.type != null
                && !ColonyControl.isCoreUnit(u.type) && u.type != UnitTypes.mono) n++;
        }
        return n;
    }

    private int countEnemyUnits(){
        int n = 0;
        if(Groups.unit == null) return 0;
        for(Unit u : Groups.unit){
            if(u != null && !u.dead && u.team == Team.crux) n++;
        }
        return n;
    }

    private void logProgress(){
        CoreBlock.CoreBuild core = Team.sharded.core();
        int cu = core == null ? 0 : core.items.get(Items.copper);
        int pb = core == null ? 0 : core.items.get(Items.lead);
        int gr = core == null ? 0 : core.items.get(Items.graphite);
        int si = core == null ? 0 : core.items.get(Items.silicon);
        mindustry.gen.Building sm = ColonyMason.first(Blocks.siliconSmelter);
        String smInfo = sm == null ? "none" : ("co=" + sm.items.get(Items.coal) + ",sa=" + sm.items.get(Items.sand) + ",si=" + sm.items.get(Items.silicon) + ",pw=" + (sm.power == null ? -1f : sm.power.status));
        System.out.println("  smelter=" + smInfo);
        System.out.println(String.format(Locale.US,
            "[f=%d] mode=%s phase=%s stance=%s cu=%d(%.0f/m) pb=%d(%.0f/m) gr=%d si=%d drills=%d+%d duo=%d wall=%d scat=%d arc=%d gen=%d fact=%d+%d units=%d(alive=%d) enemies=%d/%d ec=%d",
            frames,
            ColonyAutopilot.mode(),
            ColonyAutopilot.phase(),
            ColonyControl.queen.stanceName(),
            cu, ColonyAutopilot.perMinute(Items.copper),
            pb, ColonyAutopilot.perMinute(Items.lead),
            gr, si,
            ColonyMason.countDrillsFor(Items.copper), ColonyMason.countDrillsFor(Items.lead),
            ColonyMason.count(Blocks.duo), ColonyMason.count(Blocks.copperWall),
            ColonyMason.count(Blocks.scatter), ColonyMason.count(Blocks.arc),
            ColonyMason.count(Blocks.combustionGenerator),
            ColonyMason.count(Blocks.airFactory), ColonyMason.count(Blocks.groundFactory),
            ColonyAutopilot.unitsCreated(), countCombatUnits(),
            enemiesKilled, enemiesSpawned,
            Team.crux.cores().size
        ));
    }

    private void finish(boolean ok){
        if(finished) return;
        finished = true;
        try{
            CoreBlock.CoreBuild core = Team.sharded.core();
            StringBuilder sb = new StringBuilder();
            sb.append('{');
            sb.append("\"ok\":").append(ok);
            sb.append(",\"scenario\":\"").append(scenario).append('"');
            sb.append(",\"frames\":").append(frames);
            sb.append(",\"mode\":\"").append(ColonyAutopilot.mode()).append('"');
            sb.append(",\"phase\":\"").append(ColonyAutopilot.phase()).append('"');
            sb.append(",\"alphaEverDriven\":").append(ColonyAutopilot.everDriven());
            sb.append(",\"alphaDriving\":").append(ColonyAutopilot.alphaDriving());
            sb.append(",\"plansQueued\":").append(ColonyMason.plansQueued());
            sb.append(",\"directPlaced\":").append(ColonyMason.directPlaced());
            sb.append(",\"coreAlive\":").append(core != null && !core.dead());
            sb.append(",\"coreHp\":").append(core == null ? 0 : Math.round(core.health));
            sb.append(",\"cuDrills\":").append(ColonyMason.countDrillsFor(Items.copper));
            sb.append(",\"pbDrills\":").append(ColonyMason.countDrillsFor(Items.lead));
            sb.append(",\"duos\":").append(ColonyMason.count(Blocks.duo));
            sb.append(",\"walls\":").append(ColonyMason.count(Blocks.copperWall));
            sb.append(",\"scatters\":").append(ColonyMason.count(Blocks.scatter));
            sb.append(",\"arcs\":").append(ColonyMason.count(Blocks.arc));
            sb.append(",\"generators\":").append(ColonyMason.count(Blocks.combustionGenerator));
            sb.append(",\"smelters\":").append(ColonyMason.count(Blocks.siliconSmelter));
            sb.append(",\"presses\":").append(ColonyMason.count(Blocks.graphitePress));
            sb.append(",\"airFactories\":").append(ColonyMason.count(Blocks.airFactory));
            sb.append(",\"groundFactories\":").append(ColonyMason.count(Blocks.groundFactory));
            sb.append(",\"unitsCreated\":").append(ColonyAutopilot.unitsCreated());
            sb.append(",\"maxCombatUnits\":").append(maxUnitsAlive);
            sb.append(",\"wavesSpawned\":").append(wavesSpawned);
            sb.append(",\"enemiesSpawned\":").append(enemiesSpawned);
            sb.append(",\"enemiesKilled\":").append(enemiesKilled);
            sb.append(",\"raided\":").append(raided);
            sb.append(",\"enemyCoreDestroyed\":").append(enemyCoreDestroyed);
            sb.append(",\"victoryFrame\":").append(victoryFrame);
            sb.append(",\"failure\":\"").append(failure.replace("\"", "'")).append('"');
            sb.append(",\"status\":").append(ColonyAutopilot.statusJson());
            sb.append('}');
            Files.createDirectories(resultPath.getParent());
            Files.writeString(resultPath, sb.toString(), StandardCharsets.UTF_8);
        }catch(Throwable t){
            t.printStackTrace();
        }
        System.out.println("[RESULT " + scenario + "] ok=" + ok + " failure=" + failure);
        System.exit(ok ? 0 : 1);
    }
}
