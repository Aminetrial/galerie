package com.galerie.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Découpe un texte en jetons CLIP (BPE, vocabulaire de 49 408), comme le tokenizer d'OpenAI CLIP. */
public final class ClipTokenizer {
    public static final int SOT = 49406, EOT = 49407, CONTEXT = 77;

    private final Map<String, Integer> vocab = new HashMap<>();
    private final Map<String, Integer> ranks = new HashMap<>();
    private final Map<String, String> cache = new HashMap<>();
    private final String[] byteChar = new String[256];
    private static final Pattern PAT = Pattern.compile(
            "<\\|startoftext\\|>|<\\|endoftext\\|>|'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\s\\p{L}\\p{N}]+",
            Pattern.CASE_INSENSITIVE);

    /** vocabJson : contenu de vocab.json ; merges : merges.txt. */
    public ClipTokenizer(InputStream vocabJson, InputStream merges) throws IOException {
        initBytes();
        parseVocab(readAll(vocabJson));
        try (BufferedReader r = new BufferedReader(new InputStreamReader(merges, StandardCharsets.UTF_8))) {
            String line;
            int rank = 0;
            boolean first = true;
            while ((line = r.readLine()) != null) {
                if (first) { first = false; if (line.startsWith("#")) continue; }
                if (line.trim().isEmpty()) continue;
                ranks.put(line, rank++);
            }
        }
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    /** Petit lecteur JSON pour un objet plat {"clé": nombre, …} (évite de charger un gros JSONObject). */
    private void parseVocab(String s) {
        int i = s.indexOf('{') + 1, n = s.length();
        StringBuilder key = new StringBuilder();
        while (i < n) {
            while (i < n && s.charAt(i) != '"' && s.charAt(i) != '}') i++;
            if (i >= n || s.charAt(i) == '}') break;
            i++; // après le guillemet ouvrant
            key.setLength(0);
            while (i < n) {
                char ch = s.charAt(i);
                if (ch == '\\') {
                    char nx = s.charAt(i + 1);
                    switch (nx) {
                        case 'u': key.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16)); i += 6; continue;
                        case 'n': key.append('\n'); break;
                        case 't': key.append('\t'); break;
                        case 'r': key.append('\r'); break;
                        case 'b': key.append('\b'); break;
                        case 'f': key.append('\f'); break;
                        default: key.append(nx);
                    }
                    i += 2;
                    continue;
                }
                if (ch == '"') { i++; break; }
                key.append(ch);
                i++;
            }
            while (i < n && s.charAt(i) != ':') i++;
            i++;
            while (i < n && Character.isWhitespace(s.charAt(i))) i++;
            int st = i;
            while (i < n && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '-')) i++;
            vocab.put(key.toString(), Integer.parseInt(s.substring(st, i)));
        }
    }

    /** Table octet → caractère imprimable (identique à bytes_to_unicode de GPT-2 / CLIP). */
    private void initBytes() {
        List<Integer> bs = new ArrayList<>();
        for (int b = '!'; b <= '~'; b++) bs.add(b);
        for (int b = 0xA1; b <= 0xAC; b++) bs.add(b);
        for (int b = 0xAE; b <= 0xFF; b++) bs.add(b);
        List<Integer> cs = new ArrayList<>(bs);
        int n = 0;
        for (int b = 0; b < 256; b++) {
            if (!bs.contains(b)) { bs.add(b); cs.add(256 + n); n++; }
        }
        for (int k = 0; k < bs.size(); k++) byteChar[bs.get(k)] = new String(Character.toChars(cs.get(k)));
    }

    private String bpe(String token) {
        String c = cache.get(token);
        if (c != null) return c;
        // mot → liste de symboles (le dernier porte « </w> »)
        List<String> word = new ArrayList<>();
        int[] cps = token.codePoints().toArray();
        for (int k = 0; k < cps.length; k++) {
            String sym = new String(Character.toChars(cps[k]));
            word.add(k == cps.length - 1 ? sym + "</w>" : sym);
        }
        if (word.isEmpty()) return "";
        while (word.size() > 1) {
            int best = Integer.MAX_VALUE, at = -1;
            for (int k = 0; k < word.size() - 1; k++) {
                Integer r = ranks.get(word.get(k) + " " + word.get(k + 1));
                if (r != null && r < best) { best = r; at = k; }
            }
            if (at < 0) break;
            String a = word.get(at), b = word.get(at + 1);
            List<String> nw = new ArrayList<>();
            int k = 0;
            while (k < word.size()) {
                if (k < word.size() - 1 && word.get(k).equals(a) && word.get(k + 1).equals(b)) {
                    nw.add(a + b);
                    k += 2;
                } else {
                    nw.add(word.get(k));
                    k++;
                }
            }
            word = nw;
        }
        String out = android.text.TextUtils.join(" ", word);
        cache.put(token, out);
        return out;
    }

    /** Jetons (avec début / fin de texte), au plus 77. */
    public long[] encode(String text) {
        String t = text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        List<Long> ids = new ArrayList<>();
        ids.add((long) SOT);
        Matcher m = PAT.matcher(t);
        while (m.find()) {
            byte[] bytes = m.group().getBytes(StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(byteChar[b & 0xFF]);
            for (String piece : bpe(sb.toString()).split(" ")) {
                Integer id = vocab.get(piece);
                if (id != null) ids.add((long) id);
            }
            if (ids.size() >= CONTEXT - 1) break;
        }
        while (ids.size() > CONTEXT - 1) ids.remove(ids.size() - 1);
        ids.add((long) EOT);
        long[] out = new long[ids.size()];
        for (int k = 0; k < out.length; k++) out[k] = ids.get(k);
        return out;
    }
}
