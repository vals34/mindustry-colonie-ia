package colony;

import arc.Core;
import arc.Events;
import arc.struct.ObjectMap;
import arc.util.Log;
import mindustry.Vars;
import mindustry.content.UnitTypes;
import mindustry.entities.units.UnitController;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

/**
 * Pilote direct des unités en partie locale (solo / hôte).
 * Attache un contrôleur par rôle, jamais aux unités-cœur ni aux unités
 * tenues par le joueur, jamais en client distant.
 */
public final class ColonyControl{
    public static final ColonyQueen queen = new ColonyQueen();

    private static boolean wantActive;
    private static boolean hooked;
    private static int claimTimer;
    private static int unitsMoved;
    private static final ObjectMap<Unit, float[]> spawnPos = new ObjectMap<>();

    private ColonyControl(){
    }

    public static void init(){
        if(hooked) return;
        hooked = true;
        Events.run(EventType.Trigger.update, ColonyControl::tick);
        Events.on(EventType.WorldLoadEvent.class, e -> {
            spawnPos.clear();
            unitsMoved = 0;
            queen.reset();
            if(wantActive){
                Core.app.post(() -> {
                    if(ColonyLocal.isLocal() && Vars.state != null && Vars.state.isGame()){
                        activate();
                    }else{
                        wantActive = false;
                    }
                });
            }
        });
        Events.on(EventType.ClientLoadEvent.class, e -> {
            // no-op, hooks already registered
        });
    }

    /** En solo, l'IA Java est plus efficace que les processeurs (voir comparaison). */
    public static boolean preferJavaOnSerpulo(){
        return ColonyLocal.isLocal();
    }

    public static boolean autoPrefersJava(){
        if(!ColonyLocal.isLocal()) return false;
        if(ColonyPlanet.isErekir()) return true;
        return preferJavaOnSerpulo();
    }

    public static boolean isActive(){
        return wantActive && ColonyLocal.isLocal() && !queen.paused;
    }

    public static String driver(){
        if(!ColonyLocal.isLocal()) return "mlog";
        if(wantActive) return "java";
        return "none";
    }

    public static void activate(){
        if(!ColonyLocal.isLocal()){
            Log.info("[colony-bridge] IA Java refusée : client distant (processeur uniquement).");
            return;
        }
        init();
        wantActive = true;
        queen.paused = false;
        if(queen.ticks == 0) queen.reset();
        claimAll();
        Log.info("[colony-bridge] IA Java locale activée (@, @ unités).", ColonyPlanet.name(), queen.unitsControlled);
    }

    public static void deactivate(){
        wantActive = false;
        queen.paused = true;
        releaseAll();
        Log.info("[colony-bridge] IA Java désactivée, unités relâchées.");
    }

    public static void setEnabled(boolean enabled){
        if(!enabled){
            if(wantActive){
                queen.paused = true;
                releaseAll();
            }
            return;
        }
        activate();
    }

    public static boolean isColonyController(UnitController c){
        return c instanceof ColonyMinerAI || c instanceof ColonyScoutAI || c instanceof ColonyAssaultAI;
    }

    private static void tick(){
        if(!wantActive) return;
        if(Vars.state == null || !Vars.state.isGame()) return;
        if(!ColonyLocal.isLocal()){
            // Un hôte qui devient client, ou une connexion : on lâche tout.
            deactivate();
            wantActive = false;
            return;
        }
        Team team = Vars.player != null ? Vars.player.team() : null;
        if(team == null) return;
        CoreBuild core = team.core();
        if(core == null && team.cores().size > 0) core = team.cores().first();
        queen.update(team, core);

        // Chaque tick : en v8 le CommandAI par défaut peut réclamer l'unité.
        claimAll();
        countMoved();
    }

    private static void claimAll(){
        if(!ColonyLocal.isLocal()) return;
        Team team = Vars.player != null ? Vars.player.team() : null;
        if(team == null || Groups.unit == null){
            queen.unitsControlled = 0;
            return;
        }
        int n = 0;
        for(Unit u : Groups.unit){
            if(u == null || u.dead || u.team != team) continue;
            if(!eligible(u)) continue;
            if(!isColonyController(u.controller())){
                UnitController ai = controllerFor(u);
                if(ai == null) continue;
                u.controller(ai);
                ai.unit(u);
                if(!spawnPos.containsKey(u)){
                    spawnPos.put(u, new float[]{u.x, u.y});
                }
            }
            n++;
        }
        queen.unitsControlled = n;
    }

