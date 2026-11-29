package colony;

import arc.struct.Seq;
import arc.util.Log;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.ctype.UnlockableContent;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Builderc;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Build;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pose le schéma près du cœur (plans de construction du joueur, items débités
 * normalement) et active / met en pause la colonie via cell2[13].
 */
public final class ColonyDeploy{

    private ColonyDeploy(){
    }

    public static class Result{
        public boolean ok;
        public String error;
        public String message;
        public boolean logic;
        public int tileX, tileY;
        public int plans;
        public boolean queued;
        public boolean needClick;
        public List<String> missingUnlocks = new ArrayList<String>();
        public List<String> missingItems = new ArrayList<String>();

        public String toJson(){
            StringBuilder sb = new StringBuilder();
            sb.append("{\"ok\":").append(ok);
            if(error != null) sb.append(",\"error\":").append(StateSnapshot.quote(error));
            if(message != null) sb.append(",\"message\":").append(StateSnapshot.quote(message));
            sb.append(",\"logic\":").append(logic);
            sb.append(",\"tileX\":").append(tileX);
            sb.append(",\"tileY\":").append(tileY);
            sb.append(",\"plans\":").append(plans);
            sb.append(",\"queued\":").append(queued);
            sb.append(",\"needClick\":").append(needClick);
            sb.append(",\"missingUnlocks\":").append(strings(missingUnlocks));
            sb.append(",\"missingItems\":").append(strings(missingItems));
            sb.append(",\"campaign\":").append(Vars.state != null && Vars.state.isCampaign());
            sb.append(",\"driver\":").append(StateSnapshot.quote(ColonyControl.driver()));
            sb.append(",\"local\":").append(ColonyLocal.isLocal());
            sb.append(",\"javaActive\":").append(ColonyControl.isActive());
            sb.append(",\"unitsControlled\":").append(ColonyControl.queen.unitsControlled);
            sb.append("}");
            return sb.toString();
        }

        private static String strings(List<String> list){
            StringBuilder sb = new StringBuilder("[");
            for(int i = 0; i < list.size(); i++){
                if(i > 0) sb.append(',');
                sb.append(StateSnapshot.quote(list.get(i)));
            }
            return sb.append(']').toString();
        }
    }

    public static UnlockableContent[] requiredContent(boolean logic){
        return requiredContent(ColonyPlanet.detect(), logic);
    }

    public static UnlockableContent[] requiredContent(int planet, boolean logic){
        if(planet == ColonyPlanet.EREKIR){
            // Pas d'arbre de recherche Erekir pour les processeurs : on vérifie
            // seulement les blocs réellement exigés (constructibilité à part).
            if(logic){
                return new UnlockableContent[]{
                    Blocks.microProcessor, Blocks.memoryCell, Blocks.logicProcessor
                };
            }
            return new UnlockableContent[]{
                Blocks.microProcessor, Blocks.memoryCell
            };
        }
        if(logic){
            return new UnlockableContent[]{
                Blocks.graphitePress, Blocks.siliconSmelter,
                Blocks.microProcessor, Blocks.switchBlock, Blocks.message,
                Blocks.memoryCell, Blocks.logicProcessor,
                Blocks.airFactory, UnitTypes.flare, UnitTypes.mono
            };
        }
        return new UnlockableContent[]{
            Blocks.graphitePress, Blocks.siliconSmelter,
            Blocks.microProcessor, Blocks.switchBlock, Blocks.message,
            Blocks.memoryCell,
            Blocks.airFactory, UnitTypes.flare, UnitTypes.mono
        };
    }

    public static List<String> missingUnlocks(boolean logic){
        List<String> missing = new ArrayList<String>();
        if(Vars.state == null || Vars.state.isMenu()){
            missing.add("(pas en partie)");
            return missing;
        }
        // En sandbox / custom, unlockedNow() est vrai. En campagne, la recherche compte.
        UnlockableContent[] need = requiredContent(logic);
        for(int i = 0; i < need.length; i++){
            if(!ColonySchematic.unlocked(need[i])){
                missing.add(need[i].localizedName);
            }
        }
        return missing;
    }

