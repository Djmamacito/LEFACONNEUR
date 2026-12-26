package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;

/** Fenetres natives de Minecraft (dialogues) construites a la volee : aucun mod client requis. */
final class Menus {
    static final String BRONZE_HEX = "#8A6A3A";
    static final String OR = "#D8B66A", CUIVRE = "#C9824A", ARCANE = "#A78BFA", PIERRE = "#A39BAE", IVOIRE = "#EDE6D6";

    /** Derniere reponse du bot pour chaque joueur (cle : pseudo en minuscules). */
    static final Map<String, JsonObject> DONNEES = new ConcurrentHashMap<>();

    private Menus() {}

    // --- Briques JSON ----------------------------------------------------------
    static JsonObject texte(String t, String couleur) {
        JsonObject o = new JsonObject();
        o.addProperty("text", t);
        if (couleur != null) o.addProperty("color", couleur);
        return o;
    }

    static JsonObject texteGras(String t, String couleur) {
        JsonObject o = texte(t, couleur);
        o.addProperty("bold", true);
        return o;
    }

    static JsonObject ligne(JsonElement contenu) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:plain_message");
        o.add("contents", contenu);
        o.addProperty("width", 300);
        return o;
    }

    /** Objet Minecraft affiche a gauche, texte a droite. */
    static JsonObject objet(String id, JsonElement description) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:item");
        JsonObject item = new JsonObject();
        item.addProperty("id", id);
        o.add("item", item);
        JsonObject desc = new JsonObject();
        desc.add("contents", description);
        desc.addProperty("width", 260);
        o.add("description", desc);
        o.addProperty("show_decoration", false);
        o.addProperty("show_tooltip", false);
        return o;
    }

    /** Portrait : la tete du joueur (son skin), affichee a gauche du texte. Fonctionne sans pack. */
    static JsonObject tete(String pseudo, JsonElement description) {
        if (pseudo == null || !pseudo.matches("[A-Za-z0-9_]{1,16}")) return objet("minecraft:name_tag", description);
        JsonObject o = objet("minecraft:player_head", description);
        JsonObject comps = new JsonObject();
        JsonObject profil = new JsonObject();
        profil.addProperty("name", pseudo);
        comps.add("minecraft:profile", profil);
        o.getAsJsonObject("item").add("components", comps);
        return o;
    }

    /** Sceau du grade (I a VII) avec le pack. */
    static JsonObject sceauGrade(String romain) {
        int i = List.of("I", "II", "III", "IV", "V", "VI", "VII").indexOf(romain);
        return i < 0 ? null : image(String.valueOf((char) (0xE040 + i)), null);
    }

    /** Objet du pack (papier + custom_model_data) affiche a gauche, texte a droite. Sans pack : du papier. */
    static JsonObject objetPack(String nom, JsonElement description, int largeur, int hauteur) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:item");
        JsonObject item = new JsonObject();
        item.addProperty("id", "minecraft:paper");
        JsonObject comps = new JsonObject();
        JsonObject cmd = new JsonObject();
        JsonArray chaines = new JsonArray();
        chaines.add("lefaconneur:" + nom);
        cmd.add("strings", chaines);
        comps.add("minecraft:custom_model_data", cmd);
        item.add("components", comps);
        o.add("item", item);
        JsonObject desc = new JsonObject();
        desc.add("contents", description);
        desc.addProperty("width", 240);
        o.add("description", desc);
        o.addProperty("show_decoration", false);
        o.addProperty("show_tooltip", false);
        o.addProperty("width", largeur);
        o.addProperty("height", hauteur);
        return o;
    }

    static JsonObject ornement() {
        return ligne(texte("✦ ─────── △ ─────── ✦", "#8A6A3A"));
    }

    // --- Images du pack (polices bitmap) ------------------------------------------------
    // Une "image" est un caractere d'une police du pack. Sans le pack elle serait un carre vide :
    // chaque image porte donc une alternative (« lf_alt ») que ouvrir() utilise pour les joueurs en mode simple.
    /** Hauteur (en lignes de texte de 9 px) reservee pour chaque image, pour qu'elle ne chevauche rien. */
    private static int lignes(String glyphe) {
        return switch (glyphe) {
            case "\uE000", "\uE001", "\uE002", "\uE003" -> 8;
            case "\uE010", "\uE030" -> 6;
            case "\uE020", "\uE021" -> 7;
            case "\uE011" -> 2;
            case "\uE013", "\uE014", "\uE015", "\uE016" -> 4;
            case "\uE040", "\uE041", "\uE042", "\uE043", "\uE044", "\uE045", "\uE046" -> 5;
            case "\uE050", "\uE051", "\uE052", "\uE053", "\uE054", "\uE055" -> 4;
            default -> 1;
        };
    }

    static JsonObject image(String glyphe, JsonObject alternative) {
        JsonObject t = new JsonObject();
        t.addProperty("text", glyphe + "\n ".repeat(lignes(glyphe) - 1));
        t.addProperty("font", "lefaconneur:ui");
        t.addProperty("color", "#FFFFFF");
        t.addProperty("shadow_color", 0);
        JsonObject o = ligne(t);
        o.addProperty("width", 320);
        o.add("lf_alt", alternative == null ? new JsonObject() : alternative);
        return o;
    }

    /** Titre de fenetre : police gravee (Grimoire) ou ecran (telephone) avec le pack, texte simple sinon. */
    static JsonObject titre(String texte, String police, String couleur) {
        JsonObject o = texteGras(texte, couleur);
        o.addProperty("lf_police", "lefaconneur:" + police);
        return o;
    }

    /** Separateur du Grimoire : enluminure avec le pack, filet ornemental sinon. */
    static JsonObject filetGrimoire() {
        return image("\uE011", ligne(texte("❦ ━━━━━━━ ✠ ━━━━━━━ ❦", BRONZE_HEX)));
    }

    /** Bouton avec une vraie icone d'appli (pack) ; sans le pack, le libelle texte d'origine. */
    static JsonObject boutonIcone(String label, String icone, String couleur, String id, String payload, int largeur, String aide) {
        JsonObject b = bouton(label, couleur, id, payload, largeur, aide);
        String g = Telephone.glypheMini(icone);
        if (g.isEmpty()) return b;
        JsonObject riche = new JsonObject();
        riche.addProperty("text", "");
        JsonArray extra = new JsonArray();
        JsonObject ic = new JsonObject();
        ic.addProperty("text", g);
        ic.addProperty("font", "lefaconneur:ui");
        ic.addProperty("color", "#FFFFFF");
        extra.add(ic);
        String sansSymbole = label.matches("^[^\\p{L}\\p{N}]+ .*") ? label.substring(label.indexOf(' ') + 1) : label;
        extra.add(texte(" " + sansSymbole, couleur));
        riche.add("extra", extra);
        riche.add("lf_alt", b.get("label"));
        b.add("label", riche);
        return b;
    }

    private static void adapterBouton(JsonElement e, boolean images) {
        if (e == null || !e.isJsonObject()) return;
        JsonObject b = e.getAsJsonObject();
        if (b.has("label") && b.get("label").isJsonObject()) {
            JsonObject l = b.getAsJsonObject("label");
            if (l.has("lf_alt")) {
                JsonElement alt = l.remove("lf_alt");
                if (!images) b.add("label", alt);
            }
        }
    }

    /** Adapte une fenetre au joueur : images du pack, ou alternatives texte. */
    static void adapter(JsonObject json, boolean images) {
        if (json.has("actions") && json.get("actions").isJsonArray()) {
            for (JsonElement e : json.getAsJsonArray("actions")) adapterBouton(e, images);
        }
        adapterBouton(json.get("exit_action"), images);
        if (json.has("body") && json.get("body").isJsonArray()) {
            JsonArray neuf = new JsonArray();
            for (JsonElement e : json.getAsJsonArray("body")) {
                JsonObject b = e.getAsJsonObject();
                if (b.has("lf_alt")) {
                    JsonObject alt = b.getAsJsonObject("lf_alt");
                    b.remove("lf_alt");
                    if (images) neuf.add(b);
                    else if (alt.size() > 0) neuf.add(alt);
                } else {
                    neuf.add(b);
                }
            }
            json.add("body", neuf);
        }
        if (json.has("title") && json.get("title").isJsonObject()) {
            JsonObject t = json.getAsJsonObject("title");
            if (t.has("lf_police")) {
                String police = t.get("lf_police").getAsString();
                t.remove("lf_police");
                if (images) {
                    t.addProperty("font", police);
                    t.remove("bold");
                }
            }
        }
    }

    static JsonArray assembler(JsonObject... morceaux) {
        JsonArray a = new JsonArray();
        a.add("");
        for (JsonObject m : morceaux) a.add(m);
        return a;
    }

    static JsonObject bouton(String label, String couleur, String id, String payload, int largeur) {
        return bouton(label, couleur, id, payload, largeur, null);
    }

    static JsonObject bouton(String label, String couleur, String id, String payload, int largeur, String aide) {
        JsonObject b = new JsonObject();
        b.add("label", texte(label, couleur));
        if (aide != null) b.add("tooltip", texte(aide, IVOIRE));
        b.addProperty("width", largeur);
        JsonObject action = new JsonObject();
        action.addProperty("type", "custom");
        action.addProperty("id", "lefaconneur:" + id);
        if (payload != null) action.addProperty("payload", payload);
        b.add("action", action);
        return b;
    }

    static JsonObject boutonFormulaire(String label, String couleur, String id) {
        JsonObject b = new JsonObject();
        b.add("label", texte(label, couleur));
        b.addProperty("width", 150);
        JsonObject action = new JsonObject();
        action.addProperty("type", "dynamic/custom");
        action.addProperty("id", "lefaconneur:" + id);
        b.add("action", action);
        return b;
    }

    static JsonObject champ(String cle, String label, int max, boolean multiligne) {
        JsonObject c = new JsonObject();
        c.addProperty("type", "minecraft:text");
        c.addProperty("key", cle);
        c.add("label", texte(label, IVOIRE));
        c.addProperty("width", 300);
        c.addProperty("max_length", max);
        if (multiligne) {
            JsonObject m = new JsonObject();
            m.addProperty("max_lines", 6);
            m.addProperty("height", 90);
            c.add("multiline", m);
        }
        return c;
    }

    static JsonObject fenetre(String titre, JsonArray corps, JsonArray champs, JsonArray boutons, int colonnes, boolean retour) {
        JsonObject d = new JsonObject();
        d.addProperty("type", "minecraft:multi_action");
        d.add("title", texteGras(titre, OR));
        d.add("external_title", texte("LeFaçonneur", OR));
        d.add("body", corps);
        if (champs != null) d.add("inputs", champs);
        d.add("actions", boutons);
        d.addProperty("columns", colonnes);
        d.addProperty("pause", false);
        if (retour) d.add("exit_action", bouton("◁ Retour", PIERRE, "retour", null, 200));
        return d;
    }

    static void ouvrir(MinecraftServer serveur, ServerPlayer joueur, JsonObject json) {
        try {
            json = json.deepCopy(); // une meme fenetre peut etre envoyee a plusieurs joueurs (votes)
            boolean test = json.has("lf_test");
            json.remove("lf_test");
            adapter(json, Telephone.images(joueur));
            if (!test) {
                try {
                    if (Rendu.dessiner(joueur, json)) return;
                } catch (Exception ex) {
                    Telephone.erreur("menu dessine", ex);
                }
            }
            json.remove("lf_icone");
            json.remove("lf_dialogue");
            // une fenetre par-dessus un inventaire du telephone : on ferme d'abord l'inventaire (cote serveur aussi)
            if (joueur.containerMenu != joueur.inventoryMenu) joueur.closeContainer();
            if (!test && !Telephone.objets(joueur)) sansObjetsPack(json, Telephone.images(joueur));
            Dialog dialogue = Dialog.DIRECT_CODEC
                    .parse(serveur.registryAccess().createSerializationContext(JsonOps.INSTANCE), json)
                    .getOrThrow();
            joueur.openDialog(Holder.direct(dialogue));
        } catch (Exception e) {
            String sans = json.toString().replace("\"minecraft:player_head\"", "\"minecraft:name_tag\"");
            try {
                JsonObject repli = com.google.gson.JsonParser.parseString(sans).getAsJsonObject();
                stripProfils(repli);
                Dialog d2 = Dialog.DIRECT_CODEC.parse(serveur.registryAccess().createSerializationContext(JsonOps.INSTANCE), repli)
                        .getOrThrow();
                joueur.openDialog(Holder.direct(d2));
                Telephone.erreur("fenetre (repli sans tetes)", e);
            } catch (Exception e2) {
                Telephone.erreur("fenetre", e);
                joueur.sendSystemMessage(Charte.alerte("Le menu n'a pas pu s'ouvrir. /atelier diagnostic pour les détails."));
            }
        }
    }

    /**
     * v3.6 : sur les PC ou les objets du pack donnent un damier violet et noir, les icones-objets des fenetres
     * deviennent du texte (avec la petite icone de police si le joueur voit les images).
     */
    static void sansObjetsPack(JsonObject json, boolean images) {
        if (!json.has("body") || !json.get("body").isJsonArray()) return;
        JsonArray neuf = new JsonArray();
        for (JsonElement e : json.getAsJsonArray("body")) {
            JsonObject b = e.getAsJsonObject();
            String cmd = cmdPack(b);
            if (cmd == null) {
                neuf.add(b);
                continue;
            }
            JsonObject m = new JsonObject();
            m.addProperty("type", "minecraft:plain_message");
            JsonArray contenu = new JsonArray();
            contenu.add("");
            String g = images ? Telephone.glypheIcone(cmd) : "";
            if (!g.isEmpty()) {
                JsonObject ic = new JsonObject();
                ic.addProperty("text", g + " ");
                ic.addProperty("font", "lefaconneur:ui");
                ic.addProperty("color", "#FFFFFF");
                contenu.add(ic);
            }
            JsonObject desc = b.has("description") && b.get("description").isJsonObject() ? b.getAsJsonObject("description") : null;
            if (desc != null && desc.has("contents")) contenu.add(desc.get("contents"));
            m.add("contents", contenu);
            m.addProperty("width", 260);
            neuf.add(m);
        }
        json.add("body", neuf);
    }

    private static String cmdPack(JsonObject b) {
        try {
            if (!"minecraft:item".equals(s(b, "type", ""))) return null;
            JsonObject comps = b.getAsJsonObject("item").getAsJsonObject("components");
            String v = comps.getAsJsonObject("minecraft:custom_model_data").getAsJsonArray("strings").get(0).getAsString();
            return v.startsWith("lefaconneur:") ? v.substring("lefaconneur:".length()) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void stripProfils(JsonElement e) {
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            o.remove("minecraft:profile");
            for (var en : o.entrySet()) stripProfils(en.getValue());
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) stripProfils(x);
        }
    }

    // --- Fenetres ----------------------------------------------------------------
    /** Fenetre du Grimoire : titre grave, en-tete enlumine, filets ornementaux. */
    static JsonObject page(String titre, JsonArray corps, JsonArray champs, JsonArray boutons, int colonnes, boolean retour) {
        return page("\uE010", titre, corps, champs, boutons, colonnes, retour);
    }

    static JsonObject page(String entete, String titre, JsonArray corps, JsonArray champs, JsonArray boutons, int colonnes,
                           boolean retour) {
        JsonArray tout = new JsonArray();
        tout.add(image(entete, null));
        tout.addAll(corps);
        tout.add(filetGrimoire());
        JsonObject d = fenetre(titre, tout, champs, boutons, colonnes, retour);
        d.add("title", titre(titre, "grimoire", OR));
        d.add("external_title", texte("Grimoire de l'Atelier", OR));
        return d;
    }

    static JsonObject principal(JsonObject d, List<String> enLigne, boolean relie) {
        JsonArray corps = new JsonArray();
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : null;
        if (f != null) {
            JsonArray carte = assembler(texteGras(s(f, "nom", "?"), IVOIRE), texte("\n", null),
                    texte(s(f, "grade_romain", "I") + " · " + s(f, "grade", ""), OR));
            String ordre = s(f, "ordre", "");
            if (!ordre.isEmpty()) {
                carte.add(texte("\n", null));
                carte.add(texte("◈ " + ordre, CUIVRE));
            }
            corps.add(tete(s(f, "pseudo", ""), carte));
        } else {
            corps.add(tete(d != null ? s(d, "player", "") : "", texte(relie
                    ? "Aucune fiche liée.\nEn jeu : /atelier lier, puis suis les instructions."
                    : "LeFaçonneur est injoignable pour le moment.", CUIVRE)));
        }
        corps.add(objet("minecraft:ender_eye", assembler(texte("Dans le Temple · " + enLigne.size() + "\n", ARCANE),
                texte(String.join(", ", enLigne), IVOIRE))));
        corps.add(filetGrimoire());
        corps.add(ligne(texte(citation(), PIERRE)));
        JsonArray b = new JsonArray();
        b.add(boutonIcone("✎ Ma fiche", "fiche", OR, "fiche", null, 150, "Ton personnage, ton grade et ton histoire"));
        b.add(boutonIcone("☰ Les Annonces", "grimoire", IVOIRE, "grimoire", null, 150, "Les annonces scellées de l'Atelier"));
        b.add(boutonIcone("◈ Le Marché", "marche", CUIVRE, "marche", null, 150, "Échanges et pactes entre joueurs"));
        b.add(boutonIcone("△ Convocations", "convocations", ARCANE, "convocations", null, 150, "Les prochaines tenues de l'Atelier"));
        b.add(boutonIcone("✦ Chroniques", "classement", OR, "chroniques", null, 150, "La semaine dans le Temple"));
        b.add(boutonIcone("🏆 Succès", "succes", IVOIRE, "app_succes", null, 150, "La Loge de Drogiland"));
        b.add(boutonIcone("◇ Mes écrits", "contenus", PIERRE, "app_contenus", null, 150, "Modifier ta fiche, retirer tes publications"));
        b.add(boutonIcone("🖼 Tableaux", "theme", CUIVRE, "tableaux", null, 150, "Les tableaux de la Loge, pour orner tes murs"));
        b.add(boutonIcone("✆ Téléphone", "appels", ARCANE, "accueil", null, 150, "Allumer le téléphone de la Loge"));
        JsonObject fen = page("✠ Grimoire de l'Atelier ✠", corps, null, b, 2, false);
        fen.add("exit_action", bouton("Refermer le Grimoire", PIERRE, "fermer", null, 160));
        return fen;
    }

    private static final String[] CITATIONS = {
            "« Ce qui est en bas est comme ce qui est en haut. »",
            "« L'œuvre ne se juge qu'achevée. »",
            "« Le compas trace, l'équerre redresse. »",
            "« Nul ne bâtit seul le Temple. »",
            "« La lumière se mérite pierre après pierre. »",
            "« Ordo ab chao. »",
            "« Qui forge son outil forge son destin. »",
    };

    static String citation() {
        return CITATIONS[(int) ((System.currentTimeMillis() / 3_600_000L) % CITATIONS.length)];
    }

    static JsonObject fiche(JsonObject d, boolean moi) {
        JsonArray corps = new JsonArray();
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : null;
        if (f == null) {
            corps.add(objet("minecraft:name_tag", texte("Ta fiche n'est pas encore liée.\nEn jeu : /atelier lier.", CUIVRE)));
        } else {
            JsonObject sceau = sceauGrade(s(f, "grade_romain", ""));
            if (sceau != null) corps.add(sceau);
            corps.add(tete(s(f, "pseudo", ""), assembler(texteGras(s(f, "nom", "—"), OR), texte("\n", null),
                    texte(s(f, "grade_romain", "I") + " · " + s(f, "grade", ""), OR), texte("\n", null),
                    texte(s(f, "metier", ""), IVOIRE))));
            corps.add(filetGrimoire());
            String[][] champs = {{"Race", "race"}, {"Ordre", "ordre"}, {"Croyance", "croyance"},
                    {"Affinité", "affinite"}, {"Traits", "traits"}};
            JsonArray infos = new JsonArray();
            infos.add("");
            for (String[] c : champs) {
                String v = s(f, c[1], "");
                if (v.isEmpty()) continue;
                infos.add(texte(c[0] + " : ", PIERRE));
                infos.add(texte(v + "\n", IVOIRE));
            }
            if (infos.size() > 1) corps.add(objet("minecraft:writable_book", infos));
            String stats = s(f, "stats", "");
            if (!stats.isEmpty()) corps.add(objet("minecraft:clock", texte(stats, IVOIRE)));
            String devise = s(f, "devise", "");
            if (!devise.isEmpty()) corps.add(ligne(texte("« " + devise + " »", OR)));
            String h = s(f, "histoire", "");
            if (!h.isEmpty()) corps.add(ligne(texte(h, PIERRE)));
        }
        JsonArray b = new JsonArray();
        if (moi) {
            b.add(bouton("✎ Modifier", OR, "fiche_form", null, 150, "Nom, métier, traits, devise, histoire"));
            b.add(bouton("↻ Rafraîchir", IVOIRE, "fiche", null, 150));
        } else {
            b.add(bouton("✉ Lui écrire", ARCANE, "sms_form", f != null ? s(f, "pseudo", "") : "", 150));
            b.add(bouton("♥ Ajouter aux contacts", IVOIRE, "contact_ajouter", f != null ? s(f, "pseudo", "") : "", 150));
        }
        return page("\uE016", moi ? "✎ Ma fiche" : "✎ Fiche de " + (f != null ? s(f, "nom", "?") : "?"), corps, null, b, 2, true);
    }

    static JsonObject liste(JsonObject d, String cle, String titre, String vide, String boutonLabel, String formulaire, String couleur) {
        JsonArray corps = new JsonArray();
        JsonArray items = d != null && d.has(cle) ? d.getAsJsonArray(cle) : new JsonArray();
        String icone = cle.equals("offres") ? "minecraft:emerald" : "minecraft:writable_book";
        if (items.isEmpty()) corps.add(ligne(texte(vide, PIERRE)));
        for (JsonElement e : items) {
            JsonObject a = e.getAsJsonObject();
            String c = s(a, "contenu", "");
            corps.add(objet(icone, assembler(texteGras(s(a, "titre", "?"), couleur),
                    texte("\npar " + s(a, "auteur", "?"), PIERRE),
                    texte(c.isEmpty() ? "" : "\n" + (c.length() > 140 ? c.substring(0, 137) + "…" : c), IVOIRE))));
        }
        JsonArray b = new JsonArray();
        b.add(bouton(boutonLabel, couleur, formulaire, null, 200));
        return page(cle.equals("offres") ? "\uE014" : "\uE013", (cle.equals("offres") ? "◈ " : "☰ ") + titre, corps, null, b, 1, true);
    }

    static JsonObject convocations(JsonObject d) {
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        JsonArray items = d != null && d.has("convocations") ? d.getAsJsonArray("convocations") : new JsonArray();
        if (items.isEmpty()) corps.add(ligne(texte("Aucune convocation à venir.", PIERRE)));
        for (JsonElement e : items) {
            JsonObject c = e.getAsJsonObject();
            corps.add(objet("minecraft:bell", assembler(texteGras(s(c, "titre", "?"), ARCANE),
                    texte("\n" + s(c, "quand", ""), IVOIRE),
                    texte("\nPrésents " + s(c, "oui", "0") + " · Peut-être " + s(c, "peut", "0")
                            + " · Absents " + s(c, "non", "0"), PIERRE))));
            String id = s(c, "id", "0");
            b.add(bouton("✔ Présent · " + raccourcir(s(c, "titre", "?"), 16), ARCANE, "rsvp", id + ":oui", 150));
            b.add(bouton("~ Peut-être", IVOIRE, "rsvp", id + ":peut", 100));
            b.add(bouton("✘ Absent", PIERRE, "rsvp", id + ":non", 100));
        }
        b.add(bouton("✦ Convoquer l'Atelier", OR, "form_convocation", null, 150));
        return page("\uE015", "△ Convocations", corps, null, b, 3, true);
    }

    static JsonObject vote(String question, String initiateur) {
        JsonArray corps = new JsonArray();
        corps.add(ornement());
        corps.add(objet("minecraft:clock", assembler(texteGras(question, OR),
                texte("\nProposé par " + initiateur + " · 60 secondes", PIERRE))));
        corps.add(ornement());
        JsonArray b = new JsonArray();
        b.add(bouton("✔ Oui", OR, "vote", "oui", 120));
        b.add(bouton("✘ Non", PIERRE, "vote", "non", 120));
        JsonObject fen = page("△ Vote de la Loge △", corps, null, b, 2, false);
        return fen;
    }

    static JsonObject formulaire(String titre, JsonArray champs, String envoi, String couleur) {
        JsonArray corps = new JsonArray();
        corps.add(ligne(texte("Ton message sera scellé sur Discord et annoncé en jeu.", PIERRE)));
        JsonArray b = new JsonArray();
        b.add(boutonFormulaire("Sceller et publier", couleur, envoi));
        return page(titre, corps, champs, b, 1, true);
    }

    static JsonArray champsAnnonce() {
        JsonArray c = new JsonArray();
        c.add(champ("titre", "Titre", 100, false));
        c.add(champ("contenu", "Message", 1000, true));
        return c;
    }

    static JsonArray champsOffre() {
        JsonArray c = new JsonArray();
        c.add(champ("propose", "Je propose", 150, false));
        c.add(champ("demande", "Je demande", 150, false));
        c.add(champ("details", "Détails (facultatif)", 500, true));
        return c;
    }

    static JsonArray champsConvocation() {
        JsonArray c = new JsonArray();
        c.add(champ("titre", "Titre", 100, false));
        c.add(champ("quand", "Quand (texte libre)", 60, false));
        c.add(champ("date", "Date pour l'agenda : JJ/MM HH:MM (rappel 10 min avant)", 20, false));
        c.add(champ("details", "Détails (facultatif)", 800, true));
        return c;
    }

    static String raccourcir(String t, int n) {
        return t.length() > n ? t.substring(0, n - 1) + "…" : t;
    }

    static String s(JsonObject o, String cle, String defaut) {
        return o != null && o.has(cle) && !o.get(cle).isJsonNull() ? o.get(cle).getAsString() : defaut;
    }
}
