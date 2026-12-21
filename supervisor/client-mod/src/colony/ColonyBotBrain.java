package colony;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Cerveau autonome v4 :
 * - Forages 2x2 alignés en phase optimale + tronc unique Steiner sans contamination
 * - Défense murée + Duos alimentés par tapis + Arcs électriques tôt (avant Silicium sur survie !)
 * - Module Silicium haute capacité (2 Charbon + 4 Sable par four, zéro contamination)
 * - Usines d'unités alimentées en Silicium (+ Plomb pour GroundFactory !) + assaut coordonné
 */
public final class ColonyBotBrain{
    private static int stepCount;
    private static int lastPruneStep;
    private static int lastPowerRelinkStep;
    private static boolean coalUnbuildable;

    private ColonyBotBrain(){
    }

    public static void reset(){
        stepCount = 0;
        lastPruneStep = 0;
        lastPowerRelinkStep = 0;
        coalUnbuildable = false;
        ColonyBeltRouter.clearCooldowns();
    }

    public static boolean shouldCoreUnitRaid(){
        return ColonyTerrain.isAttackMap() && coalUnbuildable && ColonyMason.count(Blocks.airFactory) == 0;
    }

    public static void step(){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || core.items == null || Vars.world == null) return;
        if(ColonyAutopilot.coreUnit() == null) return;

        stepCount++;
        ColonyTerrain.ensureAnalyzed();

        boolean attackMap = ColonyTerrain.isAttackMap();
        boolean airThreat = ColonyTerrain.airThreat();
        int fronts = Math.max(1, ColonyTerrain.fronts().size());
        int cu = core.items.get(Items.copper);
        int pb = core.items.get(Items.lead);
        int si = core.items.get(Items.silicon);

        int cuDrills = ColonyMason.countDrillsFor(Items.copper);
        int pbDrills = ColonyMason.countDrillsFor(Items.lead);
        int coalDrills = ColonyMason.countDrillsFor(Items.coal);
        int sandDrills = ColonyMason.countDrillsFor(Items.sand);
        int duos = ColonyMason.count(Blocks.duo);
        int scatters = ColonyMason.count(Blocks.scatter);
        int walls = ColonyMason.count(Blocks.copperWall);
        int largeWalls = ColonyMason.count(Blocks.copperWallLarge);
        int arcs = ColonyMason.count(Blocks.arc);
        int gens = ColonyMason.count(Blocks.combustionGenerator);
        int smelters = ColonyMason.count(Blocks.siliconSmelter);
        int airFactories = ColonyMason.count(Blocks.airFactory);
        int groundFactories = ColonyMason.count(Blocks.groundFactory);

        configureFactories(attackMap);
        if(stepCount - lastPowerRelinkStep >= 5){
            lastPowerRelinkStep = stepCount;
            ColonyAutopilot.relinkAll();
        }

        // 1. Semence Cuivre & Plomb (2 Cu + 1 Pb connectées en tronc unique Steiner)
        if(cuDrills < 2 && placeDrill(Items.copper, core.tileX(), core.tileY(), 48)){
            ColonyAutopilot.setPhase("forage cuivre");
            return;
        }
        if(connectUnlinkedDrillToCore(Items.copper)){
            ColonyAutopilot.setPhase("tronc cuivre");
            return;
        }
        if(pbDrills < 1 && placeDrill(Items.lead, core.tileX(), core.tileY(), 55)){
            ColonyAutopilot.setPhase("forage plomb");
            return;
        }
        if(connectUnlinkedDrillToCore(Items.lead)){
            ColonyAutopilot.setPhase("tronc plomb");
            return;
        }

        // 2. Défense initiale murée (AVANT forages #3-5 : Grands murs + Duos + Scatters)
        if(!attackMap){
            int wantInitDuos = airThreat ? 4 : 5;
            int wantInitScat = airThreat ? 3 : 2;
            int wantInitLargeWalls = Math.min(3, 1 + fronts);
            boolean needScatterNow = scatters < (airThreat ? 3 : 1) && pb >= 45 && duos >= 3 && ColonyMason.placeable(Blocks.scatter);
            if(needScatterNow && cu < 85){
                ColonyAutopilot.setPhase("économie scatter");
                return;
            }
            boolean initDefMissing = duos < wantInitDuos
                || largeWalls < wantInitLargeWalls
                || (scatters < wantInitScat && pb >= 45 && cu >= 85);
            if(initDefMissing && ColonyDefensePlanner.stepDefense(true)){
                ColonyAutopilot.setPhase("défense initiale");
                return;
            }
        }else if(duos < 3 || largeWalls < 1 || (scatters < 1 && pb >= 45 && cu >= 85)){
            if(ColonyDefensePlanner.stepDefense(true)){
                ColonyAutopilot.setPhase("défense avant-poste");
                return;
            }
        }