    public static Result inspect(){
        Result r = new Result();
        boolean inGame = Vars.state != null && Vars.state.isGame();
        r.logic = ColonySchematic.preferLogic();
        if(!inGame){
            r.error = "pas-en-partie";
            r.message = "Lance une mission ou une partie d'abord.";
            return r;
        }
        if(ColonyPlanet.campaignProcessorsBlocked() && !ColonyLocal.isLocal()){
            r.error = "erekir-processeurs-masques";
            r.message = ColonyPlanet.blockedMessage();
            r.ok = false;
            return r;
        }
        if(!ColonyControl.autoPrefersJava()){
            r.missingUnlocks.addAll(missingUnlocks(r.logic));
        }
        try{
            ColonySchematic.Built built = ColonySchematic.buildForPlanet(ColonyPlanet.detect(), r.logic);
            ItemStack[] stacks = built.schematic.requirements().toArray();
            CoreBuild core = core();
            if(core != null && core.items != null && !Vars.state.rules.infiniteResources){
                for(int i = 0; i < stacks.length; i++){
                    Item item = stacks[i].item;
                    int have = core.items.get(item);
                    if(have < stacks[i].amount){
                        r.missingItems.add(item.localizedName + " (" + have + "/" + stacks[i].amount + ")");
                    }
                }
            }
        }catch(Exception e){
            r.error = String.valueOf(e.getMessage());
        }
        r.ok = r.missingUnlocks.isEmpty();
        return r;
    }

