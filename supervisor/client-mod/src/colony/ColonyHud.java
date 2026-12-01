package colony;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.util.Align;
import arc.util.Interval;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.EventType;
import mindustry.gen.Tex;
import mindustry.type.Item;
import mindustry.ui.Styles;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.Locale;

/**
 * Interface «Colonie IA» en jeu.
 *
 * <p>Un petit marqueur reste toujours en bas à gauche (point coloré : vert =
 * pilotage actif, jaune = en pause, gris = inactif). Un clic sur le marqueur
 * ouvre ou ferme le panneau complet. Quand la fenêtre externe
 * ({@code colony.panel.ColonyPanel}) est connectée, le panneau se replie et
 * seul le marqueur reste affiché.</p>
 */
public final class ColonyHud{
    /** Largeur intérieure du panneau ; toutes les lignes de texte sont coupées à cette largeur. */
    private static final float TEXT_W = 300f;
    private static final float BTN_W = 98f;

    private static Table panel;
    private static Label status;
    private static Label details;
    private static TextButton coreBtn;
    private static boolean open;
    private static final Interval timer = new Interval();

    /** Textes partagés entre le panneau en jeu et la fenêtre externe (thread du jeu). */
    private static String statusText = "";
    private static String detailsText = "";
    private static long textsAt;

    private static String lastMessage = "";
    private static long lastMessageAt;

    /** Dernier appel de la fenêtre externe (System.currentTimeMillis). */
    private static volatile long panelSeenAt;
    private static boolean panelWasConnected;
    /** Instant où le joueur a ouvert le panneau en jeu (clic ou « En jeu »). */
    private static long userOpenedAt;
    /** Ne pas replier le panneau si le joueur l'a ouvert il y a moins de 8 s. */
    private static final long KEEP_OPEN_MS = 8000L;

    private ColonyHud(){
    }

    public static void init(){
        Events.on(EventType.ClientLoadEvent.class, e -> Core.app.post(() -> {
            build();
            ColonyPanelLauncher.maybeAutoLaunch();
        }));
        Events.on(EventType.WorldLoadEvent.class, e -> Core.app.post(() -> {
            textsAt = 0;
            if(open) refresh();
        }));
    }

    private static void build(){
        if(Vars.ui == null || Vars.ui.hudGroup == null) return;
        if(Vars.ui.hudGroup.find("colony-ia-hud") != null) return;

        Vars.ui.hudGroup.fill(root -> {
            root.name = "colony-ia-hud";
            // En bas à gauche : le coin haut-gauche est pris par les vagues / objectifs
            // et le menu, le milieu gauche par les astuces du tutoriel.
            root.bottom().left();
            root.marginBottom(8f);
            root.marginLeft(8f);
            root.visible(() -> Vars.state != null && Vars.state.isGame() && Vars.ui.hudfrag.shown);

            Table box = new Table();
            box.defaults().left();

            panel = new Table(Styles.black8);
            panel.visible(() -> open);
            panel.defaults().left().width(TEXT_W).pad(2f);
            panel.margin(10f);

            Table head = new Table();
            head.add("Colonie autonome").color(Color.valueOf("f9e2af")).left().growX();
            head.button("x", Styles.cleart, ColonyHud::toggle).size(28f, 24f).right();
            panel.add(head).padBottom(4f).row();

            status = wrapLabel(panel, 1f);
            details = wrapLabel(panel, 0.85f);
            details.setColor(Color.lightGray);

            Table buttons = new Table();
            buttons.defaults().size(BTN_W, 34f).pad(2f);
            buttons.button("Poser", Styles.flatt, ColonyHud::onDeploy);
            buttons.button("Gérer", Styles.flatt, ColonyHud::onManage);
            coreBtn = buttons.button("Cœur", Styles.flatt, ColonyHud::onCore).get();
            buttons.row();
            buttons.button("Pause", Styles.flatt, () -> onEnable(false));
            buttons.button("Activer", Styles.flatt, () -> onEnable(true));
            buttons.button("Fenêtre", Styles.flatt, ColonyHud::onWindow);
            panel.add(buttons).padTop(6f).row();

            Label hint = wrapLabel(panel, 0.75f);
            hint.setColor(Color.gray);
            hint.setText("Poser : unités déjà là. Gérer : la base, hors ligne. "
                + "Cœur : Alpha ou Evoke au lancement seulement. Fenêtre : panneau externe.");

            box.add(panel).padBottom(6f).row();

            // Marqueur toujours visible : point d'état + nom. Clic = ouvrir / fermer le panneau.
            Table marker = new Table(Styles.black6);
            marker.button(b -> {
                b.left();
                b.image(Tex.whiteui).size(10f).padLeft(6f).padRight(6f)
                    .update(img -> img.setColor(markerColor()));
                b.label(() -> panelConnected() ? "Colonie IA  [lightgray](fenêtre)" : "Colonie IA")
                    .padRight(8f);
            }, Styles.cleart, ColonyHud::toggle).height(30f).name("colony-ia-button");
            box.add(marker);

            root.add(box);
        });

        // Rafraîchir le panneau tant qu'il est ouvert. Au premier battement de
        // la fenêtre externe, on replie le panneau, sauf si le joueur vient
        // de l'ouvrir (course au démarrage : clic avant que la fenêtre parle).
        Events.run(EventType.Trigger.update, () -> {
            boolean connected = panelConnected();
            if(connected && !panelWasConnected){
                if(System.currentTimeMillis() - userOpenedAt > KEEP_OPEN_MS){
                    open = false;
                }
            }
            panelWasConnected = connected;
            if(open && timer.get(0, 30f)){ // ~0.5 s à 60 fps
                refresh();
            }
        });
        Log.info("[colony-bridge] marqueur Colonie IA ajouté à l'interface.");
    }

