package com.galerie.app;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recherche « mode » : la phrase tapée (traduite en anglais pour le modèle) est comparée à chaque image ;
 * les images dont le NOM contient ces mots servent d'exemples de référence (plus vous nommez, plus c'est précis).
 */
public final class ClipSearch {
    private ClipSearch() { }

    // ------------------------------------------------------------------ français → anglais (mode d'abord)

    private static final Map<String, String> FR = new HashMap<>();
    /** Mots qui se placent avant le nom en anglais (couleurs, matières, motifs, styles). */
    private static final Set<String> ADJ = new HashSet<>();

    private static void w(String fr, String en) { FR.put(SearchIndex.norm(fr), en); }

    private static void a(String fr, String en) { w(fr, en); ADJ.add(en); }

    static {
        // vêtements
        w("robe", "dress"); w("robes", "dress"); w("jupe", "skirt"); w("pantalon", "trousers"); w("jean", "jeans"); w("jeans", "jeans");
        w("veste", "jacket"); w("manteau", "coat"); w("doudoune", "puffer jacket"); w("parka", "parka"); w("blouson", "bomber jacket");
        w("pull", "sweater"); w("sweat", "sweatshirt"); w("hoodie", "hoodie"); w("capuche", "hoodie"); w("gilet", "cardigan");
        w("t shirt", "t-shirt"); w("tshirt", "t-shirt"); w("tee shirt", "t-shirt"); w("chemise", "shirt"); w("chemisier", "blouse");
        w("haut", "top"); w("debardeur", "tank top"); w("crop top", "crop top"); w("brassiere", "sports bra"); w("short", "shorts");
        w("combinaison", "jumpsuit"); w("costume", "suit"); w("tailleur", "women's suit"); w("blazer", "blazer"); w("survetement", "tracksuit");
        w("jogging", "jogging pants"); w("legging", "leggings"); w("maillot de bain", "swimsuit"); w("bikini", "bikini"); w("pyjama", "pajamas");
        w("lingerie", "lingerie"); w("ensemble", "matching set"); w("tenue", "outfit"); w("outfit", "outfit"); w("look", "outfit");
        w("uniforme", "uniform"); w("maillot", "jersey"); w("kimono", "kimono"); w("abaya", "abaya"); w("djellaba", "djellaba");
        // chaussures
        w("chaussures", "shoes"); w("chaussure", "shoes"); w("baskets", "sneakers"); w("basket", "sneakers"); w("sneakers", "sneakers");
        w("talons", "high heels"); w("talon", "high heels"); w("escarpins", "pumps"); w("bottes", "boots"); w("bottines", "ankle boots");
        w("sandales", "sandals"); w("claquettes", "slides"); w("mocassins", "loafers"); w("tongs", "flip flops"); w("derbies", "derby shoes");
        // accessoires
        w("sac", "bag"); w("sac a main", "handbag"); w("sac a dos", "backpack"); w("pochette", "clutch bag"); w("banane", "belt bag");
        w("casquette", "cap"); w("bonnet", "beanie"); w("chapeau", "hat"); w("bob", "bucket hat"); w("lunettes de soleil", "sunglasses");
        w("lunettes", "glasses"); w("montre", "watch"); w("collier", "necklace"); w("chaine", "chain necklace"); w("bracelet", "bracelet");
        w("bague", "ring"); w("bagues", "rings"); w("boucles d oreilles", "earrings"); w("piercing", "piercing"); w("ceinture", "belt");
        w("echarpe", "scarf"); w("foulard", "scarf"); w("gants", "gloves"); w("cravate", "tie"); w("bijoux", "jewelry"); w("bijou", "jewelry");
        w("parfum", "perfume"); w("portefeuille", "wallet");
        // ongles, beauté
        w("ongles", "nails"); w("ongle", "nails"); w("vernis", "nail polish"); w("manucure", "manicure"); w("nail art", "nail art");
        w("french", "french manicure"); w("faux ongles", "acrylic nails"); w("gel", "gel nails"); w("maquillage", "makeup");
        w("rouge a levres", "lipstick"); w("cheveux", "hair"); w("coiffure", "hairstyle"); w("tresses", "braids"); w("barbe", "beard");
        w("tatouage", "tattoo");
        // couleurs
        a("rouge", "red"); a("rouges", "red"); a("noir", "black"); a("noire", "black"); a("noirs", "black"); a("noires", "black");
        a("blanc", "white"); a("blanche", "white"); a("blancs", "white"); a("blanches", "white"); a("bleu", "blue"); a("bleue", "blue");
        a("bleu marine", "navy blue"); a("marine", "navy"); a("bleu ciel", "light blue"); a("vert", "green"); a("verte", "green");
        a("kaki", "khaki"); a("beige", "beige"); a("creme", "cream"); a("marron", "brown"); a("camel", "camel"); a("gris", "grey");
        a("grise", "grey"); a("rose", "pink"); a("roses", "pink"); a("violet", "purple"); a("violette", "purple"); a("jaune", "yellow");
        a("orange", "orange"); a("dore", "gold"); a("doree", "gold"); a("or", "gold"); a("argent", "silver"); a("argente", "silver");
        a("bordeaux", "burgundy"); a("fuchsia", "fuchsia"); a("turquoise", "turquoise"); a("nude", "nude"); a("multicolore", "multicolor");
        // matières, motifs, styles
        a("cuir", "leather"); a("en cuir", "leather"); a("daim", "suede"); a("denim", "denim"); a("lin", "linen"); a("soie", "silk");
        a("satin", "satin"); a("laine", "wool"); a("maille", "knitted"); a("tricot", "knitted"); a("velours", "velvet"); a("dentelle", "lace");
        a("fourrure", "fur"); a("coton", "cotton"); a("paillettes", "sequin"); a("transparent", "sheer"); a("fleuri", "floral");
        a("a fleurs", "floral"); a("fleurs", "floral"); a("raye", "striped"); a("rayures", "striped"); a("carreaux", "plaid");
        a("a carreaux", "plaid"); a("leopard", "leopard print"); a("pois", "polka dot"); a("imprime", "printed"); a("uni", "plain");
        a("oversize", "oversized"); a("large", "baggy"); a("moulant", "tight"); a("court", "short"); a("courte", "short");
        a("long", "long"); a("longue", "long"); a("chic", "elegant"); a("elegant", "elegant"); a("habille", "formal");
        a("decontracte", "casual"); a("streetwear", "streetwear"); a("sport", "sporty"); a("vintage", "vintage"); a("luxe", "luxury");
        a("soiree", "evening"); a("ete", "summer"); a("hiver", "winter"); a("homme", "men's"); a("femme", "women's"); a("enfant", "kids'");
        // le reste (paysages, nourriture…)
        w("plage", "beach"); w("mer", "sea"); w("montagne", "mountain"); w("nuit", "night"); w("ville", "city"); w("paysage", "landscape");
        w("coucher de soleil", "sunset"); w("neige", "snow"); w("foret", "forest"); w("nourriture", "food"); w("repas", "meal");
        w("restaurant", "restaurant"); w("gateau", "cake"); w("voiture", "car"); w("chien", "dog"); w("chat", "cat"); w("miroir", "mirror");
        w("selfie", "selfie"); w("photo miroir", "mirror selfie");
        w("veste en jean", "denim jacket"); w("veste jean", "denim jacket"); w("chemise en jean", "denim shirt"); w("jupe en jean", "denim skirt");
        a("en jean", "denim"); a("fleurie", "floral"); a("imprimee", "printed"); a("rayee", "striped"); a("habillee", "formal");
        a("decontractee", "casual"); a("moulante", "tight"); a("sportive", "sporty"); a("brillant", "shiny"); a("brillante", "shiny");
        a("mat", "matte"); a("pastel", "pastel"); a("fonce", "dark"); a("foncee", "dark"); a("clair", "light"); a("claire", "light");
        w("talons hauts", "high heels"); w("jupe courte", "mini skirt"); w("mini jupe", "mini skirt"); w("robe de soiree", "evening gown");
        // petits mots ignorés
        for (String x : new String[]{"de", "du", "des", "le", "la", "les", "un", "une", "avec", "et", "en", "a", "au", "aux", "pour", "sur"}) FR.put(x, "");
        FR.put("avec", "with");
        FR.put("et", "and");
    }

