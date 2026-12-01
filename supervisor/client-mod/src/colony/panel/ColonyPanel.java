package colony.panel;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Fenêtre externe «Colonie IA» : petite application Swing (aucune dépendance)
 * qui lit l'état du mod et envoie les boutons via l'API locale
 * http://127.0.0.1:8742 (GET /panel/state, POST /panel/action).
 *
 * Lancement : java -cp colony-bridge.jar colony.panel.ColonyPanel [--port 8742] [--with-game]
 * --with-game : se ferme toute seule quand le jeu n'est plus joignable.
 */
public final class ColonyPanel{
    // Catppuccin Mocha
    static final Color BASE = new Color(0x1e1e2e);
    static final Color MANTLE = new Color(0x181825);
    static final Color SURFACE0 = new Color(0x313244);
    static final Color SURFACE1 = new Color(0x45475a);
    static final Color TEXT = new Color(0xcdd6f4);
    static final Color SUBTEXT = new Color(0xa6adc8);
    static final Color OVERLAY = new Color(0x7f849c);
    static final Color GREEN = new Color(0xa6e3a1);
    static final Color YELLOW = new Color(0xf9e2af);
    static final Color RED = new Color(0xf38ba8);
    static final Color BLUE = new Color(0x89b4fa);
    static final Color PEACH = new Color(0xfab387);

