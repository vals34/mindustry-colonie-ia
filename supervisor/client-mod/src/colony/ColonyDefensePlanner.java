package colony;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.List;

/**
 * Planificateur de défense v4 :
 * - Ligne de grands murs (CopperWallLarge 2x2) en première ligne face au couloir Pathfinder ennemi
 * - Rangée ordonnée de Duos + Arcs électriques juste derrière les murs
 * - Routeur de munitions Cuivre derrière les Duos, alimenté par convoyeur
 * - Scatters anti-air et Menders derrière la ligne
 */
public final class ColonyDefensePlanner{
    private ColonyDefensePlanner(){
    }

    public static boolean stepDefense(boolean urgentEarly){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null || core.items == null) return false;
        List<ColonyTerrain.Front> fronts = ColonyTerrain.fronts();
        if(fronts.isEmpty()) return false;

        boolean attackMap = ColonyTerrain.isAttackMap();
        boolean airThreat = ColonyTerrain.airThreat();
        int frontCount = fronts.size();

        int cu = core.items.get(Items.copper);
        int pb = core.items.get(Items.lead);
        int totalDuos = ColonyMason.count(Blocks.duo);
        int totalScatters = ColonyMason.count(Blocks.scatter);
        int totalWalls = ColonyMason.count(Blocks.copperWall);
        int totalLargeWalls = ColonyMason.count(Blocks.copperWallLarge);
        int totalArcs = ColonyMason.count(Blocks.arc);
        int totalRouters = countDefenseRouters(core);
        boolean hasPower = ColonyMason.count(Blocks.combustionGenerator) >= 1;

        int wantDuos = attackMap ? 3 : (urgentEarly ? Math.min(6, 4 + frontCount) : Math.min(12, 8 + frontCount * 2));
        int wantScatters = attackMap ? 1 : (airThreat ? 5 : (urgentEarly ? 2 : 4));
        int wantLargeWalls = attackMap ? 2 : (urgentEarly ? Math.min(4, 2 + frontCount) : Math.min(6, 3 + frontCount * 2));
        int wantWalls = attackMap ? 2 : Math.min(8, 3 + frontCount * 2);
        int wantArcs = (!attackMap && hasPower) ? (urgentEarly ? Math.min(3, 1 + frontCount) : Math.min(6, 3 + frontCount)) : 0;

        // 1. Grands murs en première ligne AVANT d'empiler des Duos nus ! (au moins 1 grand mur dès qu'on a 2 Duos)
        if(totalLargeWalls < Math.min(wantLargeWalls, Math.max(1, frontCount)) && totalDuos >= 2
            && cu >= 24 && ColonyMason.canAfford(Blocks.copperWallLarge) && ColonyMason.placeable(Blocks.copperWallLarge)){
            ColonyTerrain.Front f = fronts.get(totalLargeWalls % frontCount);
            if(placeLine(Blocks.copperWallLarge, core, f, 7, totalLargeWalls / frontCount, 2)) return true;
        }

        // 2. Scatters anti-air (portée 27.5 tuiles)
        boolean savingForScatter = !attackMap && totalDuos >= 3 && pb >= 45
            && totalScatters < (airThreat ? 3 : 1) && ColonyMason.placeable(Blocks.scatter);
        if(totalScatters < wantScatters){
            boolean needNow = airThreat || totalScatters < 1 || totalDuos >= 3;
            if(needNow && cu >= 85 && pb >= 45 && ColonyMason.canAfford(Blocks.scatter) && ColonyMason.placeable(Blocks.scatter)){
                ColonyTerrain.Front f = fronts.get(totalScatters % frontCount);
                if(placeLine(Blocks.scatter, core, f, 5, totalScatters / frontCount, 2)) return true;
            }
        }
        if(savingForScatter && cu < 85){
            return false;
        }

        // 3. Arcs électriques (75 DPS perçant, zéro munitions — juste derrière les grands murs !)
        if(totalArcs < wantArcs && cu >= 50 && pb >= 50 && ColonyMason.canAfford(Blocks.arc) && ColonyMason.placeable(Blocks.arc)){
            ColonyTerrain.Front f = fronts.get(totalArcs % frontCount);
            if(placeLine(Blocks.arc, core, f, 5, totalArcs / frontCount, 1)) return true;
        }

        // 4. Duos en rangée ordonnée juste derrière les murs (dist 6)
        if(totalDuos < wantDuos && cu >= 35 && ColonyMason.canAfford(Blocks.duo) && ColonyMason.placeable(Blocks.duo)){
            ColonyTerrain.Front f = fronts.get(totalDuos % frontCount);
            if(placeLine(Blocks.duo, core, f, 5, totalDuos / frontCount, 1)) return true;
        }

