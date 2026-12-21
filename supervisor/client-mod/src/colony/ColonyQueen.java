package colony;

import mindustry.Vars;
import mindustry.content.Items;
import mindustry.entities.Units;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Teamc;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

/**
 * Reine côté mod : même logique fourmilière que le mlog (menace, postures
 * avec hystérésis, phéromones + évaporation, besoins). Tourne chaque tick
 * en partie locale seulement.
 */
public final class ColonyQueen{
    public static final int STANCE_ECONOMY = 0;
    public static final int STANCE_DEFENSE = 1;
    public static final int STANCE_RAID = 2;

    public static final int DIR_N = 0, DIR_E = 1, DIR_S = 2, DIR_W = 3;
    public static final float PHEROMONE_TTL = 10f * 60f; // 10 s
    public static final float DEFENSE_EXIT_TICKS = 2f * 60f; // 2 s de calme
    public static final float THREAT_RANGE = 40f * 8f; // 40 tuiles

    public int stance = STANCE_ECONOMY;
    public int threat;
    public int planet;
    public boolean needMiners;
    public boolean needCombat;
    public boolean needScouts;
    public boolean contested;
    public boolean paused;

    public final float[] pheromone = new float[4];
    public final float[] pheromoneAge = new float[4];

    public float coreX, coreY, coreHpFrac = 1f;
    public int stockA, stockB, stockSi; // Cu/Be, Pb/C, Si
    public int unitsControlled;
    public int combatUnits;
    public boolean hasEnemyCore;
    public float enemyCoreX, enemyCoreY;
    public int stanceChanges;
    public int enemySightings;
    public int itemsDelivered;
    public float itemsPerMin;
    public long ticks;

    private int calmTicks;
    private final int[] deliveredWindow = new int[12];
    private int windowSlot;
    private int windowAcc;
    private int slotTicks;

    public void reset(){
        stance = STANCE_ECONOMY;
        threat = 0;
        needMiners = needCombat = needScouts = contested = paused = false;
        for(int i = 0; i < 4; i++){
            pheromone[i] = 0;
            pheromoneAge[i] = 0;
        }
        unitsControlled = 0;
        combatUnits = 0;
        hasEnemyCore = false;
        enemyCoreX = enemyCoreY = 0f;
        stanceChanges = 0;
        enemySightings = 0;
        itemsDelivered = 0;
        itemsPerMin = 0;
        ticks = 0;
        calmTicks = 0;
        windowSlot = 0;
        windowAcc = 0;
        slotTicks = 0;
        for(int i = 0; i < deliveredWindow.length; i++) deliveredWindow[i] = 0;
        coreHpFrac = 1f;
    }

    public void recordDelivery(int amount){
        if(amount <= 0) return;
        itemsDelivered += amount;
        windowAcc += amount;
    }

    public void update(Team team, CoreBuild core){
        ticks++;
        planet = ColonyPlanet.detect();
        if(core != null){
            coreX = core.x;
            coreY = core.y;
            coreHpFrac = core.maxHealth <= 0 ? 1f : core.health / core.maxHealth;
            readStocks(core);
        }

        evictPheromones();
        scanThreat(team, core);
        scanStrategic(team, core);
        updateStance();
        updateNeeds();
        tickItemsPerMin();
    }

    private void readStocks(CoreBuild core){
        if(core.items == null){
            stockA = stockB = stockSi = 0;
            return;
        }
        if(planet == ColonyPlanet.EREKIR){
            stockA = core.items.get(Items.beryllium);
            stockB = core.items.get(Items.graphite);
            stockSi = core.items.get(Items.silicon);
        }else{
            stockA = core.items.get(Items.copper);
            stockB = core.items.get(Items.lead);
            stockSi = core.items.get(Items.silicon);
        }
    }

    private void evictPheromones(){
        for(int i = 0; i < 4; i++){
            if(pheromone[i] <= 0){
                pheromoneAge[i] = 0;
                continue;
            }
            pheromoneAge[i]++;
            if(pheromoneAge[i] >= PHEROMONE_TTL){
                pheromone[i] = 0;
                pheromoneAge[i] = 0;
            }else{
                // évaporation linéaire sur 10 s
                pheromone[i] = Math.max(0f, pheromone[i] * (1f - 1f / PHEROMONE_TTL));
            }
        }
    }

