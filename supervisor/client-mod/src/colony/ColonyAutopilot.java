package colony;

import arc.Core;
import arc.Events;
import arc.util.Log;
import arc.util.Timer;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.content.TechTree.TechNode;
import mindustry.content.UnitTypes;
import mindustry.ctype.UnlockableContent;
import mindustry.game.EventType;
import mindustry.game.Objectives.Objective;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Builderc;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.input.InputHandler;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.type.Sector;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Gestion hors ligne de la colonie, du forage jusqu'aux usines.
 * Ne démarre pas tout seul. Le bouton Cœur est une option à part :
 * il prête Alpha (ou Evoke) le temps de poser la base de départ, puis le rend.
 */
public final class ColonyAutopilot{
    public enum Mode{
        OFF, BOOTSTRAP, FULL, AUTONOMOUS
    }

    public static final class Result{
        public boolean ok;
        public String message;
        public String error;

        public String toJson(){
            StringBuilder sb = new StringBuilder();
            sb.append("{\"ok\":").append(ok);
            if(error != null) sb.append(",\"error\":").append(StateSnapshot.quote(error));
            if(message != null) sb.append(",\"message\":").append(StateSnapshot.quote(message));
            sb.append(",\"autopilot\":").append(statusJson());
            sb.append('}');
            return sb.toString();
        }
    }

    private static boolean hooked;
    private static Mode mode = Mode.OFF;
    private static boolean paused;
    private static boolean autoStartPending;
    private static boolean alphaAllowed;
    private static boolean alphaDriving;
    private static boolean alphaHandedBack;
    private static boolean alphaCut;
    private static boolean returnToPlayer;
    private static boolean everDriven;
    /** Unité-cœur prêtée en ce moment (null sinon). */
    private static Unit lent;
    /** Valeur d'origine de lent.spawnedByCore, remise au retour. */
    private static boolean lentCoreSpawned;
    /** Gestionnaire d'entrée sur lequel le verrou du prêt est posé. */
    private static InputHandler lockedInput;
    private static int driveTicks;
    private static int minedAssist;
    private static int unitsCreated;
    private static int lastChained = Integer.MIN_VALUE;
    private static String phase = "inactif";
    private static String chainNote = "";
    private static String alphaLine = "Cœur : inactif (Alpha n'est pas piloté).";
    private static long ticks;
    private static boolean based;
    private static int pressExportTries;
    private static int siliconExportTries;
    private static int divertTries;
    private static final int[] base = new int[512];
    private static final int[] spent = new int[512];

    private static final UnlockableContent[] RESEARCH = {
        Blocks.conveyor, Blocks.mechanicalDrill, Blocks.duo, Blocks.junction, Blocks.router,
        Blocks.copperWall, Blocks.graphitePress, Blocks.combustionGenerator, Blocks.powerNode,
        Blocks.siliconSmelter, Blocks.groundFactory, Blocks.airFactory,
        UnitTypes.dagger, UnitTypes.flare, UnitTypes.mono,
        Blocks.scatter, Blocks.overflowGate, Blocks.kiln, Blocks.mechanicalPump, Blocks.conduit,
        Blocks.pneumaticDrill, Blocks.mender
    };

    private ColonyAutopilot(){
    }

    public static void init(){
        if(hooked) return;
        hooked = true;
        Events.run(EventType.Trigger.update, ColonyAutopilot::tick);
        Events.on(EventType.WorldLoadEvent.class, e -> Core.app.post(ColonyAutopilot::onWorld));
        Events.on(EventType.BlockBuildEndEvent.class, e -> {
            if(e == null || e.breaking || e.team != ColonyMason.team() || e.tile == null || e.tile.build == null) return;
            Block blk = e.tile.build.block;
            if(blk == null || blk.requirements == null) return;
            float mult = blk.buildCostMultiplier <= 0.01f ? 1f : blk.buildCostMultiplier;
            float rules = (Vars.state != null && Vars.state.rules != null) ? Vars.state.rules.buildCostMultiplier : 1f;
            for(ItemStack s : blk.requirements){
                if(s != null && s.item != null && s.amount > 0){
                    noteSpend(s.item, Math.max(1, Math.round(s.amount * mult * rules)));
                }
            }
        });
        Events.on(EventType.UnitCreateEvent.class, e -> {
            if(e == null || e.unit == null || e.unit.type == null) return;
            if(ColonyControl.isCoreUnit(e.unit.type)) return;
            if(e.unit.team != ColonyMason.team()) return;
            unitsCreated++;
        });
        Events.on(EventType.SectorCaptureEvent.class, e -> {
            if(e == null || mode != Mode.FULL || paused) return;
            if(!ColonyLocal.isLocal()) return;
            scheduleChain(e.sector);
        });
    }

    private static void onWorld(){
        ColonyMason.reset();
        ColonyTerrain.reset();
        alphaDriving = false;
        alphaHandedBack = false;
        alphaCut = false;
        everDriven = false;
        returnToPlayer = false;
        lent = null;
        lentCoreSpawned = false;
        driveTicks = 0;
        minedAssist = 0;
        divertTries = 0;
        based = false;
        for(int i = 0; i < spent.length; i++) spent[i] = 0;
        ColonyBotBrain.reset();
        // Auto-engagement zéro clic dès que la partie démarre (désactivable via COLONY_AUTOSTART=0)
        String auto = null;
        try{
            auto = System.getenv("COLONY_AUTOSTART");
        }catch(Throwable ignored){
        }
        autoStartPending = !"0".equals(auto);
        if(autoStartPending && ColonyLocal.isLocal() && Vars.state != null && Vars.state.isGame()){
            autoStartPending = false;
            engageAutonomous();
        }else if(mode == Mode.OFF){
            phase = "inactif";
        }
    }

    public static Mode mode(){
        return mode;
    }

    public static boolean engaged(){
        return mode != Mode.OFF;
    }

    public static boolean alphaAllowed(){
        return alphaAllowed;
    }

    public static boolean alphaDriving(){
        return alphaDriving;
    }

    public static boolean alphaHandedBack(){
        return alphaHandedBack;
    }

    public static boolean everDriven(){
        return everDriven;
    }

    public static int unitsCreated(){
        return unitsCreated;
    }

    public static String phase(){
        return phase;
    }

    public static String chainNote(){
        return chainNote;
    }

    /** Vrai seulement pendant le lancement, si le bouton Cœur est armé. */
    public static boolean isAutonomous(){
        return mode == Mode.AUTONOMOUS && !paused && ColonyLocal.isLocal();
    }

    public static boolean coreDriveWanted(){
        if(mode == Mode.AUTONOMOUS){
            return !paused && ColonyLocal.isLocal();
        }
        return alphaAllowed && !alphaHandedBack && !paused && mode != Mode.OFF && ColonyLocal.isLocal();
    }

    public static boolean useCoreBuilder(){
        if(mode == Mode.AUTONOMOUS){
            return coreDriveWanted() && coreUnit() != null;
        }
        return coreDriveWanted() && coreUnit() != null && !bootstrapReady();
    }

    static void setPhase(String p){
        if(p != null) phase = p;
    }

