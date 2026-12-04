package colony;

import arc.Core;
import arc.util.Log;
import mindustry.Vars;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * API HTTP/JSON sur 127.0.0.1 seulement.
 * Serveur écrit avec {@link ServerSocket} ({@code java.base}) : le JRE itch.io
 * ne fournit pas {@code jdk.httpserver}, et un {@code NoClassDefFoundError}
 * ne doit jamais empêcher le chargement du mod.
 *
 * GET  /health  — liveness
 * GET  /state   — état structuré
 * POST /orders  — reconfigure le processeur écrivain
 * GET  /colony  — déblocages, campagne, pilotage
 * POST /colony/deploy  — pose le schéma ou active l'IA d'unités
 * POST /colony/enable  — {"enabled":true|false} pause / reprise
 * POST /colony/autopilot — {"enabled":true|false} gestion complète hors ligne
 * POST /colony/alpha — {"enabled":true|false} autorise Alpha/Evoke au lancement
 * GET  /colony/schematic
 * GET  /panel/state   — état résumé pour la fenêtre externe (+ battement de cœur)
 * POST /panel/action  — {"action":"deploy|manage|core|pause|resume|ingame|auto-on|auto-off"}
 * POST /panel/bye     — la fenêtre externe se ferme
 */
public class LocalApi{
    private final String bind;
    private final int port;
    private volatile boolean running;
    private ServerSocket socket;
    private Thread thread;

    public LocalApi(String bind, int port){
        this.bind = bind;
        this.port = port;
    }

    public void start() throws IOException{
        if(running) return;
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(InetAddress.getByName(bind), port));
        ss.setSoTimeout(400);
        this.socket = ss;
        running = true;
        thread = new Thread(this::loop, "colony-bridge-http");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop(){
        running = false;
        ServerSocket ss = socket;
        if(ss != null){
            try{
                ss.close();
            }catch(IOException ignored){
            }
        }
        Thread t = thread;
        if(t != null){
            t.interrupt();
        }
    }

    public int port(){
        return port;
    }

    private void loop(){
        while(running){
            ServerSocket ss = socket;
            if(ss == null || ss.isClosed()) break;
            try{
                Socket client = ss.accept();
                try{
                    handle(client);
                }catch(Exception e){
                    Log.err("[colony-bridge] requête locale", e);
                }finally{
                    try{
                        client.close();
                    }catch(IOException ignored){
                    }
                }
            }catch(SocketTimeoutException ignored){
            }catch(IOException e){
                if(running){
                    Log.err("[colony-bridge] accept", e);
                }
            }
        }
    }

    private void handle(Socket client) throws IOException{
        client.setSoTimeout(4000);
        InputStream in = client.getInputStream();
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int prev = 0, prev2 = 0, prev3 = 0;
        while(head.size() < 65536){
            int b = in.read();
            if(b < 0) break;
            head.write(b);
            if(prev3 == '\r' && prev2 == '\n' && prev == '\r' && b == '\n') break;
            prev3 = prev2;
            prev2 = prev;
            prev = b;
        }
        String header = head.toString(StandardCharsets.UTF_8);
        int cut = header.indexOf("\r\n\r\n");
        String headText = cut >= 0 ? header.substring(0, cut) : header;
        String[] lines = headText.split("\r\n");
        if(lines.length == 0 || lines[0].isEmpty()){
            writeResponse(client, 400, "{\"ok\":false,\"error\":\"bad-request\"}");
            return;
        }
        String[] req = lines[0].split(" ");
        if(req.length < 2){
            writeResponse(client, 400, "{\"ok\":false,\"error\":\"bad-request\"}");
            return;
        }
        String method = req[0].toUpperCase(Locale.ROOT);
        String path = req[1];
        int q = path.indexOf('?');
        if(q >= 0) path = path.substring(0, q);
        int contentLength = 0;
        for(int i = 1; i < lines.length; i++){
            String line = lines[i];
            int colon = line.indexOf(':');
            if(colon <= 0) continue;
            String name = line.substring(0, colon).trim();
            String value = line.substring(colon + 1).trim();
            if("Content-Length".equalsIgnoreCase(name)){
                try{
                    contentLength = Integer.parseInt(value);
                }catch(NumberFormatException ignored){
                }
            }
        }
        if(contentLength < 0 || contentLength > 1_000_000){
            writeResponse(client, 413, "{\"ok\":false,\"error\":\"body\"}");
            return;
        }
        byte[] bodyBytes = new byte[contentLength];
        int got = 0;
        while(got < contentLength){
            int n = in.read(bodyBytes, got, contentLength - got);
            if(n < 0) break;
            got += n;
        }
        String body = new String(bodyBytes, 0, got, StandardCharsets.UTF_8);
        route(client, method, path, body);
    }