    private static Label wrapLabel(Table t, float scale){
        Label l = new Label("");
        l.setWrap(true);
        l.setFontScale(scale);
        l.setAlignment(Align.left, Align.left);
        t.add(l).width(TEXT_W).left().row();
        return l;
    }

    static Color markerColor(){
        if(isPaused()) return Color.valueOf("f9e2af");
        if(isActive()) return Color.valueOf("a6e3a1");
        return Color.gray;
    }

    static boolean isActive(){
        return (ColonyAutopilot.engaged() && !ColonyAutopilot.paused()) || ColonyControl.isActive();
    }

    static boolean isPaused(){
        return (ColonyAutopilot.engaged() && ColonyAutopilot.paused())
            || (ColonyControl.queen != null && ColonyControl.queen.paused && ColonyControl.queen.unitsControlled > 0);
    }

    public static boolean panelConnected(){
        return System.currentTimeMillis() - panelSeenAt < 4000L;
    }

    static void panelHeartbeat(){
        panelSeenAt = System.currentTimeMillis();
    }

    static void panelBye(){
        panelSeenAt = 0L;
    }

    public static void toggle(){
        open = !open;
        if(open){
            userOpenedAt = System.currentTimeMillis();
            refresh();
        }
    }

    public static void showPanel(boolean show){
        open = show;
        if(open){
            userOpenedAt = System.currentTimeMillis();
            refresh();
        }
    }

    public static String onDeploy(){
        ColonyDeploy.Result r = ColonyDeploy.deploy();
        return done(r.message != null ? r.message : r.error);
    }

    public static String onManage(){
        ColonyAutopilot.Result r = ColonyAutopilot.engageFull();
        return done(r.message != null ? r.message : r.error);
    }

    public static String onCore(){
        ColonyAutopilot.Result r = ColonyAutopilot.toggleAlpha();
        return done(r.message != null ? r.message : r.error);
    }

    public static String onEnable(boolean enabled){
        ColonyDeploy.Result r = ColonyDeploy.setEnabled(enabled);
        return done(r.message != null ? r.message : r.error);
    }

    public static String onWindow(){
        if(panelConnected()){
            return done("La fenêtre Colonie IA est déjà ouverte.");
        }
        return done(ColonyPanelLauncher.launch());
    }

