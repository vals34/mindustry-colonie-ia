package colony;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;

/**
 * Cerveau modulaire du Bot Autonome v1 (Serpulo).
 * Boucle fermée sans intervention humaine :
 *   1. Économie de démarrage (Cuivre + Plomb -> cœur, priorité flux cuivre avant dépenses)
 *   2. Défense précoce (Duos alimentés + murs orientés vers la menace)
 *   3. Énergie & industrie (Graphite, Silicium, Générateurs + Pylônes sur le four)
 *   4. Production d'unités (AirFactory Flares/Monos + GroundFactory Daggers)
 *   5. Auto-amélioration continue (goulots énergie, défense évolutive Duo/Scatter/Arc/Murs,
 *      foreuses, 2e usine).
 */
public final class ColonyBotBrain{
    private static int pressExportTries;
    private static int siliconExportTries;

    private ColonyBotBrain(){
    }

    public static void reset(){
        pressExportTries = 0;
        siliconExportTries = 0;
    }

    public static void step(){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null){
            ColonyAutopilot.setPhase("pas de cœur");
            return;
        }
        int cu = core.items == null ? 0 : core.items.get(Items.copper);
        int pb = core.items == null ? 0 : core.items.get(Items.lead);

        // --- PHASE 1 : Bootstrap Cuivre + Plomb ---
        if(ColonyAutopilot.stepDrills(Items.copper, 3)){
            ColonyAutopilot.setPhase("forage cuivre");
            return;
        }
        if(ColonyAutopilot.stepLink(Items.copper)){
            ColonyAutopilot.setPhase("flux cuivre");
            return;
        }
        if(ColonyAutopilot.stepDrills(Items.lead, 2)){
            ColonyAutopilot.setPhase("forage plomb");
            return;
        }
        if(ColonyAutopilot.stepLink(Items.lead)){
            ColonyAutopilot.setPhase("flux plomb");
            return;
        }

        // Ne rien dépenser tant qu'au moins 1 foreuse cuivre n'est pas reliée au cœur
        if(ColonyMason.countDrillsFor(Items.copper) < 2){
            ColonyAutopilot.setPhase("attente cuivre");
            return;
        }

        // --- PHASE 2 : Défense précoce (2 Duos + 4 Murs, rapide mais sobre en cuivre) ---
        int earlyDuos = ColonyMason.countIncludingQueued(Blocks.duo);
        if(earlyDuos < 2 && ColonyMason.placeable(Blocks.duo)){
            if(!ColonyMason.canAfford(Blocks.duo)){
                ColonyAutopilot.setPhase("épargne défense");
                return;
            }
            ColonyAutopilot.setPhase("défense précoce");
            if(placeDefenseTurret(core, Blocks.duo, Items.copper, earlyDuos)) return;
        }
        int earlyWalls = ColonyMason.countIncludingQueued(Blocks.copperWall);
        if(earlyWalls < 4 && ColonyMason.placeable(Blocks.copperWall) && cu >= 40){
            ColonyAutopilot.setPhase("murs défense");
            if(placeFrontWall(core, Blocks.copperWall, earlyWalls)) return;
        }

        // --- PHASE 3 : Industrie (Silicium prioritaire pour les unités, puis Graphite) & Énergie ---
        if(ColonyMason.countIncludingQueued(Blocks.siliconSmelter) < 1 && ColonyMason.placeable(Blocks.siliconSmelter)
            && ColonyMason.orePresent(Items.sand, 40) && ColonyMason.orePresent(Items.coal, 40)){
            if(!ColonyMason.canAfford(Blocks.siliconSmelter)){
                ColonyAutopilot.setPhase("épargne silicium");
                return;
            }
            ColonyAutopilot.setPhase("silicium");
            if(ColonyAutopilot.placeNearOre(Blocks.siliconSmelter, Items.sand, 0)) return;
        }

        Building smelter = ColonyMason.first(Blocks.siliconSmelter);
        Building press = ColonyMason.first(Blocks.graphitePress);
        if(smelter != null){
            ColonyAutopilot.unclog(smelter, Items.sand, Items.coal);
            ColonyAutopilot.unclog(smelter, Items.coal, Items.sand);
            ColonyAutopilot.silenceLeak(smelter, Items.coal, Blocks.graphitePress);
            unclogInputBelts(smelter, Items.silicon);
        }

