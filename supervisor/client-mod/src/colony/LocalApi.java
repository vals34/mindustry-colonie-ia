package colony;

import arc.Core;
import arc.util.Log;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import mindustry.Vars;
import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * API HTTP/JSON liée à l'interface locale uniquement.
 * GET  /health  — liveness
 * GET  /state   — état structuré (cœur, stocks, unités visibles, Memory Cells)
 * POST /orders  — reconfigure le processeur écrivain (code mlog set/write)
 * GET  /colony  — déblocages, mode campagne, posture
 * POST /colony/deploy  — pose le schéma près du cœur
 * POST /colony/enable  — {"enabled":true|false} pause/reprise via cell2[13]
 */
public class LocalApi{
    private final String bind;
    private final int port;
    private HttpServer server;

    public LocalApi(String bind, int port){
        this.bind = bind;
        this.port = port;
    }

    public void start() throws IOException{
        InetSocketAddress addr = new InetSocketAddress(bind, port);
        server = HttpServer.create(addr, 0);
        server.createContext("/health", this::health);
        server.createContext("/state", this::state);
        server.createContext("/orders", this::orders);
        server.createContext("/colony", this::colonyGet);
        server.createContext("/colony/deploy", this::colonyDeploy);
        server.createContext("/colony/enable", this::colonyEnable);
        server.createContext("/colony/schematic", this::colonySchematic);
        server.setExecutor(Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "colony-bridge-http");
            t.setDaemon(true);
            return t;
        }));
        server.start();
    }

    public void stop(){
        if(server != null) server.stop(0);
    }

    private void health(HttpExchange ex) throws IOException{
        if(!"GET".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        send(ex, 200, "{\"ok\":true,\"service\":\"colony-bridge\",\"bind\":\"" + bind + "\",\"port\":" + port + "}");
    }

    private void state(HttpExchange ex) throws IOException{
        if(!"GET".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        try{
            String json = runOnGameThread(StateSnapshot::capture);
            send(ex, 200, json);
        }catch(Exception e){
            Log.err("[colony-bridge] /state", e);
            send(ex, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    private void orders(HttpExchange ex) throws IOException{
        if(!"POST".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        String body = new String(readAll(ex.getRequestBody()), StandardCharsets.UTF_8);
        try{
            OrderRequest req = OrderRequest.parse(body);
            String json = runOnGameThread(() -> ConfigWriter.apply(req));
            send(ex, 200, json);
        }catch(IllegalArgumentException e){
            send(ex, 400, "{\"ok\":false,\"error\":" + StateSnapshot.quote(e.getMessage()) + "}");
        }catch(Exception e){
            Log.err("[colony-bridge] /orders", e);
            send(ex, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    private void colonyGet(HttpExchange ex) throws IOException{
        if(!"GET".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        try{
            String json = runOnGameThread(ColonyDeploy::statusJson);
            send(ex, 200, json);
        }catch(Exception e){
            Log.err("[colony-bridge] /colony", e);
            send(ex, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    private void colonyDeploy(HttpExchange ex) throws IOException{
        if(!"POST".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        final String body = new String(readAll(ex.getRequestBody()), StandardCharsets.UTF_8);
        try{
            String json = runOnGameThread(() -> {
                String mode = "auto";
                String b = body == null ? "" : body.toLowerCase().replace(" ", "");
                if(b.contains("\"mode\":\"mlog\"") || b.contains("\"processors\":true")) mode = "mlog";
                if(b.contains("\"mode\":\"java\"")) mode = "java";
                ColonyDeploy.setDeployMode(mode);
                try{
                    return ColonyDeploy.deploy().toJson();
                }finally{
                    ColonyDeploy.setDeployMode("auto");
                }
            });
            send(ex, 200, json);
        }catch(Exception e){
            Log.err("[colony-bridge] /colony/deploy", e);
            send(ex, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    private void colonyEnable(HttpExchange ex) throws IOException{
        if(!"POST".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        String body = new String(readAll(ex.getRequestBody()), java.nio.charset.StandardCharsets.UTF_8);
        final boolean enabled = !body.contains("\"enabled\":false") && !body.contains("\"enabled\": false");
        try{
            String json = runOnGameThread(() -> ColonyDeploy.setEnabled(enabled).toJson());
            send(ex, 200, json);
        }catch(Exception e){
            Log.err("[colony-bridge] /colony/enable", e);
            send(ex, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    private void colonySchematic(HttpExchange ex) throws IOException{
        if(!"GET".equalsIgnoreCase(ex.getRequestMethod())){
            send(ex, 405, "{\"ok\":false,\"error\":\"method\"}");
            return;
        }
        try{
            String json = runOnGameThread(() -> {
                ColonySchematic.Built built = ColonySchematic.buildPreferred();
                String b64 = mindustry.Vars.schematics.writeBase64(built.schematic);
                return "{\"ok\":true,\"logic\":" + built.logic
                    + ",\"width\":" + built.width
                    + ",\"height\":" + built.height
                    + ",\"name\":" + StateSnapshot.quote(ColonySchematic.SCHEM_NAME)
                    + ",\"requirements\":" + StateSnapshot.quote(ColonySchematic.requirementsText(built.schematic))
                    + ",\"base64\":" + StateSnapshot.quote(b64)
                    + "}";
            });
            send(ex, 200, json);
        }catch(Exception e){
            Log.err("[colony-bridge] /colony/schematic", e);
            send(ex, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    private static String runOnGameThread(Producer producer) throws Exception{
        if(Core.app == null){
            return producer.produce();
        }
        FutureTask<String> task = new FutureTask<>(producer::produce);
        Core.app.post(task);
        return task.get(5, TimeUnit.SECONDS);
    }

    private static void send(HttpExchange ex, int code, String body) throws IOException{
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try(OutputStream os = ex.getResponseBody()){
            os.write(bytes);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException{
        byte[] buf = new byte[4096];
        int n;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while((n = in.read(buf)) >= 0){
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    interface Producer{
        String produce() throws Exception;
    }
}