    /** Couleurs reconnues (pour savoir si la recherche ne contient qu'une couleur). */
    private static final Set<String> COLORS = new HashSet<>(java.util.Arrays.asList(
            "red", "black", "white", "blue", "navy blue", "navy", "light blue", "green", "khaki", "beige", "cream", "brown", "camel",
            "grey", "pink", "purple", "yellow", "orange", "gold", "silver", "burgundy", "fuchsia", "turquoise", "nude", "multicolor"));

    /** Phrases envoyées au modèle : on parle de ce qui est PORTÉ, pas de l'ambiance de la photo. */
    static String[] prompts(String query) {
        String en = translate(query);
        if (en.isEmpty()) return new String[0];
        boolean onlyAdj = true, hasColor = false;
        for (String part : en.split(" ")) {
            if (COLORS.contains(part)) hasColor = true;
        }
        // tout est adjectif (couleur, matière, motif, style) → on ajoute « vêtements »
        String rest = en;
        for (String adj : ADJ) rest = (" " + rest + " ").replace(" " + adj + " ", " ").trim();
        rest = (" " + rest + " ").replace(" and ", " ").replace(" with ", " ").trim();
        onlyAdj = rest.isEmpty();
        if (onlyAdj) return new String[]{"a person wearing " + en + " clothes", en + " outfit"};
        if (hasColor) return new String[]{"a person wearing a " + en, en};
        return new String[]{en, "a photo of " + en};
    }