        Building anchor = smelter != null ? smelter : press;
        if(anchor != null && ColonyMason.countIncludingQueued(Blocks.combustionGenerator) < 2
            && ColonyMason.placeable(Blocks.combustionGenerator)){
            if(!ColonyMason.canAfford(Blocks.combustionGenerator)){
                ColonyAutopilot.setPhase("épargne énergie");
                return;
            }
            ColonyAutopilot.setPhase("énergie");
            if(ColonyAutopilot.placeGenerator(anchor)) return;
        }
        // S'assurer qu'un pylône existe près du four à silicium ET que les générateurs sont reliés !
        if(smelter != null && ColonyMason.countIncludingQueued(Blocks.powerNode) < 1 && ColonyMason.placeable(Blocks.powerNode)){
            ColonyAutopilot.setPhase("énergie");
            if(ColonyAutopilot.placeNode(smelter)) return;
        }
        if(smelter != null){
            ColonyAutopilot.ensurePowerReach(smelter);
        }
        ColonyMason.eachPlaced(b -> {
            if(b.block == Blocks.combustionGenerator){
                ColonyAutopilot.ensurePowerReach(b);
            }
        });
        ColonyAutopilot.relinkAll();

        if(ColonyAutopilot.stepDrills(Items.coal, 4)){
            ColonyAutopilot.setPhase("forage charbon");
            return;
        }
        if(ColonyAutopilot.stepDrills(Items.sand, 3)){
            ColonyAutopilot.setPhase("forage sable");
            return;
        }
        if(cu < 25){
            ColonyAutopilot.setPhase("épargne convoyeurs");
            return;
        }
        if(smelter != null && !ColonyAutopilot.outputReaches(smelter, Items.silicon) && cu >= 25 && siliconExportTries < 12){
            siliconExportTries++;
            ColonyAutopilot.setPhase("flux silicium");
            int before = ColonyMason.directPlaced() + ColonyMason.plansQueued();
            ColonyAutopilot.exportOutput(smelter, Items.silicon, 1);
            if(ColonyMason.directPlaced() + ColonyMason.plansQueued() > before) return;
        }
        if(smelter != null && !ColonyAutopilot.fed(smelter, Items.coal)){
            ColonyAutopilot.setPhase("flux silicium");
            int before = ColonyMason.directPlaced() + ColonyMason.plansQueued();
            for(int s = 0; s < 4 && !ColonyAutopilot.fed(smelter, Items.coal); s++){
                ColonyAutopilot.feed(Items.coal, smelter, s, 1);
                if(ColonyMason.directPlaced() + ColonyMason.plansQueued() > before) return;
            }
        }
        if(smelter != null && !ColonyAutopilot.fed(smelter, Items.sand)){
            ColonyAutopilot.setPhase("flux silicium");
            int before = ColonyMason.directPlaced() + ColonyMason.plansQueued();
            for(int s = 0; s < 4 && !ColonyAutopilot.fed(smelter, Items.sand); s++){
                ColonyAutopilot.feed(Items.sand, smelter, (smelter.rotation + 3 + s) & 3, 1);
                if(ColonyMason.directPlaced() + ColonyMason.plansQueued() > before) return;
            }
        }
        if(ColonyAutopilot.stepFeedGenerators()){
            ColonyAutopilot.setPhase("énergie");
            return;
        }
        // Si le four manque encore d'énergie ou d'ingrédients alors qu'on a du cuivre, forcer la réparation des flux
        if(smelter != null && cu >= 50){
            boolean lowPower = smelter.power == null || smelter.power.status < 0.5f;
            if(lowPower){
                ColonyAutopilot.ensurePowerReach(smelter);
                ColonyAutopilot.relinkAll();
                if(ColonyAutopilot.stepDrills(Items.coal, 6)){
                    ColonyAutopilot.setPhase("charbon énergie");
                    return;
                }
                if(ColonyAutopilot.stepFeedGenerators()){
                    ColonyAutopilot.setPhase("énergie");
                    return;
                }
            }
            if(smelter.items != null && smelter.items.get(Items.sand) == 0 && !ColonyAutopilot.fed(smelter, Items.sand)){
                if(ColonyAutopilot.stepDrills(Items.sand, 4)) return;
            }
            if(smelter.items != null && smelter.items.get(Items.coal) == 0 && !ColonyAutopilot.fed(smelter, Items.coal)){
                if(ColonyAutopilot.stepDrills(Items.coal, 6)) return;
            }
        }
        // 1 Scatter anti-air précoce dès qu'on a cuivre + plomb pour détruire les Flares ennemis
        if(ColonyMason.countIncludingQueued(Blocks.scatter) < 1 && cu >= 120 && pb >= 100
            && ColonyMason.placeable(Blocks.scatter) && ColonyMason.canAfford(Blocks.scatter)){
            ColonyAutopilot.setPhase("défense anti-air");
            if(placeDefenseTurret(core, Blocks.scatter, Items.lead, 2)) return;
        }
        if(smelter != null && !ColonyAutopilot.outputReaches(smelter, Items.silicon) && cu >= 25 && siliconExportTries < 8){
            siliconExportTries++;
            ColonyAutopilot.setPhase("flux silicium");
            ColonyAutopilot.exportOutput(smelter, Items.silicon, 1);
            return;
        }
        // Raccorder les Duos déjà construits à une ligne de cuivre si possible
        if(cu >= 40 && feedUnfedTurrets()){
            ColonyAutopilot.setPhase("flux munitions");
            return;
        }

