import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;

/**
 * Charge le mod sans laisser résoudre com.sun.net.httpserver.
 * Le JRE itch n'a pas jdk.httpserver : LocalApi doit quand même démarrer.
 */
public class HttpIsolation{
    public static void main(String[] args) throws Exception{
        if(args.length < 1){
            System.err.println("usage: HttpIsolation colony-bridge.jar");
            System.exit(2);
        }
        URL jar = new java.io.File(args[0]).toURI().toURL();
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 18799;
        URLClassLoader loader = new URLClassLoader(new URL[]{jar}, ClassLoader.getSystemClassLoader()){
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException{
                if(name.startsWith("com.sun.net.httpserver")){
                    throw new ClassNotFoundException(name);
                }
                if(name.startsWith("colony.")){
                    synchronized(getClassLoadingLock(name)){
                        Class<?> loaded = findLoadedClass(name);
                        if(loaded == null) loaded = findClass(name);
                        if(resolve) resolveClass(loaded);
                        return loaded;
                    }
                }
                return super.loadClass(name, resolve);
            }
        };
        Class<?> apiClass = Class.forName("colony.LocalApi", true, loader);
        Object api = apiClass.getConstructor(String.class, int.class).newInstance("127.0.0.1", port);
        Method start = apiClass.getMethod("start");
        Method stop = apiClass.getMethod("stop");
        start.invoke(api);
        try{
            HttpURLConnection conn = (HttpURLConnection)new URL("http://127.0.0.1:" + port + "/health").openConnection();
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(2000);
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            byte[] buf = in.readAllBytes();
            String body = new String(buf, StandardCharsets.UTF_8);
            System.out.println(body);
            if(code != 200 || !body.contains("\"ok\":true") || !body.contains("serversocket")){
                System.err.println("health inattendu code=" + code);
                System.exit(1);
            }
        }finally{
            stop.invoke(api);
        }
        System.out.println("HttpIsolation ok");
    }
}
