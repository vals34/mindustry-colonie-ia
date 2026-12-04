package colony;

import arc.Core;
import arc.util.Log;
import arc.util.Timer;
import mindustry.Vars;
import mindustry.mod.Mods;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Lance la fenêtre externe Colonie IA ({@code colony.panel.ColonyPanel}) dans
 * un processus Java séparé, avec les classes du jar du mod. La fenêtre est en
 * Swing (module {@code java.desktop}) : rien à installer en plus d'un JDK/JRE
 * complet. Le jeu lui-même ne charge jamais Swing.
 *
 * Réglage {@code colony-panel-auto} (vrai par défaut) : ouvrir la fenêtre au
 * démarrage du jeu. {@code COLONY_PANEL=0} désactive l'ouverture automatique.
 */
public final class ColonyPanelLauncher{
    static final String AUTO_KEY = "colony-panel-auto";
    private static Process process;

    private ColonyPanelLauncher(){
    }

    static boolean autoLaunchEnabled(){
        return Core.settings == null || Core.settings.getBool(AUTO_KEY, true);
    }

    static void setAutoLaunch(boolean on){
        if(Core.settings != null){
            Core.settings.put(AUTO_KEY, on);
        }
    }

    static String modVersion(){
        try{
            Mods.LoadedMod m = Vars.mods == null ? null : Vars.mods.getMod(ColonyBridgeMod.class);
            if(m != null && m.meta != null && m.meta.version != null) return m.meta.version;
        }catch(Throwable ignored){
        }
        return "?";
    }

    static void maybeAutoLaunch(){
        String env = System.getenv("COLONY_PANEL");
        if(env != null && ("0".equals(env.trim()) || "false".equalsIgnoreCase(env.trim()))) return;
        if(!autoLaunchEnabled()) return;
        // Laisser à une fenêtre déjà ouverte le temps de se reconnecter.
        Timer.schedule(() -> Core.app.post(() -> {
            if(ColonyHud.panelConnected()) return;
            String msg = launch();
            Log.info("[colony-bridge] @", msg);
        }), 3f);
    }

    /** Lance la fenêtre ; renvoie un message pour le joueur. */
    static synchronized String launch(){
        if(process != null && process.isAlive()){
            return "La fenêtre Colonie IA est en cours d'ouverture.";
        }
        File jar = modJar();
        if(jar == null){
            return "Fenêtre externe indisponible : jar du mod introuvable.";
        }
        String java = javaBinary();
        List<String> cmd = new ArrayList<>();
        cmd.add(java);
        cmd.add("-Xmx64m");
        cmd.add("-Dsun.java2d.uiScale.enabled=true");
        cmd.add("-cp");
        cmd.add(jar.getAbsolutePath());
        cmd.add("colony.panel.ColonyPanel");
        cmd.add("--port");
        cmd.add(String.valueOf(ColonyBridgeMod.apiPort()));
        cmd.add("--with-game");
        try{
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            File log = new File(System.getProperty("java.io.tmpdir"), "colonie-ia-fenetre.log");
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log));
            process = pb.start();
            Log.info("[colony-bridge] fenêtre externe lancée : @", String.join(" ", cmd));
            return "Fenêtre Colonie IA ouverte.";
        }catch(Throwable t){
            Log.err("[colony-bridge] fenêtre externe", t);
            return "Impossible d'ouvrir la fenêtre externe : " + t.getMessage();
        }
    }

    private static File modJar(){
        try{
            Mods.LoadedMod m = Vars.mods.getMod(ColonyBridgeMod.class);
            if(m != null && m.file != null && m.file.exists() && !m.file.isDirectory()){
                return m.file.file();
            }
        }catch(Throwable ignored){
        }
        try{
            java.net.URL url = ColonyPanelLauncher.class.getProtectionDomain().getCodeSource().getLocation();
            File f = new File(url.toURI());
            if(f.isFile()) return f;
        }catch(Throwable ignored){
        }
        return null;
    }

    /** Le java du jeu s'il a Swing (java.desktop), sinon «java» du PATH. */
    private static String javaBinary(){
        String home = System.getProperty("java.home");
        boolean desktop = ModuleLayer.boot().findModule("java.desktop").isPresent();
        if(home != null && desktop){
            File bin = new File(home, "bin" + File.separator + (isWindows() ? "javaw.exe" : "java"));
            if(bin.canExecute()) return bin.getAbsolutePath();
        }
        return isWindows() ? "javaw" : "java";
    }

    private static boolean isWindows(){
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
