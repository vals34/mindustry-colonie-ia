package colony;

import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;

/**
 * Canal d'écriture : Call.tileConfig (via Building.configure) sur un processeur
 * déjà lié à cell2, dont le code commence par le marqueur colony-config-writer.
 * On conserve les liens existants (relativeConnections).
 */
public final class ConfigWriter{
    public static final String MARKER = "# colony-config-writer";
    public static final int MAX_INSTRUCTIONS = 1000;

    private ConfigWriter(){}

    public static String apply(OrderRequest req){
        if(Vars.state == null || !Vars.state.isGame()){
            return "{\"ok\":false,\"error\":\"not-in-game\"}";
        }
        if(Vars.player == null){
            return "{\"ok\":false,\"error\":\"no-player\"}";
        }

        int instr = countInstructions(req.code);
        if(instr == 0 || instr > MAX_INSTRUCTIONS){
            return "{\"ok\":false,\"error\":\"mlog-instruction-limit\",\"instructions\":" + instr + "}";
        }
        if(!req.code.contains(MARKER)){
            return "{\"ok\":false,\"error\":\"missing-writer-marker\"}";
        }

        LogicBlock.LogicBuild target = findWriter(req.tileX, req.tileY);
        if(target == null){
            return "{\"ok\":false,\"error\":\"writer-processor-not-found\"}";
        }
        if(!((LogicBlock)target.block).accessible()){
            return "{\"ok\":false,\"error\":\"processor-not-accessible\"}";
        }

        try{
            byte[] packed = LogicBlock.compress(req.code, target.relativeConnections());
            target.configure(packed);
            StringBuilder sb = new StringBuilder();
            sb.append("{\"ok\":true");
            StateSnapshot.field(sb, "tileX", target.tile.x, false);
            StateSnapshot.field(sb, "tileY", target.tile.y, false);
            StateSnapshot.field(sb, "instructions", instr, false);
            StateSnapshot.field(sb, "bytes", packed.length, false);
            sb.append('}');
            return sb.toString();
        }catch(Throwable e){
            return "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}";
        }
    }

    static LogicBlock.LogicBuild findWriter(Integer tileX, Integer tileY){
        if(tileX != null && tileY != null && Vars.world != null){
            Tile tile = Vars.world.tile(tileX, tileY);
            if(tile != null && tile.build instanceof LogicBlock.LogicBuild){
                return (LogicBlock.LogicBuild)tile.build;
            }
            return null;
        }
        LogicBlock.LogicBuild marked = null;
        for(Building b : Groups.build){
            if(!(b instanceof LogicBlock.LogicBuild)) continue;
            if(Vars.player != null && b.team != Vars.player.team()) continue;
            LogicBlock.LogicBuild logic = (LogicBlock.LogicBuild)b;
            if(logic.code != null && logic.code.contains(MARKER)){
                return logic;
            }
            if(marked == null) marked = logic;
        }
        // Pas de processeur marqué : on ne choisit pas un processeur au hasard
        // (ce serait réécrire la reine). Il faut d'abord poser l'écrivain.
        return null;
    }

    static int countInstructions(String source){
        int n = 0;
        String[] lines = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for(String raw : lines){
            String line = raw;
            int hash = line.indexOf('#');
            if(hash >= 0) line = line.substring(0, hash);
            line = line.trim();
            if(line.isEmpty()) continue;
            if(line.endsWith(":") && line.indexOf(' ') < 0) continue;
            n++;
        }
        return n;
    }
}