    /** « robe rouge en cuir » → « red leather dress ». Les mots inconnus sont gardés tels quels. */
    public static String translate(String query) {
        String[] t = SearchIndex.norm(query).split(" ");
        List<String> adj = new ArrayList<>(), rest = new ArrayList<>();
        int i = 0;
        while (i < t.length) {
            String hit = null;
            int used = 1;
            for (int len = Math.min(4, t.length - i); len >= 1; len--) {   // expressions de plusieurs mots d'abord
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < len; k++) { if (k > 0) sb.append(' '); sb.append(t[i + k]); }
                String en = FR.get(sb.toString());
                if (en != null) { hit = en; used = len; break; }
            }
            if (hit == null) {                                             // pluriel / féminin : dorées → dorée → doré
                String x = t[i];
                for (String cand : new String[]{x.endsWith("s") ? x.substring(0, x.length() - 1) : null,
                        x.endsWith("es") ? x.substring(0, x.length() - 2) : null,
                        x.endsWith("ees") ? x.substring(0, x.length() - 2) : null,
                        x.endsWith("ee") ? x.substring(0, x.length() - 1) : null}) {
                    if (cand != null && FR.get(cand) != null) { hit = FR.get(cand); break; }
                }
                if (hit == null) hit = x;
            }
            if (!hit.isEmpty()) {
                if (ADJ.contains(hit) || hit.equals("and")) adj.add(hit); else rest.add(hit);  // « noir et blanc » reste groupé
            }
            i += used;
        }
        while (!adj.isEmpty() && adj.get(adj.size() - 1).equals("and")) adj.remove(adj.size() - 1);
        while (!adj.isEmpty() && adj.get(0).equals("and")) adj.remove(0);
        List<String> all = new ArrayList<>(adj);
        all.addAll(rest);
        return android.text.TextUtils.join(" ", all).trim();
    }

    // ------------------------------------------------------------------ recherche

    /** Combine : nom du fichier (vos mots-clés), exemples de référence, texte lu, et le modèle mode. */
    public static List<SearchIndex.Hit> search(Context c, String query, List<MediaItem> all) {
        String q = SearchIndex.norm(query);
        List<SearchIndex.Hit> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        String[] words = q.split(" ");
        Map<String, ClipIndex.Rec> emb = ClipIndex.load(c);
        Map<String, SearchIndex.Entry> idx = SearchIndex.load(c);

        // 1) images dont le nom contient tous les mots = références
        Set<MediaItem> named = new HashSet<>();
        float[] centroid = null;
        int nRef = 0;
        for (MediaItem m : all) {
            if (nameHasAll(m.path, words)) {
                named.add(m);
                ClipIndex.Rec r = emb.get(m.path);
                if (r != null) {
                    if (centroid == null) centroid = new float[ClipModel.DIM];
                    for (int k = 0; k < r.v.length && k < centroid.length; k++) centroid[k] += r.v[k] / (127f * 4f);
                    nRef++;
                }
            }
        }
        if (centroid != null) {
            double s = 0;
            for (float x : centroid) s += x * x;
            float n = (float) Math.sqrt(Math.max(s, 1e-12));
            for (int k = 0; k < centroid.length; k++) centroid[k] /= n;
        }

        // 2) la phrase, vue par le modèle mode
        String[] ps = prompts(query);
        float[] tv = null;
        for (String p : ps) {
            float[] v = ClipModel.embedText(c, p);
            if (v == null) continue;
            if (tv == null) tv = v; else for (int k = 0; k < tv.length; k++) tv[k] += v[k];
        }
        if (tv != null) {   // moyenne puis normalisation
            double s = 0;
            for (float x : tv) s += x * x;
            float n = (float) Math.sqrt(Math.max(s, 1e-12));
            for (int k = 0; k < tv.length; k++) tv[k] /= n;
        }

        for (MediaItem m : all) {
            float score = 0;
            String why = null;
            if (named.contains(m)) { score = 100f; why = "nom"; }
            SearchIndex.Entry e = idx.get(m.path);
            if (e != null && !e.text.isEmpty()) {
                boolean allIn = true;
                for (String w : words) if (w.length() < 2 || !(" " + e.text + " ").contains(" " + w)) { allIn = false; break; }
                if (allIn) { score += 3f; if (why == null) why = "texte"; }
            }
            ClipIndex.Rec r = emb.get(m.path);
            if (r != null && score < 100f) {
                float t = tv == null ? 0 : ClipModel.dot(tv, r.v);
                float ref = centroid == null ? 0 : ClipModel.dot(centroid, r.v);
                float z = t / 0.30f, rz = ref / 0.85f;
                float s = centroid != null ? 0.4f * z + 0.6f * rz : z;
                boolean ok = (tv != null && t >= 0.17f) || (centroid != null && ref >= 0.62f);
                if (ok) {
                    score += s;
                    if (why == null) why = centroid != null && rz > z ? "comme vos « " + query.trim() + " »" : "mode IA " + Math.round(t * 100);
                }
            }
            if (score > 0) out.add(new SearchIndex.Hit(m, score, why));
        }
        Collections.sort(out, (x, y) -> {
            int s = Float.compare(y.score, x.score);
            return s != 0 ? s : Long.compare(y.item.date, x.item.date);
        });
        // on garde les plus pertinentes (le modèle donne une note à tout)
        int named0 = 0;
        for (SearchIndex.Hit h : out) if (h.score >= 100f) named0++;
        int cap = named0 + 400;
        return out.size() > cap ? new ArrayList<>(out.subList(0, cap)) : out;
    }

    /** Images qui ressemblent (même style, même pièce, même tenue…). */
    public static List<SearchIndex.Hit> similar(Context c, byte[] v, String exclude, List<MediaItem> all) {
        Map<String, ClipIndex.Rec> emb = ClipIndex.load(c);
        float[] q = new float[v.length];
        for (int k = 0; k < v.length; k++) q[k] = v[k] / (127f * 4f);
        List<SearchIndex.Hit> out = new ArrayList<>();
        for (MediaItem m : all) {
            if (m.path.equals(exclude)) continue;
            ClipIndex.Rec r = emb.get(m.path);
            if (r == null) continue;
            float s = ClipModel.dot(q, r.v);
            if (s >= 0.70f) out.add(new SearchIndex.Hit(m, s, Math.round(s * 100) + " %"));
        }
        Collections.sort(out, (x, y) -> Float.compare(y.score, x.score));
        return out.size() > 400 ? new ArrayList<>(out.subList(0, 400)) : out;
    }

    static boolean nameHasAll(String path, String[] words) {
        String f = new File(path).getName();
        int dot = f.lastIndexOf('.');
        String nm = " " + SearchIndex.norm(dot > 0 ? f.substring(0, dot) : f) + " ";
        for (String w : words) if (w.length() < 2 || !nm.contains(" " + w)) return false;
        return true;
    }
}
