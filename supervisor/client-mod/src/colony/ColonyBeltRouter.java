package colony;

import arc.math.geom.Point2;
import arc.struct.IntFloatMap;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Builderc;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Routeur de convoyeurs A* 3D (x, y, dir) v4 :
 * - Anti-contamination stricte : aucun tapis ne longe une foreuse ou un four d'un autre minerai
 * - Fusion Steiner sur tronc unique (inclut les BuildPlan en cours de pose -> zéro tapis parallèle !)
 * - Croisement perpendiculaire via Junction + saut d'obstacles 1..3 tuiles via BridgeConveyor (Point2 relatif)
 * - Vérification de connexion sensible au minerai (lane == item.id)
 * - 100 % BuildPlan (directPlaced == 0)
 */
public final class ColonyBeltRouter{
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};
    private static final int MAX_NODES = 14000;

    private static final class Node{
        final int x, y, dir;
        final float g, f;
        final Node parent;
        final int kind; // 0=belt, 1=merge, 2=junction, 3=bridge
        final int bridgeLen;

        Node(int x, int y, int dir, float g, float f, Node parent, int kind, int bridgeLen){
            this.x = x; this.y = y; this.dir = dir;
            this.g = g; this.f = f;
            this.parent = parent;
            this.kind = kind;
            this.bridgeLen = bridgeLen;
        }
    }

    private static final java.util.HashMap<Long, Integer> failedRouteTicks = new java.util.HashMap<>();
    private static int routeTick = 0;

    public static void clearCooldowns(){
        failedRouteTicks.clear();
        routeTick = 0;
    }

    private ColonyBeltRouter(){
    }

    /** Connecte une foreuse ou usine vers le cœur via A* 3D (tronc unique + jonctions + ponts). */
    public static boolean routeBuildingToCore(Building src, Item item){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(src == null || item == null || core == null) return false;
        return routeBuildingToTarget(src, core, item);
    }

    /** Connecte un bâtiment source (foreuse / usine / routeur) vers un bâtiment cible (cœur / four / usine / tourelle / routeur). */
    public static boolean routeBuildingToTarget(Building src, Building target, Item item){
        if(src == null || target == null || item == null || Vars.world == null) return false;
        if(src.pos() == target.pos()) return false;
        if(isAlreadyConnected(src, target, item)) return true;

        routeTick++;
        long rkey = (((long)src.pos()) << 32) ^ (target.pos() & 0xffffffffL) ^ ((long)item.id << 56);
        Integer lastFail = failedRouteTicks.get(rkey);
        if(lastFail != null && routeTick - lastFail < 28) return false;

        int w = Vars.world.width();
        int h = Vars.world.height();
        Team team = ColonyMason.team();

        Set<Integer> srcTiles = footprintSet(src, w);
        Set<Integer> tgtTiles = footprintSet(target, w);

        // Pré-calcule les convoyeurs (construits + BuildPlans en cours) du même item qui atteignent déjà la cible
        Set<Integer> goodTrunks = findConnectedTrunks(target, item, w, h, team);
        boolean preferTrunkMerge = !goodTrunks.isEmpty()
            && (!(target instanceof CoreBlock.CoreBuild) || countDrillsOnTrunk(goodTrunks, item, w, h, team) < 6);

        // Échantillon de tuiles du tronc pour l'heuristique Steiner (distance min exacte au tronc)
        List<int[]> trunkPts = new ArrayList<>();
        if(preferTrunkMerge){
            for(Integer tk : goodTrunks){
                trunkPts.add(new int[]{tk % w, tk / w});
            }
        }

        // Tuiles de départ autour de la source
        List<int[]> starts = new ArrayList<>();
        int size = src.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int tx = src.tileX() + o + dx;
                int ty = src.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = tx + DX[d];
                    int ny = ty + DY[d];
                    if(nx < 1 || ny < 1 || nx >= w - 1 || ny >= h - 1) continue;
                    int nkey = ny * w + nx;
                    if(srcTiles.contains(nkey)) continue;
                    if(tgtTiles.contains(nkey)) return true; // Déjà collé à la cible !
                    Building nb = Vars.world.build(nx, ny);
                    if(nb == null){
                        if(canPlaceBelt(nx, ny, team) && isTileSafeForItem(nx, ny, item, src, target, w, h, team)){
                            starts.add(new int[]{nx, ny, d});
                        }
                    }else if(nb.team == team && goodTrunks.contains(nkey)){
                        if(nb.block instanceof Conveyor){
                            int backX = nx + DX[nb.rotation];
                            int backY = ny + DY[nb.rotation];
                            if(!srcTiles.contains(backY * w + backX)){
                                return true;
                            }
                        }
                    }
                }
            }
        }
        if(starts.isEmpty()){
            failedRouteTicks.put(rkey, routeTick);
            return false;
        }

        boolean canBridge = ColonyMason.placeable(Blocks.itemBridge);
        boolean canJunction = ColonyMason.placeable(Blocks.junction);
        int gx = target.tileX();
        int gy = target.tileY();

        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(n -> n.f));
        IntFloatMap bestG = new IntFloatMap();
        for(int[] st : starts){
            int sx = st[0], sy = st[1], sd = st[2];
            float hCost = heur(sx, sy, gx, gy, trunkPts);
            int state = ((sy * w + sx) << 2) | sd;
            bestG.put(state, 1f);
            open.add(new Node(sx, sy, sd, 1f, 1f + hCost, null, 0, 0));
        }

        Node goal = null;
        int expanded = 0;
        while(!open.isEmpty() && expanded++ < MAX_NODES){
            Node cur = open.poll();
            int curState = ((cur.y * w + cur.x) << 2) | cur.dir;
            if(cur.g > bestG.get(curState, Float.MAX_VALUE) + 0.001f) continue;

            // 1) Vérifie si la case actuelle touche directement la cible
            //    (si un tronc existe déjà pour le cœur, on ajoute un petit malus à une 2e entrée directe pour forcer la fusion !)
            for(int d = 0; d < 4; d++){
                int ax = cur.x + DX[d];
                int ay = cur.y + DY[d];
                if(ax < 0 || ay < 0 || ax >= w || ay >= h) continue;
                if(tgtTiles.contains(ay * w + ax)){
                    float directPen = (preferTrunkMerge && target instanceof CoreBlock.CoreBuild) ? 14f : 0f;
                    if(directPen == 0f || cur.g + directPen <= (open.isEmpty() ? Float.MAX_VALUE : open.peek().f + 0.1f)){
                        goal = new Node(cur.x, cur.y, d, cur.g + directPen, cur.g + directPen, cur.parent, cur.kind, cur.bridgeLen);
                        break;
                    }
                }
            }
            if(goal != null) break;

            // 2) Transitions vers les 4 directions
            for(int nd = 0; nd < 4; nd++){
                if(cur.parent != null && nd == ((cur.dir + 2) & 3)) continue;
                int nx = cur.x + DX[nd];
                int ny = cur.y + DY[nd];
                if(nx < 1 || ny < 1 || nx >= w - 1 || ny >= h - 1) continue;
                int nkey = ny * w + nx;
                if(srcTiles.contains(nkey)) continue;

                float turnPenalty = (nd == cur.dir) ? 0f : 0.25f;
                Building nb = Vars.world.build(nx, ny);

                // A) Fusion sur tronc existant (construit OU planifié) du même item !
                if(goodTrunks.contains(nkey)){
                    int existingRot = beltRotationAt(nx, ny, team);
                    if(existingRot >= 0 && existingRot == ((nd + 2) & 3)) continue; // Pas face-à-face
                    Node curOriented = new Node(cur.x, cur.y, nd, cur.g, cur.g, cur.parent, cur.kind, cur.bridgeLen);
                    goal = new Node(nx, ny, nd, cur.g + 0.05f, cur.g + 0.05f, curOriented, 1, 0);
                    break;
                }

                // B) Tuile vide constructible et SANS contamination -> Convoyeur
                if(nb == null && canPlaceBelt(nx, ny, team)){
                    boolean touchesTarget = isAdjacentToFootprint(nx, ny, tgtTiles, w, h);
                    // Un convoyeur intermédiaire ne doit JAMAIS longer un four (ex. SiliconSmelter) ou une foreuse étrangère !
                    if(!isTileSafeForItem(nx, ny, item, src, touchesTarget ? target : null, w, h, team)){
                        continue;
                    }
                    float ng = cur.g + 1.0f + turnPenalty;
                    if(ColonyTerrain.isOnEnemyPath(nx, ny)) ng += 0.6f;
                    int nstate = (nkey << 2) | nd;
                    if(ng < bestG.get(nstate, Float.MAX_VALUE)){
                        bestG.put(nstate, ng);
                        float nf = ng + heur(nx, ny, gx, gy, trunkPts);
                        open.add(new Node(nx, ny, nd, ng, nf, cur, 0, 0));
                    }
                    continue;
                }

                // C) Croisement perpendiculaire via Junction (tout droit uniquement)
                if(canJunction && nd == cur.dir && nb != null && nb.team == team && nb.block instanceof Conveyor){
                    if((nb.rotation & 1) != (nd & 1)){
                        int ax = nx + DX[nd];
                        int ay = ny + DY[nd];
                        if(ax >= 1 && ay >= 1 && ax < w - 1 && ay < h - 1){
                            int akey = ay * w + ax;
                            Building ab = Vars.world.build(ax, ay);
                            boolean afterOk = tgtTiles.contains(akey)
                                || (ab == null && canPlaceBelt(ax, ay, team) && isTileSafeForItem(ax, ay, item, src, target, w, h, team))
                                || goodTrunks.contains(akey);
                            if(afterOk){
                                float ng = cur.g + 4.0f;
                                int nstate = (nkey << 2) | nd;
                                if(ng < bestG.get(nstate, Float.MAX_VALUE)){
                                    bestG.put(nstate, ng);
                                    float nf = ng + heur(nx, ny, gx, gy, trunkPts);
                                    open.add(new Node(nx, ny, nd, ng, nf, cur, 2, 0));
                                }
                            }
                        }
                    }
                }

                // D) Pont (BridgeConveyor) pour sauter 1 à 3 cases bloquées (rocher, eau, convoyeur, foreuse étrangère)
                if(canBridge && cur.kind == 0 && !isOccupiedOrPlanned(cur.x, cur.y)){
                    for(int k = 2; k <= 4; k++){
                        int lx = cur.x + DX[nd] * k;
                        int ly = cur.y + DY[nd] * k;
                        if(lx < 1 || ly < 1 || lx >= w - 1 || ly >= h - 1) break;
                        int lkey = ly * w + lx;
                        if(srcTiles.contains(lkey) || tgtTiles.contains(lkey)) continue;
                        if(Vars.world.build(lx, ly) == null && canPlaceBelt(lx, ly, team)
                            && isTileSafeForItem(lx, ly, item, src, target, w, h, team)
                            && Build.validPlaceIgnoreUnits(Blocks.itemBridge, team, lx, ly, 0, true, true)
                            && Build.validPlaceIgnoreUnits(Blocks.itemBridge, team, cur.x, cur.y, 0, true, true)){
                            float ng = cur.g + 4.0f + 1.0f * k + turnPenalty;
                            int lstate = (lkey << 2) | nd;
                            if(ng < bestG.get(lstate, Float.MAX_VALUE)){
                                bestG.put(lstate, ng);
                                float nf = ng + heur(lx, ly, gx, gy, trunkPts);
                                open.add(new Node(lx, ly, nd, ng, nf, cur, 3, k));
                            }
                            break;
                        }
                    }
                }
            }
            if(goal != null) break;
        }

        if(goal == null){
            failedRouteTicks.put(rkey, routeTick);
            return false;
        }

        List<Node> path = new ArrayList<>();
        for(Node n = goal; n != null; n = n.parent){
            path.add(n);
        }
        Collections.reverse(path);

        // Émission 100 % BuildPlan (directPlaced == 0)
        int queued = 0;
        for(int i = 0; i < path.size(); i++){
            Node n = path.get(i);
            if(n.kind == 1) continue; // Tronc existant déjà construit ou planifié
            int outDir = n.dir;
            if(i + 1 < path.size()){
                Node next = path.get(i + 1);
                if(next.kind == 3){
                    int dx = next.x - n.x;
                    int dy = next.y - n.y;
                    if(ColonyMason.queueConfiguredPlan(Blocks.itemBridge, n.x, n.y, 0, new Point2(dx, dy), item.id)){
                        queued++;
                    }
                    continue;
                }
                int ddx = Integer.signum(next.x - n.x);
                int ddy = Integer.signum(next.y - n.y);
                outDir = dirFromDelta(ddx, ddy, n.dir);
            }

            if(n.kind == 3){
                if(ColonyMason.queueConfiguredPlan(Blocks.itemBridge, n.x, n.y, 0, null, item.id)){
                    queued++;
                }
            }else if(n.kind == 2){
                if(ColonyMason.queueConfiguredPlan(Blocks.junction, n.x, n.y, 0, null, -2)){
                    queued++;
                }
            }else{
                if(ColonyMason.queueConfiguredPlan(ColonyMason.transport(), n.x, n.y, outDir, null, item.id)){
                    queued++;
                }
            }
        }
        return queued > 0;
    }

    /** Vérifie si un bâtiment source est déjà connecté (avec le BON minerai !) au bâtiment cible. */
    public static boolean isAlreadyConnected(Building src, Building target, Item item){
        if(src == null || target == null || Vars.world == null) return false;
        int w = Vars.world.width();
        int h = Vars.world.height();
        Team team = ColonyMason.team();
        int wantLane = item != null ? item.id : -1;
        Set<Integer> srcTiles = footprintSet(src, w);
        Set<Integer> tgtTiles = footprintSet(target, w);

        Set<Integer> visited = new HashSet<>();
        ArrayDeque<Building> q = new ArrayDeque<>();

        int size = src.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int tx = src.tileX() + o + dx;
                int ty = src.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = tx + DX[d], ny = ty + DY[d];
                    if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int nkey = ny * w + nx;
                    if(srcTiles.contains(nkey)) continue;
                    if(tgtTiles.contains(nkey)) return true;
                    Building nb = Vars.world.build(nx, ny);
                    if(nb == null || nb.team != team) continue;
                    if(isTransportBlock(nb.block) && laneMatches(nb, wantLane) && visited.add(nb.pos())){
                        if(nb.block instanceof Conveyor){
                            int fx = nb.tileX() + DX[nb.rotation];
                            int fy = nb.tileY() + DY[nb.rotation];
                            if(srcTiles.contains(fy * w + fx)) continue;
                        }
                        q.add(nb);
                    }
                }
            }
        }

        int steps = 0;
        while(!q.isEmpty() && steps++ < 400){
            Building cur = q.poll();
            if(cur.block instanceof Conveyor){
                int fx = cur.tileX() + DX[cur.rotation];
                int fy = cur.tileY() + DY[cur.rotation];
                if(fx >= 0 && fy >= 0 && fx < w && fy < h){
                    if(tgtTiles.contains(fy * w + fx)) return true;
                    Building nb = Vars.world.build(fx, fy);
                    if(nb != null && nb.team == team && isTransportBlock(nb.block) && laneMatches(nb, wantLane) && visited.add(nb.pos())){
                        q.add(nb);
                    }
                }
            }else if(cur instanceof ItemBridge.ItemBridgeBuild){
                ItemBridge.ItemBridgeBuild ib = (ItemBridge.ItemBridgeBuild)cur;
                Tile link = Vars.world.tile(ib.link);
                if(link != null && link.build != null && link.build.team == team && visited.add(link.build.pos())){
                    q.add(link.build);
                }
                for(int d = 0; d < 4; d++){
                    int nx = cur.tileX() + DX[d], ny = cur.tileY() + DY[d];
                    if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    if(tgtTiles.contains(ny * w + nx)) return true;
                    Building nb = Vars.world.build(nx, ny);
                    if(nb != null && nb.team == team && isTransportBlock(nb.block) && laneMatches(nb, wantLane) && visited.add(nb.pos())){
                        q.add(nb);
                    }
                }
            }else{
                for(int d = 0; d < 4; d++){
                    int nx = cur.tileX() + DX[d], ny = cur.tileY() + DY[d];
                    if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    if(tgtTiles.contains(ny * w + nx)) return true;
                    Building nb = Vars.world.build(nx, ny);
                    if(nb != null && nb.team == team && isTransportBlock(nb.block) && laneMatches(nb, wantLane) && visited.add(nb.pos())){
                        q.add(nb);
                    }
                }
            }
        }
        return false;
    }

    /**
     * Trouve tous les convoyeurs (construits + BuildPlans en cours !) du même item qui pointent en chaîne vers la cible.
     */
    private static Set<Integer> findConnectedTrunks(Building target, Item item, int w, int h, Team team){
        Set<Integer> good = new HashSet<>();
        Set<Integer> tgtTiles = footprintSet(target, w);
        ArrayDeque<Integer> q = new ArrayDeque<>();

        int size = target.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int tx = target.tileX() + o + dx;
                int ty = target.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = tx + DX[d], ny = ty + DY[d];
                    if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int nkey = ny * w + nx;
                    if(tgtTiles.contains(nkey)) continue;
                    int rot = beltRotationAt(nx, ny, team);
                    if(rot >= 0 && ColonyMason.lane(nx, ny) == item.id){
                        int fx = nx + DX[rot];
                        int fy = ny + DY[rot];
                        if(tgtTiles.contains(fy * w + fx)){
                            if(good.add(nkey)) q.add(nkey);
                        }
                    }
                }
            }
        }

        int guard = 0;
        while(!q.isEmpty() && guard++ < 600){
            int key = q.poll();
            int x = key % w;
            int y = key / w;
            for(int d = 0; d < 4; d++){
                int nx = x + DX[d], ny = y + DY[d];
                if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int nkey = ny * w + nx;
                if(good.contains(nkey)) continue;
                int rot = beltRotationAt(nx, ny, team);
                if(rot >= 0 && ColonyMason.lane(nx, ny) == item.id){
                    if(nx + DX[rot] == x && ny + DY[rot] == y){
                        good.add(nkey);
                        q.add(nkey);
                    }
                }
            }
        }
        return good;
    }

    private static int beltRotationAt(int x, int y, Team team){
        Building nb = Vars.world.build(x, y);
        if(nb != null && nb.team == team && nb.block instanceof Conveyor){
            return nb.rotation;
        }
        Unit u = ColonyAutopilot.coreUnit();
        if(u instanceof Builderc && ((Builderc)u).plans() != null){
            for(BuildPlan p : ((Builderc)u).plans()){
                if(p != null && !p.breaking && p.x == x && p.y == y && p.block instanceof Conveyor){
                    return p.rotation;
                }
            }
        }
        return -1;
    }

    private static int countDrillsOnTrunk(Set<Integer> trunk, Item item, int w, int h, Team team){
        Set<Integer> seenDrills = new HashSet<>();
        for(Integer key : trunk){
            int x = key % w, y = key / w;
            for(int d = 0; d < 4; d++){
                int nx = x + DX[d], ny = y + DY[d];
                if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                Building b = Vars.world.build(nx, ny);
                if(b != null && b.team == team && b.block instanceof Drill && ColonyMason.sourceItem(b) == item.id){
                    seenDrills.add(b.pos());
                }
            }
        }
        return seenDrills.size();
    }

    /**
     * Anti-contamination stricte :
     * Une tuile de convoyeur d'item I ne doit pas toucher une foreuse d'un autre item,
     * ni un four (GenericCrafter) dont l'output != I (sauf si c'est la cible directe !),
     * ni recevoir un convoyeur ou routeur d'un autre item.
     */
    private static boolean isTileSafeForItem(int x, int y, Item item, Building src, Building allowTarget, int w, int h, Team team){
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
            Building nb = Vars.world.build(nx, ny);
            if(nb == null || nb.team != team) continue;
            if(src != null && nb.pos() == src.pos()) continue;
            if(allowTarget != null && nb.pos() == allowTarget.pos()) continue;

            if(nb.block instanceof Drill){
                int srcItem = ColonyMason.sourceItem(nb);
                if(srcItem >= 0 && srcItem != item.id) return false;
            }else if(nb.block instanceof GenericCrafter){
                GenericCrafter gc = (GenericCrafter)nb.block;
                if(gc.outputItem != null && gc.outputItem.item != null && gc.outputItem.item.id != item.id){
                    return false;
                }
            }else if(nb.block instanceof Conveyor){
                int lane = ColonyMason.lane(nx, ny);
                if(lane >= 0 && lane != item.id){
                    // Interdit si ce convoyeur étranger pointe dans (x, y)
                    if(nx + DX[nb.rotation] == x && ny + DY[nb.rotation] == y) return false;
                }
            }else if(nb.block == Blocks.router || nb.block == Blocks.distributor){
                int lane = ColonyMason.lane(nx, ny);
                if(lane >= 0 && lane != item.id) return false;
            }
        }
        return true;
    }

    private static boolean isAdjacentToFootprint(int x, int y, Set<Integer> fp, int w, int h){
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            if(nx >= 0 && ny >= 0 && nx < w && ny < h && fp.contains(ny * w + nx)) return true;
        }
        return false;
    }

    private static boolean laneMatches(Building nb, int wantLane){
        if(wantLane < 0) return true;
        if(nb.block instanceof Junction) return true;
        int lane = ColonyMason.lane(nb.tileX(), nb.tileY());
        return lane < 0 || lane == wantLane;
    }

    /**
     * Nettoie les convoyeurs en impasse (pointant vers du vide / mur / mauvais bloc sans plan actif devant).
     * Zéro directPlaced : met en file un plan de déconstruction légitime via l'unité-cœur.
     */
    public static int pruneDeadEnds(int maxPrune){
        if(Vars.world == null || Groups.build == null) return 0;
        Unit u = ColonyAutopilot.coreUnit();
        if(!(u instanceof Builderc)) return 0;
        Builderc bdr = (Builderc)u;
        if(bdr.plans() != null && bdr.plans().size > 2) return 0;

        Team team = ColonyMason.team();
        int pruned = 0;
        for(Building b : Groups.build){
            if(pruned >= maxPrune) break;
            if(b == null || b.team != team || !(b.block instanceof Conveyor)) continue;
            int fx = b.tileX() + DX[b.rotation];
            int fy = b.tileY() + DY[b.rotation];
            Tile ft = Vars.world.tile(fx, fy);
            if(ft == null || ft.build == null || ft.build.team != team
                || (!isTransportBlock(ft.build.block) && !isItemSinkBlock(ft.build.block))){
                if(hasPlanAt(bdr, fx, fy) || hasPlanAt(bdr, b.tileX(), b.tileY())) continue;
                bdr.addBuild(new BuildPlan(b.tileX(), b.tileY()), false);
                pruned++;
            }
        }
        return pruned;
    }

    private static boolean hasPlanAt(Builderc bdr, int x, int y){
        if(bdr.plans() == null) return false;
        for(BuildPlan p : bdr.plans()){
            if(p != null && p.x == x && p.y == y) return true;
        }
        return false;
    }

    private static boolean canPlaceBelt(int x, int y, Team team){
        Block t = ColonyMason.transport();
        if(t == null) return false;
        if(isOccupiedOrPlanned(x, y)) return false;
        return Build.validPlaceIgnoreUnits(t, team, x, y, 0, true, true);
    }

    private static boolean isOccupiedOrPlanned(int x, int y){
        if(Vars.world == null) return true;
        if(Vars.world.build(x, y) != null) return true;
        Unit u = ColonyAutopilot.coreUnit();
        if(u instanceof Builderc && ((Builderc)u).plans() != null){
            for(BuildPlan p : ((Builderc)u).plans()){
                if(p != null && !p.breaking && p.x == x && p.y == y) return true;
            }
        }
        return false;
    }

    private static Set<Integer> footprintSet(Building b, int w){
        Set<Integer> set = new HashSet<>();
        if(b == null || b.block == null) return set;
        int sz = b.block.size;
        int ox = b.tileX() - (sz - 1) / 2;
        int oy = b.tileY() - (sz - 1) / 2;
        for(int x = ox; x < ox + sz; x++){
            for(int y = oy; y < oy + sz; y++){
                set.add(y * w + x);
            }
        }
        return set;
    }

    private static boolean isTransportBlock(Block b){
        return b instanceof Conveyor || b instanceof Junction || b instanceof ItemBridge
            || b == Blocks.router || b == Blocks.distributor || b == Blocks.overflowGate || b == Blocks.underflowGate;
    }

    private static float heur(int x, int y, int gx, int gy, List<int[]> trunkPts){
        float dGoal = Math.abs(x - gx) + Math.abs(y - gy);
        if(!trunkPts.isEmpty()){
            float bestT = Float.MAX_VALUE;
            for(int i = 0; i < trunkPts.size(); i++){
                int[] pt = trunkPts.get(i);
                float dt = Math.abs(x - pt[0]) + Math.abs(y - pt[1]);
                if(dt < bestT) bestT = dt;
            }
            if(bestT * 0.85f < dGoal) dGoal = bestT * 0.85f;
        }
        return dGoal * 1.25f;
    }

    private static int dirFromDelta(int dx, int dy, int fallback){
        if(dx > 0 && Math.abs(dx) >= Math.abs(dy)) return 0;
        if(dx < 0 && Math.abs(dx) >= Math.abs(dy)) return 2;
        if(dy > 0) return 1;
        if(dy < 0) return 3;
        return fallback;
    }

    private static boolean isItemSinkBlock(Block b){
        return b instanceof CoreBlock || b instanceof GenericCrafter || b instanceof UnitFactory
            || b instanceof Turret || b == Blocks.combustionGenerator;
    }
}