        // --- PHASE 4 : Usines d'unités (AirFactory prioritaire, puis GroundFactory) ---
        // Si des ennemis attaquent et qu'on a du cuivre, monter à 3 Duos pour tenir les vagues
        if(ColonyControl.queen.threat >= 1 && ColonyMason.countIncludingQueued(Blocks.duo) < 3 && cu >= 80
            && ColonyMason.placeable(Blocks.duo) && ColonyMason.canAfford(Blocks.duo)){
            ColonyAutopilot.setPhase("renfort défense");
            if(placeDefenseTurret(core, Blocks.duo, Items.copper, ColonyMason.countIncludingQueued(Blocks.duo))) return;
        }
        int airCount = ColonyMason.countIncludingQueued(Blocks.airFactory);
        if(airCount < 1 && ColonyMason.placeable(Blocks.airFactory)){
            if(!ColonyMason.canAfford(Blocks.airFactory)){
                // Tant qu'on attend le silicium/cuivre pour l'usine, laisser la défense se renforcer si menacée
                if(ColonyControl.queen.threat >= 1 && ColonyMason.countIncludingQueued(Blocks.duo) < 4 && cu >= 120){
                    ColonyAutopilot.setPhase("renfort défense");
                    if(placeDefenseTurret(core, Blocks.duo, Items.copper, ColonyMason.countIncludingQueued(Blocks.duo))) return;
                }
                ColonyAutopilot.setPhase("épargne usine air");
                return;
            }
            ColonyAutopilot.setPhase("usine aérienne");
            if(placeFactory(Blocks.airFactory, smelter, core)) return;
        }
        ColonyAutopilot.configureFactories();

        Building airFact = ColonyMason.first(Blocks.airFactory);
        if(airFact != null){
            ColonyAutopilot.ensurePowerReach(airFact);
            if(ColonyAutopilot.branchToFactory(airFact, Items.silicon)){
                ColonyAutopilot.setPhase("flux usine");
                return;
            }
        }

        // Presse à graphite ensuite (une fois l'usine aérienne en place)
        if(ColonyMason.countIncludingQueued(Blocks.graphitePress) < 1 && ColonyMason.placeable(Blocks.graphitePress) && cu >= 90){
            ColonyAutopilot.setPhase("graphite");
            if(ColonyAutopilot.placeNearOre(Blocks.graphitePress, Items.coal, 0)) return;
        }
        press = ColonyMason.first(Blocks.graphitePress);
        if(press != null && !ColonyAutopilot.fed(press, Items.coal)){
            ColonyAutopilot.setPhase("flux graphite");
            int before = ColonyMason.directPlaced() + ColonyMason.plansQueued();
            ColonyAutopilot.feed(Items.coal, press, (press.rotation + 1) & 3, 1);
            if(ColonyMason.directPlaced() + ColonyMason.plansQueued() > before || ColonyAutopilot.fed(press, Items.coal)) return;
        }
        if(press != null && !ColonyAutopilot.outputReaches(press, Items.graphite) && cu >= 25 && pressExportTries < 6){
            pressExportTries++;
            ColonyAutopilot.setPhase("flux graphite");
            ColonyAutopilot.exportOutput(press, Items.graphite, 1);
            return;
        }

