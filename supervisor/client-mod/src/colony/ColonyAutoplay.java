package colony;

import arc.Core;
import arc.Events;
import arc.util.Log;
import arc.util.Timer;
import mindustry.Vars;
import mindustry.content.SectorPresets;
import mindustry.game.EventType;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.maps.Map;
import mindustry.type.Sector;
import mindustry.type.SectorPreset;

/**
 * Démarrage automatique d'une partie, réservé aux tests (variables d'environnement).
 *
 * COLONY_AUTOPLAY=custom     — carte interne Serpulo, mode bac à sable
 * COLONY_AUTOPLAY=campaign   — tente Frozen Forest, sinon Ground Zero, sinon custom
 * COLONY_AUTOPLAY=erekir     — carte interne Onset (Erekir), bac à sable
 * COLONY_AUTOPLAY=campaign-erekir — secteur Onset si possible, sinon carte Onset
 * COLONY_TEST_UNLOCK=1       — débloque la recherche utile, démasque Cu/Pb, remplit le cœur (tests seulement)
 */
public final class ColonyAutoplay{
    private static boolean scheduled;

    private ColonyAutoplay(){
    }

    public static void schedule(){
        String mode = env("COLONY_AUTOPLAY");
        if(mode == null) return;
        if(Vars.headless) return;
        if(scheduled) return;
        scheduled = true;
        final String m = mode.trim().toLowerCase();
        Log.info("[colony-bridge] auto-play prévu : @", m);
        Events.on(EventType.ClientLoadEvent.class, e -> Timer.schedule(() -> Core.app.post(() -> start(m)), 2.5f));
        Events.on(EventType.WorldLoadEvent.class, e -> {
            if("1".equals(env("COLONY_TEST_UNLOCK")) || "true".equalsIgnoreCase(env("COLONY_TEST_UNLOCK"))){
                Core.app.post(ColonyDeploy::unlockForTest);
            }
        });
    }

    private static void start(String mode){
        if(Vars.state != null && Vars.state.isGame()){
            Log.info("[colony-bridge] déjà en partie, auto-play ignoré.");
            return;
        }
        try{
            if("campaign".equals(mode) && tryCampaign(false)){
                return;
            }
            if("campaign-erekir".equals(mode) && tryCampaign(true)){
                return;
            }
            if("erekir".equals(mode) || "campaign-erekir".equals(mode)){
                startCustomErekir();
                return;
            }
            startCustom();
        }catch(Exception e){
            Log.err("[colony-bridge] auto-play échoué", e);
        }
    }

    private static boolean tryCampaign(boolean erekir){
        SectorPreset[] order = erekir
            ? new SectorPreset[]{ SectorPresets.onset, SectorPresets.aegis }
            : new SectorPreset[]{ SectorPresets.frozenForest, SectorPresets.craters, SectorPresets.groundZero };
        for(int i = 0; i < order.length; i++){
            SectorPreset p = order[i];
            if(p == null) continue;
            Sector s = p.sector;
            if(s == null) continue;
            try{
                Log.info("[colony-bridge] lancement du secteur de campagne @", p.localizedName);
                Vars.control.playSector(s);
                return true;
            }catch(Throwable t){
                Log.err("[colony-bridge] secteur @ refusé", p, t);
            }
        }
        return false;
    }

    private static void startCustomErekir(){
        Map map = loadInternal("onset");
        if(map == null) map = loadInternal("aegis");
        if(map == null) map = loadInternal("caldera-erekir");
        if(map == null) map = findMap("Onset", "The Onset", "onset", "Aegis", "aegis");
        if(map == null){
            Log.err("[colony-bridge] aucune carte Erekir interne (onset.msav / aegis.msav) pour l'auto-play.");
            startCustom();
            return;
        }
        playSandbox(map);
    }

    private static Map loadInternal(String fileStem){
        try{
            if(Vars.maps == null) return null;
            Map m = Vars.maps.loadInternalMap(fileStem);
            if(m != null){
                Log.info("[colony-bridge] carte interne chargée : @ (@)", fileStem, m.name());
            }
            return m;
        }catch(Throwable t){
            Log.err("[colony-bridge] loadInternalMap @", fileStem, t);
            return null;
        }
    }

    private static Map findMap(String... names){
        if(Vars.maps == null) return null;
        for(int i = 0; i < names.length; i++){
            Map m = Vars.maps.byName(names[i]);
            if(m != null) return m;
        }
        if(Vars.maps.all() != null){
            for(int i = 0; i < Vars.maps.all().size; i++){
                Map m = Vars.maps.all().get(i);
                if(m == null || m.name() == null) continue;
                String n = m.name().toLowerCase();
                String f = m.file != null ? m.file.name().toLowerCase() : "";
                if(n.contains("onset") || f.contains("onset") || n.contains("aegis") || f.contains("aegis")){
                    return m;
                }
            }
        }
        return null;
    }

    private static void playSandbox(Map map){
        Rules rules;
        try{
            rules = map.applyRules(Gamemode.sandbox);
        }catch(Throwable t){
            Log.err("[colony-bridge] map.applyRules, repli sur Rules + sandbox", t);
            rules = new Rules();
            try{
                Gamemode.sandbox.apply(rules);
            }catch(Throwable t2){
                Log.err("[colony-bridge] Gamemode.sandbox.apply", t2);
            }
        }
        Log.info("[colony-bridge] lancement custom sandbox : @", map.name());
        Vars.control.playMap(map, rules);
    }

    private static void startCustom(){
        Map map = null;
        if(Vars.maps != null){
            map = Vars.maps.byName("Maze");
            if(map == null && Vars.maps.defaultMaps() != null && Vars.maps.defaultMaps().size > 0){
                map = Vars.maps.defaultMaps().first();
            }
            if(map == null && Vars.maps.all() != null && Vars.maps.all().size > 0){
                map = Vars.maps.all().first();
            }
        }
        if(map == null){
            Log.err("[colony-bridge] aucune carte interne pour l'auto-play custom.");
            return;
        }
        playSandbox(map);
    }

    private static String env(String key){
        try{
            String v = System.getenv(key);
            if(v == null) return null;
            v = v.trim();
            return v.isEmpty() ? null : v;
        }catch(Exception e){
            return null;
        }
    }
}