    public static Unit coreUnit(){
        if(Groups.unit == null) return null;
        Team team = ColonyMason.team();
        UnitType preferred = null;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core != null && core.block instanceof CoreBlock){
            preferred = ((CoreBlock)core.block).unitType;
        }
        Unit fallback = null;
        for(Unit u : Groups.unit){
            if(u == null || u.dead || u.team != team || u.type == null) continue;
            if(preferred != null && u.type == preferred) return u;
            if(ColonyControl.isCoreUnit(u.type) && fallback == null){
                fallback = u;
            }
        }
        return fallback;
    }

    public static Item preferredCoreMine(){
        if(ColonyPlanet.isErekir()) return Items.beryllium;
        Item[] order = {Items.copper, Items.lead, Items.coal, Items.sand};
        Item best = Items.copper;
        int least = Integer.MAX_VALUE;
        CoreBlock.CoreBuild core = ColonyMason.core();
        for(int i = 0; i < order.length; i++){
            Item item = order[i];
            if(!ColonyMason.orePresent(item, 42)) continue;
            int have = core == null || core.items == null ? 0 : core.items.get(item);
            if(have < least){
                least = have;
                best = item;
            }
        }
        return best;
    }

    public static void noteSpend(Item item, int amount){
        if(item == null || item.id < 0 || item.id >= spent.length) return;
        spent[item.id] += amount;
    }

    public static void noteMined(Item item, int amount){
        if(amount > 0) minedAssist += amount;
    }

    public static float perMinute(Item item){
        if(item == null || item.id < 0 || item.id >= base.length) return 0f;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || core.items == null || !based) return 0f;
        float minutes = Math.max(0.02f, ticks / 3600f);
        int gained = core.items.get(item) - base[item.id] + spent[item.id];
        return gained / minutes;
    }

    public static Result engageAutonomous(){
        Result r = new Result();
        if(Vars.state == null || !Vars.state.isGame()){
            r.error = "pas-en-partie";
            r.message = "Lance une mission avant d'activer le bot autonome.";
            return r;
        }
        if(!ColonyLocal.isLocal()){
            r.error = "distant";
            r.message = "Le bot autonome ne fonctionne qu'en partie locale.";
            return r;
        }
        init();
        mode = Mode.AUTONOMOUS;
        alphaAllowed = true;
        alphaHandedBack = false;
        alphaCut = false;
        paused = false;
        ColonyControl.activate();
        phase = "démarrage autonome";
        r.ok = true;
        r.message = "Bot autonome v1 activé (zéro intervention) : Alpha mine, construit, défend, produit des unités et attaque.";
        Log.info("[colony-bridge] bot autonome v1 activé");
        return r;
    }

    public static Result engageFull(){
        autoStartPending = false;
        Result r = new Result();
        if(Vars.state == null || !Vars.state.isGame()){
            r.error = "pas-en-partie";
            r.message = "Lance une mission avant de demander le pilotage.";
            return r;
        }
        if(!ColonyLocal.isLocal()){
            r.error = "distant";
            r.message = "Le pilotage complet ne fonctionne qu'en partie locale, hors ligne ou en hôte.";
            return r;
        }
        init();
        mode = Mode.FULL;
        paused = false;
        ColonyControl.activate();
        r.ok = true;
        r.message = "Pilotage de la colonie activé. Le mod place foreuses, convoyeurs, production et usines. "
            + "Le bouton Cœur reste à part : sans lui, Alpha n'est jamais piloté.";
        Log.info("[colony-bridge] pilotage complet activé");
        return r;
    }

    public static Result setFull(boolean enabled){
        if(!enabled){
            Result r = new Result();
            mode = Mode.OFF;
            paused = true;
            releaseCore(false);
            ColonyControl.setEnabled(false);
            phase = "inactif";
            r.ok = true;
            r.message = "Pilotage coupé. Les unités sont relâchées.";
            return r;
        }
        return engageFull();
    }

    public static Result toggleAlpha(){
        autoStartPending = false;
        Result r = new Result();
        if(Vars.state == null || !Vars.state.isGame()){
            r.error = "pas-en-partie";
            r.message = "Pas en partie.";
            return r;
        }
        if(!ColonyLocal.isLocal()){
            r.error = "distant";
            r.message = "Le contrôle du cœur n'est possible qu'en partie locale.";
            return r;
        }
        init();
        if(alphaAllowed){
            alphaAllowed = false;
            alphaCut = true;
            if(mode == Mode.BOOTSTRAP) mode = Mode.OFF;
            releaseCore(false);
            r.ok = true;
            r.message = "Contrôle coupé. " + coreLabel() + " est rendu tout de suite.";
            refreshAlphaLine();
            return r;
        }
        alphaAllowed = true;
        alphaCut = false;
        paused = false;
        if(mode == Mode.OFF) mode = Mode.BOOTSTRAP;
        ColonyControl.activate();
        r.ok = true;
        if(alphaHandedBack){
            r.message = coreLabel() + " a déjà été rendu sur ce secteur. Le bouton reste armé pour le secteur suivant.";
        }else if(ColonyPlanet.isErekir()){
            r.message = "Evoke pourra être piloté au lancement pour miner et poser les premiers blocs, puis sera rendu. "
                + "L'économie Erekir (plasma bore, évents) n'est pas automatisée comme Serpulo.";
        }else{
            r.message = "Alpha pourra être piloté seulement pour lancer la base (foreuses, flux, production), puis sera rendu. "
                + "Sans ce bouton, Alpha n'est jamais piloté.";
        }
        refreshAlphaLine();
        Log.info("[colony-bridge] option cœur activée");
        return r;
    }

    public static void setPaused(boolean pause){
        paused = pause;
        if(pause){
            releaseCore(false);
            refreshAlphaLine();
        }
    }

    public static boolean paused(){
        return paused;
    }

    private static void tick(){
        if(Vars.state == null || !Vars.state.isGame()) return;
        if(autoStartPending && mode == Mode.OFF && ColonyLocal.isLocal()){
            autoStartPending = false;
            engageAutonomous();
        }
        if(mode == Mode.OFF && !alphaAllowed) return;
        if(!ColonyLocal.isLocal()){
            if(alphaDriving) releaseCore(false);
            return;
        }
        ticks++;
        snapshot();
        ColonyMason.flushPending();
        maintainCore();
        if(paused || mode == Mode.OFF){
            if(mode == Mode.OFF) phase = "inactif";
            return;
        }
        if(mode == Mode.BOOTSTRAP && alphaHandedBack){
            phase = "lancement terminé";
            refreshAlphaLine();
            return;
        }
        if(ticks % 8 != 0) return;
        int planCap = mode == Mode.AUTONOMOUS ? 48 : 8;
        if(useCoreBuilder() && queuedPlans() >= planCap){
            phase = "Alpha construit";
            refreshAlphaLine();
            return;
        }
        if(Vars.state.isCampaign()){
            phase = "recherche";
            if(tryResearch()){
                refreshAlphaLine();
                return;
            }
        }
        if(ColonyPlanet.isErekir() && drillFor(Items.beryllium) == null){
            phase = "Erekir limité";
            maybeRelease();
            refreshAlphaLine();
            return;
        }
        if(mode == Mode.AUTONOMOUS){
            ColonyBotBrain.step();
        }else{
            actSerpulo();
            maybeRelease();
        }
        refreshAlphaLine();
    }

    private static void actSerpulo(){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null){
            phase = "pas de cœur";
            return;
        }
        // Une seule action par passage : d'abord le cœur, ensuite l'énergie, ensuite les usines.
        if(stepDrills(Items.copper, 3)){
            phase = "forage cuivre";
            return;
        }
        if(stepLink(Items.copper)){
            phase = "flux cuivre";
            return;
        }
        if(stepDrills(Items.lead, 2)){
            phase = "forage plomb";
            return;
        }
        if(stepLink(Items.lead)){
            phase = "flux plomb";
            return;
        }
        if(!ColonyMason.hasBlock(Blocks.graphitePress) && ColonyMason.placeable(Blocks.graphitePress)){
            phase = "graphite";
            placeNearOre(Blocks.graphitePress, Items.coal, 0);
            return;
        }
        if(!ColonyMason.hasBlock(Blocks.siliconSmelter) && ColonyMason.placeable(Blocks.siliconSmelter)
            && ColonyMason.orePresent(Items.sand, 40) && ColonyMason.orePresent(Items.coal, 40)){
            phase = "silicium";
            placeNearOre(Blocks.siliconSmelter, Items.sand, 0);
            return;
        }
        Building press = ColonyMason.first(Blocks.graphitePress);
        Building smelter = ColonyMason.first(Blocks.siliconSmelter);
        if(smelter != null){
            unclog(smelter, Items.sand, Items.coal);
            // Un convoyeur de charbon qui longe le presse reçoit du graphite et bouche le four.
            silenceLeak(smelter, Items.coal, Blocks.graphitePress);
        }
        Building anchor = smelter != null ? smelter : press;
        if(anchor != null && ColonyMason.count(Blocks.combustionGenerator) < 2 && ColonyMason.placeable(Blocks.combustionGenerator)){
            phase = "énergie";
            if(placeGenerator(anchor)) return;
        }
        if(anchor != null && ColonyMason.count(Blocks.powerNode) < 1 && ColonyMason.placeable(Blocks.powerNode)){
            phase = "énergie";
            if(placeNode(anchor)) return;
        }
        relinkAll();
        if(stepDrills(Items.coal, 4)){
            phase = "forage charbon";
            return;
        }
        if(stepDrills(Items.sand, 3)){
            phase = "forage sable";
            return;
        }
        if(press != null && !fed(press, Items.coal)){
            phase = "flux graphite";
            int before = ColonyMason.directPlaced();
            feed(Items.coal, press, (press.rotation + 1) & 3, 1);
            if(ColonyMason.directPlaced() > before || fed(press, Items.coal)) return;
        }
        if(smelter != null && !fed(smelter, Items.coal)){
            phase = "flux silicium";
            int before = ColonyMason.directPlaced();
            feed(Items.coal, smelter, 0, 1);
            if(ColonyMason.directPlaced() > before || fed(smelter, Items.coal)) return;
        }
        if(smelter != null && !fed(smelter, Items.sand)){
            phase = "flux silicium";
            int before = ColonyMason.directPlaced();
            feed(Items.sand, smelter, (smelter.rotation + 3) & 3, 1);
            if(ColonyMason.directPlaced() > before || fed(smelter, Items.sand)) return;
        }
        if(stepFeedGenerators()){
            phase = "énergie";
            return;
        }
        if(press != null && !outputReaches(press, Items.graphite) && pressExportTries < 4){
            pressExportTries++;
            phase = "flux graphite";
            exportOutput(press, Items.graphite, 1);
            return;
        }
        if(smelter != null && !outputReaches(smelter, Items.silicon) && siliconExportTries < 2){
            siliconExportTries++;
            phase = "flux silicium";
            exportOutput(smelter, Items.silicon, 1);
            return;
        }
        if(ColonyMason.count(Blocks.duo) < 2){
            phase = "défense";
            ensureDefense(core, 1);
            return;
        }
        if(ColonyMason.configuredFactories() < 1 || (ColonyMason.count(Blocks.airFactory) > 0 && ColonyMason.count(Blocks.groundFactory) < 1
            && ColonyMason.canAfford(Blocks.groundFactory))){
            phase = "usines";
            if(ensureFactory(smelter, core, 1) < 1) return;
        }
        configureFactories();
        if(branchToFactory(ColonyMason.first(Blocks.airFactory), Items.silicon)){
            phase = "flux usine";
            return;
        }
        phase = "entretien";
    }

    static void silenceLeak(Building consumer, Item item, Block avoid){
        if(consumer == null || Vars.world == null || isAutonomous()) return;
        int size = consumer.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = consumer.tileX() + o + dx;
                int y = consumer.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + (d == 0 ? 1 : d == 2 ? -1 : 0);
                    int ny = y + (d == 1 ? 1 : d == 3 ? -1 : 0);
                    Building b = Vars.world.build(nx, ny);
                    if(b == null || !ColonyMason.isBelt(b.block)) continue;
                    if(b.rotation != ((d + 2) & 3)) continue;
                    if(ColonyMason.lane(nx, ny) != item.id) continue;
                    if(!runsBeside(nx, ny, avoid, 12)) continue;
                    try{
                        b.tile.setBlock(b.block, b.team, d);
                    }catch(Throwable ignored){
                    }
                }
            }
        }
    }

    /** Un ingrédient ne doit pas remplir le four et bloquer l'autre. */
    static void unclog(Building building, Item flooded, Item needed){
        if(isAutonomous() || building == null || building.items == null || flooded == null || needed == null) return;
        int cap = Math.max(1, building.block.itemCapacity);
        if(building.items.get(flooded) >= cap - 1 && building.items.get(needed) == 0){
            building.items.remove(flooded, Math.max(1, building.items.get(flooded) / 2));
        }
    }

    static boolean stepDrills(Item item, int target){
        int before = ColonyMason.countDrillsFor(item);
        if(before >= target || before >= cap(item)) return false;
        int beforePlans = ColonyMason.plansQueued();
        return ensureDrills(item, target, 1) < 1
            && (ColonyMason.countDrillsFor(item) > before || ColonyMason.plansQueued() > beforePlans);
    }

    static boolean stepLink(Item item){
        if(item == null) return false;
        Building drill = unbelted(item);
        if(drill == null) return false;
        return ColonyMason.connectDrill(drill, item);
    }

    static boolean stepFeedGenerators(){
        if(Groups.build == null) return false;
        for(Building b : Groups.build){
            if(b == null || b.team != ColonyMason.team() || b.block != Blocks.combustionGenerator) continue;
            if(fed(b, Items.coal)) continue;
            int before = ColonyMason.directPlaced() + ColonyMason.plansQueued();
            for(int s = 0; s < 4; s++){
                feed(Items.coal, b, s, 1);
                if((ColonyMason.directPlaced() + ColonyMason.plansQueued()) > before || fed(b, Items.coal)){
                    return true;
                }
            }
        }
        return false;
    }

    static boolean placeGenerator(Building anchor){
        int[][] offs = {{-4, 0}, {-4, 1}, {-5, 0}, {-3, -2}, {-6, 1}, {0, -4}, {4, 0}};
        for(int i = 0; i < offs.length; i++){
            int x = anchor.tileX() + offs[i][0];
            int y = anchor.tileY() + offs[i][1];
            if(!ColonyMason.canAfford(Blocks.combustionGenerator)) return false;
            if(ColonyMason.placeBlock(Blocks.combustionGenerator, x, y, 0)) return true;
        }
        int[] spot = ColonyMason.findSpot(Blocks.combustionGenerator, anchor.tileX() - 4, anchor.tileY(), 8, false);
        return spot != null && ColonyMason.placeBlock(Blocks.combustionGenerator, spot[0], spot[1], 0);
    }

    static boolean placeNode(Building anchor){
        int[][] offs = {{-4, -2}, {-3, 2}, {-5, -1}, {-2, -3}, {-6, -2}, {-4, 3}, {2, -4}};
        for(int i = 0; i < offs.length; i++){
            int x = anchor.tileX() + offs[i][0];
            int y = anchor.tileY() + offs[i][1];
            if(ColonyMason.placeBlock(Blocks.powerNode, x, y, 0)){
                Building node = Vars.world.build(x, y);
                if(node != null) ColonyMason.relink(node);
                return true;
            }
        }
        int[] spot = ColonyMason.findSpot(Blocks.powerNode, anchor.tileX() - 3, anchor.tileY(), 6, false);
        if(spot == null) return false;
        if(!ColonyMason.placeBlock(Blocks.powerNode, spot[0], spot[1], 0)) return false;
        Building node = Vars.world.build(spot[0], spot[1]);
        if(node != null) ColonyMason.relink(node);
        return true;
    }

    private static int ensureDrills(Item item, int target, int budget){
        if(budget <= 0 || item == null || !ColonyMason.orePresent(item, 80)) return budget;
        Drill drill = drillFor(item);
        if(drill == null) return budget;
        while(budget > 0 && ColonyMason.countDrillsFor(item) < target && ColonyMason.countDrillsFor(item) < cap(item)){
            int[] spot = ColonyMason.findDrillSpot(drill, item, 36);
            if(spot == null) spot = ColonyMason.findDrillSpot(drill, item, 56);
            if(spot == null) spot = ColonyMason.findDrillSpot(drill, item, 80);
            if(spot == null) break;
            if(!ColonyMason.canAfford(drill)) break;
            if(!ColonyMason.placeDrill(drill, spot[0], spot[1], item)) break;
            budget--;
        }
        return budget;
    }

    /** Pose un générateur directement collé à une foreuse de charbon : zéro convoyeur, énergie garantie. */
    static boolean placeGeneratorOnCoal(){
        if(!ColonyMason.placeable(Blocks.combustionGenerator) || !ColonyMason.canAfford(Blocks.combustionGenerator)) return false;
        if(Groups.build == null) return false;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b == null || b.team != team || !(b.block instanceof Drill)) continue;
            if(ColonyMason.drillItem(b) != Items.coal) continue;
            if(touchesBlock(b, Blocks.combustionGenerator) || hasAnyBelt(b, Items.coal)) continue;
            int size = Math.max(1, b.block.size);
            for(int side = 0; side < 4; side++){
                for(int along = 0; along < size; along++){
                    int[] cell = ColonyMason.outside(b, side, along);
                    if(cell == null) continue;
                    if(ColonyMason.placeBlock(Blocks.combustionGenerator, cell[0], cell[1], 0)){
                        Building gen = Vars.world.build(cell[0], cell[1]);
                        if(gen != null) ensurePowerReach(gen);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Connecte une foreuse supplémentaire (encore sans convoyeur) vers le consommateur ou sa ligne d'entrée. */
    static boolean feedExtra(Item item, Building consumer){
        if(item == null || consumer == null) return false;
        Building drill = unbelted(item);
        if(drill == null) return false;
        int[] start = outputCell(drill, item);
        if(start == null) return false;
        int prefer = rotTowardTile(consumer.tileX(), consumer.tileY(), drill.tileX(), drill.tileY());
        int[] trySides = { prefer, (prefer + 1) & 3, (prefer + 3) & 3, (prefer + 2) & 3 };
        for(int i = 0; i < trySides.length; i++){
            int[] cell = freeSide(consumer, trySides[i]);
            if(cell == null) continue;
            int face = rotTowardTile(cell[0], cell[1], consumer.tileX(), consumer.tileY());
            if(ColonyMason.routeOnto(item, start[0], start[1], cell[0], cell[1], face)) return true;
        }
        int[] belt = ColonyMason.findNearestBelt(item, drill.tileX(), drill.tileY(), 14);
        if(belt != null){
            for(int d = 0; d < 4; d++){
                int ax = belt[0] + dx(d), ay = belt[1] + dy(d);
                if(Vars.world.build(ax, ay) != null) continue;
                int face = rotTowardTile(ax, ay, belt[0], belt[1]);
                if(ColonyMason.routeOnto(item, start[0], start[1], ax, ay, face)) return true;
            }
        }
        return false;
    }

    /** Branche un bâtiment (tourelle ou usine) en piquant sur le convoyeur du même item le plus proche. */
    static boolean tapBeltToBuilding(Item item, Building target, int maxDist){
        if(item == null || target == null || !ColonyMason.placeable(Blocks.router)) return false;
        if(fed(target, item)) return false;
        int[] belt = ColonyMason.findNearestBelt(item, target.tileX(), target.tileY(), maxDist);
        if(belt == null) return false;
        int side = rotTowardTile(target.tileX(), target.tileY(), belt[0], belt[1]);
        int[] dest = null;
        for(int t = 0; t < 4 && dest == null; t++){
            dest = freeSide(target, (side + t) & 3);
        }
        if(dest == null) return false;
        // Trouver une case libre à côté du convoyeur pour démarrer la dérivation après le routeur
        int[] start = null;
        int bestD = Integer.MAX_VALUE;
        for(int d = 0; d < 4; d++){
            int nx = belt[0] + dx(d), ny = belt[1] + dy(d);
            if(Vars.world.build(nx, ny) != null) continue;
            int dist = Math.abs(nx - dest[0]) + Math.abs(ny - dest[1]);
            if(dist < bestD){
                bestD = dist;
                start = new int[]{nx, ny};
            }
        }
        if(start == null) return false;
        if(!ColonyMason.tapRouter(belt[0], belt[1], item)) return false;
        int face = rotTowardTile(dest[0], dest[1], target.tileX(), target.tileY());
        return ColonyMason.routeOnto(item, start[0], start[1], dest[0], dest[1], face);
    }

    /** Relie directement le four à silicium à l'usine aérienne/terrestre s'ils ne sont pas encore connectés. */
    static boolean connectFactoryToSmelter(Building factory, Building smelter){
        if(factory == null || smelter == null || Items.silicon == null) return false;
        if(fed(factory, Items.silicon)) return false;
        int fSide = rotTowardTile(factory.tileX(), factory.tileY(), smelter.tileX(), smelter.tileY());
        int[] into = null;
        for(int t = 0; t < 4 && into == null; t++){
            into = freeSide(factory, (fSide + t) & 3);
        }
        if(into == null) return false;
        int sSide = rotTowardTile(smelter.tileX(), smelter.tileY(), factory.tileX(), factory.tileY());
        int face = rotTowardTile(into[0], into[1], factory.tileX(), factory.tileY());
        for(int t = 0; t < 4; t++){
            int side = (sSide + t) & 3;
            for(int along = 0; along < Math.max(1, smelter.block.size); along++){
                int[] from = ColonyMason.outside(smelter, side, along);
                if(from == null || Vars.world.build(from[0], from[1]) != null) continue;
                if(ColonyMason.routeOnto(Items.silicon, from[0], from[1], into[0], into[1], face)){
                    return true;
                }
            }
        }
        return false;
    }

    private static int linkLoose(Item item, int budget){
        if(budget <= 0 || item == null || Groups.build == null) return budget;
        ArrayList<Building> drills = new ArrayList<Building>();
        for(Building b : Groups.build){
            if(b != null && b.team == ColonyMason.team() && b.block instanceof Drill && ColonyMason.drillItem(b) == item){
                drills.add(b);
            }
        }
        for(int i = 0; i < drills.size() && budget > 0; i++){
            Building drill = drills.get(i);
            if(ColonyMason.drillLinked(drill, item)) continue;
            if(hasAnyBelt(drill, item)) continue;
            if(ColonyMason.connectDrill(drill, item)) budget--;
        }
        return budget;
    }

    static int feed(Item item, Building consumer, int side, int budget){
        if(budget <= 0 || consumer == null || item == null) return budget;
        if(fed(consumer, item)) return budget;
        Building drill = unbelted(item);
        if(drill == null){
            int limit = consumer.block == Blocks.combustionGenerator ? cap(item) + 2 : cap(item);
            if(ColonyMason.countDrillsFor(item) >= limit) return budget;
            Drill type = drillFor(item);
            if(type == null || !ColonyMason.canAfford(type)) return budget;
            int[] spot = ColonyMason.findDrillSpot(type, item, consumer.tileX(), consumer.tileY(), 16);
            if(spot == null || !ColonyMason.placeDrill(type, spot[0], spot[1], item)) return budget;
            budget--;
            drill = Vars.world.build(spot[0], spot[1]);
        }
        if(drill == null || budget < 0) return budget;
        // Choisir en priorité le côté du consommateur qui fait face à la foreuse ! (Évite les détours/jonctions spaghetti)
        int preferSide = rotTowardTile(consumer.tileX(), consumer.tileY(), drill.tileX(), drill.tileY());
        int[] cell = null;
        int[] trySides = { preferSide, side & 3, (preferSide + 1) & 3, (preferSide + 3) & 3, (preferSide + 2) & 3 };
        for(int i = 0; i < trySides.length && cell == null; i++){
            cell = freeSide(consumer, trySides[i]);
        }
        if(cell == null) return budget;
        int[] start = outputCell(drill, item);
        if(start == null) return budget;
        int face = rotTowardTile(cell[0], cell[1], consumer.tileX(), consumer.tileY());
        if(ColonyMason.routeOnto(item, start[0], start[1], cell[0], cell[1], face)) budget--;
        return budget;
    }

    static int exportOutput(Building crafter, Item product, int budget){
        if(budget <= 0 || crafter == null || product == null) return budget;
        if(outputReaches(crafter, product)) return budget;
        int size = Math.max(1, crafter.block.size);
        CoreBlock.CoreBuild core = ColonyMason.core();
        int prefer = core != null ? rotTowardTile(crafter.tileX(), crafter.tileY(), core.tileX(), core.tileY()) : crafter.rotation;
        for(int turn = 0; turn < 4; turn++){
            int side = (prefer + turn) & 3;
            for(int along = 0; along < size; along++){
                int[] cell = ColonyMason.outside(crafter, side, along);
                if(cell == null) continue;
                if(Vars.world.build(cell[0], cell[1]) != null) continue;
                int existingLane = ColonyMason.lane(cell[0], cell[1]);
                if(existingLane >= 0 && existingLane != product.id) continue;
                if(hasIncomingOtherBelt(cell[0], cell[1], product.id)) continue;
                if(ColonyMason.routeToCore(product, cell[0], cell[1]) || ColonyMason.extendToCore(product, cell[0], cell[1])){
                    budget--;
                    return budget;
                }
            }
        }
        return budget;
    }

    private static boolean hasIncomingOtherBelt(int x, int y, int productId){
        for(int d = 0; d < 4; d++){
            int nx = x + dx(d), ny = y + dy(d);
            Building nb = Vars.world.build(nx, ny);
            if(nb != null && ColonyMason.isBelt(nb.block)){
                if(nx + dx(nb.rotation) == x && ny + dy(nb.rotation) == y){
                    int l = ColonyMason.lane(nx, ny);
                    if(l >= 0 && l != productId) return true;
                }
            }
        }
        return false;
    }

    static boolean outputReaches(Building crafter, Item product){
        if(crafter == null || product == null || crafter.block == null) return false;
        int size = crafter.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = crafter.tileX() + o + dx;
                int y = crafter.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + (d == 0 ? 1 : d == 2 ? -1 : 0);
                    int ny = y + (d == 1 ? 1 : d == 3 ? -1 : 0);
                    if(ColonyMason.lane(nx, ny) == product.id && followsCore(nx, ny)) return true;
                }
            }
        }
        return false;
    }

    private static boolean followsCore(int x, int y){
        return followsCore(x, y, 0);
    }

    private static boolean followsCore(int x, int y, int guard){
        if(guard > 80 || Vars.world == null) return false;
        Building b = Vars.world.build(x, y);
        if(b == null) return false;
        if(b.block instanceof CoreBlock) return true;
        if(ColonyMason.isRouter(b.block) || ColonyMason.isJunction(b.block)){
            for(int d = 0; d < 4; d++){
                int nx = x + dx(d), ny = y + dy(d);
                CoreBlock.CoreBuild core = ColonyMason.core();
                if(core != null && coreCovers(core, nx, ny)) return true;
                Building n = Vars.world.build(nx, ny);
                if(n != null && ColonyMason.isBelt(n.block)){
                    int back = (n.rotation + 2) & 3;
                    if(nx + dx(back) == x && ny + dy(back) == y && followsCore(nx, ny, guard + 1)) return true;
                }
            }
            return false;
        }
        if(!ColonyMason.isBelt(b.block)) return false;
        for(int step = 0; step < 80; step++){
            if(Vars.world == null) return false;
            b = Vars.world.build(x, y);
            if(b == null) return false;
            if(b.block instanceof CoreBlock) return true;
            if(ColonyMason.isRouter(b.block) || ColonyMason.isJunction(b.block)){
                return followsCore(x, y, guard + 1);
            }
            if(!ColonyMason.isBelt(b.block)) return false;
            int nx = x + (b.rotation == 0 ? 1 : b.rotation == 2 ? -1 : 0);
            int ny = y + (b.rotation == 1 ? 1 : b.rotation == 3 ? -1 : 0);
            CoreBlock.CoreBuild core = ColonyMason.core();
            if(core != null && coreCovers(core, nx, ny)) return true;
            x = nx;
            y = ny;
        }
        return false;
    }

    private static boolean coreCovers(CoreBlock.CoreBuild core, int x, int y){
        int size = core.block.size;
        int o = -(size - 1) / 2;
        int tx = x - core.tileX() - o;
        int ty = y - core.tileY() - o;
        return tx >= 0 && ty >= 0 && tx < size && ty < size;
    }

    /** Côté de sortie libre : l'unité doit pouvoir quitter l'usine. */
    static int openFront(Block block, int x, int y){
        if(block == null || Vars.world == null) return -1;
        int size = block.size;
        int o = -(size - 1) / 2;
        int left = x + o;
        int bottom = y + o;
        int best = -1;
        int bestFree = -1;
        int[] order = {1, 2, 0, 3};
        for(int i = 0; i < order.length; i++){
            int rot = order[i];
            int free = 0;
            for(int k = 0; k < size; k++){
                int fx;
                int fy;
                if(rot == 0){
                    fx = left + size;
                    fy = bottom + k;
                }else if(rot == 1){
                    fx = left + k;
                    fy = bottom + size;
                }else if(rot == 2){
                    fx = left - 1;
                    fy = bottom + k;
                }else{
                    fx = left + k;
                    fy = bottom - 1;
                }
                if(Vars.world.tile(fx, fy) == null) continue;
                Building b = Vars.world.build(fx, fy);
                if(b == null) free++;
            }
            if(free > bestFree){
                bestFree = free;
                best = rot;
            }
        }
        return bestFree > 0 ? best : -1;
    }

    /** Routeur sur une ligne qui va déjà au cœur, collé à l'usine, pour qu'elle reçoive sa part. */
    static boolean branchToFactory(Building factory, Item item){
        if(factory == null || item == null || factory.block == null) return false;
        if(!ColonyMason.placeable(Blocks.router)) return false;
        if(factory.items != null && factory.items.get(item) > 0) return false;
        if(routerTouches(factory, item)) return false;
        int size = factory.block.size;
        int o = -(size - 1) / 2;
        int best = Integer.MAX_VALUE;
        int bx = -1, by = -1;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = factory.tileX() + o + dx;
                int y = factory.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + dx(d), ny = y + dy(d);
                    if(!routerSite(nx, ny, item, factory)) continue;
                    int dist = Math.abs(nx - factory.tileX()) + Math.abs(ny - factory.tileY());
                    if(dist < best){
                        best = dist;
                        bx = nx;
                        by = ny;
                    }
                }
            }
        }
        if(bx < 0) return false;
        return ColonyMason.tapRouter(bx, by, item);
    }

    private static boolean routerTouches(Building factory, Item item){
        int size = factory.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = factory.tileX() + o + dx;
                int y = factory.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + dx(d), ny = y + dy(d);
                    Building b = Vars.world == null ? null : Vars.world.build(nx, ny);
                    if(b != null && ColonyMason.isRouter(b.block) && ColonyMason.lane(nx, ny) == item.id) return true;
                }
            }
        }
        return false;
    }

    /**
     * Pique une ligne déjà alimentée par une foreuse pour en donner une part au bâtiment,
     * sans mélanger un autre item. Le convoyeur d'arrivée regarde le bâtiment : il ne peut pas
     * recracher le produit dans la ligne.
     */
    private static boolean divertTo(Building consumer, Item item){
        if(consumer == null || item == null || consumer.block == null || Vars.world == null) return false;
        if(fed(consumer, item) || divertTries >= 3 || facing(consumer, item)) return false;
        int size = consumer.block.size;
        int o = -(size - 1) / 2;
        int best = Integer.MAX_VALUE;
        int beltX = -1, beltY = -1, spurX = -1, spurY = -1, face = 0;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = consumer.tileX() + o + dx;
                int y = consumer.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    if(d == consumer.rotation) continue;
                    int ox = x + dx(d), oy = y + dy(d);
                    if(Vars.world.build(ox, oy) != null) continue;
                    for(int s = 0; s < 4; s++){
                        int bx = ox + dx(s), by = oy + dy(s);
                        if(bx == x && by == y) continue;
                        if(!canTap(bx, by, item, false)) continue;
                        int dist = Math.abs(bx - ox) + Math.abs(by - oy);
                        if(dist < best){
                            best = dist;
                            beltX = bx;
                            beltY = by;
                            spurX = ox;
                            spurY = oy;
                            face = (d + 2) & 3;
                        }
                    }
                }
            }
        }
        if(beltX < 0) return false;
        divertTries++;
        if(!ColonyMason.tapRouter(beltX, beltY, item)) return false;
        ColonyMason.spur(item, spurX, spurY, face);
        return true;
    }

    /** Le routeur ne doit pas pouvoir verser cet item dans une autre ligne. */
    private static boolean routerSite(int x, int y, Item item, Building factory){
        return canTap(x, y, item, true, factory);
    }

    private static boolean canTap(int x, int y, Item item, boolean needCore){
        return canTap(x, y, item, needCore, null);
    }

    private static boolean canTap(int x, int y, Item item, boolean needCore, Building ignore){
        if(Vars.world == null || ColonyMason.lane(x, y) != item.id) return false;
        Building belt = Vars.world.build(x, y);
        if(belt == null || !ColonyMason.isBelt(belt.block)) return false;
        if(needCore && !followsCore(x, y)) return false;
        int fx = x + dx(belt.rotation), fy = y + dy(belt.rotation);
        Building forward = Vars.world.build(fx, fy);
        boolean forwardOk = (forward != null && ColonyMason.isBelt(forward.block) && ColonyMason.lane(fx, fy) == item.id)
            || (forward != null && forward.block instanceof CoreBlock);
        if(!forwardOk) return false;
        for(int d = 0; d < 4; d++){
            int nx = x + dx(d), ny = y + dy(d);
            Building n = Vars.world.build(nx, ny);
            if(n == null || n == ignore || sameBuilding(n, ignore)) continue;
            if(ColonyMason.isBelt(n.block)){
                int lane = ColonyMason.lane(nx, ny);
                if(lane >= 0 && lane != item.id && beltAcceptsFrom(n, x, y)) return false;
            }else if(n.block instanceof Drill){
                Item mined = ColonyMason.drillItem(n);
                if(mined != null && mined != item) return false;
            }else if(n.block instanceof GenericCrafter){
                GenericCrafter gc = (GenericCrafter)n.block;
                if(gc.outputItem != null && gc.outputItem.item != null && gc.outputItem.item != item) return false;
            }
        }
        return true;
    }

    private static boolean facing(Building consumer, Item item){
        if(consumer == null || item == null || consumer.block == null) return false;
        int size = consumer.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = consumer.tileX() + o + dx;
                int y = consumer.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + dx(d), ny = y + dy(d);
                    Building b = Vars.world == null ? null : Vars.world.build(nx, ny);
                    if(b != null && ColonyMason.isBelt(b.block) && ColonyMason.lane(nx, ny) == item.id
                        && nx + dx(b.rotation) == x && ny + dy(b.rotation) == y) return true;
                }
            }
        }
        return false;
    }

    private static boolean sameBuilding(Building a, Building b){
        return a != null && b != null && a == b;
    }

    /** Vrai si le convoyeur accepte un item venant de (sx, sy) : dos ou côté, pas la face. */
    private static boolean beltAcceptsFrom(Building belt, int sx, int sy){
        int rel = sx == belt.tileX() ? (sy > belt.tileY() ? 3 : 1) : (sx > belt.tileX() ? 2 : 0);
        int diff = Math.abs(rel - belt.rotation);
        return diff == 0 || diff % 2 == 1;
    }

    private static int ensureGenerators(Building anchor, int target, int budget){
        if(budget <= 0 || !ColonyMason.placeable(Blocks.combustionGenerator)) return budget;
        while(budget > 0 && ColonyMason.count(Blocks.combustionGenerator) < target){
            int px = anchor != null ? anchor.tileX() : ColonyMason.core().tileX();
            int py = anchor != null ? anchor.tileY() : ColonyMason.core().tileY();
            int[] spot = ColonyMason.findSpot(Blocks.combustionGenerator, px + 3, py, 8, false);
            if(spot == null || !ColonyMason.canAfford(Blocks.combustionGenerator)) break;
            if(!ColonyMason.placeBlock(Blocks.combustionGenerator, spot[0], spot[1], 0)) break;
            budget--;
        }
        return budget;
    }

    private static void feedGenerators(int budget){
        if(Groups.build == null || budget <= 0) return;
        for(Building b : Groups.build){
            if(budget <= 0) return;
            if(b == null || b.team != ColonyMason.team() || b.block != Blocks.combustionGenerator) continue;
            if(fed(b, Items.coal)) continue;
            budget = feed(Items.coal, b, 0, budget);
        }
    }

    private static int ensureNode(Building anchor, int budget){
        if(budget <= 0 || anchor == null || !ColonyMason.placeable(Blocks.powerNode)) return budget;
        if(ColonyMason.count(Blocks.powerNode) >= 1){
            relinkAll();
            if(ColonyMason.count(Blocks.powerNode) >= 2) return budget;
        }
        int[] spot = ColonyMason.findSpot(Blocks.powerNode, anchor.tileX(), anchor.tileY() - 2, 6, false);
        if(spot != null && ColonyMason.canAfford(Blocks.powerNode) && ColonyMason.placeBlock(Blocks.powerNode, spot[0], spot[1], 0)){
            budget--;
        }
        relinkAll();
        return budget;
    }

    /** Un nœud intermédiaire si l'usine est hors de portée du réseau déjà posé. */
    static void ensurePowerReach(Building target){
        if(target == null || !ColonyMason.placeable(Blocks.powerNode)) return;
        if(!(Blocks.powerNode instanceof PowerNode)) return;
        relinkAll();
        PowerNode pn = (PowerNode)Blocks.powerNode;
        float reach = pn.laserRange * Vars.tilesize;
        // Déjà alimenté par un réseau qui produit de l'énergie ?
        if(target.power != null && target.power.graph != null && target.power.graph.getLastPowerProduced() > 0.01f){
            return;
        }
        if(ColonyMason.hasQueued(Blocks.powerNode)){
            return;
        }
        // Chercher le PowerNode le plus proche appartenant à un réseau qui produit de l'énergie (ou un générateur)
        final Building[] bestPowered = {null};
        final float[] bestPoweredDst = {Float.MAX_VALUE};
        final Building[] bestAnyNode = {null};
        final float[] bestAnyDst = {Float.MAX_VALUE};
        ColonyMason.eachPlaced(b -> {
            if(b == target) return;
            float d = b.dst(target);
            if(b.block instanceof PowerNode){
                if(d < bestAnyDst[0]){
                    bestAnyDst[0] = d;
                    bestAnyNode[0] = b;
                }
                if(b.power != null && b.power.graph != null && b.power.graph.getLastPowerProduced() > 0.01f && d < bestPoweredDst[0]){
                    bestPoweredDst[0] = d;
                    bestPowered[0] = b;
                }
            }else if(b.block == Blocks.combustionGenerator && d < bestPoweredDst[0]){
                bestPoweredDst[0] = d;
                bestPowered[0] = b;
            }
        });
        Building src = bestPowered[0] != null ? bestPowered[0] : bestAnyNode[0];
        if(src == null){
            placeNode(target);
            relinkAll();
            return;
        }
        float dTiles = (float)Math.hypot(target.tileX() - src.tileX(), target.tileY() - src.tileY());
        if(src.block instanceof PowerNode && dTiles <= pn.laserRange + 0.25f){
            relinkAll();
            return;
        }
        // Chaînage propre par sauts de <= 5 tuiles (portée PowerNode = 6 tuiles)
        float step = Math.min(5.0f, Math.max(2.0f, dTiles - 1.5f));
        int nx = src.tileX() + Math.round((target.tileX() - src.tileX()) * (step / Math.max(1f, dTiles)));
        int ny = src.tileY() + Math.round((target.tileY() - src.tileY()) * (step / Math.max(1f, dTiles)));
        int[] spot = ColonyMason.findSpot(Blocks.powerNode, nx, ny, 2, false);
        if(spot == null) spot = ColonyMason.findSpot(Blocks.powerNode, nx, ny, 3, true);
        if(spot != null && ColonyMason.canAfford(Blocks.powerNode)){
            ColonyMason.placeBlock(Blocks.powerNode, spot[0], spot[1], 0);
        }
        relinkAll();
    }

    static void relinkAll(){
        if(Groups.build == null) return;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block instanceof PowerNode){
                ColonyMason.relink(b);
            }
        }
    }

    private static int ensureDefense(CoreBlock.CoreBuild core, int budget){
        if(budget <= 0 || !ColonyMason.placeable(Blocks.duo)) return budget;
        float[] aim = threatPoint(core);
        int rot = rotTowardTile(core.tileX(), core.tileY(), Math.round(aim[0]), Math.round(aim[1]));
        while(budget > 0 && ColonyMason.count(Blocks.duo) < 2){
            int tx = core.tileX() + dx(rot) * (7 + ColonyMason.count(Blocks.duo) * 2);
            int ty = core.tileY() + dy(rot) * (7 + ColonyMason.count(Blocks.duo) * 2);
            int[] spot = ColonyMason.findSpot(Blocks.duo, tx, ty, 4, false);
            if(spot == null){
                spot = ColonyMason.findSpot(Blocks.duo, tx, ty, 6, true);
            }
            if(spot == null || !ColonyMason.canAfford(Blocks.duo)) break;
            if(!ColonyMason.placeBlock(Blocks.duo, spot[0], spot[1], rot)) break;
            budget--;
            Building duo = Vars.world.build(spot[0], spot[1]);
            if(duo != null){
                budget = feed(Items.copper, duo, (rot + 2) & 3, budget);
            }
        }
        if(budget > 0 && ColonyMason.placeable(Blocks.copperWall) && ColonyMason.count(Blocks.copperWall) < 4){
            int tx = core.tileX() + dx(rot) * 10;
            int ty = core.tileY() + dy(rot) * 10;
            int[] spot = ColonyMason.findSpot(Blocks.copperWall, tx, ty, 3, false);
            if(spot != null && ColonyMason.canAfford(Blocks.copperWall) && ColonyMason.placeBlock(Blocks.copperWall, spot[0], spot[1], 0)){
                budget--;
            }
        }
        return budget;
    }

    /** Usine collée à une ligne du bon item qui va déjà au cœur, sur un tronçon qu'un routeur peut piquer. */
    static int[] spotOnFlow(Block block, Item item){
        if(block == null || item == null || Vars.world == null) return null;
        CoreBlock.CoreBuild core = ColonyMason.core();
        int best = Integer.MAX_VALUE;
        int[] found = null;
        for(int y = 0; y < Vars.world.height(); y++){
            for(int x = 0; x < Vars.world.width(); x++){
                if(!canTap(x, y, item, true)) continue;
                int[] spot = ColonyMason.spotTouching(block, x, y);
                if(spot == null) continue;
                int dist = core == null ? 0 : Math.abs(spot[0] - core.tileX()) + Math.abs(spot[1] - core.tileY());
                if(dist < best){
                    best = dist;
                    found = spot;
                }
            }
        }
        return found;
    }

    private static int ensureFactory(Building smelter, CoreBlock.CoreBuild core, int budget){
        if(budget <= 0) return budget;
        Block block = ColonyMason.placeable(Blocks.airFactory) ? Blocks.airFactory
            : ColonyMason.placeable(Blocks.groundFactory) ? Blocks.groundFactory : null;
        if(block == null || ColonyMason.count(block) >= 1){
            if(ColonyMason.placeable(Blocks.groundFactory) && ColonyMason.count(Blocks.groundFactory) < 1
                && ColonyMason.count(Blocks.airFactory) >= 1 && ColonyMason.canAfford(Blocks.groundFactory)){
                block = Blocks.groundFactory;
            }else if(ColonyMason.count(Blocks.airFactory) + ColonyMason.count(Blocks.groundFactory) >= 1){
                return budget;
            }else{
                return budget;
            }
        }
        if(!ColonyMason.canAfford(block)) return budget;
        int px = smelter != null ? smelter.tileX() : core.tileX();
        int py = smelter != null ? smelter.tileY() + 4 : core.tileY() + 6;
        Item flowItem = block == Blocks.airFactory ? Items.silicon : Items.lead;
        int[] spot = spotOnFlow(block, flowItem);
        if(spot == null) spot = ColonyMason.findSpot(block, px, py, 10, false);
        if(spot == null) return budget;
        int rot = openFront(block, spot[0], spot[1]);
        if(rot < 0) rot = smelter != null ? (smelter.rotation + 2) & 3 : 1;
        if(!ColonyMason.placeBlock(block, spot[0], spot[1], rot)) return budget;
        budget--;
        Building factory = Vars.world.build(spot[0], spot[1]);
        if(factory != null && smelter != null && smelter.block instanceof GenericCrafter){
            int side = (smelter.rotation + 2) & 3;
            int[] from = ColonyMason.outside(smelter, side, Math.max(0, smelter.block.size / 2));
            int[] into = ColonyMason.outside(factory, (rot + 2) & 3, 1);
            if(from != null && into != null && Items.silicon != null){
                ColonyMason.routeOnto(Items.silicon, from[0], from[1], into[0], into[1],
                    rotTowardTile(into[0], into[1], factory.tileX(), factory.tileY()));
            }
            branchToFactory(factory, block == Blocks.groundFactory ? Items.lead : Items.silicon);
            ensurePowerReach(factory);
            if(block == Blocks.groundFactory){
                feed(Items.lead, factory, (rot + 1) & 3, budget);
            }
        }
        configureFactories();
        return budget;
    }

    static void configureFactories(){
        if(Groups.build == null) return;
        int monos = countUnits(UnitTypes.mono);
        int flares = countUnits(UnitTypes.flare);
        int daggers = countUnits(UnitTypes.dagger);
        for(Building b : Groups.build){
            if(!(b instanceof UnitFactory.UnitFactoryBuild)) continue;
            if(b.team != ColonyMason.team()) continue;
            UnitFactory.UnitFactoryBuild uf = (UnitFactory.UnitFactoryBuild)b;
            UnitFactory fact = (UnitFactory)b.block;
            UnitType want;
            if(b.block == Blocks.airFactory){
                // Flare : seulement du silicium. Mono ensuite, s'il a aussi du plomb.
                boolean leadIn = fed(b, Items.lead);
                want = leadIn && monos < 2 && unitOk(UnitTypes.mono) ? UnitTypes.mono : UnitTypes.flare;
            }else if(b.block == Blocks.groundFactory){
                want = daggers < 6 && unitOk(UnitTypes.dagger) ? UnitTypes.dagger : UnitTypes.dagger;
            }else if(b.block == Blocks.shipFabricator){
                want = UnitTypes.elude;
            }else if(b.block == Blocks.tankFabricator){
                want = UnitTypes.stell;
            }else if(b.block == Blocks.mechFabricator){
                want = UnitTypes.merui;
            }else{
                continue;
            }
            int idx = planIndex(fact, want);
            if(idx < 0 && fact.plans.size > 0) idx = 0;
            if(idx >= 0 && uf.currentPlan != idx){
                try{
                    uf.configure(idx);
                }catch(Throwable ignored){
                }
            }
            flares = flares;
        }
    }

    private static int planIndex(UnitFactory fact, UnitType type){
        if(fact == null || type == null || fact.plans == null) return -1;
        if(!unitOk(type)) return -1;
        for(int i = 0; i < fact.plans.size; i++){
            if(fact.plans.get(i).unit == type) return i;
        }
        return -1;
    }

    private static boolean unitOk(UnitType type){
        if(type == null) return false;
        try{
            if(Vars.state != null && Vars.state.isCampaign()) return type.unlocked();
            return type.unlockedNow();
        }catch(Throwable t){
            return type.unlocked();
        }
    }

    private static int countUnits(UnitType type){
        if(Groups.unit == null || type == null) return 0;
        Team team = ColonyMason.team();
        int n = 0;
        for(Unit u : Groups.unit){
            if(u != null && !u.dead && u.team == team && u.type == type) n++;
        }
        return n;
    }

    private static boolean tryResearch(){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || core.items == null) return false;
        for(int i = 0; i < RESEARCH.length; i++){
            UnlockableContent content = RESEARCH[i];
            if(content == null || content.unlocked()) continue;
            TechNode node = content.techNode;
            if(node == null) continue;
            if(node.parent != null && !node.parent.content.unlocked()) continue;
            if(!objectivesMet(node)) continue;
            if(!affordResearch(node, core)) continue;
            spendResearch(node, core);
            Log.info("[colony-bridge] recherche : @", content.name);
            return true;
        }
        return false;
    }

    private static boolean objectivesMet(TechNode node){
        if(node.objectives == null) return true;
        for(int i = 0; i < node.objectives.size; i++){
            Objective o = node.objectives.get(i);
            if(o != null && !o.complete()) return false;
        }
        return true;
    }

    private static boolean affordResearch(TechNode node, CoreBlock.CoreBuild core){
        if(node.requirements == null) return true;
        for(int i = 0; i < node.requirements.length; i++){
            ItemStack req = node.requirements[i];
            if(req == null || req.item == null) continue;
            int done = node.finishedRequirements != null && i < node.finishedRequirements.length
                ? node.finishedRequirements[i].amount : 0;
            int left = Math.max(0, req.amount - done);
            int reserve = req.item == Items.copper ? 120 : req.item == Items.lead ? 80 : 0;
            if(core.items.get(req.item) - reserve < left) return false;
        }
        return true;
    }

    private static void spendResearch(TechNode node, CoreBlock.CoreBuild core){
        if(node.requirements != null){
            for(int i = 0; i < node.requirements.length; i++){
                ItemStack req = node.requirements[i];
                if(req == null || req.item == null) continue;
                int done = node.finishedRequirements != null && i < node.finishedRequirements.length
                    ? node.finishedRequirements[i].amount : 0;
                int left = Math.max(0, req.amount - done);
                if(left <= 0) continue;
                core.items.remove(req.item, left);
                noteSpend(req.item, left);
                if(node.finishedRequirements != null && i < node.finishedRequirements.length){
                    node.finishedRequirements[i].amount += left;
                }
            }
        }
        try{
            node.save();
        }catch(Throwable ignored){
        }
        node.content.unlock();
        TechNode parent = node.parent;
        while(parent != null){
            if(!parent.content.unlocked()) parent.content.unlock();
            parent = parent.parent;
        }
    }

    private static void maybeRelease(){
        if(!alphaDriving && !coreDriveWanted()) return;
        if(!bootstrapReady()) return;
        releaseCore(true);
        phase = "cœur rendu";
        Log.info("[colony-bridge] @ rendu au joueur", coreLabel());
    }

    public static boolean bootstrapReady(){
        if(!alphaAllowed) return false;
        if(ColonyPlanet.isErekir()){
            return minedAssist >= 40 || driveTicks > 45 * 60;
        }
        boolean copper = ColonyMason.countDrillsFor(Items.copper) >= 1 && anyLinked(Items.copper);
        boolean leadOk = !ColonyMason.orePresent(Items.lead, 36)
            || (ColonyMason.countDrillsFor(Items.lead) >= 1 && anyLinked(Items.lead));
        // Base de départ : flux vers le cœur, plus une usine si elle tourne,
        // sinon le presse et une défense (l'usine à unités vient après, sans garder Alpha).
        boolean factory = ColonyMason.configuredFactories() > 0;
        boolean press = !ColonyMason.placeable(Blocks.graphitePress) || ColonyMason.hasBlock(Blocks.graphitePress);
        boolean duo = !ColonyMason.placeable(Blocks.duo) || ColonyMason.hasBlock(Blocks.duo);
        return copper && leadOk && (factory || (press && duo));
    }

    private static boolean anyLinked(Item item){
        if(Groups.build == null) return false;
        for(Building b : Groups.build){
            if(b != null && b.block instanceof Drill && ColonyMason.drillItem(b) == item && ColonyMason.drillLinked(b, item)){
                return true;
            }
        }
        return false;
    }

    private static void maintainCore(){
        if(!coreDriveWanted()){
            if(alphaDriving || lent != null) releaseCore(false);
            return;
        }
        if(lent != null && !lent.isValid()){
            // L'unité prêtée est morte (ennemis, etc.) : le prêt s'arrête là.
            lent = null;
        }
        Unit u = lent != null ? lent : coreUnit();
        if(u == null){
            alphaDriving = false;
            return;
        }
        driveTicks++;
        if(!(u.controller() instanceof ColonyCoreAI)){
            grab(u);
        }else{
            alphaDriving = true;
            everDriven = true;
        }
    }

    /** Vrai tant que l'unité du joueur est prêtée à l'IA : ses touches ne la pilotent plus. */
    public static boolean coreLent(){
        Unit u = lent;
        return u != null && u.isValid() && u.controller() instanceof ColonyCoreAI
            && Vars.player != null && Vars.player.unit() == u;
    }

    private static void grab(Unit u){
        Player p = Vars.player;
        // Le joueur récupère l'unité au retour s'il était dedans (ou s'il n'en avait pas).
        returnToPlayer = p != null && (p.unit() == u || p.dead());
        if(lent != u){
            lent = u;
            lentCoreSpawned = u.spawnedByCore;
        }
        // Mindustry despawne au tick suivant toute unité sortie du noyau qui n'est plus
        // pilotée par un joueur (UnitComp.update : spawnedByCore && !isPlayer() → unitDespawn).
        // Le noyau refait alors un Alpha pour le joueur, qu'on reprenait aussitôt : boucle.
        // Pendant le prêt, l'unité n'est donc plus marquée « du noyau ».
        u.spawnedByCore = false;
        hookInputLock();
        ColonyCoreAI ai = new ColonyCoreAI();
        u.controller(ai);
        ai.unit(u);
        alphaDriving = true;
        everDriven = true;
    }

    /** Bloque les déplacements clavier/souris sur l'unité prêtée, sinon ils annulent ceux de l'IA. */
    private static void hookInputLock(){
        try{
            if(Vars.headless || Vars.control == null || Vars.control.input == null) return;
            InputHandler input = Vars.control.input;
            if(input == lockedInput) return;
            input.addLock(ColonyAutopilot::coreLent);
            lockedInput = input;
        }catch(Throwable ignored){
        }
    }

    private static void releaseCore(boolean handed){
        Unit u = lent != null && lent.isValid() ? lent : coreUnit();
        if(u != null && u == lent){
            u.spawnedByCore = lentCoreSpawned;
        }
        if(u != null && u.controller() instanceof ColonyCoreAI){
            if(u instanceof Builderc){
                ((Builderc)u).clearBuilding();
            }
            Player p = Vars.player;
            boolean giveBack = p != null && (returnToPlayer || p.dead() || p.unit() == u);
            if(giveBack){
                try{
                    if(p.unit() == u){
                        // Player.unit(u) ne fait rien si c'est déjà son unité : on rend la main directement.
                        u.controller(p);
                    }else{
                        p.unit(u);
                    }
                }catch(Throwable t){
                    try{
                        u.controller(p);
                    }catch(Throwable ignored){
                        u.resetController();
                    }
                }
            }else{
                u.resetController();
            }
        }
        lent = null;
        returnToPlayer = false;
        alphaDriving = false;
        if(handed) alphaHandedBack = true;
    }

    private static int queuedPlans(){
        Unit u = coreUnit();
        if(u instanceof Builderc){
            Builderc b = (Builderc)u;
            return b.plans() == null ? 0 : b.plans().size;
        }
        return 0;
    }

    private static void scheduleChain(Sector sector){
        if(sector == null || ColonyPlanet.isErekir()){
            chainNote = "Erekir : pas d'enchaînement automatique.";
            return;
        }
        if(sector.id == lastChained) return;
        Timer.schedule(() -> Core.app.post(() -> {
            if(mode != Mode.FULL || paused || !ColonyLocal.isLocal()) return;
            chainInto(sector);
        }), 2f);
    }

    private static void chainInto(Sector current){
        if(current == null) return;
        if(current.planet != null && current.planet != Planets.serpulo){
            chainNote = "Enchaînement automatique limité à Serpulo.";
            return;
        }
        Sector best = null;
        int bestScore = Integer.MAX_VALUE;
        try{
            arc.struct.Seq<Sector> near = current.near();
            for(int i = 0; i < near.size; i++){
                Sector s = near.get(i);
                if(s == null || s.isCaptured() || !s.unlocked()) continue;
                int score = (int)(s.threat * 10f);
                if(s.hasEnemyBase()) score += 50;
                if(s.preset == null) score += 8;
                if(score < bestScore){
                    bestScore = score;
                    best = s;
                }
            }
        }catch(Throwable t){
            chainNote = "Voisins illisibles : " + t.getMessage();
            return;
        }
        if(best == null){
            chainNote = "Pas de secteur voisin débloqué à enchaîner.";
            return;
        }
        lastChained = current.id;
        String name = best.name();
        try{
            Vars.control.playSector(best);
            chainNote = "Secteur suivant : " + name;
            Log.info("[colony-bridge] enchaînement vers @", name);
        }catch(Throwable t){
            chainNote = "Enchaînement vers " + name + " impossible : " + t.getMessage();
            Log.err("[colony-bridge] enchaînement", t);
        }
    }

    private static int cap(Item item){
        if(item == Items.copper) return 4;
        if(item == Items.lead) return 2;
        if(item == Items.coal) return 5;
        if(item == Items.sand) return 3;
        return 3;
    }

    private static Drill drillFor(Item item){
        if(item == null) return null;
        Block[] opts = {
            Blocks.mechanicalDrill, Blocks.pneumaticDrill, Blocks.laserDrill, Blocks.blastDrill, Blocks.impactDrill
        };
        Drill powered = null;
        for(int i = 0; i < opts.length; i++){
            if(!(opts[i] instanceof Drill)) continue;
            Drill drill = (Drill)opts[i];
            if(!ColonyMason.placeable(drill)) continue;
            if(drill.tier < item.hardness) continue;
            if(drill.blockedItem == item) continue;
            if(!drill.consumesPower) return drill;
            if(powered == null) powered = drill;
        }
        return powered;
    }

    static boolean placeNearOre(Block block, Item ore, int rotation){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || !ColonyMason.canAfford(block)) return false;
        int px = core.tileX(), py = core.tileY();
        Tile near = nearestOre(ore, 40);
        if(near != null){
            px = near.x;
            py = near.y;
        }
        int[] spot = ColonyMason.findSpot(block, px, py, 12, false);
        if(spot == null) spot = ColonyMason.findSpot(block, px, py, 16, false);
        if(spot == null) return false;
        int rot = rotTowardTile(spot[0], spot[1], core.tileX(), core.tileY());
        if(rotation >= 0) rot = rotTowardTile(spot[0], spot[1], core.tileX(), core.tileY());
        return ColonyMason.placeBlock(block, spot[0], spot[1], rot);
    }

    private static int rotToward(CoreBlock.CoreBuild core){
        return 0;
    }

    private static Tile nearestOre(Item item, int radius){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || Vars.world == null || item == null) return null;
        int best = Integer.MAX_VALUE;
        Tile found = null;
        int cx = core.tileX(), cy = core.tileY();
        for(int y = Math.max(0, cy - radius); y <= Math.min(Vars.world.height() - 1, cy + radius); y++){
            for(int x = Math.max(0, cx - radius); x <= Math.min(Vars.world.width() - 1, cx + radius); x++){
                Tile t = Vars.world.tile(x, y);
                if(t == null || t.drop() != item) continue;
                int d = Math.abs(x - cx) + Math.abs(y - cy);
                if(d < best){
                    best = d;
                    found = t;
                }
            }
        }
        return found;
    }

    private static Building unbelted(Item item){
        if(Groups.build == null) return null;
        for(Building b : Groups.build){
            if(b == null || !(b.block instanceof Drill) || ColonyMason.drillItem(b) != item) continue;
            if(item == Items.coal && touchesBlock(b, Blocks.combustionGenerator)) continue;
            if(!hasAnyBelt(b, item)) return b;
        }
        return null;
    }

    private static boolean touchesBlock(Building drill, Block target){
        if(drill == null || target == null) return false;
        int size = drill.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = drill.tileX() + o + dx;
                int y = drill.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    if(blockAt(x + dx(d), y + dy(d)) == target) return true;
                }
            }
        }
        return false;
    }

    private static boolean hasAnyBelt(Building drill, Item item){
        int size = drill.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = drill.tileX() + o + dx;
                int y = drill.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    if(ColonyMason.lane(x + dx(d), y + dy(d)) == item.id
                        && ColonyMason.isBelt(blockAt(x + dx(d), y + dy(d)))){
                        return true;
                    }
                }
            }
        }
        return false;
    }

    static boolean fed(Building consumer, Item item){
        int size = consumer.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = consumer.tileX() + o + dx;
                int y = consumer.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + dx(d), ny = y + dy(d);
                    if(ColonyMason.lane(nx, ny) != item.id) continue;
                    Building b = Vars.world == null ? null : Vars.world.build(nx, ny);
                    if(b != null && ColonyMason.isBelt(b.block) && nx + dx(b.rotation) == x && ny + dy(b.rotation) == y){
                        if(reachesDrill(nx, ny, item, 48) && !runsBeside(nx, ny, Blocks.graphitePress, 10)) return true;
                    }
                }
            }
        }
        return false;
    }

    /** Vrai si la ligne longe un autre bâtiment (le four y déverse alors le mauvais item). */
    private static boolean runsBeside(int x, int y, Block avoid, int max){
        if(avoid == null || Vars.world == null) return false;
        for(int guard = 0; guard < max; guard++){
            for(int d = 0; d < 4; d++){
                Building n = Vars.world.build(x + dx(d), y + dy(d));
                if(n != null && n.block == avoid) return true;
            }
            boolean stepped = false;
            for(int d = 0; d < 4; d++){
                int px = x - dx(d), py = y - dy(d);
                Building b = Vars.world.build(px, py);
                if(b != null && ColonyMason.isBelt(b.block) && b.rotation == d){
                    x = px;
                    y = py;
                    stepped = true;
                    break;
                }
            }
            if(!stepped) return false;
        }
        return false;
    }

    /** Remonte le convoyeur : une ligne utile touche une foreuse en peu de cases. */
    private static boolean reachesDrill(int x, int y, Item item, int max){
        boolean[] seen = new boolean[Math.max(1, Vars.world.width() * Vars.world.height())];
        for(int guard = 0; guard < max; guard++){
            int idx = y * Vars.world.width() + x;
            if(idx < 0 || idx >= seen.length || seen[idx]) return false;
            seen[idx] = true;
            Building here = Vars.world.build(x, y);
            if(here != null && here.block instanceof Drill && ColonyMason.drillItem(here) == item) return true;
            boolean stepped = false;
            for(int d = 0; d < 4; d++){
                int px = x - dx(d), py = y - dy(d);
                Building b = Vars.world == null ? null : Vars.world.build(px, py);
                if(b == null) continue;
                if(b.block instanceof Drill && ColonyMason.drillItem(b) == item) return true;
                if(ColonyMason.isRouter(b.block) && ColonyMason.lane(px, py) == item.id){
                    x = px;
                    y = py;
                    stepped = true;
                    break;
                }
                if(ColonyMason.isBelt(b.block) && b.rotation == d && ColonyMason.lane(px, py) == item.id){
                    x = px;
                    y = py;
                    stepped = true;
                    break;
                }
            }
            if(!stepped) return false;
        }
        return false;
    }

    private static boolean outputBelt(Building crafter, Item product){
        int[] cell = ColonyMason.outside(crafter, crafter.rotation, Math.max(0, crafter.block.size / 2));
        if(cell == null) return false;
        return ColonyMason.lane(cell[0], cell[1]) == product.id;
    }

    private static int[] freeSide(Building consumer, int side){
        if(consumer == null || consumer.block == null) return null;
        for(int i = 0; i < consumer.block.size; i++){
            int[] cell = ColonyMason.outside(consumer, side, i);
            if(cell == null || Vars.world == null || Vars.world.tile(cell[0], cell[1]) == null) continue;
            if(Vars.world.build(cell[0], cell[1]) != null) continue;
            return cell;
        }
        return null;
    }

    private static int[] outputCell(Building drill, Item item){
        int size = drill.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = drill.tileX() + o + dx;
                int y = drill.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + dx(d), ny = y + dy(d);
                    if(Vars.world == null || Vars.world.tile(nx, ny) == null) continue;
                    if(Vars.world.build(nx, ny) != null) continue;
                    return new int[]{nx, ny};
                }
            }
        }
        return null;
    }

    private static Block blockAt(int x, int y){
        if(Vars.world == null) return null;
        Building b = Vars.world.build(x, y);
        return b == null ? null : b.block;
    }

    static float[] threatPoint(CoreBlock.CoreBuild core){
        float sx = core.x, sy = core.y - 12f * 8f;
        int n = 0;
        try{
            if(Vars.spawner != null && Vars.spawner.getSpawns() != null){
                for(int i = 0; i < Vars.spawner.getSpawns().size; i++){
                    Tile t = Vars.spawner.getSpawns().get(i);
                    if(t == null) continue;
                    if(n == 0){
                        sx = 0;
                        sy = 0;
                    }
                    sx += t.worldx();
                    sy += t.worldy();
                    n++;
                }
            }
        }catch(Throwable ignored){
        }
        if(n > 0) return new float[]{sx / n / 8f, sy / n / 8f};
        try{
            if(Vars.state != null && Vars.state.teams != null){
                CoreBlock.CoreBuild enemy = Vars.state.teams.closestEnemyCore(core.x, core.y, core.team);
                if(enemy != null) return new float[]{enemy.tileX(), enemy.tileY()};
            }
        }catch(Throwable ignored){
        }
        return new float[]{core.tileX(), core.tileY() - 12};
    }

    private static void snapshot(){
        if(based) return;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || core.items == null || Vars.content == null) return;
        for(Item item : Vars.content.items()){
            if(item != null && item.id >= 0 && item.id < base.length){
                base[item.id] = core.items.get(item);
            }
        }
        based = true;
    }

    private static void refreshAlphaLine(){
        String name = coreLabel();
        if(paused && (engaged() || alphaAllowed)){
            alphaLine = "EN PAUSE · " + name + " n'est pas piloté.";
            return;
        }
        if(alphaDriving){
            alphaLine = "Cœur : " + name + " piloté pour le lancement.";
            return;
        }
        if(alphaHandedBack){
            alphaLine = "Cœur : " + name + " rendu au joueur. La base de départ est posée.";
            return;
        }
        if(alphaCut && !alphaAllowed){
            alphaLine = "Cœur : contrôle coupé, " + name + " rendu.";
            return;
        }
        if(alphaAllowed){
            alphaLine = coreUnit() == null
                ? "Cœur : en attente d'une unité " + name + "."
                : "Cœur : " + name + " autorisé, pas encore pris.";
            return;
        }
        alphaLine = "Cœur : inactif (" + name + " n'est jamais piloté).";
    }

    public static String alphaStatus(){
        refreshAlphaLine();
        return alphaLine;
    }

    private static String coreLabel(){
        return ColonyPlanet.isErekir() ? "Evoke" : "Alpha";
    }

    static int rotTowardTile(int x, int y, int tx, int ty){
        int dx = tx - x, dy = ty - y;
        if(Math.abs(dx) >= Math.abs(dy)) return dx >= 0 ? 0 : 2;
        return dy >= 0 ? 1 : 3;
    }

    static int dx(int rot){
        return rot == 0 ? 1 : rot == 2 ? -1 : 0;
    }

    static int dy(int rot){
        return rot == 1 ? 1 : rot == 3 ? -1 : 0;
    }

    public static String statusJson(){
        refreshAlphaLine();
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        sb.append("\"mode\":").append(StateSnapshot.quote(mode.name().toLowerCase(Locale.ROOT)));
        sb.append(",\"paused\":").append(paused);
        sb.append(",\"phase\":").append(StateSnapshot.quote(phase));
        sb.append(",\"alphaAllowed\":").append(alphaAllowed);
        sb.append(",\"alphaDriving\":").append(alphaDriving);
        sb.append(",\"alphaHandedBack\":").append(alphaHandedBack);
        sb.append(",\"alphaEver\":").append(everDriven);
        sb.append(",\"coreUnit\":").append(StateSnapshot.quote(coreLabel()));
        sb.append(",\"alphaLine\":").append(StateSnapshot.quote(alphaLine));
        sb.append(",\"chain\":").append(StateSnapshot.quote(chainNote));
        sb.append(",\"unitsCreated\":").append(unitsCreated);
        sb.append(",\"minedAssist\":").append(minedAssist);
        sb.append(",\"ticks\":").append(ticks);
        sb.append(",\"perMin\":{");
        itemRate(sb, "copper", Items.copper, true);
        itemRate(sb, "lead", Items.lead, false);
        itemRate(sb, "coal", Items.coal, false);
        itemRate(sb, "sand", Items.sand, false);
        itemRate(sb, "graphite", Items.graphite, false);
        itemRate(sb, "silicon", Items.silicon, false);
        sb.append('}');
        sb.append(",\"stocks\":{");
        CoreBlock.CoreBuild core = ColonyMason.core();
        itemStock(sb, "copper", Items.copper, core, true);
        itemStock(sb, "lead", Items.lead, core, false);
        itemStock(sb, "coal", Items.coal, core, false);
        itemStock(sb, "sand", Items.sand, core, false);
        itemStock(sb, "graphite", Items.graphite, core, false);
        itemStock(sb, "silicon", Items.silicon, core, false);
        sb.append('}');
        sb.append(",\"audit\":");
        try{
            sb.append(ColonyMason.auditJson());
        }catch(Throwable t){
            sb.append("{\"error\":").append(StateSnapshot.quote(String.valueOf(t.getMessage()))).append('}');
        }
        sb.append('}');
        return sb.toString();
    }

    private static void itemRate(StringBuilder sb, String name, Item item, boolean first){
        if(!first) sb.append(',');
        sb.append('"').append(name).append("\":");
        sb.append(String.format(Locale.US, "%.2f", perMinute(item)));
    }

    private static void itemStock(StringBuilder sb, String name, Item item, CoreBlock.CoreBuild core, boolean first){
        if(!first) sb.append(',');
        int n = core == null || core.items == null || item == null ? 0 : core.items.get(item);
        sb.append('"').append(name).append("\":").append(n);
    }
}
