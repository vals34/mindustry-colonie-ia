package colony;

import arc.Core;
import arc.util.Log;
import mindustry.Vars;
import mindustry.mod.Mod;

/**
 * Mod client-only, sans contenu, must remain hidden:true.
 * Démarre un serveur HTTP lié à 127.0.0.1 seulement.
 */
public class ColonyBridgeMod extends Mod{
    public static final int DEFAULT_PORT = 8742;
    public static final String BIND = "127.0.0.1";

    private LocalApi api;

    @Override
    public void init(){
        int port = DEFAULT_PORT;
        try{
            String env = System.getenv("COLONY_API_PORT");
            if(env != null && !env.trim().isEmpty()){
                port = Integer.parseInt(env.trim());
            }
        }catch(Exception ignored){
        }

        api = new LocalApi(BIND, port);
        try{
            api.start();
            Log.info("[colony-bridge] API locale sur http://@:@", BIND, port);
        }catch(Exception e){
            Log.err("[colony-bridge] impossible de démarrer l'API locale", e);
        }

        if(Vars.headless){
            Log.info("[colony-bridge] chargé en headless (lecture d'état possible, tileConfig exige un joueur).");
        }
    }
}
