package colony;

import arc.math.Mathf;
import arc.struct.Seq;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Builderc;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Pose des blocs en partie locale, en payant le cœur, et trace des flux
 * à un seul item par convoyeur. Les unités-cœur ne sont pas utilisées ici :
 * le bouton Cœur met les plans dans leur file, séparément.
 */
public final class ColonyMason{
    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DY = {0, 1, 0, -1};

    private static int[] laneItem = new int[0];
    private static int mapW, mapH;
    private static int directPlaced;
    private static int plansQueued;
    private static final ArrayList<int[]> entrySides = new ArrayList<int[]>();
    private static final ArrayList<Pending> pending = new ArrayList<Pending>();

    private ColonyMason(){
    }

    static final class Pending{
        int x, y, rot;
        Block block;
        int itemId;
        boolean belt;
        boolean junction;

        Pending(int x, int y, int rot, Block block, int itemId, boolean belt, boolean junction){
            this.x = x;
            this.y = y;
            this.rot = rot;
            this.block = block;
            this.itemId = itemId;
            this.belt = belt;
            this.junction = junction;
        }
    }

    public static final class FlowLine{
        public String item = "";
        public String from = "";
        public int fromX, fromY, toX, toY;
        public int length;
        public boolean reachesCore;
        public boolean mixed;
        public int[] xs = new int[0];
        public int[] ys = new int[0];
    }

    public static void reset(){
        laneItem = new int[0];
        mapW = mapH = 0;
        directPlaced = 0;
        plansQueued = 0;
        entrySides.clear();
        pending.clear();
    }

    public static int directPlaced(){
        return directPlaced;
    }

    public static int plansQueued(){
        return plansQueued;
    }

    public static void flushPending(){
        for(int i = pending.size() - 1; i >= 0; i--){
            Pending p = pending.get(i);
            Building b = buildAt(p.x, p.y);
            if(b == null || b.block != p.block) continue;
            if(b.tile == null || b.tile.x != p.x || b.tile.y != p.y) continue;
            if(p.belt){
                setLane(p.x, p.y, p.itemId);
            }else if(p.junction){
                setLane(p.x, p.y, -2);
            }
            pending.remove(i);
        }
    }

    public static Block transport(){
        if(ColonyPlanet.isErekir() && placeable(Blocks.duct)) return Blocks.duct;
        return Blocks.conveyor;
    }