    public static Result deploy(){
        Result r = new Result();
        if(Vars.state == null || !Vars.state.isGame()){
            r.error = "pas-en-partie";
            r.message = "Lance une mission (Serpulo ou Erekir) ou une partie custom avant de poser la colonie.";
            return r;
        }
        if(Vars.state.rules != null && !Vars.state.rules.schematicsAllowed){
            r.error = "schemas-interdits";
            r.message = "Les schémas sont interdits sur cette partie.";
            return r;
        }
        if(Vars.player == null || Vars.player.team() == null){
            r.error = "pas-de-joueur";
            r.message = "Aucun joueur.";
            return r;
        }
        CoreBuild core = core();
        if(core == null){
            r.error = "pas-de-coeur";
            r.message = "Aucun cœur allié sur la carte.";
            return r;
        }

        r.logic = ColonySchematic.preferLogic();
        // mode=mlog force le schéma processeurs (tests / serveur distant).
        if(forceMlog()){
            // chemin processeurs plus bas
        }else if(ColonyControl.autoPrefersJava()){
            ColonyControl.activate();
            int spawned = 0;
            if(testSpawn()){
                spawned = ColonyControl.spawnTestUnits();
                ColonyControl.activate();
            }
            r.ok = true;
            r.queued = true;
            String planet = ColonyPlanet.displayName();
            r.message = "IA Java locale activée sur " + planet + " ("
                + ColonyControl.queen.unitsControlled + " unités pilotes"
                + (spawned > 0 ? ", +" + spawned + " spawn de test" : "")
                + "). " + ColonyControl.comparison()
                + (ColonyPlanet.isErekir()
                    ? " Produis des Elude / Stell / Merui (pas d'Evoke). Le minage reste au joueur / unités-cœur."
                    : " Produis des Mono, Flare et Dagger : l'IA les prendra.");
            Log.info("[colony-bridge] deploy IA Java (@)", planet);
            return r;
        }
        if(ColonyPlanet.campaignProcessorsBlocked()){
            r.error = "erekir-processeurs-masques";
            r.message = ColonyPlanet.blockedMessage();
            return r;
        }
        r.missingUnlocks.addAll(missingUnlocks(r.logic));
        if(!r.missingUnlocks.isEmpty()){
            r.error = "recherche-manquante";
            r.message = "Il manque encore : " + join(r.missingUnlocks)
                + ". Débloque-les dans l'arbre de recherche Serpulo (Graphite Press → Silicon Smelter → Micro Processor → Switch → Message → Memory Cell"
                + (r.logic ? ", Logic Processor" : "")
                + "), puis réessaie.";
            return r;
        }

        ColonySchematic.Built built;
        try{
            built = ColonySchematic.buildForPlanet(ColonyPlanet.detect(), r.logic);
        }catch(Exception e){
            r.error = "schema";
            r.message = "Impossible de construire le schéma : " + e.getMessage();
            Log.err("[colony-bridge] schéma", e);
            return r;
        }

        ItemStack[] stacks = built.schematic.requirements().toArray();
        if(core.items != null && !Vars.state.rules.infiniteResources){
            for(int i = 0; i < stacks.length; i++){
                int have = core.items.get(stacks[i].item);
                if(have < stacks[i].amount){
                    r.missingItems.add(stacks[i].item.localizedName + " (" + have + "/" + stacks[i].amount + ")");
                }
            }
        }

        int[] loc = findSpot(built, core, Vars.player.team());
        if(loc == null){
            r.error = "pas-de-place";
            r.message = "Pas de place libre près du cœur. Dégage un rectangle d'environ "
                + built.width + "×" + built.height + " tuiles, puis réessaie.";
            return r;
        }

        Seq<BuildPlan> plans = Vars.schematics.toPlans(built.schematic, loc[0], loc[1]);
        r.tileX = loc[0];
        r.tileY = loc[1];
        r.plans = plans.size;
        if(plans.size == 0){
            r.error = "plans-vides";
            r.message = "Le schéma n'a produit aucun plan (blocs interdits ?).";
            return r;
        }

        Player player = Vars.player;
        Unit unit = player.unit();
        boolean testInstant = testUnlock() && Vars.state.rules != null && (Vars.state.rules.infiniteResources || !Vars.state.isCampaign());
        if(testInstant){
            try{
                mindustry.game.Schematics.place(built.schematic, loc[0], loc[1], player.team());
                r.queued = true;
                r.needClick = false;
                Log.info("[colony-bridge] placement instantané de test en @,@", loc[0], loc[1]);
            }catch(Throwable ex){
                Log.err("[colony-bridge] Schematics.place", ex);
                Vars.control.input.selectPlans.clear();
                Vars.control.input.selectPlans.addAll(plans);
                r.queued = false;
                r.needClick = true;
            }
        }else if(unit instanceof Builderc && ((Builderc)unit).canBuild()){
            Builderc b = (Builderc)unit;
            for(int i = 0; i < plans.size; i++){
                b.addBuild(plans.get(i));
            }
            r.queued = true;
            r.needClick = false;
        }else{
            Vars.control.input.selectPlans.clear();
            Vars.control.input.selectPlans.addAll(plans);
            r.queued = false;
            r.needClick = true;
        }

        r.ok = true;
        String cost = ColonySchematic.requirementsText(built.schematic);
        String kind = (ColonyPlanet.isErekir() ? "Erekir · " : "Serpulo · ")
            + (r.logic ? "Logic Processor" : "Micro Processor");
        if(r.needClick){
            r.message = "Schéma " + kind + " prêt près du cœur. Clique pour le poser. Coût : " + cost
                + (ColonyPlanet.isErekir()
                    ? " Reste dans l'unité-cœur (Evoke) pour construire, dans la zone du Bastion."
                    : " Reviens dans une unité constructrice si le clic ne pose rien.");
        }else if(!r.missingItems.isEmpty()){
            r.message = "Colonie " + kind + " mise en file près du cœur. Il manque encore : "
                + join(r.missingItems) + ". Les plans attendront les ressources.";
        }else if(ColonyPlanet.isErekir()){
            r.message = "Colonie " + kind + " en construction près du cœur. Coût : " + cost
                + ". L'unité-cœur (Evoke) construira. Ne lie pas Evoke : les scripts pilotent Elude et Stell uniquement. Le minage reste au joueur / Plasma Bore.";
        }else{
            r.message = "Colonie " + kind + " en construction près du cœur. Coût : " + cost
                + ". Construis aussi une Usine aérienne, quelques Mono et Flare.";
        }
        Log.info("[colony-bridge] colonie posée en @,@ (@ plans, logic=@)", loc[0], loc[1], plans.size, r.logic);
        return r;
    }