        // 3. Économie de base rapide (3 Cu + 2 Pb AVANT énergie/arcs/silicium, puis 5 Cu + 3-4 Pb après !)
        boolean hasCoal = ColonyMason.orePresent(Items.coal, 110);
        boolean hasSand = ColonyMason.orePresent(Items.sand, 110);
        boolean powerOnline = gens >= 1 && (attackMap ? smelters > 0 : (arcs >= 2 || !hasCoal));
        int targetCu = (powerOnline || !hasCoal) ? 5 : 3;
        int targetPb = (powerOnline || !hasCoal) ? (airThreat ? 4 : 3) : 2;
        if(cuDrills < targetCu && cu >= 18 && placeDrill(Items.copper, core.tileX(), core.tileY(), 60)){
            ColonyAutopilot.setPhase("packing cuivre");
            return;
        }
        if(connectUnlinkedDrillToCore(Items.copper)){
            ColonyAutopilot.setPhase("flux cuivre");
            return;
        }
        if(pbDrills < targetPb && cu >= 20 && placeDrill(Items.lead, core.tileX(), core.tileY(), 65)){
            ColonyAutopilot.setPhase("packing plomb");
            return;
        }
        if(connectUnlinkedDrillToCore(Items.lead)){
            ColonyAutopilot.setPhase("flux plomb");
            return;
        }

        // 4a. PRIORITÉ ABSOLUE USINES D'UNITÉS : alimenter (Silicium + Plomb !) et poser dès qu'on a le Silicium
        int totalFactories = airFactories + groundFactories;
        if(totalFactories > 0 && powerAndFeedUnitFactories(core)){
            ColonyAutopilot.setPhase("alimentation usines");
            return;
        }
        boolean heavyEnemyAA = attackMap && countEnemyScatters() >= 3;
        int wantGroundFactories = heavyEnemyAA ? 2 : 0;
        if(groundFactories < wantGroundFactories && gens >= 2
            && ColonyMason.canAfford(Blocks.groundFactory) && ColonyMason.placeable(Blocks.groundFactory)){
            Building sm0 = firstBlock(Blocks.siliconSmelter);
            boolean placed = (sm0 != null && placeAdjacentOrNear(Blocks.groundFactory, sm0.tileX(), sm0.tileY(), 14, 3))
                || placeAdjacentOrNear(Blocks.groundFactory, core.tileX(), core.tileY(), 20, 3);
            if(placed){
                ColonyAutopilot.setPhase("usine terrestre");
                return;
            }
        }
        int wantAirFactories = attackMap ? (heavyEnemyAA ? 1 : 2) : 1;
        boolean enoughGens = (airFactories == 0 && gens >= 1) || (airFactories == 1 && gens >= 3);
        boolean readyForAir = !heavyEnemyAA || groundFactories >= 1;
        if(readyForAir && airFactories < wantAirFactories && enoughGens
            && ColonyMason.canAfford(Blocks.airFactory) && ColonyMason.placeable(Blocks.airFactory)){
            Building sm0 = firstBlock(Blocks.siliconSmelter);
            boolean placed = (sm0 != null && placeAdjacentOrNear(Blocks.airFactory, sm0.tileX(), sm0.tileY(), 12, 2))
                || placeAdjacentOrNear(Blocks.airFactory, core.tileX(), core.tileY(), 18, 3);
            if(placed){
                ColonyAutopilot.setPhase("usine aérienne");
                return;
            }
        }