        // 5. Routeur de munitions Cuivre derrière la rangée de Duos (pour alimentation continue par tapis !)
        if(!attackMap && totalDuos >= 3 && totalRouters < Math.min(2, frontCount)
            && cu >= 12 && ColonyMason.canAfford(Blocks.router) && ColonyMason.placeable(Blocks.router)){
            if(placeAmmoRouterBehindDuos(core)) return true;
        }

        // 6. Grands murs complémentaires en première ligne (dist 8)
        if(totalLargeWalls < wantLargeWalls && cu >= 24 && ColonyMason.canAfford(Blocks.copperWallLarge) && ColonyMason.placeable(Blocks.copperWallLarge)){
            ColonyTerrain.Front f = fronts.get(totalLargeWalls % frontCount);
            if(placeLine(Blocks.copperWallLarge, core, f, 7, totalLargeWalls / frontCount, 2)) return true;
        }

        // 7. Menders (soignent les grands murs et Arcs)
        if(!attackMap && hasPower && ColonyMason.count(Blocks.mender) < Math.min(2, frontCount) && cu >= 30 && pb >= 25
            && ColonyMason.canAfford(Blocks.mender) && ColonyMason.placeable(Blocks.mender)){
            ColonyTerrain.Front f = fronts.get(0);
            if(placeLine(Blocks.mender, core, f, 6, 0, 2)) return true;
        }

        // 8. Murs de cuivre 1x1 pour combler les brèches de la ligne
        if(totalWalls < wantWalls && cu >= 12 && ColonyMason.placeable(Blocks.copperWall)){
            ColonyTerrain.Front f = fronts.get(totalWalls % frontCount);
            if(placeLine(Blocks.copperWall, core, f, 7, totalWalls / frontCount, 1)) return true;
        }

