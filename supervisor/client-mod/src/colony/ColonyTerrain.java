package colony;

import arc.math.geom.Geometry;
import arc.struct.IntQueue;
import arc.struct.IntSet;
import mindustry.Vars;
import mindustry.ai.Pathfinder;
import mindustry.content.Blocks;
import mindustry.game.SpawnGroup;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Analyse du terrain par carte (mise en cache par monde) :
 * - Champ de distance au sol depuis le cœur (BFS rapide déterministe dès la frame 0 + Pathfinder si dispo)
 * - Regroupement multi-fronts des spawns et cœurs ennemis (gère Triad à 3 spawns, Fungal Pass à 2 cœurs, Maze, Labyrinth)
 * - Calcul exact du chemin ennemi et du meilleur goulet d'étranglement par front
 * - Détection de menace aérienne (règles + unités volantes vues)
 * - Placement dense de foreuses 2x2 (comb packing) sans contamination de minerai
 */
public final class ColonyTerrain{
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};

    public static final class Front{
        public int id;
        public int spawnX, spawnY;
        public int chokeX, chokeY;
        public int dirToEnemy; // 0=+x, 1=+y, 2=-x, 3=-y
        public int distFromCore;
        public final List<int[]> path = new ArrayList<>();
    }

    private static int cachedW = -1;
    private static int cachedH = -1;
    private static int cachedCorePos = -1;
    private static int[] distField;
    private static boolean[] enemyPathMask;
    private static final List<Front> fronts = new ArrayList<>();
    private static boolean airThreatSeen;
    private static boolean attackMap;

    private ColonyTerrain(){
    }

    public static void reset(){
        cachedW = -1;
        cachedH = -1;
        cachedCorePos = -1;
        distField = null;
        enemyPathMask = null;
        fronts.clear();
        airThreatSeen = false;
        attackMap = false;
    }

    public static void ensureAnalyzed(){
        if(Vars.world == null || Vars.world.width() <= 0 || Vars.world.height() <= 0) return;
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(core == null) return;
        int w = Vars.world.width();
        int h = Vars.world.height();
        int cpos = core.pos();
        if(cachedW == w && cachedH == h && cachedCorePos == cpos && distField != null){
            refreshDynamicThreats();
            return;
        }
        cachedW = w;
        cachedH = h;
        cachedCorePos = cpos;
        distField = new int[w * h];
        enemyPathMask = new boolean[w * h];
        fronts.clear();
        airThreatSeen = false;
        attackMap = hasAnyEnemyCore();

        // 1. BFS distance au sol depuis les tuiles autour du cœur
        Arrays.fill(distField, Integer.MAX_VALUE);
        IntQueue q = new IntQueue();
        int csize = core.block.size;
        int co = -(csize - 1) / 2;
        for(int dx = -1; dx <= csize; dx++){
            for(int dy = -1; dy <= csize; dy++){
                int x = core.tileX() + co + dx;
                int y = core.tileY() + co + dy;
                if(x < 0 || y < 0 || x >= w || y >= h) continue;
                Tile t = Vars.world.tile(x, y);
                if(t == null) continue;
                int idx = y * w + x;
                if(distField[idx] == Integer.MAX_VALUE){
                    if(isGroundPassable(t) || isCoreTile(x, y, core)){
                        distField[idx] = 0;
                        q.addLast(idx);
                    }
                }
            }
        }
        while(!q.isEmpty()){
            int cur = q.removeFirst();
            int cx = cur % w;
            int cy = cur / w;
            int nd = distField[cur] + 1;
            for(int d = 0; d < 4; d++){
                int nx = cx + DX[d];
                int ny = cy + DY[d];
                if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                int nidx = ny * w + nx;
                if(distField[nidx] <= nd) continue;
                Tile nt = Vars.world.tile(nx, ny);
                if(nt == null || !isGroundPassable(nt)) continue;
                distField[nidx] = nd;
                q.addLast(nidx);
            }
        }

        // 2. Collecte des origines de menace (spawns + cœurs ennemis)
        List<int[]> origins = new ArrayList<>();
        if(Vars.spawner != null && Vars.spawner.getSpawns() != null){
            for(int i = 0; i < Vars.spawner.getSpawns().size; i++){
                Tile sp = Vars.spawner.getSpawns().get(i);
                if(sp != null) origins.add(new int[]{sp.x, sp.y});
            }
        }
        Team mine = ColonyMason.team();
        for(Team t : Team.all){
            if(t == mine || t.cores() == null) continue;
            for(int i = 0; i < t.cores().size; i++){
                CoreBlock.CoreBuild ec = t.cores().get(i);
                if(ec != null && ec.isValid()){
                    origins.add(new int[]{ec.tileX(), ec.tileY()});
                }
            }
        }
        if(origins.isEmpty()){
            // Fallback : bord le plus éloigné du cœur
            int fx = core.tileX() < w / 2 ? Math.min(w - 4, core.tileX() + 30) : Math.max(4, core.tileX() - 30);
            int fy = core.tileY() < h / 2 ? Math.min(h - 4, core.tileY() + 30) : Math.max(4, core.tileY() - 30);
            origins.add(new int[]{fx, fy});
        }

        // 3. Regroupement en fronts distincts (séparation angulaire >= 50° ou distance >= 28 tuiles)
        List<int[]> reps = new ArrayList<>();
        for(int[] o : origins){
            double ang = Math.atan2(o[1] - core.tileY(), o[0] - core.tileX());
            boolean merged = false;
            for(int[] r : reps){
                double rang = Math.atan2(r[1] - core.tileY(), r[0] - core.tileX());
                double diff = Math.abs(ang - rang);
                if(diff > Math.PI) diff = 2 * Math.PI - diff;
                int dist = Math.abs(o[0] - r[0]) + Math.abs(o[1] - r[1]);
                if(diff < Math.toRadians(48.0) && dist < 34){
                    merged = true;
                    break;
                }
            }
            if(!merged && reps.size() < 4){
                reps.add(o);
            }
        }

        // 4. Trace du chemin et choix du goulet par front
        int fid = 0;
        for(int[] o : reps){
            Front f = buildFront(fid++, o[0], o[1], core, w, h);
            if(f != null) fronts.add(f);
        }

        // 5. Détection menace aérienne dans les règles
        if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.spawns != null){
            for(int i = 0; i < Vars.state.rules.spawns.size; i++){
                SpawnGroup sg = Vars.state.rules.spawns.get(i);
                if(sg != null && sg.type != null && sg.type.flying){
                    airThreatSeen = true;
                    break;
                }
            }
        }
        refreshDynamicThreats();
    }

    private static void refreshDynamicThreats(){
        attackMap = hasAnyEnemyCore();
        if(!airThreatSeen && Groups.unit != null){
            Team mine = ColonyMason.team();
            for(Unit u : Groups.unit){
                if(u != null && !u.dead && u.team != mine && u.isFlying()){
                    airThreatSeen = true;
                    break;
                }
            }
        }
    }

    public static boolean hasAnyEnemyCore(){
        Team mine = ColonyMason.team();
        for(Team t : Team.all){
            if(t == mine || t.cores() == null) continue;
            if(t.cores().size > 0) return true;
        }
        return false;
    }

    public static boolean isAttackMap(){
        ensureAnalyzed();
        return attackMap;
    }

    public static boolean airThreat(){
        ensureAnalyzed();
        return airThreatSeen;
    }

    public static List<Front> fronts(){
        ensureAnalyzed();
        return fronts;
    }

    public static boolean isOnEnemyPath(int x, int y){
        if(enemyPathMask == null || cachedW <= 0) return false;
        if(x < 0 || y < 0 || x >= cachedW || y >= cachedH) return false;
        return enemyPathMask[y * cachedW + x];
    }

    private static Front buildFront(int id, int sx, int sy, CoreBlock.CoreBuild core, int w, int h){
        Front f = new Front();
        f.id = id;
        f.spawnX = sx;
        f.spawnY = sy;

        // Trouve une tuile accessible proche du spawn si le spawn lui-même est bloqué
        int curX = sx, curY = sy;
        int curD = safeDist(curX, curY, w, h);
        if(curD == Integer.MAX_VALUE){
            outer:
            for(int r = 1; r <= 12; r++){
                for(int dx = -r; dx <= r; dx++){
                    for(int dy = -r; dy <= r; dy++){
                        if(Math.abs(dx) != r && Math.abs(dy) != r) continue;
                        int nx = sx + dx, ny = sy + dy;
                        int d = safeDist(nx, ny, w, h);
                        if(d < Integer.MAX_VALUE){
                            curX = nx; curY = ny; curD = d;
                            break outer;
                        }
                    }
                }
            }
        }

        // Vérifie aussi Pathfinder natif si completeWeights est prêt
        int[] pfWeights = null;
        try{
            if(Vars.pathfinder != null && Vars.state != null && Vars.state.rules != null){
                Pathfinder.Flowfield ff = Vars.pathfinder.getField(Vars.state.rules.waveTeam, Pathfinder.costGround, Pathfinder.fieldCore);
                if(ff != null && ff.hasCompleteWeights()){
                    pfWeights = ff.completeWeights;
                }
            }
        }catch(Throwable ignored){
        }

        // Descente vers le cœur
        IntSet seen = new IntSet();
        if(curD < Integer.MAX_VALUE){
            for(int step = 0; step < 300; step++){
                f.path.add(new int[]{curX, curY});
                markPath(curX, curY, w, h);
                if(curD <= 2) break;
                seen.add(curY * w + curX);
                int bestX = -1, bestY = -1;
                int bestVal = Integer.MAX_VALUE;
                for(int d = 0; d < 4; d++){
                    int nx = curX + DX[d];
                    int ny = curY + DY[d];
                    if(nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                    int nidx = ny * w + nx;
                    if(seen.contains(nidx)) continue;
                    int nd = distField[nidx];
                    if(nd >= curD) continue;
                    int val = nd;
                    if(pfWeights != null && nidx < pfWeights.length && pfWeights[nidx] > 0){
                        val = Math.min(val, pfWeights[nidx]);
                    }
                    if(val < bestVal){
                        bestVal = val;
                        bestX = nx;
                        bestY = ny;
                    }
                }
                if(bestX < 0) break;
                curX = bestX;
                curY = bestY;
                curD = distField[curY * w + curX];
            }
        }

        // Choix du meilleur point de défense (goulet) entre 7 et 20 tuiles du cœur (idéal 9..15)
        int bestX = -1, bestY = -1;
        int bestScore = Integer.MIN_VALUE;
        int bestDir = dirBetween(core.tileX(), core.tileY(), sx, sy);
        int bestDist = 11;

        for(int i = 0; i < f.path.size(); i++){
            int[] pt = f.path.get(i);
            int px = pt[0], py = pt[1];
            int dCore = Math.max(Math.abs(px - core.tileX()), Math.abs(py - core.tileY()));
            int dSpawn = Math.max(Math.abs(px - sx), Math.abs(py - sy));
            if(dCore < 7 || dCore > 22 || dSpawn < 7) continue;

            // Mesure de l'étroitesse (murs/eau proches) + constructibilité
            int solidNear = 0;
            int buildableNear = 0;
            for(int dx = -3; dx <= 3; dx++){
                for(int dy = -3; dy <= 3; dy++){
                    int nx = px + dx, ny = py + dy;
                    if(nx < 1 || ny < 1 || nx >= w - 1 || ny >= h - 1){
                        solidNear++;
                        continue;
                    }
                    Tile t = Vars.world.tile(nx, ny);
                    if(t == null || t.solid() || t.floor().isDeep()){
                        solidNear++;
                    }else if(Build.validPlaceIgnoreUnits(Blocks.duo, ColonyMason.team(), nx, ny, 0, true, true)){
                        buildableNear++;
                    }
                }
            }
            if(buildableNear < 12) continue;
            // Préfère 10..14 tuiles du cœur (courte distance pour munitions + Alpha) + bonus goulet
            int distPenalty = Math.abs(dCore - 11) * 8;
            int score = solidNear * 5 + Math.min(buildableNear, 28) * 2 - distPenalty;
            if(score > bestScore){
                bestScore = score;
                bestX = px;
                bestY = py;
                bestDist = dCore;
                // Direction vers l'ennemi le long du chemin
                if(i > 0){
                    int[] prev = f.path.get(Math.max(0, i - 3));
                    bestDir = dirBetween(px, py, prev[0], prev[1]);
                }else{
                    bestDir = dirBetween(core.tileX(), core.tileY(), sx, sy);
                }
            }
        }

        if(bestX < 0){
            // Fallback : 10 tuiles vers le spawn depuis le cœur
            double ang = Math.atan2(sy - core.tileY(), sx - core.tileX());
            bestX = Math.max(4, Math.min(w - 5, core.tileX() + (int)Math.round(Math.cos(ang) * 10.0)));
            bestY = Math.max(4, Math.min(h - 5, core.tileY() + (int)Math.round(Math.sin(ang) * 10.0)));
            bestDir = dirBetween(core.tileX(), core.tileY(), sx, sy);
            bestDist = 10;
        }

        f.chokeX = bestX;
        f.chokeY = bestY;
        f.dirToEnemy = bestDir;
        f.distFromCore = bestDist;
        return f;
    }

    private static void markPath(int x, int y, int w, int h){
        for(int dx = -1; dx <= 1; dx++){
            for(int dy = -1; dy <= 1; dy++){
                int nx = x + dx, ny = y + dy;
                if(nx >= 0 && ny >= 0 && nx < w && ny < h){
                    enemyPathMask[ny * w + nx] = true;
                }
            }
        }
    }

    private static int safeDist(int x, int y, int w, int h){
        if(x < 0 || y < 0 || x >= w || y >= h) return Integer.MAX_VALUE;
        return distField[y * w + x];
    }

    private static boolean isGroundPassable(Tile t){
        return t != null && !t.solid() && t.floor() != null && !t.floor().isDeep();
    }

    private static boolean isCoreTile(int x, int y, CoreBlock.CoreBuild core){
        int size = core.block.size;
        int o = -(size - 1) / 2;
        return x >= core.tileX() + o && x < core.tileX() + o + size
            && y >= core.tileY() + o && y < core.tileY() + o + size;
    }

    public static int dirBetween(int x0, int y0, int x1, int y1){
        int dx = x1 - x0;
        int dy = y1 - y0;
        if(Math.abs(dx) >= Math.abs(dy)) return dx >= 0 ? 0 : 2;
        return dy >= 0 ? 1 : 3;
    }

    /**
     * Placement dense de foreuse 2x2 (sans restriction touchesPlayerBuilding !) :
     * - Zéro contamination de minerai (incorrectOre == 0)
     * - Préfère 4 tuiles de minerai, puis 3, puis 2
     * - Vérifie qu'au moins une tuile adjacente libre existe pour sortir un convoyeur
     * - Privilégie l'alignement en peigne (comb packing) près d'une foreuse du même minerai pour partager un tronc commun
     */
    public static int[] findPackedDrillSpot(Drill drill, Item item, int nearX, int nearY, int radius){
        CoreBlock.CoreBuild core = ColonyMason.core();
        if(drill == null || item == null || core == null || Vars.world == null) return null;
        if(item.hardness > drill.tier || drill.blockedItem == item) return null;
        Team team = ColonyMason.team();
        int w = Vars.world.width();
        int h = Vars.world.height();
        int r = Math.max(6, radius);
        int size = drill.size;

        // Étape 1 : Pour les foreuses 2x2, alignement de phase optimal par gisement + rangées appariées
        // autour d'un couloir collecteur de 1 tuile (stride_along=2, stride_perp=5 : rangées à perp%5 in {0,3}, collecteur à perp%5==2).
        if(size == 2){
            // Trouve les foreuses existantes du même minerai pour rester aligné sur le même gisement/phase
            List<Building> existing = new ArrayList<>();
            if(Groups.build != null){
                for(Building b : Groups.build){
                    if(b != null && b.team == team && b.block instanceof Drill && ColonyMason.sourceItem(b) == item.id){
                        existing.add(b);
                    }
                }
            }

            // Collecte tous les emplacements 2x2 valides sans contamination dans le rayon
            List<int[]> candidates = new ArrayList<>(); // {x, y, targetOre, exits, dist, nearSame}
            for(int y = Math.max(2, nearY - r); y <= Math.min(h - 3, nearY + r); y++){
                for(int x = Math.max(2, nearX - r); x <= Math.min(w - 3, nearX + r); x++){
                    int[] info = evalDrillSpot(drill, item, x, y, core, team, w, h, nearX, nearY);
                    if(info != null) candidates.add(info);
                }
            }
            if(candidates.isEmpty()) return null;

            // Trouve le meilleur gisement ancre (meilleur score ore/dist)
            int anchorX = candidates.get(0)[0], anchorY = candidates.get(0)[1];
            int bestAnchorScore = Integer.MIN_VALUE;
            for(int[] c : candidates){
                int s = c[2] * 140 - c[4] * 3 + (c[5] > 0 ? 60 : 0);
                if(isOnEnemyPath(c[0], c[1])) s -= 60;
                if(s > bestAnchorScore){
                    bestAnchorScore = s;
                    anchorX = c[0];
                    anchorY = c[1];
                }
            }

            // Sous-ensemble local du gisement autour de l'ancre (rayon 14 tuiles)
            List<int[]> patchCands = new ArrayList<>();
            for(int[] c : candidates){
                if(Math.abs(c[0] - anchorX) <= 14 && Math.abs(c[1] - anchorY) <= 14){
                    patchCands.add(c);
                }
            }

            // Évalue les 2 orientations (H/V) x 2 phases le long du couloir x 5 phases perpendiculaires (10 grilles)
            int bestLayoutScore = Integer.MIN_VALUE;
            int bestOrient = 0, bestPAlong = 0, bestPPerp = 0;
            for(int orient = 0; orient < 2; orient++){
                for(int pAlong = 0; pAlong < 2; pAlong++){
                    for(int pPerp = 0; pPerp < 5; pPerp++){
                        int layoutOre = 0;
                        int layoutCount = 0;
                        for(int[] c : patchCands){
                            int along = (orient == 0) ? c[0] : c[1];
                            int perp = (orient == 0) ? c[1] : c[0];
                            if((((along - pAlong) % 2) + 2) % 2 != 0) continue;
                            int m = (((perp - pPerp) % 5) + 5) % 5;
                            if(m != 0 && m != 3) continue;
                            // Vérifie que la tuile du couloir collecteur (m==2) à côté est libre pour un convoyeur
                            int aisleX = (orient == 0) ? c[0] : (m == 0 ? c[0] + 2 : c[0] - 1);
                            int aisleY = (orient == 0) ? (m == 0 ? c[1] + 2 : c[1] - 1) : c[1];
                            if(aisleX < 1 || aisleY < 1 || aisleX >= w - 1 || aisleY >= h - 1) continue;
                            Building ab = Vars.world.build(aisleX, aisleY);
                            boolean aisleOk = (ab == null && Build.validPlaceIgnoreUnits(Blocks.conveyor, team, aisleX, aisleY, 0, true, true))
                                || (ab != null && ab.team == team && ColonyMason.isBelt(ab.block) && ColonyMason.lane(aisleX, aisleY) == item.id);
                            if(!aisleOk) continue;
                            layoutOre += c[2] * c[2]; // Favorise fortement les 4/4 (16 vs 9)
                            layoutCount++;
                        }
                        // Bonus d'alignement avec les foreuses déjà posées sur ce gisement !
                        int alignBonus = 0;
                        for(Building eb : existing){
                            if(Math.abs(eb.tileX() - anchorX) > 14 || Math.abs(eb.tileY() - anchorY) > 14) continue;
                            int along = (orient == 0) ? eb.tileX() : eb.tileY();
                            int perp = (orient == 0) ? eb.tileY() : eb.tileX();
                            if((((along - pAlong) % 2) + 2) % 2 == 0){
                                int m = (((perp - pPerp) % 5) + 5) % 5;
                                if(m == 0 || m == 3) alignBonus += 24;
                            }
                        }
                        int totalScore = layoutOre + alignBonus + layoutCount * 2;
                        if(totalScore > bestLayoutScore){
                            bestLayoutScore = totalScore;
                            bestOrient = orient;
                            bestPAlong = pAlong;
                            bestPPerp = pPerp;
                        }
                    }
                }
            }

            // Choisit le meilleur emplacement libre appartenant à la grille gagnante
            int bestSpotScore = Integer.MIN_VALUE;
            int[] bestSpot = null;
            for(int[] c : patchCands){
                int along = (bestOrient == 0) ? c[0] : c[1];
                int perp = (bestOrient == 0) ? c[1] : c[0];
                if((((along - bestPAlong) % 2) + 2) % 2 != 0) continue;
                int m = (((perp - bestPPerp) % 5) + 5) % 5;
                if(m != 0 && m != 3) continue;
                int score = c[2] * 160 - c[4] * 3 + (c[5] > 0 ? 55 : 0);
                if(isOnEnemyPath(c[0], c[1])) score -= 60;
                if(score > bestSpotScore){
                    bestSpotScore = score;
                    bestSpot = new int[]{c[0], c[1]};
                }
            }
            if(bestSpot != null) return bestSpot;

            // Repli propre sur le meilleur candidat global (ex. petit filon de 2x2 isolé)
            int fallbackScore = Integer.MIN_VALUE;
            int[] fallback = null;
            for(int[] c : candidates){
                int score = c[2] * 140 - c[4] * 3 + (c[5] > 0 ? 45 : 0);
                if(isOnEnemyPath(c[0], c[1])) score -= 60;
                if(score > fallbackScore){
                    fallbackScore = score;
                    fallback = new int[]{c[0], c[1]};
                }
            }
            return fallback;
        }

        // Repli pour foreuses non 2x2
        int bestScore = Integer.MIN_VALUE;
        int[] best = null;
        for(int y = Math.max(2, nearY - r); y <= Math.min(h - 3, nearY + r); y++){
            for(int x = Math.max(2, nearX - r); x <= Math.min(w - 3, nearX + r); x++){
                int[] info = evalDrillSpot(drill, item, x, y, core, team, w, h, nearX, nearY);
                if(info == null) continue;
                int score = info[2] * 140 - info[4] * 3 + (info[5] > 0 ? 45 : 0);
                if(isOnEnemyPath(x, y)) score -= 60;
                if(score > bestScore){
                    bestScore = score;
                    best = new int[]{x, y};
                }
            }
        }
        return best;
    }

    private static int[] evalDrillSpot(Drill drill, Item item, int x, int y, CoreBlock.CoreBuild core, Team team, int w, int h, int nearX, int nearY){
        Tile origin = Vars.world.tile(x, y);
        if(origin == null) return null;
        if(!drill.canPlaceOn(origin, team, 0)) return null;
        if(!Build.validPlaceIgnoreUnits(drill, team, x, y, 0, true, true)) return null;
        if(ColonyMason.footprintOccupied(drill, x, y)) return null;
        if(ColonyMason.coversCoreClearance(drill, x, y, core)) return null;
        if(ColonyMason.coversSpawn(drill, x, y)) return null;

        int targetOre = 0;
        int wrongOre = 0;
        int size = drill.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                Tile t = Vars.world.tile(x + o + dx, y + o + dy);
                if(t == null) continue;
                Item drop = t.drop();
                if(drop == item){
                    targetOre++;
                }else if(drop != null && drop.hardness <= drill.tier && drill.blockedItem != drop){
                    wrongOre++;
                }
            }
        }
        if(targetOre < 1 || wrongOre > 0) return null;

        // Interdit de coller une foreuse contre un convoyeur/four d'un AUTRE minerai (sinon contamination immédiate !)
        int exits = 0;
        int nearSame = 0;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int tx = x + o + dx;
                int ty = y + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = tx + DX[d], ny = ty + DY[d];
                    if(nx >= x + o && nx < x + o + size && ny >= y + o && ny < y + o + size) continue;
                    if(nx < 1 || ny < 1 || nx >= w - 1 || ny >= h - 1) continue;
                    Building nb = Vars.world.build(nx, ny);
                    if(nb == null){
                        if(Build.validPlaceIgnoreUnits(Blocks.conveyor, team, nx, ny, 0, true, true)){
                            exits++;
                        }
                    }else if(nb.team == team){
                        if(nb.block instanceof Drill && ColonyMason.sourceItem(nb) == item.id){
                            nearSame++;
                        }else if(ColonyMason.isBelt(nb.block)){
                            int lane = ColonyMason.lane(nx, ny);
                            if(lane == item.id){
                                exits += 2;
                                nearSame++;
                            }else if(lane >= 0 && lane != item.id){
                                // Ne jamais poser une foreuse contre un convoyeur d'un autre minerai !
                                return null;
                            }
                        }else if(nb instanceof CoreBlock.CoreBuild){
                            exits += 4;
                        }
                    }
                }
            }
        }
        if(exits == 0) return null;
        int dist = Math.abs(x - nearX) + Math.abs(y - nearY);
        return new int[]{x, y, targetOre, exits, dist, nearSame};
    }
}
