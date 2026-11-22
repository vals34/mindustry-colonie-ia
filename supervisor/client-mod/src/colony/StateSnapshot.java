package colony;

import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.Locale;

/**
 * Instantané JSON de ce que le *client* voit réellement :
 * unités non synchronisées (brouillard, non en train de tirer) absentes de Groups.unit,
 * Memory Cells = copie locale (payload d'arrivée + writes des processeurs locaux).
 */
public final class StateSnapshot{
    private StateSnapshot(){}

    public static String capture(){
        StringBuilder sb = new StringBuilder(4096);
        sb.append('{');
        field(sb, "ok", true, true);
        field(sb, "headless", Vars.headless, false);
        field(sb, "client", Vars.net != null && Vars.net.client(), false);
        field(sb, "server", Vars.net != null && Vars.net.server(), false);

        if(Vars.state == null || !Vars.state.isGame()){
            field(sb, "inGame", false, false);
            sb.append('}');
            return sb.toString();
        }

        field(sb, "inGame", true, false);
        field(sb, "tick", Vars.state.tick, false);
        field(sb, "wave", Vars.state.wave, false);
        field(sb, "campaign", Vars.state.isCampaign(), false);
        field(sb, "planet", ColonyPlanet.name(), false);
        field(sb, "processorsBuildable", ColonyPlanet.processorsBuildable(), false);
        field(sb, "local", ColonyLocal.isLocal(), false);
        field(sb, "driver", ColonyControl.driver(), false);
        field(sb, "javaActive", ColonyControl.isActive(), false);
        if(Vars.state.map != null && Vars.state.map.name() != null){
            field(sb, "map", Vars.state.map.name(), false);
        }
        if(Vars.state.rules != null){
            field(sb, "fog", Vars.state.rules.fog, false);
            field(sb, "pvp", Vars.state.rules.pvp, false);
            field(sb, "waves", Vars.state.rules.waves, false);
            field(sb, "attackMode", Vars.state.rules.attackMode, false);
            field(sb, "onlyDepositCore", Vars.state.rules.onlyDepositCore, false);
            field(sb, "logicUnitControl", Vars.state.rules.logicUnitControl, false);
            field(sb, "logicUnitBuild", Vars.state.rules.logicUnitBuild, false);
        }

        Team team = team();
        if(team != null){
            field(sb, "team", team.name, false);
            field(sb, "teamId", team.id, false);
        }

        Player player = Vars.player;
        if(player != null){
            sb.append(",\"player\":{");
            field(sb, "name", player.name(), true);
            field(sb, "team", player.team() != null ? player.team().name : "", false);
            if(player.unit() != null && !player.unit().dead()){
                field(sb, "x", player.unit().x / 8f, false);
                field(sb, "y", player.unit().y / 8f, false);
            }
            sb.append('}');
        }

        appendCore(sb, team);
        appendUnits(sb, team);
        appendMemory(sb, team);
        sb.append('}');
        return sb.toString();
    }

