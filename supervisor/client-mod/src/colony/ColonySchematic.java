package colony;

import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.Log;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Schémas de campagne, un par planète, sans Power Source (les processeurs
 * v146/v8 ne consomment pas d'énergie).
 * Serpulo : reine + mineurs Mono + essaim Flare + écrivain + 2 Memory Cells.
 * Erekir : reine + essaim Elude + essaim Stell + écrivain + 2 Memory Cells
 * (jamais de liaison des unités-cœur evoke/incite/emanate). En campagne
 * Erekir vanilla ces blocs ne sont pas constructibles (cuivre/plomb masqués).
 *
 * Disposition (origine = coin bas-gauche), tout tient dans 10 tuiles (portée Micro) :
 *
 *   [reine] [cell1] [cell2]     — Micro : 3×2
 *   [mineurs][flares][écrivain]
 *
 *   Variante Logic (reine/mineurs/flares en 2×2) : 6×4.
 */
public final class ColonySchematic{
    public static final String SCHEM_NAME = "Colonie IA";
    public static final String WRITER_STUB = "# colony-config-writer\nend\n";
    public static final String PAUSE_ON =
        "# colony-config-writer\nset v 1\nwrite v cell2 13\nend\n";
    public static final String PAUSE_OFF =
        "# colony-config-writer\nset v 0\nwrite v cell2 13\nend\n";

    private ColonySchematic(){
    }

    public static class Built{
        public final Schematic schematic;
        public final boolean logic;
        public final int width, height;
        public Built(Schematic schematic, boolean logic){
            this.schematic = schematic;
            this.logic = logic;
            this.width = schematic.width;
            this.height = schematic.height;
        }
    }

    /** Préfère le Logic Processor s'il est débloqué (campagne) ou en sandbox. */
    public static boolean preferLogic(){
        return unlocked(Blocks.logicProcessor) && ColonyPlanet.logicBuildable();
    }

    public static boolean unlocked(UnlockableContent c){
        try{
            return c.unlockedNow();
        }catch(Throwable t){
            return c.unlocked();
        }
    }

    public static Built buildPreferred(){
        return buildForPlanet(ColonyPlanet.detect(), preferLogic());
    }

    /** Serpulo par défaut (tests et schémas historiques). */
    public static Built build(boolean logic){
        return buildForPlanet(ColonyPlanet.SERPULO, logic);
    }

    public static Built buildForPlanet(int planet, boolean logic){
        boolean erekir = planet == ColonyPlanet.EREKIR;
        // Sur Erekir le Logic Processor exige aussi thorium + plomb : Micro seulement si Logic injouable.
        if(erekir && !ColonyPlanet.logicBuildable()){
            logic = false;
        }
        String queen = loadMlog("reine-cerveau.mlog");
        String workersA, workersB;
        if(erekir){
            workersA = loadMlog("essaim-elude.mlog");
            workersB = loadMlog("essaim-stell.mlog");
        }else{
            workersA = loadMlog("mineurs-mono.mlog");
            workersB = loadMlog("essaim-flare.mlog");
        }
        if(queen == null || workersA == null || workersB == null){
            throw new IllegalStateException("mlog introuvables dans le jar (mlog/*.mlog)");
        }
        String miners = workersA;
        String flares = workersB;

        Seq<Stile> tiles = new Seq<>();
        Block proc = logic ? Blocks.logicProcessor : Blocks.microProcessor;
        int ps = proc.size; // 2 ou 1

        // Ancres (coin bas-gauche des blocs 2×2).
        int queenX = 0, queenY = ps;
        int cell1X = ps, cell1Y = ps + (ps > 1 ? 0 : 0);
        int cell2X = ps + 1, cell2Y = cell1Y;
        int minersX = 0, minersY = 0;
        int flaresX = ps, flaresY = 0;
        int writerX = ps * 2, writerY = 0;
        // Pour logic 2×2 : reine (0,2) 2×2, cell1 (2,2), cell2 (3,2),
        // mineurs (0,0) 2×2, flares (2,0) 2×2, écrivain micro (4,0).
        if(logic){
            queenX = 0; queenY = 2;
            cell1X = 2; cell1Y = 2;
            cell2X = 3; cell2Y = 2;
            minersX = 0; minersY = 0;
            flaresX = 2; flaresY = 0;
            writerX = 4; writerY = 0;
        }

        tiles.add(stile(proc, queenX, queenY, codeConfig(queen, queenX, queenY, cell1X, cell1Y, cell2X, cell2Y)));
        tiles.add(stile(Blocks.memoryCell, cell1X, cell1Y, null));
        tiles.add(stile(Blocks.memoryCell, cell2X, cell2Y, null));
        tiles.add(stile(proc, minersX, minersY, codeConfig(miners, minersX, minersY, cell1X, cell1Y, cell2X, cell2Y)));
        tiles.add(stile(proc, flaresX, flaresY, codeConfig(flares, flaresX, flaresY, cell1X, cell1Y, cell2X, cell2Y)));
        tiles.add(stile(Blocks.microProcessor, writerX, writerY, codeConfig(WRITER_STUB, writerX, writerY, cell1X, cell1Y, cell2X, cell2Y)));

        int maxX = 0, maxY = 0;
        for(int i = 0; i < tiles.size; i++){
            Stile s = tiles.get(i);
            maxX = Math.max(maxX, s.x + s.block.size - 1);
            maxY = Math.max(maxY, s.y + s.block.size - 1);
        }
        StringMap tags = new StringMap();
        tags.put("name", SCHEM_NAME);
        String planetName = erekir ? "Erekir" : "Serpulo";
        tags.put("name", erekir ? SCHEM_NAME + " (Erekir)" : SCHEM_NAME + " (Serpulo)");
        tags.put("description", logic
            ? "Colonie IA " + planetName + " (Logic Processor). Sans Power Source."
            : "Colonie IA " + planetName + " (Micro Processor). Sans Power Source.");
        Schematic schem = new Schematic(tiles, tags, maxX + 1, maxY + 1);
        return new Built(schem, logic);
    }

    private static Stile stile(Block block, int x, int y, Object config){
        return new Stile(block, x, y, config, (byte)0);
    }

    private static byte[] codeConfig(String code, int procX, int procY, int cell1X, int cell1Y, int cell2X, int cell2Y){
        Seq<LogicLink> links = new Seq<>();
        links.add(new LogicLink(cell1X - procX, cell1Y - procY, "cell1", true));
        links.add(new LogicLink(cell2X - procX, cell2Y - procY, "cell2", true));
        return LogicBlock.compress(code, links);
    }

    public static String loadMlog(String name){
        String[] paths = {
            "/mlog/" + name,
            "mlog/" + name,
            "/" + name
        };
        for(String path : paths){
            InputStream in = ColonySchematic.class.getResourceAsStream(path);
            if(in == null && path.startsWith("/")){
                in = ColonySchematic.class.getResourceAsStream(path.substring(1));
            }
            if(in != null){
                try{
                    return readUtf8(in);
                }catch(Exception e){
                    Log.err("[colony-bridge] lecture @ échouée", path, e);
                }
            }
        }
        // Développement : fichiers à côté du projet, si le jeu tourne depuis le dépôt.
        try{
            if(Vars.mods != null && Vars.mods.getMod(ColonyBridgeMod.class) != null){
                Fi root = Vars.mods.getMod(ColonyBridgeMod.class).root;
                Fi f = root.child("mlog").child(name);
                if(f.exists()) return f.readString();
            }
        }catch(Throwable ignored){
        }
        return null;
    }

    private static String readUtf8(InputStream in) throws Exception{
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while((n = in.read(buf)) >= 0){
            out.write(buf, 0, n);
        }
        in.close();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    public static String requirementsText(Schematic schem){
        StringBuilder sb = new StringBuilder();
        ItemStack[] stacks = schem.requirements().toArray();
        for(int i = 0; i < stacks.length; i++){
            if(i > 0) sb.append(", ");
            sb.append(stacks[i].amount).append(" ").append(stacks[i].item.localizedName);
        }
        return sb.toString();
    }

    /** Enregistre le schéma dans le menu Schémas du joueur (une seule fois). */
    public static void registerInMenu(){
        registerOne(ColonyPlanet.SERPULO, false);
        registerOne(ColonyPlanet.SERPULO, true);
        registerOne(ColonyPlanet.EREKIR, false);
    }

    private static void registerOne(int planet, boolean logic){
        try{
            Built built = buildForPlanet(planet, logic);
            String name = built.schematic.name();
            Seq<Schematic> all = Vars.schematics.all();
            for(int i = 0; i < all.size; i++){
                if(name.equals(all.get(i).name())){
                    return;
                }
            }
            Vars.schematics.add(built.schematic);
            Log.info("[colony-bridge] schéma « @ » ajouté au menu Schémas.", name);
        }catch(Exception e){
            Log.err("[colony-bridge] impossible d'enregistrer le schéma", e);
        }
    }
}
