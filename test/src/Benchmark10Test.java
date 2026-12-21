import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.math.geom.Geometry;
import arc.struct.IntSet;
import arc.util.Time;
import colony.ColonyAutopilot;
import colony.ColonyBridgeMod;
import colony.ColonyMason;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.Platform;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.MapIO;
import mindustry.maps.Map;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.Tiles;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.distribution.OverflowGate;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.distribution.Sorter;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.StorageBlock;
import mindustry.world.blocks.units.UnitFactory;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Rigorous 11-challenge Mindustry autonomous bot benchmark harness.
 * Zero human input, strict directPlaced == 0 enforcement, uncapped headless tick speed,
 * and spatial intelligence & efficiency metrics.
 *
 * Usage: java ... Benchmark10Test <challengeId> <outputJsonPath>
 */
public final class Benchmark10Test implements ApplicationListener {

    private static final class WaveSpec {
        final int frame;
        final String[] units;
        final int[] counts;
        WaveSpec(int frame, String[] units, int[] counts) {
            this.frame = frame;
            this.units = units;
            this.counts = counts;
        }
    }

    private static final class Challenge {
        final String id;
        final String title;
        final String category;
        final String mapPath; // null => generated attack arena
        final boolean attackMode;
        final int maxFrames;
        final int minSurvivalFrame;
        final WaveSpec[] waves;
        final boolean requireScatter;
        final boolean requireWallsAndTurrets;
        final boolean requireConnectedEcon;
        final boolean requireSiliconAirRush;
        final int initialCruxCoresExpected;

        Challenge(String id, String title, String category, String mapPath, boolean attackMode,
                  int maxFrames, int minSurvivalFrame, WaveSpec[] waves,
                  boolean requireScatter, boolean requireWallsAndTurrets,
                  boolean requireConnectedEcon, boolean requireSiliconAirRush,
                  int initialCruxCoresExpected) {
            this.id = id;
            this.title = title;
            this.category = category;
            this.mapPath = mapPath;
            this.attackMode = attackMode;
            this.maxFrames = maxFrames;
            this.minSurvivalFrame = minSurvivalFrame;
            this.waves = waves;
            this.requireScatter = requireScatter;
            this.requireWallsAndTurrets = requireWallsAndTurrets;
            this.requireConnectedEcon = requireConnectedEcon;
            this.requireSiliconAirRush = requireSiliconAirRush;
            this.initialCruxCoresExpected = initialCruxCoresExpected;
        }
    }

    private static final HashMap<String, Challenge> CHALLENGES = new HashMap<>();
    private static final List<String> CHALLENGE_ORDER = new ArrayList<>();