    public void depositPheromone(float x, float y, float strength){
        int dir = dirFrom(coreX, coreY, x, y);
        if(strength > pheromone[dir]){
            pheromone[dir] = strength;
            pheromoneAge[dir] = 0;
        }
    }

    public int strongestDir(){
        int best = 0;
        float v = pheromone[0];
        for(int i = 1; i < 4; i++){
            if(pheromone[i] > v){
                v = pheromone[i];
                best = i;
            }
        }
        return v > 0.05f ? best : -1;
    }

    public static int dirFrom(float ox, float oy, float x, float y){
        float dx = x - ox;
        float dy = y - oy;
        if(Math.abs(dx) > Math.abs(dy)){
            return dx >= 0 ? DIR_E : DIR_W;
        }
        return dy >= 0 ? DIR_N : DIR_S;
    }

    public float dirX(int dir, float radius){
        if(dir == DIR_E) return coreX + radius;
        if(dir == DIR_W) return coreX - radius;
        return coreX;
    }

    public float dirY(int dir, float radius){
        if(dir == DIR_N) return coreY + radius;
        if(dir == DIR_S) return coreY - radius;
        return coreY;
    }

    private void scanThreat(Team team, CoreBuild core){
        if(team == null){
            threat = 0;
            return;
        }
        final float cx = core != null ? core.x : coreX;
        final float cy = core != null ? core.y : coreY;
        final int[] counts = {0, 0, 0}; // close, mid, any
        Units.nearbyEnemies(team, cx, cy, THREAT_RANGE, u -> {
            if(u == null || u.dead) return;
            enemySightings++;
            float d = u.dst(cx, cy);
            counts[2]++;
            if(d < 16f * 8f) counts[1]++;
            if(d < 8f * 8f) counts[0]++;
            depositPheromone(u.x, u.y, 1f + Math.max(0f, 1f - d / THREAT_RANGE));
        });
        // cœurs / bâtiments ennemis proches
        if(Vars.indexer != null){
            Building flag = Vars.indexer.findEnemyTile(team, cx, cy, THREAT_RANGE, b -> b instanceof CoreBuild);
            if(flag != null){
                counts[2]++;
                depositPheromone(flag.x, flag.y, 1.4f);
            }
        }

        int next = 0;
        if(counts[2] >= 1) next = 1;
        if(counts[1] >= 1 || counts[2] >= 2) next = 2;
        if(counts[0] >= 2 || counts[2] >= 5 || coreHpFrac < 0.5f) next = 3;
        threat = next;
        contested = counts[2] > 0;
    }

    private void updateStance(){
        int prev = stance;
        if(threat >= 2){
            calmTicks = 0;
            stance = STANCE_DEFENSE;
        }else if(stance == STANCE_DEFENSE){
            if(threat == 0){
                calmTicks++;
                if(calmTicks >= DEFENSE_EXIT_TICKS){
                    stance = STANCE_ECONOMY;
                    calmTicks = 0;
                }
            }else{
                calmTicks = 0;
            }
        }else if(stance == STANCE_ECONOMY){
            // Raid autonome dès qu'une escouade de combat est prête et que la base est calme
            int dir = strongestDir();
            boolean enemyCoreRaid = hasEnemyCore && combatUnits >= 5 && threat == 0 && coreHpFrac > 0.7f;
            boolean pheromoneRaid = dir >= 0 && threat == 0 && coreHpFrac > 0.8f && pheromone[dir] > 0.4f && ticks > 10 * 60;
            if(enemyCoreRaid || pheromoneRaid){
                stance = STANCE_RAID;
            }
        }else if(stance == STANCE_RAID){
            if(threat >= 2 || coreHpFrac < 0.6f){
                stance = STANCE_DEFENSE;
                calmTicks = 0;
            }else if(!hasEnemyCore && strongestDir() < 0){
                stance = STANCE_ECONOMY;
            }else if(hasEnemyCore && combatUnits == 0){
                stance = STANCE_ECONOMY;
            }
        }
        if(stance != prev) stanceChanges++;
    }