    private static void releaseAll(){
        if(Groups.unit == null) return;
        for(Unit u : Groups.unit){
            if(u == null) continue;
            if(isColonyController(u.controller())){
                u.resetController();
            }
        }
    }

    private static void countMoved(){
        if(Groups.unit == null) return;
        for(Unit u : Groups.unit){
            if(u == null || u.dead) continue;
            float[] p = spawnPos.get(u);
            if(p == null) continue;
            if(u.dst(p[0], p[1]) > 8f * 2f){
                unitsMoved++;
                spawnPos.remove(u);
            }
        }
    }

    public static int unitsMoved(){
        return unitsMoved;
    }

    public static boolean eligible(Unit u){
        if(u == null || u.type == null) return false;
        if(u.isPlayer()) return false;
        if(isCoreUnit(u.type)) return false;
        if(u.type.hidden) return false;
        // missiles / projectiles
        String n = u.type.name;
        if("missile".equals(n) || "assembly-drone".equals(n) || "block".equals(n) || "dummy".equals(n)) return false;
        if(u.type.mineTier <= 0 && (u.type.weapons == null || u.type.weapons.size == 0) && !u.type.flying){
            // typeless support leftover — skip
        }
        return true;
    }

    public static boolean isCoreUnit(UnitType t){
        if(t == null) return false;
        return t == UnitTypes.alpha || t == UnitTypes.beta || t == UnitTypes.gamma
            || t == UnitTypes.evoke || t == UnitTypes.incite || t == UnitTypes.emanate;
    }

    public static UnitController controllerFor(Unit u){
        UnitType t = u.type;
        if(t == null) return null;
        // Mineurs dédiés (Mono, etc.) : mineTier et pas un tank de combat principal.
        if(t.mineTier > 0 && (t == UnitTypes.mono || isPrimarilyMiner(t))){
            return new ColonyMinerAI(queen);
        }
        // En mode autonome v3, toutes les unités aériennes de combat (Flare/Horizon) utilisent l'IA d'escouade coordonnée !
        if(ColonyAutopilot.isAutonomous()){
            if(t == UnitTypes.poly) return null; // Poly garde son BuilderAI natif !
            return new ColonyAssaultAI(queen);
        }
        // Elude et assimilés sont des hover (flying=false, hovering=true).
        if(t.flying || t.hovering){
            return new ColonyScoutAI(queen);
        }
        return new ColonyAssaultAI(queen);
    }

    private static boolean isPrimarilyMiner(UnitType t){
        // Mono et équivalents : capacité de minage, peu ou pas d'armes lourdes.
        return t.mineTier > 0 && (t.weapons == null || t.weapons.size == 0 || t == UnitTypes.mono);
    }

    /**
     * Détection pour les tests : spawne un essaim près du cœur
     * (COLONY_TEST_SPAWN=1). Unités-cœur jamais spawnées ici.
     */
    public static int spawnTestUnits(){
        if(!ColonyLocal.isLocal()) return 0;
        if(Vars.player == null || Vars.player.team() == null) return 0;
        Team team = Vars.player.team();
        CoreBuild core = team.core();
        if(core == null) return 0;
        float[] open = openPoint(core.x, core.y, 8f * 10f);
        float x = open[0];
        float y = open[1];
        int n = 0;
        boolean erekir = ColonyPlanet.isErekir();
        try{
            if(erekir){
                n += spawnRing(UnitTypes.elude, team, x, y, 8, 8f * 4f);
                n += spawnRing(UnitTypes.stell, team, x + 32f, y, 4, 8f * 3f);
                n += spawnRing(UnitTypes.merui, team, x, y + 32f, 2, 8f * 3f);
            }else{
                n += spawnRing(UnitTypes.mono, team, x, y, 6, 8f * 3f);
                n += spawnRing(UnitTypes.flare, team, x + 24f, y, 6, 8f * 3f);
                n += spawnRing(UnitTypes.dagger, team, x, y + 24f, 4, 8f * 2.5f);
            }
        }catch(Throwable t){
            Log.err("[colony-bridge] spawn test", t);
        }
        Log.info("[colony-bridge] spawn de test : @ unités.", n);
        return n;
    }

