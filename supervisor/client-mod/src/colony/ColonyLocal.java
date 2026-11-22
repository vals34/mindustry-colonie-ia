package colony;

import mindustry.Vars;

/**
 * L'IA Java n'est autorisée que lorsque le jeu tourne localement :
 * solo ({@code !net.active()}) ou hôte ({@code net.server()}).
 * Jamais côté client connecté à un serveur distant.
 */
public final class ColonyLocal{
    private ColonyLocal(){
    }

    public static boolean isLocal(){
        try{
            if(Vars.net == null) return true;
            if(Vars.net.client()) return false;
            return Vars.net.server() || !Vars.net.active();
        }catch(Throwable t){
            return false;
        }
    }

    public static boolean isRemoteClient(){
        try{
            return Vars.net != null && Vars.net.client();
        }catch(Throwable t){
            return false;
        }
    }
}