    public static boolean canAfford(Block block){
        if(block == null) return false;
        if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.infiniteResources) return true;
        CoreBlock.CoreBuild core = core();
        if(core == null || core.items == null) return false;
        if(block.requirements == null) return true;
        float mult = block.buildCostMultiplier <= 0.01f ? 1f : block.buildCostMultiplier;
        float rules = 1f;
        try{
            if(Vars.state.rules != null) rules = Vars.state.rules.buildCostMultiplier;
        }catch(Throwable ignored){
        }
        for(ItemStack stack : block.requirements){
            if(stack == null || stack.item == null || stack.amount <= 0) continue;
            int cost = Math.max(1, Mathf.round(stack.amount * mult * rules));
            if(core.items.get(stack.item) < cost) return false;
        }
        return true;
    }

    public static boolean placeable(Block block){
        if(block == null) return false;
        try{
            if(!block.environmentBuildable()) return false;
            if(!block.isPlaceable()) return false;
            if(block.buildVisibility != null && !block.buildVisibility.visible()) return false;
            if(block.privileged) return false;
        }catch(Throwable t){
            return false;
        }
        try{
            if(Vars.state != null && Vars.state.isCampaign()) return block.unlocked();
            return block.unlockedNow();
        }catch(Throwable t){
            return block.unlocked();
        }
    }

    public static Team team(){
        if(Vars.player != null && Vars.player.team() != null) return Vars.player.team();
        if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.defaultTeam != null){
            return Vars.state.rules.defaultTeam;
        }
        return Team.sharded;
    }

    public static CoreBlock.CoreBuild core(){
        Team team = team();
        if(team == null) return null;
        CoreBlock.CoreBuild c = team.core();
        if(c != null) return c;
        if(team.cores() != null && team.cores().size > 0) return team.cores().first();
        return null;
    }

    public static int count(Block block){
        if(block == null) return 0;
        int[] n = {0};
        eachPlaced(b -> {
            if(b.block == block) n[0]++;
        });
        return n[0];
    }

    /** Compte les blocs déjà construits + chantiers en cours (ConstructBuild) + plans dans la file d'Alpha. */
    public static int countIncludingQueued(Block block){
        int n = count(block);
        if(block == null) return n;
        final int[] inProg = {0};
        eachPlaced(b -> {
            if(b instanceof ConstructBlock.ConstructBuild){
                ConstructBlock.ConstructBuild cb = (ConstructBlock.ConstructBuild)b;
                if(cb.current == block) inProg[0]++;
            }
        });
        n += inProg[0];
        Unit u = ColonyAutopilot.coreUnit();
        if(u instanceof Builderc){
            Builderc b = (Builderc)u;
            if(b.plans() != null){
                for(BuildPlan p : b.plans()){
                    if(p != null && !p.breaking && p.block == block){
                        // Éviter le double comptage si le ConstructBuild existe déjà sur cette tuile
                        Building ex = buildAt(p.x, p.y);
                        if(ex instanceof ConstructBlock.ConstructBuild && ((ConstructBlock.ConstructBuild)ex).current == block){
                            continue;
                        }
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** Y compris les pylônes, qui ne sont pas dans Groups.build (update=false). */
    public static void eachPlaced(arc.func.Cons<Building> cons){
        if(Vars.world == null || cons == null) return;
        Team team = team();
        int w = Vars.world.width(), h = Vars.world.height();
        boolean[] seen = new boolean[Math.max(1, w * h)];
        for(int y = 0; y < h; y++){
            for(int x = 0; x < w; x++){
                Building b = Vars.world.build(x, y);
                if(b == null || b.tile == null || b.team != team || b.block == null) continue;
                if(b.tile.x != x || b.tile.y != y) continue;
                int i = y * w + x;
                if(i < 0 || i >= seen.length || seen[i]) continue;
                seen[i] = true;
                cons.get(b);
            }
        }
    }

    public static int countDrillsFor(Item item){
        if(item == null || Groups.build == null) return 0;
        Team team = team();
        int n = 0;
        for(Building b : Groups.build){
            if(b == null || b.team != team || b.tile == null) continue;
            if(!(b.block instanceof Drill)) continue;
            if(b.tile.x != b.tileX() || b.tile.y != b.tileY()) continue;
            if(drillItem(b) == item) n++;
        }
        return n;
    }

    public static Item drillItem(Building b){
        if(b == null) return null;
        int id = sourceAt(b.tileX(), b.tileY());
        if(id >= 0){
            Item item = itemById(id);
            if(item != null) return item;
        }
        if(b instanceof Drill.DrillBuild){
            return ((Drill.DrillBuild)b).dominantItem;
        }
        return null;
    }

    public static boolean orePresent(Item item, int radius){
        CoreBlock.CoreBuild core = core();
        if(core == null || Vars.world == null || item == null) return false;
        int cx = core.tileX(), cy = core.tileY();
        for(int y = Math.max(0, cy - radius); y <= Math.min(Vars.world.height() - 1, cy + radius); y++){
            for(int x = Math.max(0, cx - radius); x <= Math.min(Vars.world.width() - 1, cx + radius); x++){
                Tile t = Vars.world.tile(x, y);
                if(t != null && t.drop() == item) return true;
            }
        }
        return false;
    }

    /** Meilleure origine de foreuse : beaucoup de minerai utile, hors du cœur, sans chevaucher. */
    public static int[] findDrillSpot(Drill drill, Item item, int radius){
        CoreBlock.CoreBuild core = core();
        if(core == null) return null;
        return findDrillSpot(drill, item, core.tileX(), core.tileY(), radius);
    }

    public static int[] findDrillSpot(Drill drill, Item item, int nearX, int nearY, int radius){
        if(ColonyAutopilot.isAutonomous()){
            return ColonyTerrain.findPackedDrillSpot(drill, item, nearX, nearY, radius);
        }
        CoreBlock.CoreBuild core = core();
        if(drill == null || item == null || core == null || Vars.world == null) return null;
        if(item.hardness > drill.tier) return null;
        if(drill.blockedItem == item) return null;
        Team team = team();
        int cx = nearX, cy = nearY;
        int bestScore = Integer.MIN_VALUE;
        int[] best = null;
        int r = Math.max(4, radius);
        for(int y = Math.max(1, cy - r); y <= Math.min(Vars.world.height() - 2, cy + r); y++){
            for(int x = Math.max(1, cx - r); x <= Math.min(Vars.world.width() - 2, cx + r); x++){
                if(!drill.canPlaceOn(Vars.world.tile(x, y), team, 0)) continue;
                if(!Build.validPlaceIgnoreUnits(drill, team, x, y, 0, true, true)) continue;
                if(coversCoreClearance(drill, x, y, core)) continue;
                if(overlapsDrillGap(drill, x, y)) continue;
                if(coversSpawn(drill, x, y)) continue;
                if(touchesPlayerBuilding(drill, x, y)) continue;
                int ore = oreCount(drill, x, y, item);
                int any = oreCountAny(drill, x, y);
                if(ore <= 0 || ore < any - ore) continue;
                if(ore < 2 && any >= 2) continue;
                int dist = Math.abs(x - cx) + Math.abs(y - cy);
                int score = ore * 100 - dist;
                if(score > bestScore){
                    bestScore = score;
                    best = new int[]{x, y};
                }
            }
        }
        return best;
    }

    public static boolean placeDrill(Drill drill, int x, int y, Item item){
        if(!place(drill, x, y, 0)) return false;
        setSource(x, y, item.id);
        return true;
    }

    public static boolean connectDrill(Building drill, Item item){
        if(drill == null || item == null) return false;
        if(ColonyAutopilot.isAutonomous()){
            return ColonyBeltRouter.routeBuildingToCore(drill, item);
        }
        if(drillLinked(drill, item)) return true;
        int[] start = bestOutput(drill, item, core());
        if(start == null) return false;
        return routeToCore(item, start[0], start[1]);
    }

    /** Ligne droite vers le cœur. Réoriente un convoyeur du même item, ne touche pas aux autres blocs. */
    public static boolean straightToCore(Item item, int x, int y){
        CoreBlock.CoreBuild core = core();
        if(core == null || item == null || !inMap(x, y)) return false;
        for(int step = 0; step < 64; step++){
            if(touchesCore(x, y, core)){
                return forceBelt(item, x, y, faceTowardCore(x, y, core));
            }
            int dx = Integer.signum(core.tileX() - x);
            int dy = Integer.signum(core.tileY() - y);
            int mx = Math.abs(core.tileX() - x) >= Math.abs(core.tileY() - y) ? dx : 0;
            int my = mx == 0 ? dy : 0;
            if(mx == 0 && my == 0) return false;
            int nx = x + mx, ny = y + my;
            if(isCoreTile(nx, ny)){
                return forceBelt(item, x, y, rot(mx, my));
            }
            if(!forceBelt(item, x, y, rot(mx, my))){
                // décale d'une case sur l'autre axe si le passage est pris
                int ax = my == 0 ? 0 : dx;
                int ay = mx == 0 ? 0 : dy;
                if(ax == 0 && ay == 0) return false;
                if(!forceBelt(item, x, y, rot(ax, ay))) return false;
                x += ax;
                y += ay;
            }else{
                x = nx;
                y = ny;
            }
            if(isCoreTile(x, y)) return true;
        }
        return false;
    }

    private static boolean forceBelt(Item item, int x, int y, int rot){
        rot &= 3;
        if(!inMap(x, y) || isCoreTile(x, y)) return false;
        Building b = buildAt(x, y);
        if(b != null && isBelt(b.block) && beltItem(x, y) == item.id){
            if(b.rotation != rot){
                if(ColonyAutopilot.isAutonomous()){
                    return queueConfiguredPlan(transport(), x, y, rot, null, item.id);
                }
                try{
                    b.tile.setBlock(transport(), b.team, rot);
                }catch(Throwable t){
                    return false;
                }
            }
            setLane(x, y, item.id);
            return true;
        }
        if(b != null) return false;
        if(!place(transport(), x, y, rot)) return false;
        setLane(x, y, item.id);
        return true;
    }

    /** Un convoyeur neuf, ou un convoyeur du même item réorienté. */
    public static boolean spur(Item item, int x, int y, int rot){
        return item != null && forceBelt(item, x, y, rot);
    }

    /** Prolonge une ligne jusqu'au cœur, case par case, sans écraser un autre item. */
    public static boolean extendToCore(Item item, int x, int y){
        CoreBlock.CoreBuild core = core();
        if(core == null || item == null || !inMap(x, y)) return false;
        int guard = 0;
        while(guard++ < 30 && isBeltAt(x, y) && beltItem(x, y) == item.id){
            Building belt = buildAt(x, y);
            int nx = x + DX[belt.rotation];
            int ny = y + DY[belt.rotation];
            if(isCoreTile(nx, ny)) return true;
            if(!isBeltAt(nx, ny) || beltItem(nx, ny) != item.id) break;
            x = nx;
            y = ny;
        }
        for(int step = 0; step < 48; step++){
            if(touchesCore(x, y, core)){
                int face = faceTowardCore(x, y, core);
                return layBelt(item, x, y, face);
            }
            int nx = x, ny = y;
            int cx = core.tileX(), cy = core.tileY();
            boolean horizontal = Math.abs(cx - x) >= Math.abs(cy - y);
            int[][] order = horizontal
                ? new int[][]{{Integer.signum(cx - x), 0}, {0, Integer.signum(cy - y)}, {0, -Integer.signum(cy - y)}, {-Integer.signum(cx - x), 0}}
                : new int[][]{{0, Integer.signum(cy - y)}, {Integer.signum(cx - x), 0}, {-Integer.signum(cx - x), 0}, {0, -Integer.signum(cy - y)}};
            boolean moved = false;
            for(int i = 0; i < order.length; i++){
                int dx = order[i][0], dy = order[i][1];
                if(dx == 0 && dy == 0) continue;
                int tx = x + dx, ty = y + dy;
                if(!canExtend(item, tx, ty)) continue;
                if(!layBelt(item, x, y, rot(dx, dy))) return false;
                x = tx;
                y = ty;
                moved = true;
                break;
            }
            if(!moved) return false;
        }
        return false;
    }

    private static boolean canExtend(Item item, int x, int y){
        if(!inMap(x, y) || isCoreTile(x, y)) return false;
        Building b = buildAt(x, y);
        if(b == null){
            Tile t = Vars.world.tile(x, y);
            if(t != null && t.floor() != null && t.floor().isDeep()) return false;
            return transport() != null && Build.validPlaceIgnoreUnits(transport(), team(), x, y, 0, true, true);
        }
        return isBelt(b.block) && beltItem(x, y) == item.id;
    }

    private static boolean layBelt(Item item, int x, int y, int rot){
        rot &= 3;
        Building b = buildAt(x, y);
        if(b != null && isBelt(b.block) && beltItem(x, y) == item.id && b.rotation == rot) return true;
        if(b != null) return false;
        if(!place(transport(), x, y, rot)) return false;
        setLane(x, y, item.id);
        return true;
    }

    private static boolean followsToCore(int x, int y){
        for(int guard = 0; guard < 80; guard++){
            if(isCoreTile(x, y)) return true;
            Building b = buildAt(x, y);
            if(b == null || !isBelt(b.block)) return false;
            int nx = x + DX[b.rotation];
            int ny = y + DY[b.rotation];
            if(isCoreTile(nx, ny)) return true;
            x = nx;
            y = ny;
        }
        return false;
    }

    private static boolean isBeltAt(int x, int y){
        Building b = buildAt(x, y);
        return b != null && isBelt(b.block);
    }

    public static boolean routeToCore(Item item, int sx, int sy){
        CoreBlock.CoreBuild core = core();
        if(core == null || item == null) return false;
        if(!inMap(sx, sy)) return false;
        for(int pass = 0; pass < 3; pass++){
            int[] path = bfs(item, sx, sy, core, pass, -1, -1, -1);
            if(path == null) continue;
            if(layPath(item, path, core, -1, -1, -1)) return true;
        }
        return false;
    }

    /** Convoyeur qui regarde (fx, fy) en arrivant sur (tx, ty). */
    public static boolean routeOnto(Item item, int sx, int sy, int tx, int ty, int faceRot){
        if(item == null || !inMap(sx, sy) || !inMap(tx, ty)) return false;
        CoreBlock.CoreBuild core = core();
        for(int pass = 0; pass < 3; pass++){
            int[] path = bfs(item, sx, sy, core, pass, tx, ty, faceRot);
            if(path == null) continue;
            if(layPath(item, path, core, tx, ty, faceRot)) return true;
        }
        return false;
    }

    public static boolean placeBlock(Block block, int x, int y, int rot){
        return place(block, x, y, rot);
    }

    /**
     * Remplace un convoyeur déjà posé par un routeur du même item.
     * Le routeur laisse passer la ligne et peut dériver vers un bâtiment voisin
     * (usine) sans casser le flux vers le cœur.
     */
    public static boolean hasQueued(Block block){
        if(block == null) return false;
        Unit u = ColonyAutopilot.coreUnit();
        if(u instanceof Builderc){
            Builderc b = (Builderc)u;
            if(b.plans() != null){
                for(BuildPlan p : b.plans()){
                    if(p != null && !p.breaking && p.block == block) return true;
                }
            }
        }
        return false;
    }

    public static boolean tapRouter(int x, int y, Item item){
        if(item == null || !placeable(Blocks.router)) return false;
        Building b = buildAt(x, y);
        if(b == null || !isBelt(b.block)) return false;
        if(laneAt(x, y) != item.id) return false;
        // Un routeur distribue sur ses 4 côtés : interdire s'il touche un convoyeur/routeur d'un AUTRE item !
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            int nl = laneAt(nx, ny);
            if(nl >= 0 && nl != item.id) return false;
            Building nb = buildAt(nx, ny);
            if(nb != null && isRouter(nb.block) && nl != item.id) return false;
        }
        if(!replace(b, Blocks.router, 0, item, false, false)) return false;
        setLane(x, y, item.id);
        return true;
    }

    /**
     * Case de pose dont l'empreinte touche le convoyeur (bx, by),
     * pour qu'un routeur sur cette ligne puisse alimenter le bâtiment.
     * Le convoyeur au sud est essayé en premier : le bâtiment reste au-dessus de la ligne.
     */
    public static int[] spotTouching(Block block, int bx, int by){
        if(block == null || !inMap(bx, by)) return null;
        int size = block.size;
        int offset = -(size - 1) / 2;
        int along = (size - 1) / 2;
        int[][] cands = {
            {bx - offset - along, by + 1 - offset},
            {bx - offset - along, by - offset - size},
            {bx + 1 - offset, by - offset - along},
            {bx - offset - size, by - offset - along}
        };
        Team team = team();
        CoreBlock.CoreBuild core = core();
        for(int i = 0; i < cands.length; i++){
            int x = cands[i][0];
            int y = cands[i][1];
            if(!inMap(x, y)) continue;
            if(!Build.validPlaceIgnoreUnits(block, team, x, y, 0, true, true)) continue;
            if(core != null && coversCoreClearance(block, x, y, core)) continue;
            if(footprintHasDrop(block, x, y)) continue;
            if(coversSpawn(block, x, y)) continue;
            if(overlapsDrillGap(block, x, y)) continue;
            return new int[]{x, y};
        }
        return null;
    }

    public static int[] findSpot(Block block, int preferX, int preferY, int radius, boolean allowOre){
        if(block == null || Vars.world == null) return null;
        Team team = team();
        CoreBlock.CoreBuild core = core();
        int best = Integer.MAX_VALUE;
        int[] found = null;
        int r = Math.max(radius, 1);
        for(int y = Math.max(0, preferY - r); y <= Math.min(Vars.world.height() - 1, preferY + r); y++){
            for(int x = Math.max(0, preferX - r); x <= Math.min(Vars.world.width() - 1, preferX + r); x++){
                if(!Build.validPlaceIgnoreUnits(block, team, x, y, 0, true, true)) continue;
                if(core != null && coversCoreClearance(block, x, y, core)) continue;
                if(!allowOre && footprintHasDrop(block, x, y)) continue;
                if(coversSpawn(block, x, y)) continue;
                if(overlapsDrillGap(block, x, y)) continue;
                int dist = Math.abs(x - preferX) + Math.abs(y - preferY);
                if(dist < best){
                    best = dist;
                    found = new int[]{x, y};
                }
            }
        }
        return found;
    }

    public static int[] outside(Building b, int rotation, int index){
        if(b == null || b.block == null || b.tile == null) return null;
        int size = b.block.size;
        int o = -(size - 1) / 2;
        int left = b.tile.x + o;
        int bottom = b.tile.y + o;
        int i = Math.max(0, Math.min(size - 1, index));
        int x, y;
        if(rotation == 0){
            x = left + size;
            y = bottom + i;
        }else if(rotation == 1){
            x = left + i;
            y = bottom + size;
        }else if(rotation == 2){
            x = left - 1;
            y = bottom + i;
        }else{
            x = left + i;
            y = bottom - 1;
        }
        if(!inMap(x, y)) return null;
        return new int[]{x, y};
    }

    public static boolean footprintFree(Block block, int x, int y){
        return block != null && Build.validPlaceIgnoreUnits(block, team(), x, y, 0, true, true);
    }

    public static void relink(Building node){
        if(node == null || !(node.block instanceof PowerNode)) return;
        PowerNode pn = (PowerNode)node.block;
        if(node.power == null || Groups.build == null) return;
        float reach = pn.laserRange * Vars.tilesize + 8f;
        for(Building other : Groups.build){
            if(other == null || other == node || other.power == null || !other.block.hasPower) continue;
            if(other.team != node.team) continue;
            if(other.dst(node) > reach + other.block.size * Vars.tilesize) continue;
            if(node.power.links.contains(other.pos())) continue;
            try{
                if(pn.linkValid(node, other)){
                    node.configureAny(other.pos());
                }
            }catch(Throwable ignored){
            }
        }
    }

    public static int countConnectedDrills(Item item){
        if(item == null || Groups.build == null) return 0;
        Team team = team();
        int n = 0;
        for(Building b : Groups.build){
            if(b == null || b.team != team || b.tile == null) continue;
            if(!(b.block instanceof Drill)) continue;
            if(b.tile.x != b.tileX() || b.tile.y != b.tileY()) continue;
            if(drillItem(b) == item && drillLinked(b, item)) n++;
        }
        return n;
    }

    /** Trouve le convoyeur existant du même item le plus proche de (tx, ty) dans un rayon maxDist. */
    public static int[] findNearestBelt(Item item, int tx, int ty, int maxDist){
        if(item == null || Vars.world == null) return null;
        int w = Vars.world.width(), h = Vars.world.height();
        int bestD = Integer.MAX_VALUE;
        int bx = -1, by = -1;
        int minX = Math.max(0, tx - maxDist), maxX = Math.min(w - 1, tx + maxDist);
        int minY = Math.max(0, ty - maxDist), maxY = Math.min(h - 1, ty + maxDist);
        for(int y = minY; y <= maxY; y++){
            for(int x = minX; x <= maxX; x++){
                Building b = buildAt(x, y);
                if(b == null || !isBelt(b.block)) continue;
                if(laneAt(x, y) != item.id) continue;
                int d = Math.abs(x - tx) + Math.abs(y - ty);
                if(d >= 2 && d < bestD){
                    bestD = d;
                    bx = x;
                    by = y;
                }
            }
        }
        return bx >= 0 ? new int[]{bx, by} : null;
    }

    public static boolean drillLinked(Building drill, Item item){
        if(drill == null || item == null) return false;
        int size = drill.block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = drill.tileX() + o + dx;
                int y = drill.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + DX[d], ny = y + DY[d];
                    if(beltItem(nx, ny) == item.id && reachesCore(nx, ny, 0)) return true;
                }
            }
        }
        return false;
    }

    public static boolean hasBlock(Block block){
        return count(block) > 0;
    }

    public static Building first(Block block){
        if(block == null) return null;
        Building[] found = {null};
        eachPlaced(b -> {
            if(found[0] == null && b.block == block) found[0] = b;
        });
        return found[0];
    }

    public static String auditJson(){
        flushPending();
        List<FlowLine> lines = audit();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"directPlaced\":").append(directPlaced);
        sb.append(",\"plansQueued\":").append(plansQueued);
        sb.append(",\"pending\":").append(pending.size());
        sb.append(",\"buildings\":[");
        boolean[] firstB = {true};
        if(Vars.world != null){
            eachPlaced(b -> {
                if(b.block == Blocks.coreShard || b.block == Blocks.coreFoundation || b.block == Blocks.coreNucleus
                    || b.block == Blocks.coreBastion || b.block == Blocks.coreCitadel || b.block == Blocks.coreAcropolis){
                    return;
                }
                if(!firstB[0]) sb.append(',');
                firstB[0] = false;
                sb.append("{\"block\":").append(StateSnapshot.quote(b.block.name));
                sb.append(",\"x\":").append(b.tileX());
                sb.append(",\"y\":").append(b.tileY());
                sb.append(",\"rot\":").append(b.rotation);
                Item di = drillItem(b);
                if(di != null) sb.append(",\"item\":").append(StateSnapshot.quote(di.name));
                if(b instanceof UnitFactory.UnitFactoryBuild){
                    UnitFactory.UnitFactoryBuild uf = (UnitFactory.UnitFactoryBuild)b;
                    sb.append(",\"plan\":").append(uf.currentPlan);
                    if(uf.unit() != null) sb.append(",\"unit\":").append(StateSnapshot.quote(uf.unit().name));
                    sb.append(",\"progress\":").append(String.format(java.util.Locale.US, "%.2f", uf.fraction()));
                }
                if(b.power != null){
                    sb.append(",\"power\":").append(String.format(java.util.Locale.US, "%.2f", b.power.status));
                }
                sb.append('}');
            });
        }
        sb.append("],\"flows\":[");
        for(int i = 0; i < lines.size(); i++){
            if(i > 0) sb.append(',');
            FlowLine line = lines.get(i);
            sb.append("{\"item\":").append(StateSnapshot.quote(line.item));
            sb.append(",\"from\":").append(StateSnapshot.quote(line.from));
            sb.append(",\"fromX\":").append(line.fromX);
            sb.append(",\"fromY\":").append(line.fromY);
            sb.append(",\"toX\":").append(line.toX);
            sb.append(",\"toY\":").append(line.toY);
            sb.append(",\"length\":").append(line.length);
            sb.append(",\"reachesCore\":").append(line.reachesCore);
            sb.append(",\"mixed\":").append(line.mixed);
            sb.append(",\"tiles\":[");
            int n = Math.min(line.xs.length, line.ys.length);
            for(int k = 0; k < n; k++){
                if(k > 0) sb.append(',');
                sb.append('[').append(line.xs[k]).append(',').append(line.ys[k]).append(']');
            }
            sb.append("]}");
        }
        sb.append("]}");
        return sb.toString();
    }

    public static List<FlowLine> audit(){
        List<FlowLine> lines = new ArrayList<FlowLine>();
        if(Groups.build == null) return lines;
        Team team = team();
        for(Building b : Groups.build){
            if(b == null || b.team != team || !(b.block instanceof Drill) || b.tile == null) continue;
            if(b.tile.x != b.tileX() || b.tile.y != b.tileY()) continue;
            Item item = drillItem(b);
            FlowLine line = new FlowLine();
            line.item = item == null ? "?" : item.name;
            line.from = b.block.name;
            line.fromX = b.tileX();
            line.fromY = b.tileY();
            int[] path = followFromDrill(b, item);
            line.length = path == null ? 0 : path.length / 2;
            line.reachesCore = path != null && path.length >= 2 && path[path.length - 2] == Integer.MIN_VALUE;
            if(path != null && path.length >= 2){
                int tiles = line.reachesCore ? (path.length / 2 - 1) : path.length / 2;
                line.xs = new int[tiles];
                line.ys = new int[tiles];
                for(int i = 0; i < tiles; i++){
                    line.xs[i] = path[i * 2];
                    line.ys[i] = path[i * 2 + 1];
                }
                if(tiles > 0){
                    line.toX = line.xs[tiles - 1];
                    line.toY = line.ys[tiles - 1];
                }
            }
            line.mixed = pathMixed(path, item);
            lines.add(line);
        }
        return lines;
    }

    public static int mixedBelts(){
        if(Vars.world == null) return 0;
        int n = 0;
        for(int y = 0; y < Vars.world.height(); y++){
            for(int x = 0; x < Vars.world.width(); x++){
                if(incomingMixed(x, y)) n++;
            }
        }
        return n;
    }

    public static int configuredFactories(){
        if(Groups.build == null) return 0;
        Team team = team();
        int n = 0;
        for(Building b : Groups.build){
            if(b instanceof UnitFactory.UnitFactoryBuild){
                UnitFactory.UnitFactoryBuild uf = (UnitFactory.UnitFactoryBuild)b;
                if(uf.team == team && uf.currentPlan >= 0) n++;
            }
        }
        return n;
    }

    private static boolean incomingMixed(int x, int y){
        Building b = buildAt(x, y);
        if(b == null || !isBelt(b.block)) return false;
        int seen = -1;
        int back = (b.rotation + 2) & 3;
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            Building n = buildAt(nx, ny);
            if(n == null) continue;
            boolean feeds = false;
            if(isBelt(n.block) && nx + DX[n.rotation] == x && ny + DY[n.rotation] == y) feeds = true;
            if(isRouter(n.block)) feeds = true;
            // Une foreuse ou un four ne compte que s'il est dans le dos du convoyeur.
            if((n.block instanceof Drill || n.block instanceof GenericCrafter)
                && nx == x + DX[back] && ny == y + DY[back]) feeds = true;
            if(!feeds) continue;
            int id = -1;
            if(isBelt(n.block) || isRouter(n.block)) id = laneAt(nx, ny);
            else if(n.block instanceof Drill){
                Item it = drillItem(n);
                id = it == null ? -1 : it.id;
            }else if(n.block instanceof GenericCrafter && ((GenericCrafter)n.block).outputItem != null){
                id = ((GenericCrafter)n.block).outputItem.item.id;
            }
            if(id < 0) continue;
            if(seen >= 0 && seen != id) return true;
            seen = id;
        }
        return false;
    }

    private static int[] followFromDrill(Building drill, Item item){
        int size = drill.block.size;
        int o = -(size - 1) / 2;
        int sx = -1, sy = -1;
        for(int dx = 0; dx < size && sx < 0; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = drill.tileX() + o + dx;
                int y = drill.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + DX[d], ny = y + DY[d];
                    if(item != null && beltItem(nx, ny) == item.id){
                        sx = nx;
                        sy = ny;
                        break;
                    }
                }
                if(sx >= 0) break;
            }
        }
        if(sx < 0) return null;
        ArrayList<Integer> pts = new ArrayList<Integer>();
        int x = sx, y = sy;
        boolean[] seen = new boolean[Math.max(1, mapW * mapH)];
        for(int guard = 0; guard < 80; guard++){
            pts.add(x);
            pts.add(y);
            if(inMap(x, y)){
                int idx = idx(x, y);
                if(idx >= 0 && idx < seen.length){
                    if(seen[idx]) break;
                    seen[idx] = true;
                }
            }
            Building b = buildAt(x, y);
            if(b == null) break;
            int nx, ny;
            if(isBelt(b.block)){
                nx = x + DX[b.rotation];
                ny = y + DY[b.rotation];
            }else if(isRouter(b.block) || isJunction(b.block)){
                int[] nxt = onward(x, y, item);
                if(nxt == null) break;
                nx = nxt[0];
                ny = nxt[1];
            }else break;
            if(isCoreTile(nx, ny)){
                pts.add(Integer.MIN_VALUE);
                pts.add(Integer.MIN_VALUE);
                break;
            }
            Building nb = buildAt(nx, ny);
            if(nb != null && nb.block instanceof CoreBlock){
                pts.add(Integer.MIN_VALUE);
                pts.add(Integer.MIN_VALUE);
                break;
            }
            x = nx;
            y = ny;
        }
        int[] out = new int[pts.size()];
        for(int i = 0; i < pts.size(); i++) out[i] = pts.get(i);
        return out;
    }

    private static int[] onward(int x, int y, Item item){
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            if(isCoreTile(nx, ny)) return new int[]{nx, ny};
            Building n = buildAt(nx, ny);
            if(n == null) continue;
            if(isBelt(n.block) && (item == null || beltItem(nx, ny) == item.id)){
                // le convoyeur doit accepter depuis ici : on est dans son dos ou sur un côté, pas devant
                int fx = nx + DX[n.rotation], fy = ny + DY[n.rotation];
                if(fx == x && fy == y) continue;
                return new int[]{nx, ny};
            }
        }
        return null;
    }

    private static boolean pathMixed(int[] path, Item item){
        if(path == null || item == null) return false;
        for(int i = 0; i + 1 < path.length; i += 2){
            if(path[i] == Integer.MIN_VALUE) break;
            if(incomingMixed(path[i], path[i + 1])) return true;
        }
        return false;
    }

    private static boolean reachesCore(int x, int y, int guard){
        if(guard > 80 || !inMap(x, y)) return false;
        if(isCoreTile(x, y)) return true;
        Building b = buildAt(x, y);
        if(b == null) return false;
        if(b.block instanceof CoreBlock) return true;
        if(isBelt(b.block)){
            return reachesCore(x + DX[b.rotation], y + DY[b.rotation], guard + 1);
        }
        if(isRouter(b.block) || isJunction(b.block)){
            for(int d = 0; d < 4; d++){
                int nx = x + DX[d], ny = y + DY[d];
                if(isCoreTile(nx, ny)) return true;
                Building n = buildAt(nx, ny);
                if(n != null && isBelt(n.block)){
                    int back = (n.rotation + 2) & 3;
                    if(nx + DX[back] == x && ny + DY[back] == y){
                        if(reachesCore(nx, ny, guard + 1)) return true;
                    }
                }
            }
        }
        return false;
    }

    private static int[] bfs(Item item, int sx, int sy, CoreBlock.CoreBuild core, int pass, int gx, int gy, int faceRot){
        if(!inMap(sx, sy) || Vars.world == null) return null;
        int w = Vars.world.width(), h = Vars.world.height();
        int cells = w * h;
        int[] parent = new int[cells];
        int[] face = new int[cells];
        byte[] how = new byte[cells];
        Arrays.fill(parent, -2);
        int[] qx = new int[cells];
        int[] qy = new int[cells];
        int qs = 0, qe = 0;
        int sidx = sy * w + sx;
        parent[sidx] = -1;
        qx[qe] = sx;
        qy[qe] = sy;
        qe++;
        int found = -1;
        while(qs < qe){
            int x = qx[qs], y = qy[qs];
            qs++;
            if(isPathGoal(x, y, item, core, gx, gy)){
                found = y * w + x;
                break;
            }
            for(int d = 0; d < 4; d++){
                int nx = x + DX[d], ny = y + DY[d];
                if(!inMap(nx, ny)) continue;
                int ni = ny * w + nx;
                if(parent[ni] != -2) continue;
                byte step = canStep(nx, ny, item, pass, d);
                if(step == 0) continue;
                parent[ni] = y * w + x;
                face[ni] = d;
                how[ni] = step;
                qx[qe] = nx;
                qy[qe] = ny;
                qe++;
            }
        }
        if(found < 0) return null;
        ArrayList<Integer> rev = new ArrayList<Integer>();
        int cur = found;
        int guard = 0;
        while(cur >= 0 && guard++ < cells){
            int x = cur % w, y = cur / w;
            rev.add(x);
            rev.add(y);
            rev.add(face[cur]);
            rev.add((int)how[cur]);
            if(parent[cur] < 0) break;
            cur = parent[cur];
        }
        int n = rev.size() / 4;
        int[] path = new int[n * 4];
        for(int i = 0; i < n; i++){
            int src = (n - 1 - i) * 4;
            path[i * 4] = rev.get(src);
            path[i * 4 + 1] = rev.get(src + 1);
            path[i * 4 + 2] = rev.get(src + 2);
            path[i * 4 + 3] = rev.get(src + 3);
        }
        // La première case n'a pas de direction d'arrivée : elle regarde la suivante.
        if(n >= 2){
            path[2] = rot(path[4] - path[0], path[5] - path[1]);
        }else if(n == 1){
            path[2] = faceRot >= 0 ? faceRot : faceTowardCore(path[0], path[1], core);
        }
        for(int i = 0; i < n - 1; i++){
            if(path[i * 4 + 3] == 2) continue;
            path[i * 4 + 2] = rot(path[(i + 1) * 4] - path[i * 4], path[(i + 1) * 4 + 1] - path[i * 4 + 1]);
        }
        if(n > 0){
            int lx = path[(n - 1) * 4], ly = path[(n - 1) * 4 + 1];
            if(gx >= 0 && lx == gx && ly == gy && faceRot >= 0){
                path[(n - 1) * 4 + 2] = faceRot;
            }else{
                path[(n - 1) * 4 + 2] = faceTowardSink(lx, ly, item, core);
            }
        }
        if(n > 84) return null;
        return path;
    }

    private static byte canStep(int x, int y, Item item, int pass, int dirFromParent){
        if(isCoreTile(x, y)) return 0;
        Tile tile = Vars.world.tile(x, y);
        if(tile == null) return 0;
        if(tile.floor() != null && tile.floor().isDeep()) return 0;
        Building b = tile.build;
        if(b != null && !(b.block instanceof ConstructBlock)){
            if(pass >= 2 && isBelt(b.block) && beltItem(x, y) != item.id && junctionUnlocked() && straightEnough(x, y)){
                int along = b.rotation & 1;
                int move = dirFromParent & 1;
                if(along != move) return 2;
            }
            return 0;
        }
        int lane = laneAt(x, y);
        if(lane >= 0 && lane != item.id) return 0;
        // Ne jamais longer directement un routeur d'un autre item (fuite garantie dans Mindustry !)
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            Building nb = buildAt(nx, ny);
            if(nb != null && isRouter(nb.block) && laneAt(nx, ny) != item.id) return 0;
        }
        if(pass == 0 && tile.drop() != null) return 0;
        Block transport = transport();
        if(transport == null) return 0;
        if(!Build.validPlaceIgnoreUnits(transport, team(), x, y, 0, true, true)) return 0;
        return 1;
    }

    private static boolean straightEnough(int x, int y){
        Building b = buildAt(x, y);
        if(b == null || !isBelt(b.block)) return false;
        int back = (b.rotation + 2) & 3;
        int bx = x + DX[back], by = y + DY[back];
        Building behind = buildAt(bx, by);
        if(behind == null) return true;
        if(isBelt(behind.block)){
            return behind.rotation == b.rotation;
        }
        return true;
    }

    private static boolean layPath(Item item, int[] path, CoreBlock.CoreBuild core, int gx, int gy, int faceRot){
        int n = path.length / 4;
        if(n <= 0) return false;
        if(ColonyAutopilot.isAutonomous()){
            Unit cuUnit = ColonyAutopilot.coreUnit();
            if(cuUnit instanceof Builderc){
                int curQ = ((Builderc)cuUnit).plans() == null ? 0 : ((Builderc)cuUnit).plans().size;
                if(curQ + n > 64) return false;
            }
            if(core != null && core.items != null && item != mindustry.content.Items.copper){
                if(core.items.get(mindustry.content.Items.copper) < n + 4) return false;
            }
        }
        Block transport = transport();
        Block junction = Blocks.junction;
        for(int i = 0; i < n; i++){
            int x = path[i * 4], y = path[i * 4 + 1], rot = path[i * 4 + 2];
            boolean asJunction = path[i * 4 + 3] == 2;
            Block block = asJunction ? junction : transport;
            if(block == null) return false;
            Building existing = buildAt(x, y);
            if(existing != null && existing.block == block && (!isBelt(block) || existing.rotation == rot)){
                if(isBelt(block)) setLane(x, y, item.id);
                continue;
            }
            if(existing != null && asJunction && isBelt(existing.block)){
                if(!replace(existing, junction, 0, item, false, true)) return false;
                continue;
            }
            if(existing != null) return false;
            if(!place(block, x, y, rot)) return false;
            if(asJunction) setLane(x, y, -2);
            else setLane(x, y, item.id);
            if(core != null && touchesCore(x, y, core)){
                rememberSide(x, y, core);
            }
        }
        return n > 0;
    }

    private static boolean isPathGoal(int x, int y, Item item, CoreBlock.CoreBuild core, int gx, int gy){
        if(gx >= 0) return x == gx && y == gy;
        if(core != null && touchesCore(x, y, core) && sideAllowed(x, y, core)) return true;
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            if(item != null && beltItem(nx, ny) == item.id && reachesCore(nx, ny, 0)){
                Building n = buildAt(nx, ny);
                if(n != null && isBelt(n.block)){
                    int fx = nx + DX[n.rotation], fy = ny + DY[n.rotation];
                    if(fx == x && fy == y) continue;
                    return true;
                }
                if(n != null && (isRouter(n.block) || isJunction(n.block))) return true;
            }
        }
        return false;
    }

    private static int faceTowardSink(int x, int y, Item item, CoreBlock.CoreBuild core){
        if(core != null && touchesCore(x, y, core)) return faceTowardCore(x, y, core);
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            if(item != null && beltItem(nx, ny) == item.id && reachesCore(nx, ny, 0)){
                Building n = buildAt(nx, ny);
                if(n != null && isBelt(n.block)){
                    int fx = nx + DX[n.rotation], fy = ny + DY[n.rotation];
                    if(fx == x && fy == y) continue;
                }
                return d;
            }
        }
        return faceTowardCore(x, y, core);
    }

    private static int faceTowardCore(int x, int y, CoreBlock.CoreBuild core){
        if(core == null) return 0;
        int best = 0;
        int bestD = Integer.MAX_VALUE;
        for(int d = 0; d < 4; d++){
            int nx = x + DX[d], ny = y + DY[d];
            if(!isCoreTile(nx, ny) && (buildAt(nx, ny) == null || !(buildAt(nx, ny).block instanceof CoreBlock))){
                continue;
            }
            return d;
        }
        int cx = core.tileX(), cy = core.tileY();
        if(Math.abs(cx - x) >= Math.abs(cy - y)) return cx >= x ? 0 : 2;
        return cy >= y ? 1 : 3;
    }

    private static boolean sideAllowed(int x, int y, CoreBlock.CoreBuild core){
        int side = sideOf(x, y, core);
        if(entrySides.isEmpty()) return true;
        for(int i = 0; i < entrySides.size(); i++){
            if(entrySides.get(i)[0] == side) return true;
        }
        return entrySides.size() < 2;
    }

    private static void rememberSide(int x, int y, CoreBlock.CoreBuild core){
        int side = sideOf(x, y, core);
        for(int i = 0; i < entrySides.size(); i++){
            if(entrySides.get(i)[0] == side) return;
        }
        if(entrySides.size() < 2) entrySides.add(new int[]{side});
    }

    private static int sideOf(int x, int y, CoreBlock.CoreBuild core){
        int dx = x - core.tileX();
        int dy = y - core.tileY();
        if(Math.abs(dx) >= Math.abs(dy)) return dx >= 0 ? 0 : 2;
        return dy >= 0 ? 1 : 3;
    }

    private static int[] bestOutput(Building drill, Item item, CoreBlock.CoreBuild core){
        int size = drill.block.size;
        int o = -(size - 1) / 2;
        int best = Integer.MAX_VALUE;
        int[] found = null;
        int cx = core == null ? drill.tileX() : core.tileX();
        int cy = core == null ? drill.tileY() : core.tileY();
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int x = drill.tileX() + o + dx;
                int y = drill.tileY() + o + dy;
                for(int d = 0; d < 4; d++){
                    int nx = x + DX[d], ny = y + DY[d];
                    if(!inMap(nx, ny) || isCoreTile(nx, ny)) continue;
                    if(buildAt(nx, ny) != null) continue;
                    Tile t = Vars.world.tile(nx, ny);
                    if(t != null && t.drop() != null && t.drop() != item) continue;
                    if(transport() != null && !Build.validPlaceIgnoreUnits(transport(), team(), nx, ny, 0, true, true)) continue;
                    int dist = Math.abs(nx - cx) + Math.abs(ny - cy);
                    if(dist < best){
                        best = dist;
                        found = new int[]{nx, ny};
                    }
                }
            }
        }
        return found;
    }

    private static boolean place(Block block, int x, int y, int rot){
        if(!placeable(block)) return false;
        Team team = team();
        if(footprintOccupied(block, x, y)) return false;
        if(!Build.validPlaceIgnoreUnits(block, team, x, y, rot & 3, true, true)) return false;
        if(ColonyAutopilot.isAutonomous()){
            return queue(block, x, y, rot & 3, -1, false, false);
        }
        if(ColonyAutopilot.useCoreBuilder()){
            return queue(block, x, y, rot & 3, -1, false, false);
        }
        if(!pay(block)) return false;
        Tile tile = Vars.world.tile(x, y);
        if(tile == null){
            refund(block);
            return false;
        }
        try{
            tile.setBlock(block, team, rot & 3);
        }catch(Throwable t){
            refund(block);
            return false;
        }
        directPlaced++;
        Building b = tile.build;
        if(b instanceof PowerNode.PowerNodeBuild){
            try{
                b.placed();
            }catch(Throwable ignored){
            }
        }
        return true;
    }

    private static boolean replace(Building existing, Block block, int rot, Item item, boolean belt, boolean junction){
        if(!placeable(block)) return false;
        if(ColonyAutopilot.isAutonomous()){
            return queue(block, existing.tileX(), existing.tileY(), rot, item == null ? -1 : item.id, belt, junction);
        }
        if(ColonyAutopilot.useCoreBuilder()){
            return queue(block, existing.tileX(), existing.tileY(), rot, item == null ? -1 : item.id, belt, junction);
        }
        if(!pay(block)) return false;
        try{
            existing.tile.setBlock(block, existing.team, rot & 3);
        }catch(Throwable t){
            refund(block);
            return false;
        }
        directPlaced++;
        if(junction) setLane(existing.tileX(), existing.tileY(), -2);
        return true;
    }

    private static boolean queue(Block block, int x, int y, int rot, int itemId, boolean belt, boolean junction){
        Unit u = ColonyAutopilot.coreUnit();
        if(!(u instanceof Builderc)) return false;
        Builderc builder = (Builderc)u;
        if(!builder.canBuild()) return false;
        int maxQueue = ColonyAutopilot.isAutonomous() ? 64 : 12;
        if(builder.plans() != null && builder.plans().size >= maxQueue) return false;
        builder.addBuild(new BuildPlan(x, y, rot, block));
        plansQueued++;
        if(belt || junction || itemId >= 0){
            pending.add(new Pending(x, y, rot, block, itemId, belt, junction));
        }else if(block instanceof Drill || block instanceof GenericCrafter || block instanceof UnitFactory){
            pending.add(new Pending(x, y, rot, block, itemId, false, false));
        }
        return true;
    }

    public static int sourceItem(Building b){
        if(b == null || Vars.world == null) return -1;
        if(b instanceof mindustry.world.blocks.production.Drill.DrillBuild){
            Item dom = ((mindustry.world.blocks.production.Drill.DrillBuild)b).dominantItem;
            if(dom != null) return dom.id;
        }
        return lane(b.tileX(), b.tileY());
    }

    /** Met en file un BuildPlan (avec config optionnelle ex: Point2 pour BridgeConveyor). Zéro directPlaced. */
    public static boolean queueConfiguredPlan(Block block, int x, int y, int rot, Object config, int itemId){
        if(block == null || !inMap(x, y)) return false;
        Unit u = ColonyAutopilot.coreUnit();
        if(!(u instanceof Builderc)) return false;
        Builderc builder = (Builderc)u;
        if(!builder.canBuild()) return false;
        int maxQueue = ColonyAutopilot.isAutonomous() ? 96 : 16;
        if(builder.plans() != null && builder.plans().size >= maxQueue) return false;
        rot &= 3;
        // Évite les doublons dans la file
        if(builder.plans() != null){
            for(BuildPlan existing : builder.plans()){
                if(existing != null && !existing.breaking && existing.x == x && existing.y == y && existing.block == block){
                    return false;
                }
            }
        }
        builder.addBuild(new BuildPlan(x, y, rot, block, config), false);
        plansQueued++;
        boolean isBeltBlk = isBelt(block) || block == Blocks.itemBridge;
        boolean isJunc = block == Blocks.junction;
        if(isJunc) setLane(x, y, -2);
        else if(itemId >= 0) setLane(x, y, itemId);
        pending.add(new Pending(x, y, rot, block, itemId, isBeltBlk, isJunc));
        return true;
    }

    private static boolean pay(Block block){
        if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.infiniteResources) return true;
        CoreBlock.CoreBuild core = core();
        if(core == null || core.items == null) return false;
        if(block.requirements == null) return true;
        float mult = block.buildCostMultiplier <= 0.01f ? 1f : block.buildCostMultiplier;
        float rules = 1f;
        try{
            if(Vars.state.rules != null) rules = Vars.state.rules.buildCostMultiplier;
        }catch(Throwable ignored){
        }
        for(ItemStack stack : block.requirements){
            if(stack == null || stack.item == null || stack.amount <= 0) continue;
            int cost = Math.max(1, Mathf.round(stack.amount * mult * rules));
            if(core.items.get(stack.item) < cost) return false;
        }
        for(ItemStack stack : block.requirements){
            if(stack == null || stack.item == null || stack.amount <= 0) continue;
            int cost = Math.max(1, Mathf.round(stack.amount * mult * rules));
            core.items.remove(stack.item, cost);
            ColonyAutopilot.noteSpend(stack.item, cost);
        }
        return true;
    }

    private static void refund(Block block){
        if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.infiniteResources) return;
        CoreBlock.CoreBuild core = core();
        if(core == null || core.items == null || block.requirements == null) return;
        float mult = block.buildCostMultiplier <= 0.01f ? 1f : block.buildCostMultiplier;
        float rules = 1f;
        try{
            if(Vars.state.rules != null) rules = Vars.state.rules.buildCostMultiplier;
        }catch(Throwable ignored){
        }
        for(ItemStack stack : block.requirements){
            if(stack == null || stack.item == null || stack.amount <= 0) continue;
            int cost = Math.max(1, Mathf.round(stack.amount * mult * rules));
            core.items.add(stack.item, cost);
            ColonyAutopilot.noteSpend(stack.item, -cost);
        }
    }

    public static boolean footprintOccupied(Block block, int x, int y){
        int size = Math.max(1, block.size);
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                Building b = buildAt(x + o + dx, y + o + dy);
                if(b != null && !(b.block instanceof ConstructBlock)) return true;
            }
        }
        return false;
    }

    /** Laisse une case entre la foreuse et un bâtiment déjà posé, pour le convoyeur. */
    private static boolean touchesPlayerBuilding(Block block, int x, int y){
        int size = Math.max(1, block.size);
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int tx = x + o + dx, ty = y + o + dy;
                for(int d = 0; d < 4; d++){
                    Building b = buildAt(tx + DX[d], ty + DY[d]);
                    if(b == null || b.block instanceof ConstructBlock) continue;
                    if(b.block instanceof Drill || isBelt(b.block) || isRouter(b.block) || isJunction(b.block)) continue;
                    if(b.block instanceof CoreBlock) continue;
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean coversCoreClearance(Block block, int x, int y, CoreBlock.CoreBuild core){
        int size = block.size;
        int o = -(size - 1) / 2;
        int cs = core.block.size;
        int co = -(cs - 1) / 2;
        int left = core.tileX() + co - 2;
        int bottom = core.tileY() + co - 2;
        int right = core.tileX() + co + cs + 1;
        int top = core.tileY() + co + cs + 1;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                int tx = x + o + dx, ty = y + o + dy;
                if(tx >= left && tx <= right && ty >= bottom && ty <= top) return true;
            }
        }
        return false;
    }

    private static boolean overlapsDrillGap(Block block, int x, int y){
        if(!(block instanceof Drill) || Groups.build == null) return false;
        int size = block.size;
        int o = -(size - 1) / 2;
        for(Building b : Groups.build){
            if(b == null || !(b.block instanceof Drill) || b.tile == null) continue;
            int bs = b.block.size;
            int bo = -(bs - 1) / 2;
            int gap = 1;
            boolean xOverlap = x + o < b.tileX() + bo + bs + gap && x + o + size + gap > b.tileX() + bo;
            boolean yOverlap = y + o < b.tileY() + bo + bs + gap && y + o + size + gap > b.tileY() + bo;
            if(xOverlap && yOverlap) return true;
        }
        return false;
    }

    public static boolean coversSpawn(Block block, int x, int y){
        if(Vars.spawner == null) return false;
        Seq<Tile> spawns = Vars.spawner.getSpawns();
        if(spawns == null) return false;
        int size = block.size;
        int o = -(size - 1) / 2;
        for(int i = 0; i < spawns.size; i++){
            Tile s = spawns.get(i);
            if(s == null) continue;
            for(int dx = 0; dx < size; dx++){
                for(int dy = 0; dy < size; dy++){
                    if(x + o + dx == s.x && y + o + dy == s.y) return true;
                }
            }
        }
        return false;
    }

    private static boolean footprintHasDrop(Block block, int x, int y){
        int size = block.size;
        int o = -(size - 1) / 2;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                Tile t = Vars.world == null ? null : Vars.world.tile(x + o + dx, y + o + dy);
                if(t != null && t.drop() != null) return true;
            }
        }
        return false;
    }

    private static int oreCount(Block block, int x, int y, Item item){
        int size = block.size;
        int o = -(size - 1) / 2;
        int n = 0;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                Tile t = Vars.world.tile(x + o + dx, y + o + dy);
                if(t != null && t.drop() == item) n++;
            }
        }
        return n;
    }

    private static int oreCountAny(Block block, int x, int y){
        int size = block.size;
        int o = -(size - 1) / 2;
        int n = 0;
        for(int dx = 0; dx < size; dx++){
            for(int dy = 0; dy < size; dy++){
                Tile t = Vars.world.tile(x + o + dx, y + o + dy);
                if(t != null && t.drop() != null) n++;
            }
        }
        return n;
    }

    private static boolean touchesCore(int x, int y, CoreBlock.CoreBuild core){
        for(int d = 0; d < 4; d++){
            if(isCoreTile(x + DX[d], y + DY[d])) return true;
        }
        return false;
    }

    private static boolean isCoreTile(int x, int y){
        CoreBlock.CoreBuild core = core();
        if(core == null || core.block == null) return false;
        int size = core.block.size;
        int o = -(size - 1) / 2;
        int tx = x - core.tileX() - o;
        int ty = y - core.tileY() - o;
        return tx >= 0 && ty >= 0 && tx < size && ty < size;
    }

    private static boolean junctionUnlocked(){
        return placeable(Blocks.junction);
    }

    static boolean isBelt(Block block){
        return block == Blocks.conveyor || block == Blocks.titaniumConveyor || block == Blocks.armoredConveyor
            || block == Blocks.duct || block == Blocks.armoredDuct || block == Blocks.plastaniumConveyor;
    }

    static boolean isRouter(Block block){
        return block == Blocks.router || block == Blocks.distributor || block == Blocks.ductRouter;
    }

    static boolean isJunction(Block block){
        return block == Blocks.junction;
    }

    private static int beltItem(int x, int y){
        Building b = buildAt(x, y);
        if(b == null || !(isBelt(b.block) || isRouter(b.block))) return -1;
        return laneAt(x, y);
    }

    private static int laneAt(int x, int y){
        ensureMap();
        int i = idx(x, y);
        if(i < 0 || i >= laneItem.length) return -1;
        return laneItem[i];
    }

    private static void setLane(int x, int y, int itemId){
        ensureMap();
        int i = idx(x, y);
        if(i >= 0 && i < laneItem.length) laneItem[i] = itemId;
    }

    private static void setSource(int x, int y, int itemId){
        setLane(x, y, itemId);
    }

    private static int sourceAt(int x, int y){
        return laneAt(x, y);
    }

    private static Item itemById(int id){
        if(Vars.content == null || Vars.content.items() == null) return null;
        if(id < 0 || id >= Vars.content.items().size) return null;
        return Vars.content.items().get(id);
    }

    private static void ensureMap(){
        if(Vars.world == null) return;
        int w = Vars.world.width(), h = Vars.world.height();
        if(w == mapW && h == mapH && laneItem.length == w * h) return;
        mapW = w;
        mapH = h;
        laneItem = new int[Math.max(1, w * h)];
        Arrays.fill(laneItem, -1);
    }

    private static int idx(int x, int y){
        if(!inMap(x, y)) return -1;
        return y * mapW + x;
    }

    private static boolean inMap(int x, int y){
        return Vars.world != null && x >= 0 && y >= 0 && x < Vars.world.width() && y < Vars.world.height();
    }

    private static Building buildAt(int x, int y){
        if(!inMap(x, y)) return null;
        return Vars.world.build(x, y);
    }

    private static int rot(int dx, int dy){
        if(dx > 0) return 0;
        if(dy > 0) return 1;
        if(dx < 0) return 2;
        return 3;
    }

    /** Exposé pour brancher un convoyeur déjà posé (tests / audit). */
    public static int lane(int x, int y){
        return laneAt(x, y);
    }
}