    private static Team team(){
        if(Vars.player != null && Vars.player.team() != null) return Vars.player.team();
        if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.defaultTeam != null){
            return Vars.state.rules.defaultTeam;
        }
        return Team.sharded;
    }

    private static void appendCore(StringBuilder sb, Team team){
        CoreBlock.CoreBuild core = team == null ? null : team.core();
        sb.append(",\"core\":");
        if(core == null){
            sb.append("null");
            return;
        }
        sb.append('{');
        field(sb, "x", core.tile.x, true);
        field(sb, "y", core.tile.y, false);
        field(sb, "health", core.health, false);
        field(sb, "maxHealth", core.maxHealth, false);
        field(sb, "healthFrac", core.maxHealth <= 0 ? 0 : (core.health / core.maxHealth), false);
        field(sb, "block", core.block != null ? core.block.name : "", false);
        int copper = getItem(core, Items.copper);
        int lead = getItem(core, Items.lead);
        int silicon = getItem(core, Items.silicon);
        field(sb, "copper", copper, false);
        field(sb, "lead", lead, false);
        field(sb, "silicon", silicon, false);
        sb.append('}');
        sb.append(",\"stocks\":{");
        field(sb, "copper", copper, true);
        field(sb, "lead", lead, false);
        field(sb, "silicon", silicon, false);
        if(core.items != null) field(sb, "total", core.items.total(), false);
        sb.append('}');
    }

    private static int getItem(CoreBlock.CoreBuild core, Item item){
        if(core == null || core.items == null || item == null) return 0;
        return core.items.get(item);
    }

    private static void appendUnits(StringBuilder sb, Team team){
        int allies = 0, enemies = 0, ownPlayers = 0;
        StringBuilder types = new StringBuilder();
        boolean firstType = true;
        // counts by type for allied units
        arc.struct.ObjectIntMap<UnitType> counts = new arc.struct.ObjectIntMap<>();
        StringBuilder enemyList = new StringBuilder();
        boolean firstEnemy = true;

        for(Unit u : Groups.unit){
            if(u == null || u.dead()) continue;
            boolean ally = team != null && u.team == team;
            if(ally){
                allies++;
                if(u.isPlayer()) ownPlayers++;
                counts.increment(u.type);
            }else{
                enemies++;
                if(enemyList.length() < 4000){
                    if(!firstEnemy) enemyList.append(',');
                    firstEnemy = false;
                    enemyList.append('{');
                    StringBuilder one = new StringBuilder();
                    field(one, "type", u.type != null ? u.type.name : "?", true);
                    field(one, "team", u.team != null ? u.team.name : "?", false);
                    field(one, "teamId", u.team != null ? u.team.id : -1, false);
                    field(one, "x", u.x / 8f, false);
                    field(one, "y", u.y / 8f, false);
                    field(one, "health", u.health, false);
                    field(one, "maxHealth", u.maxHealth, false);
                    enemyList.append(one);
                    enemyList.append('}');
                }
            }
        }
        types.setLength(0);
        firstType = true;
        for(arc.struct.ObjectIntMap.Entry<UnitType> e : counts.entries()){
            if(!firstType) types.append(',');
            firstType = false;
            types.append('{');
            StringBuilder one = new StringBuilder();
            field(one, "type", e.key != null ? e.key.name : "?", true);
            field(one, "count", e.value, false);
            types.append(one);
            types.append('}');
        }

        sb.append(",\"units\":{");
        field(sb, "allies", allies, true);
        field(sb, "enemiesVisible", enemies, false);
        field(sb, "playersAllied", ownPlayers, false);
        sb.append(",\"byType\":[");
        sb.append(types);
        sb.append("],\"enemies\":[");
        sb.append(enemyList);
        sb.append("]}");
        sb.append(",\"threats\":{");
        field(sb, "enemiesVisible", enemies, true);
        sb.append('}');
    }

    /** Groups.build peut omettre certains blocs non sync côté client ; on parcourt aussi la carte. */
    static java.util.List<Building> allBuildings(){
        java.util.LinkedHashSet<Building> out = new java.util.LinkedHashSet<>();
        for(Building b : Groups.build){
            if(b != null) out.add(b);
        }
        if(Vars.world != null){
            int w = Vars.world.width();
            int h = Vars.world.height();
            for(int x = 0; x < w; x++){
                for(int y = 0; y < h; y++){
                    mindustry.world.Tile tile = Vars.world.tile(x, y);
                    if(tile != null && tile.build != null) out.add(tile.build);
                }
            }
        }
        return new java.util.ArrayList<>(out);
    }

    private static void appendMemory(StringBuilder sb, Team team){
        sb.append(",\"memoryCells\":[");
        boolean first = true;
        double[] cell1 = null;
        double[] cell2 = null;
        for(Building b : allBuildings()){
            if(!(b instanceof MemoryBlock.MemoryBuild)) continue;
            if(team != null && b.team != team) continue;
            MemoryBlock.MemoryBuild mem = (MemoryBlock.MemoryBuild)b;
            if(!first) sb.append(',');
            first = false;
            sb.append('{');
            field(sb, "x", b.tile.x, true);
            field(sb, "y", b.tile.y, false);
            field(sb, "block", b.block != null ? b.block.name : "memory-cell", false);
            sb.append(",\"values\":[");
            double[] values = ColonyMemory.snapshot(mem);
            if(values != null){
                int n = Math.min(values.length, 64);
                for(int i = 0; i < n; i++){
                    if(i > 0) sb.append(',');
                    sb.append(num(values[i]));
                }
                if(cell1 == null) cell1 = values;
                else if(cell2 == null) cell2 = values;
            }
            sb.append("]}");
        }
        sb.append(']');

        // Convención : première cellule liée vue = souvent cell1, mais on expose aussi
        // une lecture typée si la version (adresse 0) vaut 2 (colonie) ou 3 (config).
        sb.append(",\"colony\":");
        appendColony(sb, cell1, cell2);
        sb.append(",\"config\":");
        appendConfig(sb, cell1, cell2);

        sb.append(",\"processors\":[");
        first = true;
        for(Building b : allBuildings()){
            if(!(b instanceof LogicBlock.LogicBuild)) continue;
            if(team != null && b.team != team) continue;
            LogicBlock.LogicBuild logic = (LogicBlock.LogicBuild)b;
            if(!first) sb.append(',');
            first = false;
            sb.append('{');
            field(sb, "x", b.tile.x, true);
            field(sb, "y", b.tile.y, false);
            field(sb, "block", b.block != null ? b.block.name : "logic-processor", false);
            boolean writer = logic.code != null && logic.code.contains("# colony-config-writer");
            field(sb, "writer", writer, false);
            int codeLen = logic.code == null ? 0 : logic.code.length();
            field(sb, "codeLength", codeLen, false);
            sb.append('}');
        }
        sb.append(']');
    }

    private static void appendColony(StringBuilder sb, double[] a, double[] b){
        double[] src = pick(a, b, 2);
        if(src == null){
            sb.append("null");
            return;
        }
        sb.append('{');
        field(sb, "version", get(src, 0), true);
        field(sb, "threat", get(src, 1), false);
        field(sb, "defX", get(src, 2), false);
        field(sb, "defY", get(src, 3), false);
        field(sb, "needMiners", get(src, 4), false);
        field(sb, "needBuilders", get(src, 5), false);
        field(sb, "needDefenders", get(src, 6), false);
        field(sb, "needAttackers", get(src, 7), false);
        field(sb, "needScouts", get(src, 8), false);
        field(sb, "needHealers", get(src, 9), false);
        field(sb, "oreX", get(src, 12), false);
        field(sb, "oreY", get(src, 13), false);
        field(sb, "coreX", get(src, 15), false);
        field(sb, "coreY", get(src, 16), false);
        field(sb, "copper", get(src, 19), false);
        field(sb, "lead", get(src, 20), false);
        field(sb, "silicon", get(src, 21), false);
        field(sb, "contacts", get(src, 22), false);
        field(sb, "stance", get(src, 23), false);
        field(sb, "contested", get(src, 24), false);
        field(sb, "nearestDist", get(src, 25), false);
        field(sb, "bestRatio", get(src, 26), false);
        sb.append('}');
    }

    private static void appendConfig(StringBuilder sb, double[] a, double[] b){
        double[] src = pick(a, b, 3);
        if(src == null){
            sb.append("null");
            return;
        }
        sb.append('{');
        field(sb, "version", get(src, 0), true);
        field(sb, "heartbeat", get(src, 1), false);
        field(sb, "checksum", get(src, 2), false);
        field(sb, "enabled", get(src, 3), false);
        field(sb, "thr_cu", get(src, 4), false);
        field(sb, "thr_pb", get(src, 5), false);
        field(sb, "raid_cu", get(src, 6), false);
        field(sb, "raid_si", get(src, 7), false);
        field(sb, "raid_ratio", get(src, 8), false);
        field(sb, "thr_far", get(src, 9), false);
        field(sb, "thr_near", get(src, 10), false);
        field(sb, "hyst", get(src, 11), false);
        field(sb, "ret_pct", get(src, 12), false);
        field(sb, "stance_force", get(src, 14), false);
        field(sb, "generation", get(src, 15), false);
        sb.append('}');
    }

    private static double[] pick(double[] a, double[] b, int version){
        if(a != null && (int)a[0] == version) return a;
        if(b != null && (int)b[0] == version) return b;
        return null;
    }

    private static double get(double[] mem, int i){
        if(mem == null || i < 0 || i >= mem.length) return 0;
        return mem[i];
    }

    static void field(StringBuilder sb, String name, boolean value, boolean first){
        if(!first) sb.append(',');
        sb.append('"').append(name).append("\":").append(value ? "true" : "false");
    }

    static void field(StringBuilder sb, String name, int value, boolean first){
        if(!first) sb.append(',');
        sb.append('"').append(name).append("\":").append(value);
    }

    static void field(StringBuilder sb, String name, double value, boolean first){
        if(!first) sb.append(',');
        sb.append('"').append(name).append("\":").append(num(value));
    }

    static void field(StringBuilder sb, String name, String value, boolean first){
        if(!first) sb.append(',');
        sb.append('"').append(name).append("\":").append(quote(value == null ? "" : value));
    }

    static String num(double v){
        if(Double.isNaN(v) || Double.isInfinite(v)) return "0";
        if(v == (long)v) return Long.toString((long)v);
        return String.format(Locale.US, "%.4f", v);
    }

    static String quote(String s){
        StringBuilder o = new StringBuilder("\"");
        for(int i = 0; i < s.length(); i++){
            char c = s.charAt(i);
            if(c == '\\' || c == '"') o.append('\\').append(c);
            else if(c == '\n') o.append("\\n");
            else if(c == '\r') o.append("\\r");
            else if(c == '\t') o.append("\\t");
            else if(c < 32) o.append(String.format(Locale.US, "\\u%04x", (int)c));
            else o.append(c);
        }
        o.append('"');
        return o.toString();
    }
}