    /** Point praticable près du cœur, pour ne pas spawner dans le Bastion. */
    private static float[] openPoint(float cx, float cy, float minDist){
        if(Vars.world == null) return new float[]{cx + minDist, cy};
        int[][] dirs = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{-1,1},{1,-1},{-1,-1}};
        for(int r = 6; r <= 24; r++){
            for(int d = 0; d < dirs.length; d++){
                int tx = (int)(cx / 8f) + dirs[d][0] * r;
                int ty = (int)(cy / 8f) + dirs[d][1] * r;
                mindustry.world.Tile tile = Vars.world.tile(tx, ty);
                if(tile == null) continue;
                if(tile.solid()) continue;
                if(tile.floor() != null && (tile.floor().isDeep() || tile.floor().damageTaken > 0.5f)) continue;
                float x = tx * 8f, y = ty * 8f;
                if(MathfDst(cx, cy, x, y) >= minDist * 0.6f){
                    return new float[]{x, y};
                }
            }
        }
        return new float[]{cx + minDist, cy};
    }

    private static float MathfDst(float x1, float y1, float x2, float y2){
        float dx = x2 - x1, dy = y2 - y1;
        return (float)Math.sqrt(dx * dx + dy * dy);
    }

    private static int spawnRing(UnitType type, Team team, float x, float y, int count, float radius){
        if(type == null) return 0;
        int n = 0;
        for(int i = 0; i < count; i++){
            double a = (Math.PI * 2 * i) / count;
            float ux = x + (float)Math.cos(a) * radius;
            float uy = y + (float)Math.sin(a) * radius;
            try{
                Unit u = type.spawn(team, ux, uy);
                if(u != null){
                    spawnPos.put(u, new float[]{u.x, u.y});
                    n++;
                }
            }catch(Throwable t){
                Log.err("[colony-bridge] spawn @", type.name, t);
            }
        }
        return n;
    }

    public static String statusJson(){
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"local\":").append(ColonyLocal.isLocal());
        sb.append(",\"remoteClient\":").append(ColonyLocal.isRemoteClient());
        sb.append(",\"active\":").append(isActive());
        sb.append(",\"wantActive\":").append(wantActive);
        sb.append(",\"driver\":").append(StateSnapshot.quote(driver()));
        sb.append(",\"unitsMoved\":").append(unitsMoved);
        sb.append(",\"queen\":").append(queen.toJson());
        sb.append(",\"samples\":[");
        int k = 0;
        if(Groups.unit != null){
            for(Unit u : Groups.unit){
                if(u == null || u.dead || !isColonyController(u.controller())) continue;
                if(k > 0) sb.append(',');
                float[] p = spawnPos.get(u);
                float dst = p == null ? -1f : u.dst(p[0], p[1]);
                sb.append("{");
                sb.append("\"type\":").append(StateSnapshot.quote(u.type == null ? "?" : u.type.name));
                sb.append(",\"ctrl\":").append(StateSnapshot.quote(u.controller().getClass().getSimpleName()));
                sb.append(",\"x\":").append(String.format(java.util.Locale.US, "%.1f", u.x));
                sb.append(",\"y\":").append(String.format(java.util.Locale.US, "%.1f", u.y));
                sb.append(",\"speed\":").append(String.format(java.util.Locale.US, "%.2f", u.speed()));
                sb.append(",\"vel\":").append(String.format(java.util.Locale.US, "%.2f", u.vel == null ? 0f : u.vel.len()));
                sb.append(",\"dstSpawn\":").append(String.format(java.util.Locale.US, "%.1f", dst));
                sb.append(",\"flying\":").append(u.isFlying());
                sb.append("}");
                k++;
                if(k >= 4) break;
            }
        }
        sb.append("]");
        if(Vars.state != null && Vars.state.rules != null){
            sb.append(",\"logicUnitControl\":").append(Vars.state.rules.logicUnitControl);
            sb.append(",\"logicUnitBuild\":").append(Vars.state.rules.logicUnitBuild);
        }
        sb.append("}");
        return sb.toString();
    }

    /**
     * Comparaison factuelle mlog vs IA Java (solo).
     * mlog : Micro Processor 8 ipt, ubind sérialisé, ~1 s de latence dès
     * qu'il y a plusieurs unités, plafond 1000 instructions, pas d'hystérésis
     * côté ouvriers. Java : un tick par unité en parallèle, hystérésis 2 s,
     * évaporation 10 s, aucun plafond d'instructions. En solo / hôte, Java
     * est strictement plus efficace. Sur un serveur distant, seul le mlog
     * est utilisable (le client n'a pas l'autorité sur les contrôleurs).
     */
    public static String comparison(){
        return "En solo/hôte, l'IA Java est plus efficace que les processeurs : "
            + "pilotage chaque tick (vs 8 ipt et ubind sérialisé), hystérésis et "
            + "évaporation natives, pas de plafond à 1000 instructions. "
            + "Sur un serveur distant, seul le schéma mlog reste possible.";
    }
}