    private void route(Socket client, String method, String path, String body) throws IOException{
        try{
            if("/health".equals(path)){
                if(!"GET".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                writeResponse(client, 200, "{\"ok\":true,\"service\":\"colony-bridge\",\"bind\":\"" + bind + "\",\"port\":" + port + ",\"http\":\"serversocket\"}");
                return;
            }
            if("/state".equals(path)){
                if(!"GET".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                writeResponse(client, 200, runOnGameThread(StateSnapshot::capture));
                return;
            }
            if("/orders".equals(path)){
                if(!"POST".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                OrderRequest req = OrderRequest.parse(body);
                writeResponse(client, 200, runOnGameThread(() -> ConfigWriter.apply(req)));
                return;
            }
            if("/colony".equals(path)){
                if(!"GET".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                writeResponse(client, 200, runOnGameThread(ColonyDeploy::statusJson));
                return;
            }
            if("/colony/deploy".equals(path)){
                if(!"POST".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                final String b = body == null ? "" : body;
                writeResponse(client, 200, runOnGameThread(() -> {
                    String mode = "auto";
                    String flat = b.toLowerCase(Locale.ROOT).replace(" ", "");
                    if(flat.contains("\"mode\":\"mlog\"") || flat.contains("\"processors\":true")) mode = "mlog";
                    if(flat.contains("\"mode\":\"java\"")) mode = "java";
                    ColonyDeploy.setDeployMode(mode);
                    try{
                        return ColonyDeploy.deploy().toJson();
                    }finally{
                        ColonyDeploy.setDeployMode("auto");
                    }
                }));
                return;
            }
            if("/colony/enable".equals(path)){
                if(!"POST".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                final boolean enabled = enabledFlag(body, true);
                writeResponse(client, 200, runOnGameThread(() -> ColonyDeploy.setEnabled(enabled).toJson()));
                return;
            }
            if("/colony/autopilot".equals(path)){
                if(!"POST".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                final boolean enabled = enabledFlag(body, true);
                writeResponse(client, 200, runOnGameThread(() -> ColonyAutopilot.setFull(enabled).toJson()));
                return;
            }
            if("/colony/alpha".equals(path)){
                if(!"POST".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                final boolean enabled = enabledFlag(body, true);
                writeResponse(client, 200, runOnGameThread(() -> {
                    if(enabled == ColonyAutopilot.alphaAllowed()){
                        return ColonyAutopilot.statusJson();
                    }
                    return ColonyAutopilot.toggleAlpha().toJson();
                }));
                return;
            }
            if("/panel/state".equals(path)){
                if(!"GET".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                ColonyHud.panelHeartbeat();
                writeResponse(client, 200, runOnGameThread(ColonyHud::panelJson));
                return;
            }
            if("/panel/action".equals(path)){
                if(!"POST".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                ColonyHud.panelHeartbeat();
                final String action = actionName(body);
                writeResponse(client, 200, runOnGameThread(() -> ColonyHud.panelAction(action)));
                return;
            }
            if("/panel/bye".equals(path)){
                ColonyHud.panelBye();
                writeResponse(client, 200, "{\"ok\":true}");
                return;
            }
            if("/colony/schematic".equals(path)){
                if(!"GET".equals(method)){
                    writeResponse(client, 405, "{\"ok\":false,\"error\":\"method\"}");
                    return;
                }
                writeResponse(client, 200, runOnGameThread(() -> {
                    ColonySchematic.Built built = ColonySchematic.buildPreferred();
                    String b64 = Vars.schematics.writeBase64(built.schematic);
                    return "{\"ok\":true,\"logic\":" + built.logic
                        + ",\"width\":" + built.width
                        + ",\"height\":" + built.height
                        + ",\"name\":" + StateSnapshot.quote(ColonySchematic.SCHEM_NAME)
                        + ",\"requirements\":" + StateSnapshot.quote(ColonySchematic.requirementsText(built.schematic))
                        + ",\"base64\":" + StateSnapshot.quote(b64)
                        + "}";
                }));
                return;
            }
            writeResponse(client, 404, "{\"ok\":false,\"error\":\"not-found\"}");
        }catch(IllegalArgumentException e){
            writeResponse(client, 400, "{\"ok\":false,\"error\":" + StateSnapshot.quote(e.getMessage()) + "}");
        }catch(Exception e){
            Log.err("[colony-bridge] " + path, e);
            writeResponse(client, 500, "{\"ok\":false,\"error\":" + StateSnapshot.quote(String.valueOf(e.getMessage())) + "}");
        }
    }

    /** Lit {"action":"..."} sans dépendance JSON. */
    static String actionName(String body){
        if(body == null) throw new IllegalArgumentException("action manquante");
        String flat = body.replace(" ", "");
        int i = flat.indexOf("\"action\":\"");
        if(i < 0) throw new IllegalArgumentException("action manquante");
        int start = i + 10;
        int end = flat.indexOf('"', start);
        if(end < 0) throw new IllegalArgumentException("action manquante");
        String a = flat.substring(start, end).toLowerCase(Locale.ROOT);
        if(!a.matches("[a-z-]{1,20}")) throw new IllegalArgumentException("action invalide");
        return a;
    }

    static boolean enabledFlag(String body, boolean defaultValue){
        if(body == null) return defaultValue;
        String flat = body.toLowerCase(Locale.ROOT).replace(" ", "");
        if(flat.contains("\"enabled\":false")) return false;
        if(flat.contains("\"enabled\":true")) return true;
        return defaultValue;
    }

    private static String runOnGameThread(Producer producer) throws Exception{
        if(Core.app == null){
            return producer.produce();
        }
        FutureTask<String> task = new FutureTask<>(producer::produce);
        Core.app.post(task);
        return task.get(8, TimeUnit.SECONDS);
    }

    private static void writeResponse(Socket client, int code, String body) throws IOException{
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String reason = code == 200 ? "OK" : code == 400 ? "Bad Request" : code == 404 ? "Not Found" : code == 405 ? "Method Not Allowed" : code == 413 ? "Payload Too Large" : "Error";
        String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
            + "Content-Type: application/json; charset=utf-8\r\n"
            + "Content-Length: " + bytes.length + "\r\n"
            + "Cache-Control: no-store\r\n"
            + "Connection: close\r\n\r\n";
        OutputStream os = client.getOutputStream();
        os.write(head.getBytes(StandardCharsets.US_ASCII));
        os.write(bytes);
        os.flush();
    }

    interface Producer{
        String produce() throws Exception;
    }
}
