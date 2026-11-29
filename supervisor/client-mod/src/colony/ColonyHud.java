package colony;

import arc.Core;
import arc.Events;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.util.Interval;
import arc.util.Log;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.ui.Styles;
import mindustry.world.blocks.logic.MemoryBlock;

/**
 * Bouton et panneau «Jouer en campagne». Le superviseur LLM n'est pas requis.
 */
public final class ColonyHud{
    private static Table panel;
    private static Label status;
    private static Label details;
    private static TextButton coreBtn;
    private static boolean open;
    private static final Interval timer = new Interval();

    private ColonyHud(){
    }

    public static void init(){
        Events.on(EventType.ClientLoadEvent.class, e -> Core.app.post(ColonyHud::build));
        Events.on(EventType.WorldLoadEvent.class, e -> Core.app.post(() -> {
            if(open) refresh();
        }));
    }

    private static void build(){
        if(Vars.ui == null || Vars.ui.hudGroup == null) return;
        if(Vars.ui.hudGroup.find("colony-ia-hud") != null) return;

        Vars.ui.hudGroup.fill(root -> {
            root.name = "colony-ia-hud";
            root.top().left();
            root.marginTop(70f);
            root.marginLeft(8f);

            Table box = new Table();
            box.defaults().left();

            box.button("Colonie IA", Styles.cleart, ColonyHud::toggle)
                .width(130f).height(36f).name("colony-ia-button");
            box.row();

            panel = new Table(Styles.black6);
            panel.visible(() -> open);
            panel.defaults().left().pad(3f);
            panel.margin(8f);
            panel.add("Colonie autonome").padBottom(4f).row();
            status = panel.add("…").width(260f).get();
            status.setWrap(true);
            panel.row();
            details = panel.add("").width(260f).get();
            details.setWrap(true);
            details.setFontScale(0.85f);
            panel.row();

            Table buttons = new Table();
            buttons.defaults().pad(2f);
            buttons.button("Poser", Styles.cleart, ColonyHud::onDeploy).width(88f).height(32f);
            buttons.button("Gérer", Styles.cleart, ColonyHud::onManage).width(88f).height(32f);
            buttons.row();
            coreBtn = buttons.button("Cœur", Styles.cleart, ColonyHud::onCore).width(88f).height(32f).get();
            buttons.button("Pause", Styles.cleart, () -> onEnable(false)).width(70f).height(32f);
            buttons.button("Activer", Styles.cleart, () -> onEnable(true)).width(80f).height(32f);
            panel.add(buttons).padTop(4f).row();
            panel.add("Poser : unités déjà là. Gérer : la base, hors ligne. Cœur : Alpha ou Evoke au lancement seulement.").fontScale(0.75f).padTop(2f);

            box.add(panel).padTop(6f).width(280f);
            root.add(box);
        });

        // Rafraîchir le panneau tant qu'il est ouvert.
        Events.run(EventType.Trigger.update, () -> {
            if(open && timer.get(0, 500f)){ // ~0.5 s à 60 fps
                refresh();
            }
        });
        Log.info("[colony-bridge] bouton Colonie IA ajouté à l'interface.");
    }

    public static void toggle(){
        open = !open;
        if(open) refresh();
    }

    public static void onDeploy(){
        ColonyDeploy.Result r = ColonyDeploy.deploy();
        announce(r.message != null ? r.message : r.error);
        refresh();
    }

    public static void onManage(){
        ColonyAutopilot.Result r = ColonyAutopilot.engageFull();
        announce(r.message != null ? r.message : r.error);
        refresh();
    }

    public static void onCore(){
        ColonyAutopilot.Result r = ColonyAutopilot.toggleAlpha();
        announce(r.message != null ? r.message : r.error);
        refresh();
    }

    public static void onEnable(boolean enabled){
        ColonyDeploy.Result r = ColonyDeploy.setEnabled(enabled);
        announce(r.message != null ? r.message : r.error);
        refresh();
    }

    private static void announce(String msg){
        if(msg == null) return;
        if(Vars.ui != null){
            Vars.ui.showInfoFade(msg, 5f);
        }
        Log.info("[colony-bridge] @", msg);
    }

    private static void refresh(){
        if(status == null) return;
        if(Vars.state == null || !Vars.state.isGame()){
            status.setText("Pas en partie. Ouvre une mission Serpulo ou Erekir, puis reviens ici.");
            details.setText("");
            return;
        }
        ColonyDeploy.Result insp = ColonyDeploy.inspect();
        StringBuilder top = new StringBuilder();
        if(Vars.state.isCampaign()){
            top.append("Campagne ");
        }else{
            top.append("Partie locale ");
        }
        top.append(ColonyPlanet.displayName());
        if(Vars.state.rules != null && Vars.state.rules.attackMode){
            top.append(" · secteur d'attaque");
        }else if(Vars.state.rules != null && Vars.state.rules.waves){
            top.append(" · défense de vagues");
        }
        if(Vars.state.rules != null && Vars.state.rules.fog){
            top.append(" · brouillard");
        }
        if(ColonyAutopilot.engaged()){
            top.append(ColonyAutopilot.paused() ? " · pilotage en pause" : " · pilotage");
            top.append(" · ").append(ColonyAutopilot.phase());
        }else if(ColonyControl.isActive() || "java".equals(ColonyControl.driver()) && ColonyControl.queen.ticks > 0){
            top.append(" · IA Java");
        }else{
            top.append(insp.logic ? " · Logic" : " · Micro");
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
        status.setText(top.toString());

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
                d.append("\nStocks cœur : Be ").append(q.stockA).append("  C ").append(q.stockB).append("  Si ").append(q.stockSi);
            }else{
                d.append("\nStocks cœur : Cu ").append(q.stockA).append("  Pb ").append(q.stockB).append("  Si ").append(q.stockSi);
            }
            d.append("\n").append(ColonyControl.comparison());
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
        details.setText(d.toString());
        if(coreBtn != null){
            coreBtn.setText(ColonyAutopilot.alphaAllowed() ? "Cœur ON" : "Cœur");
        }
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
        // Parcours borné : on s'arrête dès que les deux cellules v2/v3 sont trouvées.
        for(int y = 0; y < h; y++){
            for(int x = 0; x < w; x++){
                mindustry.gen.Building b = Vars.world.build(x, y);
                if(b == null || !(b.block instanceof MemoryBlock)) continue;
                if(!(b instanceof MemoryBlock.MemoryBuild)) continue;
                MemoryBlock.MemoryBuild mb = (MemoryBlock.MemoryBuild)b;
                double[] memv = ColonyMemory.snapshot(mb);
                if(memv == null || memv.length < 24) continue;
                // cell1 protocole v2 : adresse 0 == 2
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
        if(line2.endsWith("· ")) line2 = "Besoins : aucun";
        else if(line2.endsWith(" · ")) line2 = line2.substring(0, line2.length() - 3);
        if(ColonyPlanet.isErekir()){
            line2 += "\nStocks cœur : Be " + (int)cell1[19] + "  C " + (int)cell1[20] + "  Si " + (int)cell1[21];
        }else{
            line2 += "\nStocks cœur : Cu " + (int)cell1[19] + "  Pb " + (int)cell1[20] + "  Si " + (int)cell1[21];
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