    public static Result setEnabled(boolean enabled){
        Result r = new Result();
        if(Vars.state == null || !Vars.state.isGame()){
            r.error = "pas-en-partie";
            r.message = "Pas en partie.";
            return r;
        }
        if(ColonyLocal.isLocal() && (ColonyAutopilot.engaged() || ColonyAutopilot.alphaAllowed()
            || ColonyControl.autoPrefersJava() || "java".equals(ColonyControl.driver()) || ColonyControl.queen.ticks > 0)){
            if(ColonyAutopilot.engaged() || ColonyAutopilot.alphaAllowed()){
                ColonyAutopilot.setPaused(!enabled);
            }
            ColonyControl.setEnabled(enabled);
            r.ok = true;
            if(ColonyAutopilot.engaged() || ColonyAutopilot.alphaAllowed()){
                r.message = enabled
                    ? "Pilotage repris."
                    : "Pilotage en pause. Le cœur est rendu tant que c'est en pause.";
            }else{
                r.message = enabled ? "IA Java réactivée." : "IA Java en pause : les unités sont relâchées.";
            }
            return r;
        }
        OrderRequest req = new OrderRequest();
        req.code = enabled ? ColonySchematic.PAUSE_OFF : ColonySchematic.PAUSE_ON;
        req.source = "colony-hud";
        String json = ConfigWriter.apply(req);
        boolean ok = json.contains("\"ok\":true") || json.contains("\"ok\": true");
        r.ok = ok;
        r.message = ok
            ? (enabled ? "Colonie réactivée." : "Colonie en pause : les unités sont relâchées.")
            : "Écrivain introuvable. Pose d'abord la colonie et attends qu'elle soit construite.";
        if(!ok) r.error = "ecrivain-introuvable";
        return r;
    }

    public static void unlockForTest(){
        UnlockableContent[] all = requiredContent(true);
        for(int i = 0; i < all.length; i++){
            try{
                all[i].unlock();
            }catch(Throwable t){
                Log.err("[colony-bridge] unlock @", all[i], t);
            }
        }
        // v160.8 : plus de hiddenBuildItems. On débloque aussi les unités Erekir/Serpulo de test.
        UnlockableContent[] extra = {
            UnitTypes.elude, UnitTypes.stell, UnitTypes.merui, UnitTypes.avert,
            UnitTypes.mono, UnitTypes.flare, UnitTypes.dagger
        };
        for(int i = 0; i < extra.length; i++){
            try{ extra[i].unlock(); }catch(Throwable ignored){}
        }
        try{
            if(Vars.state != null && Vars.state.getPlanet() != null){
                Blocks.microProcessor.shownPlanets.add(Vars.state.getPlanet());
                Blocks.memoryCell.shownPlanets.add(Vars.state.getPlanet());
                Blocks.logicProcessor.shownPlanets.add(Vars.state.getPlanet());
            }
        }catch(Throwable t){
            Log.err("[colony-bridge] shownPlanets test", t);
        }
        CoreBuild core = core();
        if(core != null && core.items != null){
            Item[] items = {
                Items.copper, Items.lead, Items.silicon, Items.graphite, Items.thorium, Items.coal,
                Items.beryllium, Items.tungsten, Items.oxide, Items.sand
            };
            for(int i = 0; i < items.length; i++){
                if(core.items.get(items[i]) < 2000){
                    core.items.set(items[i], 2000);
                }
            }
        }
        Log.info("[colony-bridge] déblocages de test + stocks appliqués.");
    }

    private static boolean testUnlock(){
        return envFlag("COLONY_TEST_UNLOCK");
    }

    private static boolean testSpawn(){
        return envFlag("COLONY_TEST_SPAWN") || envFlag("COLONY_TEST_AI");
    }

    static boolean forceMlog(){
        return "mlog".equalsIgnoreCase(deployMode);
    }

    static String deployMode = "auto";

    static void setDeployMode(String mode){
        deployMode = mode == null || mode.trim().isEmpty() ? "auto" : mode.trim().toLowerCase();
    }

    private static boolean envFlag(String key){
        try{
            String v = System.getenv(key);
            return v != null && ("1".equals(v.trim()) || "true".equalsIgnoreCase(v.trim()));
        }catch(Exception e){
            return false;
        }
    }

    private static CoreBuild core(){
        if(Vars.player != null && Vars.player.team() != null){
            CoreBuild c = Vars.player.team().core();
            if(c != null) return c;
        }
        if(Vars.player != null && Vars.player.team() != null && Vars.player.team().cores().size > 0){
            return Vars.player.team().cores().first();
        }
        return null;
    }