    private static String done(String msg){
        announce(msg);
        textsAt = 0;
        refresh();
        return msg;
    }

    private static void announce(String msg){
        if(msg == null) return;
        lastMessage = msg;
        lastMessageAt = System.currentTimeMillis();
        // Avec la fenêtre externe, pas de bandeau en jeu : le message s'affiche dans la fenêtre.
        if(Vars.ui != null && !panelConnected()){
            Vars.ui.showInfoFade(msg, 5f);
        }
        Log.info("[colony-bridge] @", msg);
    }

    private static void refresh(){
        computeTexts();
        if(status == null) return;
        status.setText(statusText);
        boolean fresh = lastMessage.length() > 0 && System.currentTimeMillis() - lastMessageAt < 20000L;
        // Dernier message en bleu sous les détails ([[ échappe les crochets du texte).
        details.setText(fresh ? detailsText + "\n[#89b4fa]" + lastMessage.replace("[", "[[") + "[]" : detailsText);
        if(coreBtn != null){
            coreBtn.setText(ColonyAutopilot.alphaAllowed() ? "Cœur ON" : "Cœur");
        }
        panel.invalidateHierarchy();
    }

    /** Calcule les textes d'état (thread du jeu), au plus toutes les 400 ms. */
    static void computeTexts(){
        long now = Time.millis();
        if(now - textsAt < 400L && textsAt != 0) return;
        textsAt = now;
        if(Vars.state == null || !Vars.state.isGame()){
            statusText = "Pas en partie. Ouvre une mission Serpulo ou Erekir.";
            detailsText = "";
            return;
        }
        ColonyDeploy.Result insp = ColonyDeploy.inspect();
        StringBuilder top = new StringBuilder();
        top.append(Vars.state.isCampaign() ? "Campagne " : "Partie locale ");
        top.append(ColonyPlanet.displayName());
        if(Vars.state.rules != null && Vars.state.rules.attackMode){
            top.append(" · attaque");
        }else if(Vars.state.rules != null && Vars.state.rules.waves){
            top.append(" · vagues");
        }
        if(Vars.state.rules != null && Vars.state.rules.fog){
            top.append(" · brouillard");
        }
        top.append('\n');
        if(ColonyAutopilot.engaged()){
            top.append(ColonyAutopilot.paused() ? "Pilotage en pause" : "Pilotage actif");
            top.append(" · ").append(ColonyAutopilot.phase());
        }else if(ColonyControl.isActive() || "java".equals(ColonyControl.driver()) && ColonyControl.queen.ticks > 0){
            top.append("IA Java");
        }else{
            top.append(insp.logic ? "Mode Logic" : "Mode Micro").append(" · pilotage inactif");
        }

        String[] mem = readColonyMemory();
        if(ColonyControl.isActive() || (ColonyLocal.isLocal() && ColonyControl.queen.unitsControlled > 0)){
            ColonyQueen q = ColonyControl.queen;
            top.append("\n").append(q.paused ? "EN PAUSE · " : "")
                .append("Posture : ").append(q.stanceName())
                .append(" · menace : ").append(q.threatName())
                .append(" · ").append(q.unitsControlled).append(" unités");
        }else if(insp.error != null && "erekir-processeurs-masques".equals(insp.error) && !ColonyLocal.isLocal()){
            top.append("\nProcesseurs injouables : en solo, l'IA Java prend le relais.");
        }else if(mem != null){
            top.append("\n").append(mem[0]);
        }else if(!insp.missingUnlocks.isEmpty() && !ColonyLocal.isLocal()){
            top.append("\nÀ débloquer : ").append(join(insp.missingUnlocks));
        }else if(ColonyLocal.isLocal()){
            top.append("\nPoser pilote les unités déjà là. Gérer construit la base.");
        }else{
            top.append("\nColonie pas encore posée (ou en construction).");
        }
        statusText = top.toString();

        StringBuilder d = new StringBuilder();
        if(ColonyControl.isActive() || ColonyControl.queen.unitsControlled > 0){
            ColonyQueen q = ColonyControl.queen;
            d.append("Besoins : ");
            boolean any = false;
            if(q.needMiners){ d.append("mineurs"); any = true; }
            if(q.needCombat){ d.append(any ? " · " : "").append("combat"); any = true; }
            if(q.needScouts){ d.append(any ? " · " : "").append("éclaireurs"); any = true; }
            if(!any) d.append("aucun");
            if(ColonyPlanet.isErekir()){
                d.append("\nStocks cœur : Be ").append(q.stockA).append(" · C ").append(q.stockB).append(" · Si ").append(q.stockSi);
            }else{
                d.append("\nStocks cœur : Cu ").append(q.stockA).append(" · Pb ").append(q.stockB).append(" · Si ").append(q.stockSi);
            }
            // ColonyControl.comparison() (texte fixe de 4 lignes) n'est plus affiché : il
            // allongeait le panneau à chaque rafraîchissement sans rien dire de l'état.
        }else if(insp.error != null && "erekir-processeurs-masques".equals(insp.error) && !ColonyLocal.isLocal()){
            d.append(ColonyPlanet.blockedMessage());
        }
        if(mem != null && mem[1].length() > 0 && !ColonyControl.isActive()){
            if(d.length() > 0) d.append('\n');
            d.append(mem[1]);
        }
        if(!insp.missingItems.isEmpty()){
            if(d.length() > 0) d.append('\n');
            d.append("Ressources manquantes : ").append(join(insp.missingItems));
        }
        if(d.length() > 0) d.append('\n');
        d.append(ColonyAutopilot.alphaStatus());
        detailsText = d.toString();
    }