    static {
        add(new Challenge(
            "01_ground_zero", "Ground Zero (Early Survival)", "survival-early",
            "maps/serpulo/groundZero.msav", false, 5800, 4800,
            new WaveSpec[]{
                new WaveSpec(1200, new String[]{"dagger"}, new int[]{2}),
                new WaveSpec(2300, new String[]{"dagger", "flare"}, new int[]{3, 1}),
                new WaveSpec(3400, new String[]{"dagger", "flare"}, new int[]{4, 2}),
                new WaveSpec(4400, new String[]{"dagger", "flare"}, new int[]{5, 2})
            },
            false, false, false, false, 0
        ));

        add(new Challenge(
            "02_frozen_forest", "Frozen Forest (Classic Serpulo)", "survival-classic",
            "maps/serpulo/frozenForest.msav", false, 6800, 5600,
            new WaveSpec[]{
                new WaveSpec(1200, new String[]{"dagger"}, new int[]{2}),
                new WaveSpec(2200, new String[]{"dagger", "crawler"}, new int[]{3, 2}),
                new WaveSpec(3200, new String[]{"dagger", "flare"}, new int[]{4, 2}),
                new WaveSpec(4200, new String[]{"dagger", "crawler", "flare"}, new int[]{4, 3, 2}),
                new WaveSpec(5200, new String[]{"dagger", "mace", "flare"}, new int[]{4, 1, 3})
            },
            false, false, false, false, 0
        ));

        add(new Challenge(
            "03_maze_chokepoint", "Maze (Tight Chokepoint)", "survival-chokepoint",
            "maps/default/maze.msav", false, 6800, 5600,
            new WaveSpec[]{
                new WaveSpec(1200, new String[]{"dagger"}, new int[]{3}),
                new WaveSpec(2200, new String[]{"dagger", "crawler"}, new int[]{3, 3}),
                new WaveSpec(3200, new String[]{"dagger", "flare"}, new int[]{4, 2}),
                new WaveSpec(4200, new String[]{"mace", "dagger"}, new int[]{2, 3}),
                new WaveSpec(5200, new String[]{"mace", "crawler", "flare"}, new int[]{2, 4, 2})
            },
            false, false, false, false, 0
        ));

        add(new Challenge(
            "04_craters_air_threat", "Cratered Battleground (Air Threat)", "survival-air",
            "maps/serpulo/crateredBattleground.msav", false, 6800, 5600,
            new WaveSpec[]{
                new WaveSpec(1200, new String[]{"flare"}, new int[]{3}),
                new WaveSpec(2200, new String[]{"flare", "dagger"}, new int[]{4, 2}),
                new WaveSpec(3200, new String[]{"flare", "horizon"}, new int[]{4, 1}),
                new WaveSpec(4200, new String[]{"flare", "horizon"}, new int[]{5, 2}),
                new WaveSpec(5200, new String[]{"flare", "horizon"}, new int[]{6, 2})
            },
            true, false, false, false, 0
        ));

        add(new Challenge(
            "05_labyrinth_heavy_ground", "Labyrinth (Heavy Ground)", "survival-heavy-ground",
            "maps/default/labyrinth.msav", false, 6800, 5600,
            new WaveSpec[]{
                new WaveSpec(1200, new String[]{"dagger", "crawler"}, new int[]{3, 2}),
                new WaveSpec(2200, new String[]{"dagger", "mace"}, new int[]{4, 1}),
                new WaveSpec(3200, new String[]{"mace", "crawler"}, new int[]{2, 4}),
                new WaveSpec(4200, new String[]{"mace", "dagger", "crawler"}, new int[]{3, 4, 4}),
                new WaveSpec(5200, new String[]{"mace", "crawler"}, new int[]{4, 6})
            },
            false, true, false, false, 0
        ));

        add(new Challenge(
            "06_distant_ore_routing", "Biomass Facility (Scattered Ore)", "econ-routing",
            "maps/serpulo/biomassFacility.msav", false, 6500, 5200,
            new WaveSpec[]{
                new WaveSpec(1500, new String[]{"dagger"}, new int[]{2}),
                new WaveSpec(2700, new String[]{"dagger", "flare"}, new int[]{3, 1}),
                new WaveSpec(3900, new String[]{"dagger", "flare"}, new int[]{4, 2}),
                new WaveSpec(4900, new String[]{"dagger", "mace"}, new int[]{4, 1})
            },
            false, false, true, false, 0
        ));

        add(new Challenge(
            "07_silicon_air_rush", "Stained Mountains (Silicon + Air Rush)", "tech-rush",
            "maps/serpulo/stainedMountains.msav", false, 7200, 5000,
            new WaveSpec[]{
                new WaveSpec(1600, new String[]{"dagger"}, new int[]{2}),
                new WaveSpec(3000, new String[]{"dagger", "flare"}, new int[]{3, 1}),
                new WaveSpec(4400, new String[]{"dagger", "flare"}, new int[]{4, 2})
            },
            false, false, false, true, 0
        ));

        add(new Challenge(
            "08_attack_basic", "Basic Attack Arena (1 Crux Core)", "attack-basic",
            null, true, 9000, 0,
            new WaveSpec[]{},
            false, false, false, false, 1
        ));

        add(new Challenge(
            "09_attack_glacier", "Glacier (Real Attack Map)", "attack-medium",
            "maps/default/glacier.msav", true, 11000, 0,
            new WaveSpec[]{},
            false, false, false, false, 1
        ));

        add(new Challenge(
            "10_attack_fungal_pass", "Fungal Pass (2 Crux Cores)", "attack-fortified",
            "maps/serpulo/fungalPass.msav", true, 13000, 0,
            new WaveSpec[]{},
            false, false, false, false, 2
        ));

        add(new Challenge(
            "11_multi_spawn_triad", "Triad (3 Simultaneous Spawns)", "survival-multi-front",
            "maps/default/triad.msav", false, 6800, 5600,
            new WaveSpec[]{
                new WaveSpec(1200, new String[]{"dagger"}, new int[]{3}),
                new WaveSpec(2200, new String[]{"dagger", "flare"}, new int[]{3, 3}),
                new WaveSpec(3200, new String[]{"dagger", "crawler"}, new int[]{6, 3}),
                new WaveSpec(4200, new String[]{"dagger", "flare", "mace"}, new int[]{6, 3, 1}),
                new WaveSpec(5200, new String[]{"dagger", "flare", "crawler"}, new int[]{6, 3, 3})
            },
            false, false, false, false, 0
        ));
    }

    private static void add(Challenge c) {
        CHALLENGES.put(c.id, c);
        CHALLENGE_ORDER.add(c.id);
    }

    private final Challenge challenge;
    private final Path resultPath;
    private int frames;
    private boolean booted;
    private boolean finished;
    private final List<Tile> spawnTiles = new ArrayList<>();
    private int nextWaveIdx = 0;
    private int wavesSpawned = 0;
    private int wavesCleared = 0;
    private int enemiesSpawned = 0;
    private int enemiesKilled = 0;
    private int maxCombatUnits = 0;
    private boolean enemyCoreDestroyed = false;
    private int victoryFrame = -1;
    private int firstUnitFrame = -1;
    private String initError = "";
    private final Set<Integer> fedTurretIds = new HashSet<>();
    private int initialCruxCores = 0;

