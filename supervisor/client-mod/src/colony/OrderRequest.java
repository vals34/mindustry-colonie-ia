package colony;

/**
 * Corps JSON minimal de POST /orders, sans bibliothèque externe.
 * Champs reconnus : code (mlog), tileX, tileY, source.
 */
public final class OrderRequest{
    public String code;
    public Integer tileX;
    public Integer tileY;
    public String source;

    public static OrderRequest parse(String body){
        if(body == null || body.trim().isEmpty()){
            throw new IllegalArgumentException("corps JSON vide");
        }
        OrderRequest r = new OrderRequest();
        r.code = extractString(body, "code");
        r.source = extractString(body, "source");
        r.tileX = extractInt(body, "tileX");
        r.tileY = extractInt(body, "tileY");
        if(r.code == null || r.code.trim().isEmpty()){
            throw new IllegalArgumentException("champ 'code' manquant");
        }
        return r;
    }

    static String extractString(String json, String key){
        String needle = "\"" + key + "\"";
        int i = indexOfKey(json, needle);
        if(i < 0) return null;
        int colon = json.indexOf(':', i + needle.length());
        if(colon < 0) return null;
        int p = skipWs(json, colon + 1);
        if(p >= json.length() || json.charAt(p) != '"') return null;
        StringBuilder out = new StringBuilder();
        boolean esc = false;
        for(int k = p + 1; k < json.length(); k++){
            char c = json.charAt(k);
            if(esc){
                if(c == 'n') out.append('\n');
                else if(c == 'r') out.append('\r');
                else if(c == 't') out.append('\t');
                else out.append(c);
                esc = false;
            }else if(c == '\\'){
                esc = true;
            }else if(c == '"'){
                return out.toString();
            }else{
                out.append(c);
            }
        }
        return null;
    }

    static Integer extractInt(String json, String key){
        String needle = "\"" + key + "\"";
        int i = indexOfKey(json, needle);
        if(i < 0) return null;
        int colon = json.indexOf(':', i + needle.length());
        if(colon < 0) return null;
        int p = skipWs(json, colon + 1);
        int end = p;
        if(end < json.length() && json.charAt(end) == '-') end++;
        while(end < json.length() && Character.isDigit(json.charAt(end))) end++;
        if(end == p || (end == p + 1 && json.charAt(p) == '-')) return null;
        try{
            return Integer.parseInt(json.substring(p, end));
        }catch(NumberFormatException e){
            return null;
        }
    }

    private static int indexOfKey(String json, String needle){
        int from = 0;
        while(true){
            int i = json.indexOf(needle, from);
            if(i < 0) return -1;
            // assez naïf, suffisant pour notre payload contrôlé
            return i;
        }
    }

    private static int skipWs(String s, int i){
        while(i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }
}
