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
 * v160.8 : hiddenBuildItems a disparu. environmentBuildable() = isOnPlanet(getPlanet()).
 * Les items n'ont pas shownPlanets renseigné par défaut (isOnPlanet vrai partout
 * tant que l'ensemble est vide). Les processeurs peuvent donc être « posables »
 * au sens API sur une carte Erekir custom. En campagne Erekir, le cuivre et le
 * plomb ne spawnent pas, l'arbre Erekir ne débloque pas les processeurs :
 * le chemin mlog reste impraticable. L'IA Java locale est le mode supporté.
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
        try{
            if(Vars.state != null && Vars.state.rules != null && Vars.state.rules.isBanned(block)){
                return false;
            }
        }catch(Throwable ignored){
        }
        // v160.8 : plus de hiddenBuildItems ; un item hors planète rend le bloc injouable.
        try{
            Planet planet = Vars.state != null ? Vars.state.getPlanet() : null;
            if(planet != null && block.requirements != null){
                for(int i = 0; i < block.requirements.length; i++){
                    Item item = block.requirements[i].item;
                    if(item != null && !item.isOnPlanet(planet)) return false;
                }
            }
        }catch(Throwable ignored){
        }
        return true;
    }

    public static boolean logicBuildable(){
        return blockBuildable(Blocks.logicProcessor);
    }

    /**
     * Campagne Erekir vanilla : pas de cuivre/plomb dans le biome ni dans l'arbre,
     * donc pas de colonie à processeurs. En solo, utiliser l'IA Java.
     */
    public static boolean campaignProcessorsBlocked(){
        if(!isErekir()) return false;
        if(Vars.state != null && Vars.state.isCampaign()){
            if(!processorsBuildable()) return true;
            try{
                if(!Blocks.microProcessor.unlockedNow()) return true;
            }catch(Throwable ignored){
                return true;
            }
        }
        return !processorsBuildable();
    }

    public static boolean copperHidden(){
        try{
            Planet p = Vars.state != null ? Vars.state.getPlanet() : null;
            if(p != null && !Items.copper.isOnPlanet(p)) return true;
        }catch(Throwable ignored){
        }
        // En campagne Erekir le cuivre ne fait pas partie de l'économie locale.
        return isErekir() && Vars.state != null && Vars.state.isCampaign();
    }

    public static String blockedMessage(){
        return "Sur Erekir en campagne, les processeurs (cuivre/plomb, arbre Serpulo) "
            + "ne sont pas une option viable. En partie locale, le bouton Colonie IA "
            + "active une IA Java directe qui pilote Elude, Stell et Merui "
            + "(jamais les unités-cœur Evoke/Incite/Emanate).";
    }
}