    /** État complet pour la fenêtre externe (thread du jeu). */
    static String panelJson(){
        computeTexts();
        boolean inGame = Vars.state != null && Vars.state.isGame();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"ok\":true");
        sb.append(",\"version\":").append(StateSnapshot.quote(ColonyPanelLauncher.modVersion()));
        sb.append(",\"inGame\":").append(inGame);
        sb.append(",\"active\":").append(inGame && isActive());
        sb.append(",\"paused\":").append(inGame && isPaused());
        sb.append(",\"engaged\":").append(ColonyAutopilot.engaged());
        sb.append(",\"phase\":").append(StateSnapshot.quote(String.valueOf(ColonyAutopilot.phase())));
        sb.append(",\"alphaAllowed\":").append(ColonyAutopilot.alphaAllowed());
        sb.append(",\"coreUnit\":").append(StateSnapshot.quote(ColonyPlanet.isErekir() ? "Evoke" : "Alpha"));
        sb.append(",\"ingamePanel\":").append(open);
        sb.append(",\"autoLaunch\":").append(ColonyPanelLauncher.autoLaunchEnabled());
        sb.append(",\"status\":").append(StateSnapshot.quote(statusText));
        sb.append(",\"details\":").append(StateSnapshot.quote(detailsText));
        sb.append(",\"message\":").append(StateSnapshot.quote(lastMessage));
        sb.append(",\"messageAgeMs\":").append(lastMessage.isEmpty() ? -1 : System.currentTimeMillis() - lastMessageAt);
        sb.append(",\"items\":[");
        if(inGame){
            CoreBlock.CoreBuild core = ColonyMason.core();
            Item[] items = ColonyPlanet.isErekir()
                ? new Item[]{Items.beryllium, Items.graphite, Items.silicon, Items.tungsten}
                : new Item[]{Items.copper, Items.lead, Items.graphite, Items.silicon};
            String[] names = ColonyPlanet.isErekir()
                ? new String[]{"Béryllium", "Graphite", "Silicium", "Tungstène"}
                : new String[]{"Cuivre", "Plomb", "Graphite", "Silicium"};
            for(int i = 0; i < items.length; i++){
                if(i > 0) sb.append(',');
                int n = core == null || core.items == null ? 0 : core.items.get(items[i]);
                sb.append("{\"name\":").append(StateSnapshot.quote(names[i]))
                    .append(",\"stock\":").append(n)
                    .append(",\"perMin\":").append(String.format(Locale.US, "%.0f", ColonyAutopilot.perMinute(items[i])))
                    .append('}');
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    /** Action demandée par la fenêtre externe (thread du jeu). */
    static String panelAction(String action){
        String msg;
        switch(action){
            case "deploy": msg = onDeploy(); break;
            case "manage": msg = onManage(); break;
            case "core": msg = onCore(); break;
            case "pause": msg = onEnable(false); break;
            case "resume": msg = onEnable(true); break;
            case "ingame": showPanel(!open); msg = open ? "Panneau en jeu affiché." : "Panneau en jeu masqué."; break;
            case "auto-on": ColonyPanelLauncher.setAutoLaunch(true); msg = "La fenêtre s'ouvrira avec le jeu."; break;
            case "auto-off": ColonyPanelLauncher.setAutoLaunch(false); msg = "La fenêtre ne s'ouvrira plus avec le jeu."; break;
            default: throw new IllegalArgumentException("action inconnue : " + action);
        }
        return "{\"ok\":true,\"message\":" + StateSnapshot.quote(msg == null ? "" : msg) + ",\"state\":" + panelJson() + "}";
    }

    /**
     * Lit cell1 (état) et cell2[13] (pause) depuis le monde. Renvoie
     * {ligne de posture, ligne de besoins} ou null si aucune cellule n'est là.
     */
    private static String[] readColonyMemory(){
        double[] cell1 = null;
        double[] cell2 = null;
        if(Vars.world == null) return null;
        int w = Vars.world.width();
        int h = Vars.world.height();
        for(int y = 0; y < h; y++){
            for(int x = 0; x < w; x++){
                mindustry.gen.Building b = Vars.world.build(x, y);
                if(b == null || !(b.block instanceof MemoryBlock)) continue;
                if(!(b instanceof MemoryBlock.MemoryBuild)) continue;
                MemoryBlock.MemoryBuild mb = (MemoryBlock.MemoryBuild)b;
                double[] memv = ColonyMemory.snapshot(mb);
                if(memv == null || memv.length < 24) continue;
                if(cell1 == null && Math.round(memv[0]) == 2){
                    cell1 = memv;
                }else if(cell2 == null && (Math.round(memv[0]) == 3 || Math.round(memv[13]) == 1)){
                    cell2 = memv;
                }
            }
            if(cell1 != null && cell2 != null) break;
        }
        if(cell1 == null) return null;
        int stance = (int)Math.round(cell1[23]);
        int threat = (int)Math.round(cell1[1]);
        int paused = cell2 == null ? 0 : (int)Math.round(cell2[13]);
        String stanceName = stance == 1 ? "défense" : stance == 2 ? "raid" : "expansion";
        String threatName = threat >= 3 ? "critique" : threat == 2 ? "assaut" : threat == 1 ? "alerte" : "calme";
        String line1 = (paused == 1 ? "EN PAUSE · " : "")
            + "Posture : " + stanceName + " · menace : " + threatName;
        String line2 = "Besoins : "
            + bit("mineurs", cell1[4])
            + bit("défenseurs", cell1[6])
            + bit("attaquants", cell1[7])
            + bit("constructeurs", cell1[5]);
        if(line2.endsWith(": ")) line2 = "Besoins : aucun";
        else if(line2.endsWith(" · ")) line2 = line2.substring(0, line2.length() - 3);
        if(ColonyPlanet.isErekir()){
            line2 += "\nStocks cœur : Be " + (int)cell1[19] + " · C " + (int)cell1[20] + " · Si " + (int)cell1[21];
        }else{
            line2 += "\nStocks cœur : Cu " + (int)cell1[19] + " · Pb " + (int)cell1[20] + " · Si " + (int)cell1[21];
        }
        return new String[]{line1, line2};
    }

    private static String bit(String name, double v){
        return Math.round(v) == 1 ? name + " · " : "";
    }

    private static String join(java.util.List<String> list){
        StringBuilder sb = new StringBuilder();
        for(int i = 0; i < list.size(); i++){
            if(i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
