package colony;

import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Planets;
import mindustry.type.Item;
import mindustry.type.Planet;
import mindustry.world.Block;
import mindustry.world.meta.Env;

/**
 * Détection Serpulo / Erekir et faisabilité des processeurs.
 *
 * Constat v146 (et v8/v160 inchangé sur ce point) :
 * LogicBlock/MemoryBlock ont envEnabled = Env.any, donc l'environnement
 * « scorching » d'Erekir n'interdit pas le placement. En revanche
 * micro-processor / memory-cell coûtent du cuivre (et du plomb), items
 * masqués sur Erekir (hiddenItems = serpuloItems − erekirItems).
 * environmentBuildable() / isVisibleOn(erekir) sont donc faux en campagne
 * Erekir : la colonie à processeurs n'est pas constructible en vanilla.
 * Elle l'est en partie custom / bac à sable si ces items ne sont pas masqués.
 */
public final class ColonyPlanet{
    public static final int UNKNOWN = -1;
    public static final int SERPULO = 0;
    public static final int EREKIR = 1;

    private ColonyPlanet(){
    }

    public static int detect(){
        try{
            if(Vars.state != null){
                Planet p = Vars.state.getPlanet();
                if(p != null){
                    if(p == Planets.erekir) return EREKIR;
                    if(p == Planets.serpulo) return SERPULO;
                    String n = p.name;
                    if(n != null){
                        if("erekir".equals(n)) return EREKIR;
                        if("serpulo".equals(n)) return SERPULO;
                    }
                }
                if(Vars.state.rules != null && Vars.state.rules.hasEnv(Env.scorching)){
                    return EREKIR;
                }
                if(coreLooksLike(Blocks.coreBastion) || coreLooksLike(Blocks.coreCitadel)
                    || coreLooksLike(Blocks.coreAcropolis)){
                    return EREKIR;
                }
                if(coreLooksLike(Blocks.coreShard) || coreLooksLike(Blocks.coreFoundation)
                    || coreLooksLike(Blocks.coreNucleus)){
                    return SERPULO;
                }
                if(Vars.state.map != null){
                    String mn = Vars.state.map.name() != null ? Vars.state.map.name().toLowerCase() : "";
                    String fn = (Vars.state.map.file != null && Vars.state.map.file.name() != null)
                        ? Vars.state.map.file.name().toLowerCase() : "";
                    if(fn.contains("onset") || fn.contains("aegis") || fn.contains("erekir")
                        || mn.contains("onset") || mn.contains("aegis")){
                        return EREKIR;
                    }
                }
            }
        }catch(Throwable ignored){
        }
        return UNKNOWN;
    }

    private static boolean coreLooksLike(mindustry.world.Block block){
        try{
            if(Vars.player == null || Vars.player.team() == null) return false;
            arc.struct.Seq<mindustry.world.blocks.storage.CoreBlock.CoreBuild> cores = Vars.player.team().cores();
            if(cores == null) return false;
            for(int i = 0; i < cores.size; i++){
                if(cores.get(i) != null && cores.get(i).block == block) return true;
            }
        }catch(Throwable ignored){
        }
        return false;
    }

    public static String name(){
        int d = detect();
        if(d == EREKIR) return "erekir";
        if(d == SERPULO) return "serpulo";
        return "inconnu";
    }

    public static String displayName(){
        int d = detect();
        if(d == EREKIR) return "Erekir";
        if(d == SERPULO) return "Serpulo";
        return "planète inconnue";
    }

    public static boolean isErekir(){
        return detect() == EREKIR;
    }

    public static boolean isSerpulo(){
        return detect() == SERPULO;
    }

    /** true si Micro Processor + Memory Cell sont réellement posables ici. */
    public static boolean processorsBuildable(){
        return blockBuildable(Blocks.microProcessor) && blockBuildable(Blocks.memoryCell);
    }

    public static boolean blockBuildable(Block block){
        if(block == null) return false;
        try{
            if(!block.environmentBuildable()) return false;
        }catch(Throwable ignored){
        }
        try{
            if(!block.supportsEnv(Vars.state != null && Vars.state.rules != null ? Vars.state.rules.env : Env.any)){
                return false;
            }
        }catch(Throwable ignored){
        }
        // Items de construction masqués (campagne Erekir : cuivre, plomb, thorium…).
        if(Vars.state != null && Vars.state.rules != null
            && Vars.state.rules.hiddenBuildItems != null
            && !Vars.state.rules.hiddenBuildItems.isEmpty()
            && block.requirements != null){
            for(int i = 0; i < block.requirements.length; i++){
                Item item = block.requirements[i].item;
                if(Vars.state.rules.hiddenBuildItems.contains(item)) return false;
            }
        }
        return true;
    }

    public static boolean logicBuildable(){
        return blockBuildable(Blocks.logicProcessor);
    }

    /**
     * Campagne Erekir vanilla : les processeurs/cellules exigent cuivre/plomb
     * (Items.serpuloItems masqués, Planets$2.hiddenItems).
     */
    public static boolean campaignProcessorsBlocked(){
        if(!isErekir()) return false;
        if(Vars.state != null && Vars.state.isCampaign() && !processorsBuildable()) return true;
        // Même hors campagne, si les items Serpulo sont masqués (carte Erekir typique).
        return !processorsBuildable();
    }

    public static boolean copperHidden(){
        try{
            return Vars.state != null && Vars.state.rules != null
                && Vars.state.rules.hiddenBuildItems != null
                && Vars.state.rules.hiddenBuildItems.contains(Items.copper);
        }catch(Throwable t){
            return false;
        }
    }

    public static String blockedMessage(){
        return "Sur Erekir en campagne (et sur les cartes qui masquent le cuivre et le plomb), "
            + "les Micro/Logic Processor et les Memory Cells sont injouables : ils coûtent du cuivre "
            + "et du plomb, ressources Serpulo masquées (arbre Erekir sans ces blocs). "
            + "Joue la campagne Serpulo, ou une partie custom / bac à sable Erekir avec ces items visibles.";
    }
}