    private final String base;
    private final boolean withGame;
    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "colonie-ia-http");
        t.setDaemon(true);
        return t;
    });

    private JFrame frame;
    private Dot dot;
    private JLabel stateLabel;
    private JTextArea status;
    private JTextArea details;
    private JTextArea message;
    private JPanel itemsPanel;
    private JButton coreBtn, ingameBtn;
    private final List<JButton> actionButtons = new ArrayList<>();
    private JCheckBox autoBox;
    private boolean updatingAuto;

    private long lastOk;
    private boolean everConnected;
    private final long startedAt = System.currentTimeMillis();

    ColonyPanel(int port, boolean withGame){
        this.base = "http://127.0.0.1:" + port;
        this.withGame = withGame;
    }

    public static void main(String[] args){
        int port = 8742;
        boolean withGame = false;
        String env = System.getenv("COLONY_API_PORT");
        if(env != null && env.trim().matches("\\d+")) port = Integer.parseInt(env.trim());
        for(int i = 0; i < args.length; i++){
            if("--port".equals(args[i]) && i + 1 < args.length) port = Integer.parseInt(args[++i]);
            else if("--with-game".equals(args[i])) withGame = true;
        }
        if(GraphicsEnvironment.isHeadless()){
            System.err.println("Colonie IA : pas d'écran disponible (mode headless).");
            System.exit(2);
        }
        ColonyPanel p = new ColonyPanel(port, withGame);
        SwingUtilities.invokeLater(p::build);
    }

    // ------------------------------------------------------------------ UI

    private void build(){
        frame = new JFrame("Colonie IA");
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter(){
            @Override
            public void windowClosing(WindowEvent e){
                close();
            }
        });
        frame.setAlwaysOnTop(true);
        // Ne jamais prendre le clavier au jeu : les boutons restent cliquables,
        // mais ZQSD / WASD continuent d'aller à Mindustry.
        frame.setAutoRequestFocus(false);
        frame.setFocusableWindowState(false);
        try{
            frame.setType(Window.Type.UTILITY);
        }catch(Throwable ignored){
        }

        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBackground(BASE);
        root.setBorder(new EmptyBorder(10, 12, 10, 12));

        // Haut (fixe) : en-tête, boutons, dernier message.
        JPanel north = new JPanel();
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        north.setBackground(BASE);

        JPanel head = row();
        dot = new Dot();
        head.add(dot);
        head.add(Box.createHorizontalStrut(8));
        JLabel title = new JLabel("Colonie IA");
        title.setForeground(TEXT);
        title.setFont(font(Font.BOLD, 15f));
        head.add(title);
        head.add(Box.createHorizontalGlue());
        stateLabel = new JLabel("connexion…");
        stateLabel.setForeground(SUBTEXT);
        stateLabel.setFont(font(Font.PLAIN, 12f));
        head.add(stateLabel);
        north.add(head);
        north.add(Box.createVerticalStrut(8));

        JPanel buttons = new JPanel(new GridLayout(2, 3, 6, 6));
        buttons.setBackground(BASE);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttons.add(button("Poser", "deploy", BLUE, "Pilote les unités déjà là (jamais Alpha)."));
        buttons.add(button("Gérer", "manage", GREEN, "Construit et gère la base, hors ligne."));
        coreBtn = button("Cœur", "core", PEACH, "Prête Alpha / Evoke au lancement, puis le rend.");
        buttons.add(coreBtn);
        buttons.add(button("Pause", "pause", YELLOW, "Met la colonie en pause et rend Alpha."));
        buttons.add(button("Activer", "resume", GREEN, "Reprend après une pause."));
        ingameBtn = button("En jeu", "ingame", SUBTEXT, "Affiche ou masque le panneau dans le jeu.");
        buttons.add(ingameBtn);
        buttons.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
        north.add(buttons);
        north.add(Box.createVerticalStrut(8));

        message = area(12f, BLUE);
        north.add(card(message));
        root.add(north, BorderLayout.NORTH);

        // Centre (défile si besoin) : état, ressources, détails.
        WidthPanel center = new WidthPanel();
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
        center.setBackground(BASE);
        status = area(13f, TEXT);
        center.add(card(status));
        center.add(Box.createVerticalStrut(6));
        itemsPanel = new JPanel(new GridLayout(0, 3, 6, 2)){
            @Override
            public Dimension getMaximumSize(){
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        itemsPanel.setBackground(MANTLE);
        itemsPanel.setBorder(new EmptyBorder(6, 8, 6, 8));
        itemsPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        center.add(itemsPanel);
        center.add(Box.createVerticalStrut(6));
        details = area(12f, SUBTEXT);
        center.add(card(details));
        center.add(Box.createVerticalGlue());
        JScrollPane scroll = new JScrollPane(center,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(BASE);
        scroll.getVerticalScrollBar().setUnitIncrement(14);
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        scroll.getVerticalScrollBar().setBackground(BASE);
        root.add(scroll, BorderLayout.CENTER);

        JPanel foot = row();
        JCheckBox top = check("Au-dessus", true);
        top.addActionListener(e -> frame.setAlwaysOnTop(top.isSelected()));
        foot.add(top);
        foot.add(Box.createHorizontalStrut(10));
        autoBox = check("Ouvrir avec le jeu", true);
        autoBox.addActionListener(e -> {
            if(updatingAuto) return;
            act(autoBox.isSelected() ? "auto-on" : "auto-off");
        });
        foot.add(autoBox);
        foot.add(Box.createHorizontalGlue());
        root.add(foot, BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.getContentPane().setPreferredSize(new Dimension(360, 520));
        frame.setMinimumSize(new Dimension(300, 320));
        frame.pack();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setLocation(screen.x + screen.width - frame.getWidth() - 24, screen.y + 60);
        frame.setVisible(true);

        status.setText("Recherche du jeu sur " + base + "…");
        setConnected(false);
        io.scheduleWithFixedDelay(this::poll, 0, 1000, TimeUnit.MILLISECONDS);
    }

    private static Font font(int style, float size){
        return new Font(Font.SANS_SERIF, style, 12).deriveFont(size);
    }

    private static JPanel row(){
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
        p.setBackground(BASE);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private static JTextArea area(float size, Color fg){
        JTextArea a = new JTextArea();
        a.setEditable(false);
        a.setFocusable(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setOpaque(false);
        a.setForeground(fg);
        a.setFont(font(Font.PLAIN, size));
        a.setBorder(null);
        // setText ne doit pas faire défiler la zone vers le bas.
        ((javax.swing.text.DefaultCaret)a.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        return a;
    }

    private static JComponent card(JTextArea a){
        JPanel p = new JPanel(new BorderLayout()){
            @Override
            public Dimension getMaximumSize(){
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        p.setBackground(MANTLE);
        p.setBorder(new EmptyBorder(6, 8, 6, 8));
        p.add(a, BorderLayout.CENTER);
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private JCheckBox check(String text, boolean sel){
        JCheckBox c = new JCheckBox(text, sel);
        c.setBackground(BASE);
        c.setForeground(SUBTEXT);
        c.setFocusPainted(false);
        c.setFont(font(Font.PLAIN, 12f));
        return c;
    }

    private JButton button(String text, String action, Color accent, String tip){
        JButton b = new JButton(text);
        b.setUI(new BasicButtonUI());
        b.setBackground(SURFACE0);
        b.setForeground(accent);
        b.setFont(font(Font.BOLD, 13f));
        b.setFocusPainted(false);
        b.setToolTipText(tip);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(SURFACE1, 1), new EmptyBorder(7, 6, 7, 6)));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addMouseListener(new MouseAdapter(){
            @Override
            public void mouseEntered(MouseEvent e){
                if(b.isEnabled()) b.setBackground(SURFACE1);
            }

            @Override
            public void mouseExited(MouseEvent e){
                b.setBackground(SURFACE0);
            }
        });
        b.addActionListener(e -> act(action));
        actionButtons.add(b);
        return b;
    }

    /** Panneau qui suit la largeur de la vue (texte coupé, pas de défilement horizontal). */
    static final class WidthPanel extends JPanel implements Scrollable{
        @Override
        public Dimension getPreferredScrollableViewportSize(){
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d){
            return 14;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d){
            return Math.max(14, r.height - 20);
        }

        @Override
        public boolean getScrollableTracksViewportWidth(){
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight(){
            return false;
        }
    }

    /** Point d'état rond. */
    static final class Dot extends JComponent{
        Color color = OVERLAY;

        Dot(){
            Dimension d = new Dimension(14, 14);
            setPreferredSize(d);
            setMaximumSize(d);
            setMinimumSize(d);
        }

        @Override
        protected void paintComponent(Graphics g){
            Graphics2D g2 = (Graphics2D)g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillOval(1, 1, 12, 12);
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ réseau

    private void poll(){
        try{
            String json = http("GET", "/panel/state", null);
            Map<String, Object> st = Json.object(json);
            lastOk = System.currentTimeMillis();
            everConnected = true;
            SwingUtilities.invokeLater(() -> apply(st));
        }catch(Exception e){
            long now = System.currentTimeMillis();
            if(withGame){
                long since = everConnected ? now - lastOk : now - startedAt;
                if(since > (everConnected ? 10000L : 90000L)){
                    System.exit(0);
                }
            }
            SwingUtilities.invokeLater(() -> {
                setConnected(false);
                status.setText("Jeu non détecté sur " + base + ".\nLance Mindustry avec le mod Colonie IA ; la fenêtre se reconnecte toute seule.");
                details.setText("");
                itemsPanel.removeAll();
                itemsPanel.setVisible(false);
                frame.revalidate();
            });
        }
    }

    private void act(String action){
        for(JButton b : actionButtons) b.setEnabled(false);
        io.execute(() -> {
            String msg;
            Map<String, Object> st = null;
            try{
                Map<String, Object> r = Json.object(http("POST", "/panel/action", "{\"action\":\"" + action + "\"}"));
                msg = Json.str(r.get("message"));
                Object s = r.get("state");
                if(s instanceof Map) st = cast(s);
                if(r.get("error") != null) msg = Json.str(r.get("error"));
            }catch(Exception e){
                msg = "Le jeu ne répond pas : " + e.getMessage();
            }
            final String m = msg;
            final Map<String, Object> fst = st;
            SwingUtilities.invokeLater(() -> {
                for(JButton b : actionButtons) b.setEnabled(true);
                if(fst != null) apply(fst);
                if(m != null && !m.isEmpty()) message.setText(m);
            });
        });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object o){
        return (Map<String, Object>)o;
    }

    private void apply(Map<String, Object> st){
        setConnected(true);
        boolean inGame = Json.bool(st.get("inGame"));
        boolean active = Json.bool(st.get("active"));
        boolean paused = Json.bool(st.get("paused"));
        dot.color = !inGame ? OVERLAY : paused ? YELLOW : active ? GREEN : OVERLAY;
        dot.repaint();
        String ver = Json.str(st.get("version"));
        stateLabel.setText((!inGame ? "hors partie" : paused ? "en pause" : active ? "actif" : "inactif")
            + (ver.isEmpty() ? "" : "  ·  v" + ver));
        stateLabel.setForeground(!inGame ? SUBTEXT : paused ? YELLOW : active ? GREEN : SUBTEXT);
        status.setText(Json.str(st.get("status")));
        details.setText(Json.str(st.get("details")));
        String msg = Json.str(st.get("message"));
        double age = Json.num(st.get("messageAgeMs"));
        if(!msg.isEmpty() && age >= 0 && age < 60000) message.setText(msg);
        else if(message.getText().isEmpty()) message.setText("Aucun message récent.");
        boolean alpha = Json.bool(st.get("alphaAllowed"));
        String unit = Json.str(st.get("coreUnit"));
        coreBtn.setText(alpha ? "Cœur ON" : "Cœur");
        coreBtn.setToolTipText("Prête " + (unit.isEmpty() ? "Alpha" : unit) + " au lancement, puis le rend.");
        ingameBtn.setText(Json.bool(st.get("ingamePanel")) ? "Masquer" : "En jeu");
        updatingAuto = true;
        autoBox.setSelected(Json.bool(st.get("autoLaunch")));
        updatingAuto = false;

        itemsPanel.removeAll();
        Object items = st.get("items");
        if(items instanceof List && !((List<?>)items).isEmpty()){
            itemsPanel.add(cell("Ressource", OVERLAY, SwingConstants.LEFT));
            itemsPanel.add(cell("Cœur", OVERLAY, SwingConstants.RIGHT));
            itemsPanel.add(cell("/min", OVERLAY, SwingConstants.RIGHT));
            for(Object o : (List<?>)items){
                if(!(o instanceof Map)) continue;
                Map<String, Object> it = cast(o);
                itemsPanel.add(cell(Json.str(it.get("name")), TEXT, SwingConstants.LEFT));
                itemsPanel.add(cell(String.valueOf((long)Json.num(it.get("stock"))), TEXT, SwingConstants.RIGHT));
                long pm = (long)Json.num(it.get("perMin"));
                itemsPanel.add(cell(pm == 0 ? "–" : (pm > 0 ? "+" : "") + pm, pm > 0 ? GREEN : pm < 0 ? RED : OVERLAY, SwingConstants.RIGHT));
            }
            itemsPanel.setVisible(true);
        }else{
            itemsPanel.setVisible(false);
        }
        frame.getContentPane().revalidate();
        frame.getContentPane().repaint();
    }

    private static JLabel cell(String s, Color c, int align){
        JLabel l = new JLabel(s, align);
        l.setForeground(c);
        l.setFont(font(Font.PLAIN, 12f));
        return l;
    }

    private void setConnected(boolean ok){
        for(JButton b : actionButtons) b.setEnabled(ok);
        autoBox.setEnabled(ok);
        if(!ok){
            dot.color = RED;
            dot.repaint();
            stateLabel.setText("jeu non connecté");
            stateLabel.setForeground(RED);
        }
    }

    private void close(){
        try{
            io.submit(() -> {
                try{
                    http("POST", "/panel/bye", "{}");
                }catch(Exception ignored){
                }
            }).get(1, TimeUnit.SECONDS);
        }catch(Exception ignored){
        }
        System.exit(0);
    }

    private String http(String method, String path, String body) throws Exception{
        HttpURLConnection c = (HttpURLConnection)new URL(base + path).openConnection();
        c.setConnectTimeout(800);
        c.setReadTimeout(9000);
        c.setRequestMethod(method);
        if(body != null){
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setFixedLengthStreamingMode(b.length);
            try(OutputStream os = c.getOutputStream()){
                os.write(b);
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if(in != null){
            try(InputStream i = in){
                i.transferTo(out);
            }
        }
        String text = out.toString(StandardCharsets.UTF_8);
        if(code >= 400 && !text.startsWith("{")) throw new Exception("HTTP " + code);
        return text;
    }

    // ------------------------------------------------------------------ JSON minimal

    static final class Json{
        private final String s;
        private int i;

        private Json(String s){
            this.s = s;
        }

        static Map<String, Object> object(String text){
            Object o = new Json(text).value();
            if(!(o instanceof Map)) throw new IllegalArgumentException("objet JSON attendu");
            return cast(o);
        }

        static String str(Object o){
            return o == null ? "" : String.valueOf(o);
        }

        static boolean bool(Object o){
            return Boolean.TRUE.equals(o);
        }

        static double num(Object o){
            return o instanceof Number ? ((Number)o).doubleValue() : 0d;
        }

        private void ws(){
            while(i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        private Object value(){
            ws();
            if(i >= s.length()) throw new IllegalArgumentException("JSON tronqué");
            char c = s.charAt(i);
            if(c == '{'){
                i++;
                Map<String, Object> m = new LinkedHashMap<>();
                ws();
                if(s.charAt(i) == '}'){ i++; return m; }
                while(true){
                    ws();
                    String k = string();
                    ws();
                    i++; // ':'
                    m.put(k, value());
                    ws();
                    char n = s.charAt(i++);
                    if(n == '}') return m;
                }
            }
            if(c == '['){
                i++;
                List<Object> l = new ArrayList<>();
                ws();
                if(s.charAt(i) == ']'){ i++; return l; }
                while(true){
                    l.add(value());
                    ws();
                    char n = s.charAt(i++);
                    if(n == ']') return l;
                }
            }
            if(c == '"') return string();
            if(s.startsWith("true", i)){ i += 4; return Boolean.TRUE; }
            if(s.startsWith("false", i)){ i += 5; return Boolean.FALSE; }
            if(s.startsWith("null", i)){ i += 4; return null; }
            int st = i;
            while(i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            return Double.parseDouble(s.substring(st, i));
        }

        private String string(){
            StringBuilder b = new StringBuilder();
            i++; // '"'
            while(i < s.length()){
                char c = s.charAt(i++);
                if(c == '"') break;
                if(c == '\\'){
                    char e = s.charAt(i++);
                    switch(e){
                        case 'n': b.append('\n'); break;
                        case 't': b.append('\t'); break;
                        case 'r': b.append('\r'); break;
                        case 'b': b.append('\b'); break;
                        case 'f': b.append('\f'); break;
                        case 'u': b.append((char)Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                        default: b.append(e);
                    }
                }else{
                    b.append(c);
                }
            }
            return b.toString();
        }
    }
}