    /** Cherche un emplacement autour du cœur où tous les blocs du schéma se placent. */
    private static int[] findSpot(ColonySchematic.Built built, CoreBuild core, Team team){
        int cw = core.block.size;
        int cx = core.tileX();
        int cy = core.tileY();
        int originX = cx - cw / 2;
        int originY = cy - cw / 2;
        int margin = cw + 2;
        int[][] dirs = {
            {margin, 0}, {-built.width - 2, 0}, {0, margin}, {0, -built.height - 2},
            {margin, margin}, {margin, -built.height - 2},
            {-built.width - 2, margin}, {-built.width - 2, -built.height - 2}
        };
        for(int d = 0; d < dirs.length; d++){
            int x = originX + dirs[d][0];
            int y = originY + dirs[d][1];
            if(fits(built, x, y, team)) return new int[]{x, y};
        }
        // Spirale un peu plus large.
        for(int r = 2; r <= 24; r++){
            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    if(Math.abs(dx) != r && Math.abs(dy) != r) continue;
                    int x = originX + dx;
                    int y = originY + dy;
                    if(fits(built, x, y, team)) return new int[]{x, y};
                }
            }
        }
        return null;
    }

    private static boolean fits(ColonySchematic.Built built, int x, int y, Team team){
        if(x < 0 || y < 0) return false;
        if(Vars.world == null) return false;
        if(x + built.width >= Vars.world.width() || y + built.height >= Vars.world.height()) return false;
        Seq<BuildPlan> plans = Vars.schematics.toPlans(built.schematic, x, y);
        if(plans.size == 0) return false;
        for(int i = 0; i < plans.size; i++){
            BuildPlan p = plans.get(i);
            if(p.block == null) return false;
            if(!Build.validPlace(p.block, team, p.x, p.y, p.rotation)) return false;
        }
        return true;
    }

    private static String join(List<String> list){
        StringBuilder sb = new StringBuilder();
        for(int i = 0; i < list.size(); i++){
            if(i > 0) sb.append(", ");
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    public static String statusJson(){
        Result insp = inspect();
        boolean inGame = Vars.state != null && Vars.state.isGame();
        boolean paused = false;
        String stance = "";
        int threat = -1;
        if(inGame){
            // Lecture best-effort depuis le snapshot (déjà calculé ailleurs).
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"ok\":true");
        sb.append(",\"inGame\":").append(inGame);
        sb.append(",\"campaign\":").append(Vars.state != null && Vars.state.isCampaign());
        sb.append(",\"logicPreferred\":").append(insp.logic);
        sb.append(",\"missingUnlocks\":").append(Result.strings(insp.missingUnlocks));
        sb.append(",\"missingItems\":").append(Result.strings(insp.missingItems));
        if(Vars.state != null && Vars.state.rules != null){
            sb.append(",\"waves\":").append(Vars.state.rules.waves);
            sb.append(",\"attackMode\":").append(Vars.state.rules.attackMode);
            sb.append(",\"schematicsAllowed\":").append(Vars.state.rules.schematicsAllowed);
            sb.append(",\"fog\":").append(Vars.state.rules.fog);
            sb.append(",\"onlyDepositCore\":").append(Vars.state.rules.onlyDepositCore);
        }
        sb.append(",\"planet\":").append(StateSnapshot.quote(ColonyPlanet.name()));
        sb.append(",\"processorsBuildable\":").append(ColonyPlanet.processorsBuildable());
        sb.append(",\"campaignProcessorsBlocked\":").append(ColonyPlanet.campaignProcessorsBlocked());
        sb.append(",\"local\":").append(ColonyLocal.isLocal());
        sb.append(",\"driver\":").append(StateSnapshot.quote(ColonyControl.driver()));
        sb.append(",\"javaActive\":").append(ColonyControl.isActive());
        sb.append(",\"gameVersion\":").append(StateSnapshot.quote("160.8"));
        sb.append(",\"java\":").append(ColonyControl.statusJson());
        sb.append(",\"autopilot\":").append(ColonyAutopilot.statusJson());
        sb.append("}");
        return sb.toString();
    }
}