        return false;
    }

    public static boolean stepFeedTurrets(){
        if(Groups.build == null) return false;
        Team team = ColonyMason.team();
        // 1. Alimenter tous les Arcs et Menders en électricité
        for(Building b : Groups.build){
            if(b == null || b.team != team || (b.block != Blocks.arc && b.block != Blocks.mender)) continue;
            if(b.power == null || b.power.graph == null || b.power.graph.producers.size == 0){
                if(ColonyBotBrain.chainPowerTo(b)) return true;
            }
        }
        // 2. Alimenter les Routeurs de munitions Cuivre derrière les Duos via la foreuse Cuivre la plus proche
        Building bestCuDrill = null;
        for(Building r : Groups.build){
            if(r == null || r.team != team || r.block != Blocks.router) continue;
            if(ColonyMason.lane(r.tileX(), r.tileY()) != Items.copper.id) continue;
            if(!touchesBlock(r, Blocks.duo)) continue;
            boolean fed = false;
            bestCuDrill = null;
            int bestD = Integer.MAX_VALUE;
            for(Building d : Groups.build){
                if(d == null || d.team != team || !(d.block instanceof Drill)) continue;
                if(ColonyMason.sourceItem(d) != Items.copper.id) continue;
                if(ColonyBeltRouter.isAlreadyConnected(d, r, Items.copper)){
                    fed = true;
                    break;
                }
                int dist = Math.abs(d.tileX() - r.tileX()) + Math.abs(d.tileY() - r.tileY());
                if(dist < bestD){
                    bestD = dist;
                    bestCuDrill = d;
                }
            }
            if(!fed && bestCuDrill != null && bestD <= 45){
                if(ColonyBeltRouter.routeBuildingToTarget(bestCuDrill, r, Items.copper)) return true;
            }
        }
        return false;
    }

    private static boolean placeAmmoRouterBehindDuos(CoreBlock.CoreBuild core){
        if(Groups.build == null || Vars.world == null) return false;
        Team team = ColonyMason.team();
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        int bestX = -1, bestY = -1, bestAdjDuos = 0;
        for(Building b : Groups.build){
            if(b == null || b.team != team || b.block != Blocks.duo) continue;
            for(int d = 0; d < 4; d++){
                int x = b.tileX() + dx[d], y = b.tileY() + dy[d];
                if(!canPlaceDefense(Blocks.router, x, y, core, team)) continue;
                // Ne pas coller un routeur contre un autre routeur
                if(hasAdjacentBlock(x, y, Blocks.router, team)) continue;
                int adjDuos = countAdjacentBlock(x, y, Blocks.duo, team);
                // Préfère le côté tourné vers le cœur (derrière les Duos)
                int distCore = Math.abs(x - core.tileX()) + Math.abs(y - core.tileY());
                int duoDistCore = Math.abs(b.tileX() - core.tileX()) + Math.abs(b.tileY() - core.tileY());
                int score = adjDuos * 10 + (distCore <= duoDistCore ? 4 : 0);
                if(score > bestAdjDuos){
                    bestAdjDuos = score;
                    bestX = x;
                    bestY = y;
                }
            }
        }
        if(bestX >= 0){
            return ColonyMason.queueConfiguredPlan(Blocks.router, bestX, bestY, 0, null, Items.copper.id);
        }
        return false;
    }

    private static int countDefenseRouters(CoreBlock.CoreBuild core){
        if(Groups.build == null) return 0;
        Team team = ColonyMason.team();
        int c = 0;
        for(Building b : Groups.build){
            if(b != null && b.team == team && b.block == Blocks.router && touchesBlock(b, Blocks.duo)) c++;
        }
        return c;
    }

    private static boolean touchesBlock(Building b, Block target){
        if(b == null || Vars.world == null) return false;
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        for(int d = 0; d < 4; d++){
            Building nb = Vars.world.build(b.tileX() + dx[d], b.tileY() + dy[d]);
            if(nb != null && nb.team == b.team && nb.block == target) return true;
        }
        return false;
    }

    private static boolean hasAdjacentBlock(int x, int y, Block blk, Team team){
        return countAdjacentBlock(x, y, blk, team) > 0;
    }

    private static int countAdjacentBlock(int x, int y, Block blk, Team team){
        int[] dx = {1, 0, -1, 0};
        int[] dy = {0, 1, 0, -1};
        int c = 0;
        for(int d = 0; d < 4; d++){
            Building nb = Vars.world.build(x + dx[d], y + dy[d]);
            if(nb != null && nb.team == team && nb.block == blk) c++;
        }
        return c;
    }

    /**
     * Place un bloc le long d'une ligne perpendiculaire à l'axe d'approche ennemi (goulet Pathfinder).
     */
    private static boolean placeLine(Block block, CoreBlock.CoreBuild core, ColonyTerrain.Front f, int idealDist, int slotIdx, int step){
        Team team = ColonyMason.team();
        int aimX = f.chokeX;
        int aimY = f.chokeY;
        if(f.path != null && !f.path.isEmpty()){
            int idx = Math.max(0, f.path.size() - Math.max(7, idealDist + 3));
            int[] entry = f.path.get(idx);
            aimX = entry[0];
            aimY = entry[1];
        }
        double dx0 = aimX - core.tileX();
        double dy0 = aimY - core.tileY();
        double len = Math.hypot(dx0, dy0);
        if(len < 1.0){ dx0 = 0; dy0 = 1; len = 1.0; }
        double ux = dx0 / len;
        double uy = dy0 / len;
        double px = -uy;
        double py = ux;

        // Balayage symétrique le long de la ligne perpendiculaire : 0, +1, -1, +2, -2, ...
        int[] offsets = {0, 1, -1, 2, -2, 3, -3, 4, -4};
        int startOff = slotIdx % offsets.length;
        for(int dShift = 0; dShift <= 2; dShift++){
            int dist = idealDist + (dShift == 1 ? 1 : (dShift == 2 ? -1 : 0));
            for(int k = 0; k < offsets.length; k++){
                int off = offsets[(startOff + k) % offsets.length] * step;
                int x = core.tileX() + (int)Math.round(ux * dist + px * off);
                int y = core.tileY() + (int)Math.round(uy * dist + py * off);
                if(canPlaceDefense(block, x, y, core, team)){
                    return ColonyMason.queueConfiguredPlan(block, x, y, 0, null, -1);
                }
            }
        }
        // Repli en spirale autour du point d'ancrage
        int anchorX = core.tileX() + (int)Math.round(ux * idealDist);
        int anchorY = core.tileY() + (int)Math.round(uy * idealDist);
        for(int r = 1; r <= 7; r++){
            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    if(Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int x = anchorX + dx, y = anchorY + dy;
                    if(canPlaceDefense(block, x, y, core, team)){
                        return ColonyMason.queueConfiguredPlan(block, x, y, 0, null, -1);
                    }
                }
            }
        }
        return false;
    }

    private static boolean canPlaceDefense(Block block, int x, int y, CoreBlock.CoreBuild core, Team team){
        if(Vars.world == null) return false;
        if(x < 2 || y < 2 || x >= Vars.world.width() - 2 || y >= Vars.world.height() - 2) return false;
        if(ColonyMason.footprintOccupied(block, x, y)) return false;
        if(ColonyMason.coversCoreClearance(block, x, y, core)) return false;
        if(ColonyMason.coversSpawn(block, x, y)) return false;
        if(!Build.validPlaceIgnoreUnits(block, team, x, y, 0, true, true)) return false;
        Tile t = Vars.world.tile(x, y);
        if((block == Blocks.copperWall || block == Blocks.copperWallLarge) && t != null
            && (t.drop() == Items.copper || t.drop() == Items.lead)){
            return false;
        }
        return true;
    }
}