    private void scanStrategic(Team team, CoreBuild core){
        hasEnemyCore = false;
        enemyCoreX = enemyCoreY = 0f;
        combatUnits = 0;
        if(team == null) return;
        float cx = core != null ? core.x : coreX;
        float cy = core != null ? core.y : coreY;
        float bestD = Float.MAX_VALUE;
        for(Team t : Team.all){
            if(t == team || t.cores() == null) continue;
            for(int i = 0; i < t.cores().size; i++){
                CoreBuild ec = t.cores().get(i);
                if(ec == null || !ec.isValid()) continue;
                float d = (ec.x - cx) * (ec.x - cx) + (ec.y - cy) * (ec.y - cy);
                if(d < bestD){
                    bestD = d;
                    hasEnemyCore = true;
                    enemyCoreX = ec.x;
                    enemyCoreY = ec.y;
                }
            }
        }
        if(Groups.unit != null){
            for(Unit u : Groups.unit){
                if(u == null || u.dead || u.team != team || u.type == null) continue;
                if(ColonyControl.isCoreUnit(u.type)) continue;
                if(u.type.weapons != null && !u.type.weapons.isEmpty() && u.type != mindustry.content.UnitTypes.mono){
                    combatUnits++;
                }
            }
        }
    }

    private void updateNeeds(){
        if(planet == ColonyPlanet.EREKIR){
            needMiners = false; // minage Erekir : unités-cœur / foreuses, on ne les pilote pas
        }else{
            needMiners = stockA < 400 || stockB < 400;
        }
        needCombat = threat >= 1 || stance != STANCE_ECONOMY;
        needScouts = stance != STANCE_DEFENSE;
    }

    private void tickItemsPerMin(){
        slotTicks++;
        if(slotTicks >= 60 * 5){ // case = 5 s, fenêtre 60 s
            deliveredWindow[windowSlot] = windowAcc;
            windowAcc = 0;
            windowSlot = (windowSlot + 1) % deliveredWindow.length;
            slotTicks = 0;
            int sum = 0;
            for(int i = 0; i < deliveredWindow.length; i++) sum += deliveredWindow[i];
            itemsPerMin = sum; // 12 * 5 s = 60 s
        }
    }

    public String stanceName(){
        if(stance == STANCE_DEFENSE) return "défense";
        if(stance == STANCE_RAID) return "raid";
        return "expansion";
    }

    public String threatName(){
        if(threat >= 3) return "critique";
        if(threat == 2) return "assaut";
        if(threat == 1) return "alerte";
        return "calme";
    }

    public Item preferredOre(){
        if(planet == ColonyPlanet.EREKIR){
            return stockA <= stockB ? Items.beryllium : Items.graphite;
        }
        return stockA <= stockB ? Items.copper : Items.lead;
    }

    public String toJson(){
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"stance\":").append(stance);
        sb.append(",\"stanceName\":").append(StateSnapshot.quote(stanceName()));
        sb.append(",\"threat\":").append(threat);
        sb.append(",\"threatName\":").append(StateSnapshot.quote(threatName()));
        sb.append(",\"needMiners\":").append(needMiners);
        sb.append(",\"needCombat\":").append(needCombat);
        sb.append(",\"needScouts\":").append(needScouts);
        sb.append(",\"contested\":").append(contested);
        sb.append(",\"paused\":").append(paused);
        sb.append(",\"planet\":").append(planet);
        sb.append(",\"coreHpFrac\":").append(String.format(java.util.Locale.US, "%.3f", coreHpFrac));
        sb.append(",\"stockA\":").append(stockA);
        sb.append(",\"stockB\":").append(stockB);
        sb.append(",\"stockSi\":").append(stockSi);
        sb.append(",\"unitsControlled\":").append(unitsControlled);
        sb.append(",\"stanceChanges\":").append(stanceChanges);
        sb.append(",\"itemsDelivered\":").append(itemsDelivered);
        sb.append(",\"itemsPerMin\":").append(String.format(java.util.Locale.US, "%.1f", itemsPerMin));
        sb.append(",\"ticks\":").append(ticks);
        sb.append(",\"pheromones\":[");
        for(int i = 0; i < 4; i++){
            if(i > 0) sb.append(',');
            sb.append(String.format(java.util.Locale.US, "%.3f", pheromone[i]));
        }
        sb.append("]}");
        return sb.toString();
    }
}