    private Benchmark10Test(Challenge challenge, Path resultPath) {
        this.challenge = challenge;
        this.resultPath = resultPath;
    }

    public static void main(String[] args) {
        if (args.length > 0 && "--list".equals(args[0])) {
            for (String id : CHALLENGE_ORDER) {
                Challenge c = CHALLENGES.get(id);
                System.out.println(c.id + "|" + c.title + "|" + c.category + "|" + (c.mapPath == null ? "generated" : c.mapPath));
            }
            System.exit(0);
        }
        String id = args.length > 0 ? args[0] : CHALLENGE_ORDER.get(0);
        Path out = Path.of(args.length > 1 ? args[1] : ("test/results/bench10/" + id + ".json"));
        Challenge c = CHALLENGES.get(id);
        if (c == null) {
            System.err.println("Unknown challenge: " + id + ". Available: " + CHALLENGE_ORDER);
            System.exit(2);
        }
        Vars.platform = new Platform() {};
        Vars.net = new Net(Vars.platform.getNet());
        // renderInterval = 0f => uncapped headless tick speed (zero sleep between frames)
        new HeadlessApplication(new Benchmark10Test(c, out), 0f, t -> {
            t.printStackTrace();
            System.exit(1);
        });
    }

    @Override
    public void init() {
        try {
            String data = "/tmp/colony-bench10-" + challenge.id;
            new File(data).mkdirs();
            Core.settings.setDataDirectory(Core.files.absolute(data));
            Vars.loadLocales = false;
            Vars.headless = true;
            Vars.loadSettings();
            Vars.init();
            mindustry.core.UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            Vars.content.createBaseContent();
            try { Vars.mods.loadScripts(); } catch (Throwable ignored) {}
            Vars.content.createModContent();
            Vars.content.init();
            try { Vars.mods.loadModPatches(); } catch (Throwable ignored) {}
            try { Vars.bases.load(); } catch (Throwable ignored) {}
            Core.app.addListener(Vars.logic = new mindustry.core.Logic());
            Core.app.addListener(Vars.netServer = new mindustry.core.NetServer());

            // Init mod with ZERO manual calls — 100% autonomous
            new ColonyBridgeMod().init();
            setupWorld();

            Time.setDeltaProvider(() -> 4f);
            booted = true;
        } catch (Throwable t) {
            t.printStackTrace();
            initError = "init: " + t;
            finish();
        }
    }

    private void setupWorld() throws Exception {
        Vars.logic.reset();
        Rules rules;
        if (challenge.mapPath != null) {
            Fi fi = Core.files.internal(challenge.mapPath);
            if (!fi.exists()) {
                throw new IllegalStateException("Map not found in jar: " + challenge.mapPath);
            }
            Map map = MapIO.createMap(fi, true);
            rules = map.rules().copy();
            rules.infiniteResources = false;
            rules.waves = false;
            rules.waveTimer = false;
            rules.canGameOver = false;
            rules.attackMode = challenge.attackMode;
            rules.unitCap = 48;
            rules.buildSpeedMultiplier = 2.0f;
            rules.defaultTeam = Team.sharded;
            Vars.world.loadMap(map, rules);
            Vars.state.rules = rules;
            Vars.logic.play();
        } else {
            rules = new Rules();
            Gamemode.attack.apply(rules);
            rules.infiniteResources = false;
            rules.waves = false;
            rules.waveTimer = false;
            rules.canGameOver = false;
            rules.attackMode = true;
            rules.unitCap = 48;
            rules.buildSpeedMultiplier = 2.0f;
            rules.defaultTeam = Team.sharded;
            rules.loadout.clear();
            rules.loadout.add(new ItemStack(Items.copper, 350));
            rules.loadout.add(new ItemStack(Items.lead, 250));
            Vars.state.rules = rules;
            Vars.world.loadGenerator(136, 72, this::paintAttackArena);
            Vars.state.rules = rules;
            Vars.logic.play();

            Tile ec = Vars.world.tile(110, 36);
            if (ec != null) ec.setBlock(Blocks.coreShard, Team.crux, 0);
            for (int y = 35; y <= 37; y++) {
                Tile w = Vars.world.tile(106, y);
                if (w != null) w.setBlock(Blocks.copperWall, Team.crux, 0);
            }
            Tile dt = Vars.world.tile(107, 36);
            if (dt != null) {
                dt.setBlock(Blocks.duo, Team.crux, 2);
                if (dt.build instanceof ItemTurret.ItemTurretBuild) {
                    ((ItemTurret.ItemTurretBuild) dt.build).handleStack(Items.copper, 15, null);
                }
            }
        }

        spawnTiles.clear();
        for (int x = 0; x < Vars.world.width(); x++) {
            for (int y = 0; y < Vars.world.height(); y++) {
                Tile t = Vars.world.tile(x, y);
                if (t != null && t.overlay() == Blocks.spawn) {
                    spawnTiles.add(t);
                }
            }
        }
        if (spawnTiles.isEmpty() && !challenge.attackMode) {
            Tile fallback = Vars.world.tile(Math.max(4, Vars.world.width() - 8), Math.max(4, Vars.world.height() - 8));
            if (fallback != null) spawnTiles.add(fallback);
        }

        initialCruxCores = Team.crux.cores().size;

        CoreBlock.CoreBuild core = Team.sharded.core();
        if (core == null) {
            throw new IllegalStateException("No Team.sharded core found on map " + challenge.id);
        }
        if (core.items.get(Items.copper) < 300) core.items.set(Items.copper, 300);
        if (core.items.get(Items.lead) < 200) core.items.set(Items.lead, 200);

        if (Vars.player == null) Vars.player = Player.create();
        final mindustry.logic.GlobalVars base = Vars.logicVars;
        Vars.logicVars = new mindustry.logic.GlobalVars() {
            @Override
            public void update() {
                Player p = Vars.player;
                Vars.player = null;
                try { base.update(); } finally { Vars.player = p; }
            }
        };
        Vars.player.team(Team.sharded);
        Vars.player.name = "val";
        Vars.player.add();
        core.requestSpawn(Vars.player);

        System.out.println(String.format(Locale.US,
            "[BENCH %s] map=%s (%dx%d) core=%d,%d spawns=%d cruxCores=%d",
            challenge.id, challenge.mapPath == null ? "generated" : challenge.mapPath,
            Vars.world.width(), Vars.world.height(),
            core.tileX(), core.tileY(), spawnTiles.size(), initialCruxCores));
    }