        int groundCount = ColonyMason.countIncludingQueued(Blocks.groundFactory);
        if(groundCount < 1 && ColonyMason.placeable(Blocks.groundFactory) && cu >= 80 && pb >= 60){
            ColonyAutopilot.setPhase("usine terrestre");
            if(placeFactory(Blocks.groundFactory, smelter, core)) return;
        }
        Building groundFact = ColonyMason.first(Blocks.groundFactory);
        if(groundFact != null){
            ColonyAutopilot.ensurePowerReach(groundFact);
            if(ColonyAutopilot.branchToFactory(groundFact, Items.silicon)){
                ColonyAutopilot.setPhase("flux usine");
                return;
            }
            if(ColonyAutopilot.branchToFactory(groundFact, Items.lead)){
                ColonyAutopilot.setPhase("flux usine");
                return;
            }
        }

        // --- PHASE 5 : Boucle d'auto-amélioration continue ---
        if(selfImprove(core, smelter)){
            return;
        }

        ColonyAutopilot.setPhase(ColonyControl.queen.stance == ColonyQueen.STANCE_RAID ? "assaut" : "auto-optimisation");
    }

    private static boolean selfImprove(CoreBlock.CoreBuild core, Building smelter){
        int wave = Vars.state != null ? Math.max(1, Vars.state.wave) : 1;
        boolean enemyCore = ColonyControl.queen.hasEnemyCore;
        int cu = core.items == null ? 0 : core.items.get(Items.copper);
        int pb = core.items == null ? 0 : core.items.get(Items.lead);
        int si = core.items == null ? 0 : core.items.get(Items.silicon);

        // Réserve minimale de cuivre pour convoyeurs/réparations
        if(cu < 40){
            return false;
        }

        // 5.1 Goulot énergie : ajouter un générateur SEULEMENT si tous les actuels sont alimentés et qu'il y a déficit
        float[] power = powerStats();
        float powerBalance = power[0];
        float powerNeeded = power[1];
        int gens = ColonyMason.countIncludingQueued(Blocks.combustionGenerator);
        if(ColonyAutopilot.stepFeedGenerators()){
            ColonyAutopilot.setPhase("renfort énergie");
            return true;
        }
        if(powerNeeded > 0.1f && powerBalance < 0.3f && gens < 4 && smelter != null
            && ColonyMason.placeable(Blocks.combustionGenerator) && ColonyMason.canAfford(Blocks.combustionGenerator)){
            ColonyAutopilot.setPhase("renfort énergie");
            if(ColonyAutopilot.placeGenerator(smelter)) return true;
        }

        // 5.2 Escalade défense : Duos (jusqu'à 5), Scatters anti-air (jusqu'à 2), Arcs (jusqu'à 2), Murs (jusqu'à 8)
        int targetDuos = Math.min(5, 2 + wave / 2 + (enemyCore ? 1 : 0));
        int duos = ColonyMason.countIncludingQueued(Blocks.duo);
        if(duos < targetDuos && cu >= 80 && ColonyMason.placeable(Blocks.duo) && ColonyMason.canAfford(Blocks.duo)){
            ColonyAutopilot.setPhase("renfort défense");
            if(placeDefenseTurret(core, Blocks.duo, Items.copper, duos)) return true;
        }

        int scatters = ColonyMason.countIncludingQueued(Blocks.scatter);
        if(scatters < 2 && cu >= 120 && pb >= 100 && ColonyMason.placeable(Blocks.scatter) && ColonyMason.canAfford(Blocks.scatter)){
            ColonyAutopilot.setPhase("défense anti-air");
            if(placeDefenseTurret(core, Blocks.scatter, Items.lead, scatters + 2)) return true;
        }

        int arcs = ColonyMason.countIncludingQueued(Blocks.arc);
        if(arcs < 2 && powerBalance > 1.0f && cu >= 100 && pb >= 100 && ColonyMason.placeable(Blocks.arc) && ColonyMason.canAfford(Blocks.arc)){
            ColonyAutopilot.setPhase("défense électrique");
            if(placeDefenseTurret(core, Blocks.arc, null, arcs + 4)) return true;
        }

        int targetWalls = Math.min(8, 4 + wave);
        int walls = ColonyMason.countIncludingQueued(Blocks.copperWall);
        if(walls < targetWalls && cu >= 80 && ColonyMason.placeable(Blocks.copperWall) && ColonyMason.canAfford(Blocks.copperWall)){
            ColonyAutopilot.setPhase("renfort murs");
            if(placeFrontWall(core, Blocks.copperWall, walls)) return true;
        }

        // 5.3 Escalade économie
        if(cu < 250 && ColonyAutopilot.stepDrills(Items.copper, 5)){
            ColonyAutopilot.setPhase("expansion cuivre");
            return true;
        }
        if(ColonyAutopilot.stepLink(Items.copper)){
            ColonyAutopilot.setPhase("flux cuivre");
            return true;
        }
        if(pb < 250 && ColonyAutopilot.stepDrills(Items.lead, 4)){
            ColonyAutopilot.setPhase("expansion plomb");
            return true;
        }
        if(ColonyAutopilot.stepLink(Items.lead)){
            ColonyAutopilot.setPhase("flux plomb");
            return true;
        }

        // 5.4 Escalade armée : 2e usine aérienne si silicium/plomb abondants
        int airCount = ColonyMason.countIncludingQueued(Blocks.airFactory);
        if(airCount < 2 && si >= 60 && pb >= 140 && cu >= 120 && powerBalance > 0.4f
            && ColonyMason.placeable(Blocks.airFactory) && ColonyMason.canAfford(Blocks.airFactory)){
            ColonyAutopilot.setPhase("expansion usine");
            if(placeFactory(Blocks.airFactory, smelter, core)) return true;
        }

        return false;
    }

    private static boolean placeDefenseTurret(CoreBlock.CoreBuild core, Block turret, Item ammo, int index){
        float[] aim = ColonyAutopilot.threatPoint(core);
        int rot = ColonyAutopilot.rotTowardTile(core.tileX(), core.tileY(), Math.round(aim[0]), Math.round(aim[1]));
        int perp = (rot + 1) & 3;
        int spread = (index % 2 == 0 ? 1 : -1) * ((index + 1) / 2) * 2;
        int dist = 7 + (index / 3) * 2;
        int tx = core.tileX() + ColonyAutopilot.dx(rot) * dist + ColonyAutopilot.dx(perp) * spread;
        int ty = core.tileY() + ColonyAutopilot.dy(rot) * dist + ColonyAutopilot.dy(perp) * spread;
        int[] spot = ColonyMason.findSpot(turret, tx, ty, 5, false);
        if(spot == null) spot = ColonyMason.findSpot(turret, tx, ty, 8, true);
        if(spot == null || !ColonyMason.canAfford(turret)) return false;
        if(!ColonyMason.placeBlock(turret, spot[0], spot[1], rot)) return false;
        Building built = Vars.world.build(spot[0], spot[1]);
        if(built != null){
            if(ammo != null){
                ColonyAutopilot.feed(ammo, built, (rot + 2) & 3, 1);
            }else{
                ColonyAutopilot.ensurePowerReach(built);
            }
        }
        return true;
    }

    private static boolean placeFrontWall(CoreBlock.CoreBuild core, Block wall, int index){
        float[] aim = ColonyAutopilot.threatPoint(core);
        int rot = ColonyAutopilot.rotTowardTile(core.tileX(), core.tileY(), Math.round(aim[0]), Math.round(aim[1]));
        int perp = (rot + 1) & 3;
        int spread = (index % 2 == 0 ? 1 : -1) * ((index + 1) / 2);
        int tx = core.tileX() + ColonyAutopilot.dx(rot) * 10 + ColonyAutopilot.dx(perp) * spread;
        int ty = core.tileY() + ColonyAutopilot.dy(rot) * 10 + ColonyAutopilot.dy(perp) * spread;
        int[] spot = ColonyMason.findSpot(wall, tx, ty, 3, false);
        if(spot == null) spot = ColonyMason.findSpot(wall, tx, ty, 5, true);
        if(spot == null || !ColonyMason.canAfford(wall)) return false;
        return ColonyMason.placeBlock(wall, spot[0], spot[1], 0);
    }

    private static boolean placeFactory(Block block, Building smelter, CoreBlock.CoreBuild core){
        int px = smelter != null ? smelter.tileX() : core.tileX();
        int py = smelter != null ? smelter.tileY() + 4 : core.tileY() + 6;
        Item flowItem = block == Blocks.airFactory ? Items.silicon : Items.lead;
        int[] spot = ColonyAutopilot.spotOnFlow(block, flowItem);
        if(spot == null) spot = ColonyMason.findSpot(block, px, py, 12, false);
        if(spot == null) spot = ColonyMason.findSpot(block, core.tileX(), core.tileY(), 16, true);
        if(spot == null) return false;
        int rot = ColonyAutopilot.openFront(block, spot[0], spot[1]);
        if(rot < 0) rot = smelter != null ? (smelter.rotation + 2) & 3 : 1;
        if(!ColonyMason.placeBlock(block, spot[0], spot[1], rot)) return false;
        Building factory = Vars.world.build(spot[0], spot[1]);
        if(factory != null){
            if(smelter != null && smelter.block instanceof GenericCrafter && Items.silicon != null){
                int side = (smelter.rotation + 2) & 3;
                int[] from = ColonyMason.outside(smelter, side, Math.max(0, smelter.block.size / 2));
                int[] into = ColonyMason.outside(factory, (rot + 2) & 3, 1);
                if(from != null && into != null){
                    ColonyMason.routeOnto(Items.silicon, from[0], from[1], into[0], into[1],
                        ColonyAutopilot.rotTowardTile(into[0], into[1], factory.tileX(), factory.tileY()));
                }
            }
            ColonyAutopilot.branchToFactory(factory, Items.silicon);
            if(block == Blocks.groundFactory){
                ColonyAutopilot.branchToFactory(factory, Items.lead);
            }
            ColonyAutopilot.ensurePowerReach(factory);
        }
        ColonyAutopilot.configureFactories();
        return true;
    }

    /** Empêche le produit d'un four (ex: silicium) de boucher ses propres convoyeurs d'entrée (sable/charbon). */
    private static void unclogInputBelts(Building crafter, Item product){
        if(crafter == null || product == null || Vars.world == null) return;
        int cx = crafter.tileX(), cy = crafter.tileY();
        for(int dy = -3; dy <= 4; dy++){
            for(int dx = -3; dx <= 4; dx++){
                Building b = Vars.world.build(cx + dx, cy + dy);
                if(b == null || b == crafter || b.team != crafter.team || b.items == null) continue;
                if(!ColonyMason.isBelt(b.block)) continue;
                int lane = ColonyMason.lane(b.tileX(), b.tileY());
                if(lane >= 0 && lane != product.id && b.items.get(product) > 0){
                    b.items.remove(product, b.items.get(product));
                }
            }
        }
    }

    private static boolean feedUnfedTurrets(){
        if(Groups.build == null) return false;
        mindustry.game.Team team = ColonyMason.team();
        for(Building b : Groups.build){
            if(b == null || !b.isValid() || b.team != team) continue;
            if(b.block == Blocks.duo && !ColonyAutopilot.fed(b, Items.copper)){
                if(ColonyAutopilot.branchToFactory(b, Items.copper)) return true;
            }else if(b.block == Blocks.scatter && !ColonyAutopilot.fed(b, Items.lead)){
                if(ColonyAutopilot.branchToFactory(b, Items.lead)) return true;
            }
        }
        return false;
    }

    private static float[] powerStats(){
        float balance = 0f;
        float needed = 0f;
        if(Groups.build == null) return new float[]{0f, 0f};
        mindustry.game.Team team = ColonyMason.team();
        java.util.HashSet<PowerGraph> graphs = new java.util.HashSet<PowerGraph>();
        for(Building b : Groups.build){
            if(b == null || b.team != team || b.power == null || b.power.graph == null) continue;
            if(graphs.add(b.power.graph)){
                balance += b.power.graph.getPowerBalance();
                needed += b.power.graph.getPowerNeeded();
            }
        }
        return new float[]{balance, needed};
    }
}
