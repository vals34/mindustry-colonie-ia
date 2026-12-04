package colony;

import arc.Core;
import arc.Events;
import arc.util.Log;
import arc.util.Timer;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.mod.Mod;

/**
 * Mod client-only, sans contenu, must remain hidden:true.
 * Démarre un serveur HTTP lié à 127.0.0.1 seulement.
 * Connexion automatique optionnelle via COLONY_AUTOCONNECT=hôte:port (tests).
 */
public class ColonyBridgeMod extends Mod{
    public static final int DEFAULT_PORT = 8742;
    public static final String BIND = "127.0.0.1";

    private LocalApi api;
    private static int apiPort = DEFAULT_PORT;

    public static int apiPort(){
        return apiPort;
    }
    private boolean connectScheduled;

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

        apiPort = port;
        api = new LocalApi(BIND, port);
        try{
            api.start();
            Log.info("[colony-bridge] API locale sur http://@:@ (ServerSocket)", BIND, port);
        }catch(Throwable t){
            // NoClassDefFoundError n'est pas une Exception : ne jamais bloquer le HUD.
            Log.err("[colony-bridge] API locale indisponible, le bouton Colonie IA continue", t);
            api = null;
        }

        ColonyControl.init();
        ColonyAutopilot.init();
        if(Vars.headless){
            Log.info("[colony-bridge] chargé en headless (lecture d'état possible, tileConfig exige un joueur).");
        }else{
            ColonyHud.init();
            ColonyAutoplay.schedule();
            Events.on(EventType.ClientLoadEvent.class, e -> Core.app.post(ColonySchematic::registerInMenu));
        }

        Events.on(EventType.ClientLoadEvent.class, e -> scheduleAutoConnect(1.5f));
        // Si init() arrive après ClientLoadEvent, retenter un peu plus tard.
        if(Core.app != null){
            Core.app.post(() -> scheduleAutoConnect(2.5f));
        }
    }

    private void scheduleAutoConnect(float delaySeconds){
        String dest = System.getenv("COLONY_AUTOCONNECT");
        if(dest == null || dest.trim().isEmpty()) return;
        if(Vars.headless) return;
        if(connectScheduled) return;
        connectScheduled = true;
        final String hostPort = dest.trim();
        Log.info("[colony-bridge] auto-connexion prévue vers @ dans @s", hostPort, delaySeconds);
        Timer.schedule(() -> {
            try{
                String host = hostPort;
                int port = Vars.port;
                int colon = hostPort.lastIndexOf(':');
                if(colon > 0){
                    host = hostPort.substring(0, colon);
                    port = Integer.parseInt(hostPort.substring(colon + 1));
                }
                final String fHost = host;
                final int fPort = port;
                Core.app.post(() -> {
                    if(Vars.net != null && Vars.net.active()){
                        Log.info("[colony-bridge] déjà connecté, auto-connexion ignorée.");
                        return;
                    }
                    // JoinDialog.connect refuse silencieusement si le nom est vide (@noname).
                    if(Vars.player != null && (Vars.player.name() == null || Vars.player.name().trim().isEmpty())){
                        Vars.player.name("Colony");
                        if(Core.settings != null){
                            Core.settings.put("name", "Colony");
                        }
                        Log.info("[colony-bridge] nom de joueur vide, défini à Colony.");
                    }
                    Log.info("[colony-bridge] connexion à @:@", fHost, fPort);
                    if(Vars.ui != null && Vars.ui.join != null){
                        Vars.ui.join.connect(fHost, fPort);
                    }else if(Vars.net != null){
                        Vars.net.connect(fHost, fPort, () -> Log.info("[colony-bridge] socket ouverte."));
                    }else{
                        Log.err("[colony-bridge] impossible de se connecter : net/ui indisponibles.");
                    }
                });
            }catch(Exception e){
                Log.err("[colony-bridge] auto-connexion échouée", e);
            }
        }, delaySeconds);
    }
}