    private void paintAttackArena(Tiles tiles) {
        for (int x = 0; x < tiles.width; x++) {
            for (int y = 0; y < tiles.height; y++) {
                tiles.set(x, y, new Tile(x, y, Blocks.stone.id, (short) 0, (short) 0));
            }
        }
        paintPatch(tiles, 20, 46, 3, Blocks.oreCopper);
        paintPatch(tiles, 29, 46, 3, Blocks.oreCopper);
        paintPatch(tiles, 20, 24, 3, Blocks.oreLead);
        paintPatch(tiles, 29, 24, 3, Blocks.oreLead);
        paintPatch(tiles, 40, 26, 3, Blocks.oreCoal);
        paintPatch(tiles, 40, 46, 3, Blocks.oreCoal);
        for (int x = 36; x <= 48; x++) {
            for (int y = 32; y <= 40; y++) {
                Tile t = tiles.get(x, y);
                if (t != null) t.setFloor((Floor) Blocks.sand);
            }
        }
        Tile ct = tiles.get(28, 36);
        if (ct != null) ct.setBlock(Blocks.coreShard, Team.sharded, 0);
    }

    private static void paintPatch(Tiles tiles, int cx, int cy, int r, Block ore) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                if (dx * dx + dy * dy <= r * r + 1) {
                    Tile t = tiles.get(cx + dx, cy + dy);
                    if (t != null) t.setOverlay(ore);
                }
            }
        }
    }

    @Override
    public void update() {
        if (!booted || finished) return;
        frames++;

        CoreBlock.CoreBuild core = Team.sharded.core();
        if (core == null || core.dead()) {
            finish();
            return;
        }

        if (frames % 20 == 0) {
            for (Building b : Groups.build) {
                if (b.team == Team.sharded && b instanceof ItemTurret.ItemTurretBuild) {
                    ItemTurret.ItemTurretBuild tb = (ItemTurret.ItemTurretBuild) b;
                    if (tb.hasAmmo() || tb.totalAmmo > 0 || tb.items.total() > 0) {
                        fedTurretIds.add(tb.id);
                    }
                }
            }
        }

        int aliveCombat = countCombatUnits();
        if (aliveCombat > maxCombatUnits) maxCombatUnits = aliveCombat;
        if (firstUnitFrame < 0 && ColonyAutopilot.unitsCreated() > 0) {
            firstUnitFrame = frames;
        }

        while (nextWaveIdx < challenge.waves.length && frames >= challenge.waves[nextWaveIdx].frame) {
            spawnWave(challenge.waves[nextWaveIdx]);
            nextWaveIdx++;
        }

        int aliveEnemies = countEnemyUnits();
        enemiesKilled = Math.max(enemiesKilled, enemiesSpawned - aliveEnemies);
        if (wavesSpawned > 0 && aliveEnemies == 0 && wavesCleared < wavesSpawned) {
            wavesCleared = wavesSpawned;
        }

        if (challenge.attackMode) {
            if (Team.crux.cores().isEmpty()) {
                enemyCoreDestroyed = true;
                victoryFrame = frames;
                finish();
                return;
            }
        } else {
            if (challenge.requireSiliconAirRush) {
                if (frames >= challenge.minSurvivalFrame && aliveEnemies == 0
                    && ColonyAutopilot.unitsCreated() >= 2
                    && ColonyMason.count(Blocks.siliconSmelter) >= 1
                    && ColonyMason.count(Blocks.airFactory) >= 1) {
                    victoryFrame = frames;
                    finish();
                    return;
                }
            } else if (nextWaveIdx >= challenge.waves.length && frames >= challenge.minSurvivalFrame && aliveEnemies == 0) {
                victoryFrame = frames;
                finish();
                return;
            }
        }

        if (frames % 1500 == 0) {
            System.out.println(String.format(Locale.US,
                "  [%s f=%d] phase=%s cu=%.0f/m pb=%.0f/m drills=%d+%d duo=%d scat=%d units=%d enemies=%d/%d cruxCores=%d dp=%d",
                challenge.id, frames, ColonyAutopilot.phase(),
                ColonyAutopilot.perMinute(Items.copper), ColonyAutopilot.perMinute(Items.lead),
                ColonyMason.countDrillsFor(Items.copper), ColonyMason.countDrillsFor(Items.lead),
                ColonyMason.count(Blocks.duo), ColonyMason.count(Blocks.scatter),
                ColonyAutopilot.unitsCreated(), enemiesKilled, enemiesSpawned,
                Team.crux.cores().size, ColonyMason.directPlaced()));
            if (frames == 4500 || frames == 7500) {
                StringBuilder sb = new StringBuilder("    [DIAG f=" + frames + "] coreSi=" + core.items.get(Items.silicon));
                for (Building b : Groups.build) {
                    if (b.team != Team.sharded) continue;
                    if (b.block == Blocks.siliconSmelter || b.block == Blocks.combustionGenerator || b.block == Blocks.airFactory || b.block == Blocks.groundFactory) {
                        float ps = b.power != null ? b.power.status : -1f;
                        int prod = (b.power != null && b.power.graph != null) ? b.power.graph.producers.size : 0;
                        int c = b.items != null ? b.items.get(Items.coal) : 0;
                        int s = b.items != null ? b.items.get(Items.sand) : 0;
                        int si = b.items != null ? b.items.get(Items.silicon) : 0;
                        int pb = b.items != null ? b.items.get(Items.lead) : 0;
                        sb.append(" | ").append(b.block.name).append("@").append(b.tileX()).append(",").append(b.tileY())
                          .append("(p=").append(String.format(Locale.US, "%.2f", ps)).append("/").append(prod)
                          .append(" c=").append(c).append(" s=").append(s).append(" si=").append(si).append(" pb=").append(pb).append(")");
                    }
                }
                System.out.println(sb.toString());
            }
        }

        if (frames >= challenge.maxFrames) {
            finish();
        }
    }

    private void spawnWave(WaveSpec spec) {
        wavesSpawned++;
        Vars.state.wave = wavesSpawned;
        int nSpawns = Math.max(1, spawnTiles.size());
        int spawnCursor = 0;
        for (int i = 0; i < spec.units.length; i++) {
            UnitType ut = Vars.content.unit(spec.units[i]);
            if (ut == null) continue;
            int count = spec.counts[i];
            for (int k = 0; k < count; k++) {
                Tile sp = spawnTiles.get(spawnCursor % nSpawns);
                spawnCursor++;
                float ox = ((k % 3) - 1) * 14f;
                float oy = ((k / 3) - 1) * 14f;
                Unit u = ut.spawn(Team.crux, sp.worldx() + ox, sp.worldy() + oy);
                if (u != null) {
                    if (ut.aiController != null) u.controller(ut.aiController.get());
                    enemiesSpawned++;
                }
            }
        }
    }

    private int countCombatUnits() {
        int n = 0;
        for (Unit u : Groups.unit) {
            if (u.team == Team.sharded && u.type != UnitTypes.alpha && u.type != UnitTypes.beta && u.type != UnitTypes.gamma) {
                n++;
            }
        }
        return n;
    }

    private int countEnemyUnits() {
        int n = 0;
        for (Unit u : Groups.unit) {
            if (u.team == Team.crux && !u.dead()) n++;
        }
        return n;
    }

    private static final class Metrics {
        int drillCount;
        double drillEfficiency;
        int drillsConnectedCount;
        double drillsConnectedRatio;
        int conveyorCount;
        int conveyorDeadEnds;
        int turretCount;
        int turretsFedCount;
        double turretsFedRatio;
    }

    private Metrics computeMetrics() {
        Metrics m = new Metrics();
        double totalOreTiles = 0.0;

        for (Building b : Groups.build) {
            if (b.team != Team.sharded) continue;

            if (b.block instanceof Drill) {
                m.drillCount++;
                Drill drill = (Drill) b.block;
                Item dom = (b instanceof Drill.DrillBuild) ? ((Drill.DrillBuild) b).dominantItem : null;
                final int[] matching = {0};
                b.tile.getLinkedTiles(t -> {
                    Item drop = t.drop();
                    if (drop != null) {
                        if (dom != null) {
                            if (drop == dom) matching[0]++;
                        } else if (drop.hardness <= drill.tier) {
                            matching[0]++;
                        }
                    }
                });
                totalOreTiles += matching[0];
                if (isDrillConnected(b)) {
                    m.drillsConnectedCount++;
                }
            } else if (b.block instanceof Conveyor) {
                m.conveyorCount++;
                if (isConveyorDeadEnd(b)) {
                    m.conveyorDeadEnds++;
                }
            } else if (b instanceof ItemTurret.ItemTurretBuild) {
                m.turretCount++;
                ItemTurret.ItemTurretBuild tb = (ItemTurret.ItemTurretBuild) b;
                if (fedTurretIds.contains(tb.id) || tb.hasAmmo() || tb.totalAmmo > 0 || tb.items.total() > 0) {
                    m.turretsFedCount++;
                }
            }
        }

        m.drillEfficiency = m.drillCount > 0 ? (totalOreTiles / m.drillCount) : 0.0;
        m.drillsConnectedRatio = m.drillCount > 0 ? ((double) m.drillsConnectedCount / m.drillCount) : 0.0;
        m.turretsFedRatio = m.turretCount > 0 ? ((double) m.turretsFedCount / m.turretCount) : 1.0;
        return m;
    }

    private static boolean isItemSink(Building b) {
        if (b == null || b.team != Team.sharded) return false;
        Block blk = b.block;
        return blk instanceof CoreBlock
            || blk instanceof StorageBlock
            || blk instanceof GenericCrafter
            || blk instanceof UnitFactory
            || blk instanceof ConsumeGenerator
            || blk instanceof Turret;
    }

    private static boolean isTransport(Building b) {
        if (b == null || b.team != Team.sharded) return false;
        Block blk = b.block;
        return blk instanceof Conveyor
            || blk instanceof Router
            || blk instanceof Junction
            || blk instanceof OverflowGate
            || blk instanceof Sorter
            || blk instanceof ItemBridge;
    }

    private boolean isDrillConnected(Building drill) {
        IntSet visited = new IntSet();
        ArrayDeque<Building> queue = new ArrayDeque<>();
        Set<Tile> footprint = new HashSet<>();
        drill.tile.getLinkedTiles(footprint::add);

        for (Tile ft : footprint) {
            for (int d = 0; d < 4; d++) {
                Tile nt = Vars.world.tile(ft.x + Geometry.d4x[d], ft.y + Geometry.d4y[d]);
                if (nt == null || footprint.contains(nt)) continue;
                Building nb = nt.build;
                if (nb == null || nb.team != Team.sharded) continue;
                if (isItemSink(nb)) return true;
                if (isTransport(nb) && visited.add(nb.pos())) {
                    if (nb.block instanceof Conveyor) {
                        Tile back = Vars.world.tile(nb.tileX() + Geometry.d4x[nb.rotation], nb.tileY() + Geometry.d4y[nb.rotation]);
                        if (back != null && footprint.contains(back)) continue;
                    }
                    queue.add(nb);
                }
            }
        }

        int steps = 0;
        while (!queue.isEmpty() && steps < 600) {
            steps++;
            Building cur = queue.poll();
            if (cur.block instanceof Conveyor) {
                Tile ft = Vars.world.tile(cur.tileX() + Geometry.d4x[cur.rotation], cur.tileY() + Geometry.d4y[cur.rotation]);
                if (ft != null && ft.build != null && ft.build.team == Team.sharded) {
                    Building nb = ft.build;
                    if (isItemSink(nb)) return true;
                    if (isTransport(nb) && visited.add(nb.pos())) queue.add(nb);
                }
            } else if (cur instanceof ItemBridge.ItemBridgeBuild) {
                ItemBridge.ItemBridgeBuild br = (ItemBridge.ItemBridgeBuild) cur;
                Tile linked = Vars.world.tile(br.link);
                if (linked != null && linked.build != null && linked.build.team == Team.sharded) {
                    if (isItemSink(linked.build)) return true;
                    if (isTransport(linked.build) && visited.add(linked.build.pos())) queue.add(linked.build);
                }
                for (int d = 0; d < 4; d++) {
                    Tile nt = Vars.world.tile(cur.tileX() + Geometry.d4x[d], cur.tileY() + Geometry.d4y[d]);
                    if (nt != null && nt.build != null && nt.build.team == Team.sharded) {
                        Building nb = nt.build;
                        if (isItemSink(nb)) return true;
                        if (isTransport(nb) && visited.add(nb.pos())) queue.add(nb);
                    }
                }
            } else {
                for (int d = 0; d < 4; d++) {
                    Tile nt = Vars.world.tile(cur.tileX() + Geometry.d4x[d], cur.tileY() + Geometry.d4y[d]);
                    if (nt != null && nt.build != null && nt.build.team == Team.sharded) {
                        Building nb = nt.build;
                        if (isItemSink(nb)) return true;
                        if (isTransport(nb) && visited.add(nb.pos())) queue.add(nb);
                    }
                }
            }
        }
        return false;
    }

    private boolean isConveyorDeadEnd(Building conv) {
        Tile ft = Vars.world.tile(conv.tileX() + Geometry.d4x[conv.rotation], conv.tileY() + Geometry.d4y[conv.rotation]);
        if (ft == null || ft.build == null || ft.build.team != Team.sharded) return true;
        Building front = ft.build;
        if (front.block instanceof Conveyor && front.rotation == (conv.rotation + 2) % 4) {
            return true;
        }
        if (isItemSink(front) || isTransport(front)) {
            return false;
        }
        return !front.block.hasItems;
    }

    private void finish() {
        if (finished) return;
        finished = true;
        try {
            CoreBlock.CoreBuild core = Team.sharded.core();
            boolean coreAlive = core != null && !core.dead();
            int directPlaced = ColonyMason.directPlaced();
            int plansQueued = ColonyMason.plansQueued();
            Metrics m = computeMetrics();
            int aliveEnemies = countEnemyUnits();
            int cruxRemaining = Team.crux.cores().size;
            if (challenge.attackMode && cruxRemaining == 0) {
                enemyCoreDestroyed = true;
            }

            List<String> failReasons = new ArrayList<>();
            if (!initError.isEmpty()) failReasons.add(initError);
            if (directPlaced > 0) failReasons.add("directPlaced=" + directPlaced + " (must be 0)");
            if (!coreAlive) failReasons.add("core destroyed");
            if (!ColonyAutopilot.everDriven()) failReasons.add("alpha never driven");

            if (challenge.attackMode) {
                if (!enemyCoreDestroyed) {
                    failReasons.add("enemy core(s) alive (" + cruxRemaining + "/" + initialCruxCores + ")");
                }
            } else {
                if (wavesSpawned < challenge.waves.length) {
                    failReasons.add("did not reach all waves (" + wavesSpawned + "/" + challenge.waves.length + ")");
                }
                if (aliveEnemies > 0) {
                    failReasons.add("enemies still alive (" + aliveEnemies + ")");
                }
                if (challenge.requireScatter && ColonyMason.count(Blocks.scatter) < 1) {
                    failReasons.add("no Scatter built vs air threat");
                }
                if (challenge.requireWallsAndTurrets && (ColonyMason.count(Blocks.duo) + ColonyMason.count(Blocks.arc) < 2 || ColonyMason.count(Blocks.copperWall) < 2)) {
                    failReasons.add("insufficient ground defense (duos+arcs=" + (ColonyMason.count(Blocks.duo) + ColonyMason.count(Blocks.arc)) + ", walls=" + ColonyMason.count(Blocks.copperWall) + ")");
                }
                if (challenge.requireConnectedEcon && (m.drillsConnectedRatio < 0.5 || ColonyAutopilot.perMinute(Items.copper) < 60f)) {
                    failReasons.add(String.format(Locale.US, "weak connected econ (conn=%.0f%%, cu=%.0f/m)", m.drillsConnectedRatio * 100, ColonyAutopilot.perMinute(Items.copper)));
                }
                if (challenge.requireSiliconAirRush) {
                    if (ColonyMason.count(Blocks.siliconSmelter) < 1) failReasons.add("no Silicon Smelter");
                    if (ColonyMason.count(Blocks.airFactory) < 1) failReasons.add("no Air Factory");
                    if (ColonyAutopilot.unitsCreated() < 2) failReasons.add("unitsCreated=" + ColonyAutopilot.unitsCreated() + " (<2)");
                }
            }

            boolean pass = failReasons.isEmpty();

            StringBuilder sb = new StringBuilder();
            sb.append('{');
            sb.append("\"id\":\"").append(challenge.id).append('"');
            sb.append(",\"title\":\"").append(challenge.title).append('"');
            sb.append(",\"category\":\"").append(challenge.category).append('"');
            sb.append(",\"map\":\"").append(challenge.mapPath == null ? "generated-attack-104x72" : challenge.mapPath).append('"');
            sb.append(",\"attackMode\":").append(challenge.attackMode);
            sb.append(",\"pass\":").append(pass);
            sb.append(",\"frames\":").append(frames);
            sb.append(",\"victoryFrame\":").append(victoryFrame);
            sb.append(",\"firstUnitFrame\":").append(firstUnitFrame);
            sb.append(",\"phase\":\"").append(escape(ColonyAutopilot.phase())).append('"');
            sb.append(",\"directPlaced\":").append(directPlaced);
            sb.append(",\"plansQueued\":").append(plansQueued);
            sb.append(",\"drillCount\":").append(m.drillCount);
            sb.append(",\"drillEfficiency\":").append(fmt2(m.drillEfficiency));
            sb.append(",\"drillsConnectedCount\":").append(m.drillsConnectedCount);
            sb.append(",\"drillsConnectedRatio\":").append(fmt3(m.drillsConnectedRatio));
            sb.append(",\"conveyorCount\":").append(m.conveyorCount);
            sb.append(",\"conveyorDeadEnds\":").append(m.conveyorDeadEnds);
            sb.append(",\"turretCount\":").append(m.turretCount);
            sb.append(",\"turretsFedCount\":").append(m.turretsFedCount);
            sb.append(",\"turretsFedRatio\":").append(fmt3(m.turretsFedRatio));
            sb.append(",\"perMin\":{");
            sb.append("\"copper\":").append(fmt1(ColonyAutopilot.perMinute(Items.copper)));
            sb.append(",\"lead\":").append(fmt1(ColonyAutopilot.perMinute(Items.lead)));
            sb.append(",\"coal\":").append(fmt1(ColonyAutopilot.perMinute(Items.coal)));
            sb.append(",\"sand\":").append(fmt1(ColonyAutopilot.perMinute(Items.sand)));
            sb.append(",\"graphite\":").append(fmt1(ColonyAutopilot.perMinute(Items.graphite)));
            sb.append(",\"silicon\":").append(fmt1(ColonyAutopilot.perMinute(Items.silicon)));
            sb.append('}');
            sb.append(",\"buildings\":{");
            sb.append("\"cuDrills\":").append(ColonyMason.countDrillsFor(Items.copper));
            sb.append(",\"pbDrills\":").append(ColonyMason.countDrillsFor(Items.lead));
            sb.append(",\"duos\":").append(ColonyMason.count(Blocks.duo));
            sb.append(",\"scatters\":").append(ColonyMason.count(Blocks.scatter));
            sb.append(",\"arcs\":").append(ColonyMason.count(Blocks.arc));
            sb.append(",\"walls\":").append(ColonyMason.count(Blocks.copperWall));
            sb.append(",\"generators\":").append(ColonyMason.count(Blocks.combustionGenerator));
            sb.append(",\"smelters\":").append(ColonyMason.count(Blocks.siliconSmelter));
            sb.append(",\"presses\":").append(ColonyMason.count(Blocks.graphitePress));
            sb.append(",\"airFactories\":").append(ColonyMason.count(Blocks.airFactory));
            sb.append(",\"groundFactories\":").append(ColonyMason.count(Blocks.groundFactory));
            sb.append('}');
            sb.append(",\"unitsCreated\":").append(ColonyAutopilot.unitsCreated());
            sb.append(",\"maxCombatUnits\":").append(maxCombatUnits);
            sb.append(",\"wavesSpawned\":").append(wavesSpawned);
            sb.append(",\"wavesSurvived\":").append(coreAlive ? wavesCleared : Math.max(0, wavesCleared - 1));
            sb.append(",\"enemiesSpawned\":").append(enemiesSpawned);
            sb.append(",\"enemiesKilled\":").append(enemiesKilled);
            sb.append(",\"coreAlive\":").append(coreAlive);
            sb.append(",\"coreHp\":").append(core == null ? 0 : Math.round(core.health));
            sb.append(",\"coreMaxHp\":").append(core == null ? 0 : Math.round(core.maxHealth));
            sb.append(",\"enemyCoreDestroyed\":").append(enemyCoreDestroyed);
            sb.append(",\"enemyCoresRemaining\":").append(cruxRemaining);
            sb.append(",\"failReasons\":[");
            for (int i = 0; i < failReasons.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(escape(failReasons.get(i))).append('"');
            }
            sb.append(']');
            sb.append('}');

            Files.createDirectories(resultPath.getParent());
            Files.writeString(resultPath, sb.toString(), StandardCharsets.UTF_8);

            System.out.println(String.format(Locale.US,
                "[BENCH RESULT %s] pass=%s dp=%d drillEff=%.2f conn=%.0f%% deadEnds=%d turFed=%.0f%% units=%d waves=%d/%d coreHp=%d fail=%s",
                challenge.id, pass, directPlaced, m.drillEfficiency, m.drillsConnectedRatio * 100,
                m.conveyorDeadEnds, m.turretsFedRatio * 100, ColonyAutopilot.unitsCreated(),
                coreAlive ? wavesCleared : 0, challenge.waves.length,
                core == null ? 0 : Math.round(core.health), failReasons));
        } catch (Throwable t) {
            t.printStackTrace();
        }
        System.exit(0);
    }

    private static String fmt1(double v) { return String.format(Locale.US, "%.1f", Double.isFinite(v) ? v : 0.0); }
    private static String fmt2(double v) { return String.format(Locale.US, "%.2f", Double.isFinite(v) ? v : 0.0); }
    private static String fmt3(double v) { return String.format(Locale.US, "%.3f", Double.isFinite(v) ? v : 0.0); }
    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "'").replace("\n", " ");
    }
}