        // 4b. Énergie charbon + ARCS ÉLECTRIQUES TÔT sur survie (bloque Maze & Labyrinth avant Vague 2-3 !)
        if(hasCoal){
            if(coalDrills < 1 && cu >= 18){
                if(placeDrill(Items.coal, core.tileX(), core.tileY(), 75)){
                    coalUnbuildable = false;
                    ColonyAutopilot.setPhase("forage charbon");
                    return;
                }else{
                    coalUnbuildable = true;
                }
            }
            List<Building> coalList = allDrillsFor(Items.coal);
            if(!coalList.isEmpty()){
                coalUnbuildable = false;
                Building coal0 = coalList.get(0);
                int wantGensNow = attackMap ? (totalFactories >= 1 ? 4 : 2) : 2;
                if(gens < wantGensNow && cu >= 25 && pb >= 15 && ColonyMason.canAfford(Blocks.combustionGenerator)){
                    Building hostCoal = coalList.get(Math.min(gens / 2, coalList.size() - 1));
                    if(placeTouchingDrill(Blocks.combustionGenerator, hostCoal)
                        || placeAdjacentOrNear(Blocks.combustionGenerator, hostCoal.tileX(), hostCoal.tileY(), 6, 1)){
                        ColonyAutopilot.setPhase("générateur");
                        return;
                    }
                }
                if(feedUnfedGenerators()){
                    ColonyAutopilot.setPhase("charbon énergie");
                    return;
                }

                // SURVIE : poser 2-3 Arcs alimentés + routeur Duos AVANT de construire la chaîne Silicium !
                if(!attackMap && gens >= 1){
                    int wantEarlyArcs = Math.min(3, 1 + fronts);
                    if(arcs < wantEarlyArcs && cu >= 50 && pb >= 50 && ColonyMason.placeable(Blocks.arc)){
                        if(ColonyDefensePlanner.stepDefense(true)){
                            ColonyAutopilot.setPhase("arcs défense");
                            return;
                        }
                    }
                    if(ColonyDefensePlanner.stepFeedTurrets()){
                        ColonyAutopilot.setPhase("alimentation arcs");
                        return;
                    }
                }

                // 4c. Module Silicium haute capacité (2 Charbon + 4 Sable par four, zéro contamination)
                if(hasSand && gens >= 1){
                    if(coalDrills < 2 && cu >= 18 && placeDrill(Items.coal, core.tileX(), core.tileY(), 85)){
                        ColonyAutopilot.setPhase("forage charbon");
                        return;
                    }
                    if(smelters < 1 && cu >= 30 && pb >= 25 && ColonyMason.canAfford(Blocks.siliconSmelter) && ColonyMason.placeable(Blocks.siliconSmelter)){
                        int[] anchor = findSiliconAnchor(core);
                        if(placeAdjacentOrNear(Blocks.siliconSmelter, anchor[0], anchor[1], 14, 3)){
                            ColonyAutopilot.setPhase("four silicium");
                            return;
                        }
                    }

                    Building smelter0 = firstBlock(Blocks.siliconSmelter);
                    if(smelter0 != null){
                        if(chainPowerTo(smelter0)){
                            ColonyAutopilot.setPhase("chaîne électrique");
                            return;
                        }
                        if(sandDrills < 2 && cu >= 18 && placeDrill(Items.sand, smelter0.tileX(), smelter0.tileY(), 110)){
                            ColonyAutopilot.setPhase("forage sable");
                            return;
                        }
                        if(coalDrills < 3 && cu >= 18 && placeDrill(Items.coal, smelter0.tileX(), smelter0.tileY(), 100)){
                            ColonyAutopilot.setPhase("forage charbon");
                            return;
                        }
                        if(feedAllSmelters()){
                            ColonyAutopilot.setPhase("flux silicium");
                            return;
                        }
                        if(exportAllSmelters(core)){
                            ColonyAutopilot.setPhase("export silicium");
                            return;
                        }
                        int wantSand4c = attackMap ? (smelters >= 2 ? 6 : 4) : 4;
                        int wantCoal4c = attackMap ? (smelters >= 2 ? 6 : 4) : 3;
                        if(sandDrills < wantSand4c && cu >= 18 && placeDrill(Items.sand, smelter0.tileX(), smelter0.tileY(), 110)){
                            ColonyAutopilot.setPhase("forage sable+");
                            return;
                        }
                        if(coalDrills < wantCoal4c && cu >= 18 && placeDrill(Items.coal, smelter0.tileX(), smelter0.tileY(), 100)){
                            ColonyAutopilot.setPhase("forage charbon+");
                            return;
                        }
                        if(attackMap && smelters < 2 && coalDrills >= 3 && sandDrills >= 3 && cu >= 30 && pb >= 25
                            && ColonyMason.canAfford(Blocks.siliconSmelter) && ColonyMason.placeable(Blocks.siliconSmelter)){
                            int[] anchor = findSiliconAnchor(core);
                            if(placeAdjacentOrNear(Blocks.siliconSmelter, anchor[0], anchor[1], 14, 3)){
                                ColonyAutopilot.setPhase("2e four silicium");
                                return;
                            }
                        }
                    }
                }
            }
        }

        // 5. Renforcement défensif complet (Arcs, Menders, 10-12 Duos, 3-5 Scatters, Grands murs, routeurs tapis)
        boolean savingForAirFactory = !attackMap && airFactories == 0 && smelters >= 1 && si >= 25 && (cu < 95 || pb < 105);
        if(!savingForAirFactory && ColonyDefensePlanner.stepDefense(false)){
            ColonyAutopilot.setPhase("renfort défense");
            return;
        }
        if(ColonyDefensePlanner.stepFeedTurrets()){
            ColonyAutopilot.setPhase("alimentation défense");
            return;
        }

        // 6. Nettoyage périodique des impasses convoyeurs
        if(stepCount - lastPruneStep >= 12){
            lastPruneStep = stepCount;
            if(ColonyBeltRouter.pruneDeadEnds(3) > 0){
                ColonyAutopilot.setPhase("nettoyage convoyeurs");
                return;
            }
        }

        if(attackMap){
            ColonyAutopilot.setPhase(ColonyAutopilot.unitsCreated() > 0 ? "production & assaut" : "montée en puissance");
        }else{
            ColonyAutopilot.setPhase("défense & économie");
        }
    }

    public static boolean chainPowerTo(Building target){
        if(target == null || Vars.world == null || Groups.build == null) return false;
        if(target.power != null && target.power.graph != null
            && target.power.graph.producers.size > 0){
            return false;
        }
        Team team = ColonyMason.team();
        Building src = null;
        float bestD = Float.MAX_VALUE;
        for(Building b : Groups.build){
            if(b == null || b.team != team || b.pos() == target.pos()) continue;
            boolean powered = b.block == Blocks.combustionGenerator
                || (b.block == Blocks.powerNode && b.power != null && b.power.graph != null && b.power.graph.producers.size > 0 && b.power.links.size < 9);
            if(!powered) continue;
            float d = b.dst(target);
            if(d < bestD){
                bestD = d;
                src = b;
            }
        }
        if(src == null) return false;

        if(bestD <= 5.5f * 8f){
            int mx = (src.tileX() + target.tileX()) / 2;
            int my = (src.tileY() + target.tileY()) / 2;
            if(hasPoweredNodeNear(mx, my, 2)){
                ColonyAutopilot.relinkAll();
                return false;
            }
            return placeNodeNear(mx, my, 4);
        }

        double ang = Math.atan2(target.tileY() - src.tileY(), target.tileX() - src.tileX());
        int nx = src.tileX() + (int)Math.round(Math.cos(ang) * 5.0);
        int ny = src.tileY() + (int)Math.round(Math.sin(ang) * 5.0);
        if(hasPoweredNodeNear(nx, ny, 2)){
            ColonyAutopilot.relinkAll();
            return false;
        }
        return placeNodeNear(nx, ny, 3);
    }

    private static boolean hasPoweredNodeNear(int cx, int cy, int r){
        if(Groups.build == null) return false;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block == Blocks.powerNode
                && b.power != null && b.power.graph != null && b.power.graph.producers.size > 0 && b.power.links.size < 9
                && Math.abs(b.tileX() - cx) <= r && Math.abs(b.tileY() - cy) <= r){
                return true;
            }
        }
        return false;
    }

    private static boolean hasNodeNear(int cx, int cy, int r){
        if(Groups.build == null) return false;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block == Blocks.powerNode
                && Math.abs(b.tileX() - cx) <= r && Math.abs(b.tileY() - cy) <= r){
                return true;
            }
        }
        return false;
    }

    private static boolean placeNodeNear(int cx, int cy, int maxR){
        if(!ColonyMason.canAfford(Blocks.powerNode) || !ColonyMason.placeable(Blocks.powerNode)) return false;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || Vars.world == null) return false;
        Team team = ColonyMason.team();
        int w = Vars.world.width(), h = Vars.world.height();
        for(int r = 0; r <= maxR; r++){
            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    if(r > 0 && Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int x = cx + dx, y = cy + dy;
                    if(x < 2 || y < 2 || x >= w - 2 || y >= h - 2) continue;
                    if(ColonyMason.footprintOccupied(Blocks.powerNode, x, y)) continue;
                    if(ColonyMason.coversCoreClearance(Blocks.powerNode, x, y, core)) continue;
                    if(!Build.validPlaceIgnoreUnits(Blocks.powerNode, team, x, y, 0, true, true)) continue;
                    return ColonyMason.queueConfiguredPlan(Blocks.powerNode, x, y, 0, null, -1);
                }
            }
        }
        return false;
    }

    private static boolean placeDrill(Item item, int nearX, int nearY, int radius){
        Drill drill = (Drill)Blocks.mechanicalDrill;
        if(!ColonyMason.canAfford(drill) || !ColonyMason.placeable(drill)) return false;
        int[] spot = ColonyTerrain.findPackedDrillSpot(drill, item, nearX, nearY, radius);
        if(spot == null) return false;
        return ColonyMason.placeDrill(drill, spot[0], spot[1], item);
    }

    private static boolean connectUnlinkedDrillToCore(Item item){
        if(Groups.build == null) return false;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null) return false;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b == null || b.team != team || !(b.block instanceof Drill)) continue;
            if(ColonyMason.sourceItem(b) != item.id) continue;
            if(ColonyBeltRouter.isAlreadyConnected(b, core, item)) continue;
            if(ColonyBeltRouter.routeBuildingToCore(b, item)) return true;
        }
        return false;
    }

    private static Building firstBlock(Block blk){
        if(Groups.build == null) return null;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block == blk) return b;
        }
        return null;
    }

    private static List<Building> allBlocks(Block blk){
        List<Building> list = new ArrayList<>();
        if(Groups.build == null) return list;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block == blk) list.add(b);
        }
        return list;
    }

    private static List<Building> allDrillsFor(Item item){
        List<Building> list = new ArrayList<>();
        if(Groups.build == null) return list;
        Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block instanceof Drill && ColonyMason.sourceItem(b) == item.id){
                list.add(b);
            }
        }
        return list;
    }

    private static boolean feedUnfedGenerators(){
        List<Building> gens = allBlocks(Blocks.combustionGenerator);
        if(gens.isEmpty()) return false;
        List<Building> coalDrills = allDrillsFor(Items.coal);
        if(coalDrills.isEmpty()) return false;
        for(Building g : gens){
            if(!hasNodeNear(g.tileX(), g.tileY(), 5)){
                if(placeNodeNear(g.tileX(), g.tileY(), 3)) return true;
            }
        }
        // Relier g1..gn au réseau de g0 s'ils sont sur des graphes séparés
        Building g0 = gens.get(0);
        for(int gi = 1; gi < gens.size(); gi++){
            Building g = gens.get(gi);
            if(g.power != null && g0.power != null && g.power.graph != g0.power.graph){
                if(chainPowerTo(g)) return true;
            }
        }
        // Relie les générateurs à coalDrills[0] (1 foreuse 4/4 = 48/m = 1.6 générateurs; au-delà de 2 gens, utiliser coalDrills[1])
        for(int gi = 0; gi < gens.size(); gi++){
            Building g = gens.get(gi);
            boolean connected = false;
            for(Building d : coalDrills){
                if(ColonyBeltRouter.isAlreadyConnected(d, g, Items.coal)){
                    connected = true;
                    break;
                }
            }
            if(!connected){
                int pref = Math.min(gi / 2, coalDrills.size() - 1);
                if(ColonyBeltRouter.routeBuildingToTarget(coalDrills.get(pref), g, Items.coal)) return true;
                if(pref != 0 && ColonyBeltRouter.routeBuildingToTarget(coalDrills.get(0), g, Items.coal)) return true;
            }
        }
        return false;
    }

    private static boolean feedAllSmelters(){
        List<Building> smelters = allBlocks(Blocks.siliconSmelter);
        if(smelters.isEmpty()) return false;
        List<Building> coalDrills = allDrillsFor(Items.coal);
        List<Building> sandDrills = allDrillsFor(Items.sand);
        List<Building> gens = allBlocks(Blocks.combustionGenerator);

        for(int pass = 0; pass < 2; pass++){
            int targetSand = pass == 0 ? 2 : 4;
            int targetCoal = pass == 0 ? 1 : 2;
            for(Building s : smelters){
                if(chainPowerTo(s)) return true;
                int sandConn = 0;
                for(Building d : sandDrills){
                    if(ColonyBeltRouter.isAlreadyConnected(d, s, Items.sand)) sandConn++;
                }
                if(sandConn < Math.min(targetSand, sandDrills.size())){
                    sandDrills.sort((a, b) -> Integer.compare(
                        Math.abs(a.tileX() - s.tileX()) + Math.abs(a.tileY() - s.tileY()),
                        Math.abs(b.tileX() - s.tileX()) + Math.abs(b.tileY() - s.tileY())));
                    for(Building d : sandDrills){
                        if(ColonyBeltRouter.isAlreadyConnected(d, s, Items.sand)) continue;
                        if(ColonyBeltRouter.routeBuildingToTarget(d, s, Items.sand)) return true;
                    }
                }
                int coalConn = 0;
                for(Building d : coalDrills){
                    if(ColonyBeltRouter.isAlreadyConnected(d, s, Items.coal)) coalConn++;
                }
                if(coalConn < Math.min(targetCoal, coalDrills.size())){
                    coalDrills.sort((a, b) -> Integer.compare(
                        Math.abs(a.tileX() - s.tileX()) + Math.abs(a.tileY() - s.tileY()),
                        Math.abs(b.tileX() - s.tileX()) + Math.abs(b.tileY() - s.tileY())));
                    for(Building d : coalDrills){
                        boolean feedsGen = false;
                        for(Building g : gens){
                            if(ColonyBeltRouter.isAlreadyConnected(d, g, Items.coal)
                                || (Math.abs(d.tileX() - g.tileX()) <= 2 && Math.abs(d.tileY() - g.tileY()) <= 2)){
                                feedsGen = true; break;
                            }
                        }
                        if(feedsGen) continue;
                        if(ColonyBeltRouter.isAlreadyConnected(d, s, Items.coal)) continue;
                        if(ColonyBeltRouter.routeBuildingToTarget(d, s, Items.coal)) return true;
                    }
                    if(coalConn == 0){
                        for(Building d : coalDrills){
                            if(ColonyBeltRouter.isAlreadyConnected(d, s, Items.coal)) continue;
                            if(ColonyBeltRouter.routeBuildingToTarget(d, s, Items.coal)) return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean exportAllSmelters(CoreBlock.CoreBuild core){
        List<Building> smelters = allBlocks(Blocks.siliconSmelter);
        List<Building> factories = allBlocks(Blocks.airFactory);
        factories.addAll(allBlocks(Blocks.groundFactory));
        for(int i = 0; i < smelters.size(); i++){
            Building s = smelters.get(i);
            if(!ColonyBeltRouter.isAlreadyConnected(s, core, Items.silicon)){
                if(ColonyBeltRouter.routeBuildingToCore(s, Items.silicon)) return true;
            }
            if(i < factories.size()){
                Building af = factories.get(i);
                if(!ColonyBeltRouter.isAlreadyConnected(s, af, Items.silicon)){
                    if(ColonyBeltRouter.routeBuildingToTarget(s, af, Items.silicon)) return true;
                }
            }
        }
        return false;
    }

    private static boolean powerAndFeedUnitFactories(CoreBlock.CoreBuild core){
        List<Building> factories = allBlocks(Blocks.airFactory);
        factories.addAll(allBlocks(Blocks.groundFactory));
        List<Building> smelters = allBlocks(Blocks.siliconSmelter);
        List<Building> pbDrills = allDrillsFor(Items.lead);

        for(Building af : factories){
            if(chainPowerTo(af)) return true;
            // 1. Silicium (requis par AirFactory ET GroundFactory)
            boolean fedSi = false;
            for(Building s : smelters){
                if(ColonyBeltRouter.isAlreadyConnected(s, af, Items.silicon)){
                    fedSi = true;
                    break;
                }
            }
            if(!fedSi && !smelters.isEmpty()){
                smelters.sort((a, b) -> Integer.compare(
                    Math.abs(a.tileX() - af.tileX()) + Math.abs(a.tileY() - af.tileY()),
                    Math.abs(b.tileX() - af.tileX()) + Math.abs(b.tileY() - af.tileY())));
                for(Building s : smelters){
                    if(ColonyBeltRouter.routeBuildingToTarget(s, af, Items.silicon)) return true;
                }
            }
            // 2. Plomb (requis par GroundFactory pour Dagger : 10 Si + 10 Pb !)
            if(af.block == Blocks.groundFactory && !pbDrills.isEmpty()){
                boolean fedPb = false;
                for(Building d : pbDrills){
                    if(ColonyBeltRouter.isAlreadyConnected(d, af, Items.lead)){
                        fedPb = true;
                        break;
                    }
                }
                if(!fedPb){
                    pbDrills.sort((a, b) -> Integer.compare(
                        Math.abs(a.tileX() - af.tileX()) + Math.abs(a.tileY() - af.tileY()),
                        Math.abs(b.tileX() - af.tileX()) + Math.abs(b.tileY() - af.tileY())));
                    for(Building d : pbDrills){
                        if(ColonyBeltRouter.routeBuildingToTarget(d, af, Items.lead)) return true;
                    }
                }
            }
        }
        return false;
    }

    private static void configureFactories(boolean attackMap){
        if(Blocks.groundFactory instanceof UnitFactory){
            int daggerIdx = findPlanIndex((UnitFactory)Blocks.groundFactory, UnitTypes.dagger);
            if(daggerIdx < 0) daggerIdx = 0;
            for(Building gb : allBlocks(Blocks.groundFactory)){
                if(gb instanceof UnitFactory.UnitFactoryBuild){
                    UnitFactory.UnitFactoryBuild gufb = (UnitFactory.UnitFactoryBuild)gb;
                    if(gufb.currentPlan != daggerIdx){
                        try{ Call.tileConfig(null, gufb, daggerIdx); }catch(Throwable ignored){}
                    }
                }
            }
        }
        if(!(Blocks.airFactory instanceof UnitFactory)) return;
        UnitFactory uf = (UnitFactory)Blocks.airFactory;
        int flareIdx = findPlanIndex(uf, UnitTypes.flare);
        int monoIdx = findPlanIndex(uf, UnitTypes.mono);
        if(flareIdx < 0) flareIdx = 0;

        int existingMonos = countUnits(UnitTypes.mono);
        int wantPlan;
        if(attackMap){
            wantPlan = flareIdx;
        }else{
            if(ColonyAutopilot.unitsCreated() < 2){
                wantPlan = flareIdx;
            }else if(existingMonos < 2 && monoIdx >= 0){
                wantPlan = monoIdx;
            }else{
                wantPlan = flareIdx;
            }
        }

        for(Building b : allBlocks(Blocks.airFactory)){
            if(b instanceof UnitFactory.UnitFactoryBuild){
                UnitFactory.UnitFactoryBuild ufb = (UnitFactory.UnitFactoryBuild)b;
                if(ufb.currentPlan != wantPlan){
                    try{ Call.tileConfig(null, ufb, wantPlan); }catch(Throwable ignored){}
                }
            }
        }
    }

    private static int findPlanIndex(UnitFactory uf, UnitType type){
        if(uf == null || uf.plans == null) return -1;
        for(int i = 0; i < uf.plans.size; i++){
            if(uf.plans.get(i) != null && uf.plans.get(i).unit == type) return i;
        }
        return -1;
    }

    private static int countEnemyScatters(){
        if(Groups.build == null) return 0;
        Team mine = ColonyMason.team();
        int c = 0;
        for(Building b : Groups.build){
            if(b != null && b.team != mine && b.block == Blocks.scatter) c++;
        }
        return c;
    }

    private static int countUnits(UnitType type){
        if(Groups.unit == null) return 0;
        Team team = ColonyMason.team();
        int c = 0;
        for(mindustry.gen.Unit u : Groups.unit){
            if(u != null && !u.dead && u.team == team && u.type == type) c++;
        }
        return c;
    }

    private static int[] findSiliconAnchor(CoreBlock.CoreBuild core){
        Building gen = firstBlock(Blocks.combustionGenerator);
        List<Building> sand = allDrillsFor(Items.sand);
        if(gen != null && !sand.isEmpty()){
            return new int[]{(gen.tileX() + sand.get(0).tileX()) / 2, (gen.tileY() + sand.get(0).tileY()) / 2};
        }
        if(gen != null) return new int[]{gen.tileX(), gen.tileY()};
        List<Building> coal = allDrillsFor(Items.coal);
        if(!coal.isEmpty()) return new int[]{coal.get(0).tileX(), coal.get(0).tileY()};
        return new int[]{core.tileX(), core.tileY()};
    }

    private static boolean placeAdjacentOrNear(Block block, int cx, int cy, int maxRadius, int startR){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || Vars.world == null) return false;
        Team team = ColonyMason.team();
        int w = Vars.world.width(), h = Vars.world.height();
        for(int r = startR; r <= maxRadius; r++){
            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    if(Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int x = cx + dx, y = cy + dy;
                    if(x < 2 || y < 2 || x >= w - 2 || y >= h - 2) continue;
                    if(ColonyMason.footprintOccupied(block, x, y)) continue;
                    if(ColonyMason.coversCoreClearance(block, x, y, core)) continue;
                    if(ColonyMason.coversSpawn(block, x, y)) continue;
                    if(ColonyTerrain.isOnEnemyPath(x, y)) continue;
                    if(!Build.validPlaceIgnoreUnits(block, team, x, y, 0, true, true)) continue;
                    Tile t = Vars.world.tile(x, y);
                    if(t != null && (t.drop() == Items.copper || t.drop() == Items.lead || t.drop() == Items.coal)) continue;
                    // Pour les fours/usines, laisser 1 tuile libre autour des foreuses pour éviter toute contamination de tapis !
                    if((block == Blocks.siliconSmelter || block == Blocks.airFactory || block == Blocks.groundFactory)
                        && isTouchingDrill(x, y, block.size, team)) continue;
                    return ColonyMason.queueConfiguredPlan(block, x, y, 0, null, -1);
                }
            }
        }
        return false;
    }

    /** Pose un bloc 1x1 (ex. CombustionGenerator) DIRECTEMENT collé à l'empreinte d'une foreuse (0 tapis requis !). */
    private static boolean placeTouchingDrill(Block block, Building drill){
        if(drill == null || Vars.world == null) return false;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null) return false;
        Team team = ColonyMason.team();
        int w = Vars.world.width(), h = Vars.world.height();
        int sz = drill.block.size;
        int o = -(sz - 1) / 2;
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        for(int tx = drill.tileX() + o; tx < drill.tileX() + o + sz; tx++){
            for(int ty = drill.tileY() + o; ty < drill.tileY() + o + sz; ty++){
                for(int d = 0; d < 4; d++){
                    int x = tx + dx[d], y = ty + dy[d];
                    if(x >= drill.tileX() + o && x < drill.tileX() + o + sz && y >= drill.tileY() + o && y < drill.tileY() + o + sz) continue;
                    if(x < 2 || y < 2 || x >= w - 2 || y >= h - 2) continue;
                    if(ColonyMason.footprintOccupied(block, x, y)) continue;
                    if(ColonyMason.coversCoreClearance(block, x, y, core)) continue;
                    if(ColonyMason.coversSpawn(block, x, y)) continue;
                    if(!Build.validPlaceIgnoreUnits(block, team, x, y, 0, true, true)) continue;
                    return ColonyMason.queueConfiguredPlan(block, x, y, 0, null, -1);
                }
            }
        }
        return false;
    }

        private static boolean isTouchingDrill(int cx, int cy, int size, Team team){
        if(Vars.world == null) return false;
        int o = -(size - 1) / 2;
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        for(int x = cx + o; x < cx + o + size; x++){
            for(int y = cy + o; y < cy + o + size; y++){
                for(int d = 0; d < 4; d++){
                    Building nb = Vars.world.build(x + dx[d], y + dy[d]);
                    if(nb != null && nb.team == team && nb.block instanceof Drill) return true;
                }
            }
        }
        return false;
    }
}
