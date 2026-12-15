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

    static JsonObject ornement() {
        return ligne(texte("✦ ─────── △ ─────── ✦", "#8A6A3A"));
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
        if (retour) d.add("exit_action", bouton("Retour à l'Atelier", PIERRE, "menu", null, 200));
        return d;
    }

    static void ouvrir(MinecraftServer serveur, ServerPlayer joueur, JsonObject json) {
        try {
            Dialog dialogue = Dialog.DIRECT_CODEC
                    .parse(serveur.registryAccess().createSerializationContext(JsonOps.INSTANCE), json)
                    .getOrThrow();
            joueur.openDialog(Holder.direct(dialogue));
        } catch (Exception e) {
            LeFaconneur.LOG.error("[LeFaconneur] Fenetre invalide : {}", e.getMessage());
            joueur.sendSystemMessage(Charte.alerte("Le menu n'a pas pu s'ouvrir : " + e.getMessage()));
        }
    }

    // --- Fenetres ----------------------------------------------------------------
    static JsonObject principal(JsonObject d, List<String> enLigne, boolean relie) {
        JsonArray corps = new JsonArray();
        corps.add(ornement());
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : null;
        if (f != null) {
            JsonArray carte = assembler(texteGras(s(f, "nom", "?"), IVOIRE), texte("\n", null),
                    texte(s(f, "grade_romain", "I") + " · " + s(f, "grade", ""), OR));
            String ordre = s(f, "ordre", "");
            if (!ordre.isEmpty()) {
                carte.add(texte("\n", null));
                carte.add(texte("◈ " + ordre, CUIVRE));
            }
            corps.add(objet("minecraft:name_tag", carte));
        } else {
            corps.add(objet("minecraft:name_tag", texte(relie
                    ? "Aucune fiche liée.\nEn jeu : /atelier lier, puis suis les instructions."
                    : "LeFaçonneur est injoignable pour le moment.", CUIVRE)));
        }
        corps.add(objet("minecraft:ender_eye", assembler(texte("Dans le Temple · " + enLigne.size() + "\n", ARCANE),
                texte(String.join(", ", enLigne), IVOIRE))));
        corps.add(ornement());
        JsonArray b = new JsonArray();
        b.add(bouton("✎ Ma fiche", OR, "fiche", null, 150, "Ton personnage, ton grade et ton histoire"));
        b.add(bouton("☰ Le Grimoire", IVOIRE, "grimoire", null, 150, "Les annonces de l'Atelier"));
        b.add(bouton("◈ Le Marché", CUIVRE, "marche", null, 150, "Échanges et pactes entre joueurs"));
        b.add(bouton("△ Convocations", ARCANE, "convocations", null, 150, "Les prochaines tenues de l'Atelier"));
        JsonObject fen = fenetre("△ L'Atelier de LeFaçonneur △", corps, null, b, 2, false);
        fen.add("exit_action", bouton("Fermer", PIERRE, "fermer", null, 150));
        return fen;
    }

    static JsonObject fiche(JsonObject d) {
        JsonArray corps = new JsonArray();
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : null;
        if (f == null) {
            corps.add(objet("minecraft:name_tag", texte("Ta fiche n'est pas encore liée.\nEn jeu : /atelier lier.", CUIVRE)));
        } else {
            corps.add(objet("minecraft:name_tag", assembler(texteGras(s(f, "nom", "—"), OR), texte("\n", null),
                    texte(s(f, "grade_romain", "I") + " · " + s(f, "grade", ""), OR), texte("\n", null),
                    texte(s(f, "metier", ""), IVOIRE))));
            corps.add(ornement());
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
        corps.add(ornement());
        corps.add(ligne(texte("Pour modifier ta fiche : /fiche sur Discord.", PIERRE)));
        JsonArray b = new JsonArray();
        b.add(bouton("↻ Rafraîchir", IVOIRE, "fiche_maj", null, 150));
        return fenetre("✎ Fiche de l'Atelier", corps, null, b, 1, true);
    }

    static JsonObject liste(JsonObject d, String cle, String titre, String vide, String boutonLabel, String formulaire, String couleur) {
        JsonArray corps = new JsonArray();
        JsonArray items = d != null && d.has(cle) ? d.getAsJsonArray(cle) : new JsonArray();
        corps.add(ornement());
        String icone = cle.equals("offres") ? "minecraft:emerald" : "minecraft:paper";
        if (items.isEmpty()) corps.add(ligne(texte(vide, PIERRE)));
        for (JsonElement e : items) {
            JsonObject a = e.getAsJsonObject();
            String c = s(a, "contenu", "");
            corps.add(objet(icone, assembler(texteGras(s(a, "titre", "?"), couleur),
                    texte("\npar " + s(a, "auteur", "?"), PIERRE),
                    texte(c.isEmpty() ? "" : "\n" + (c.length() > 140 ? c.substring(0, 137) + "…" : c), IVOIRE))));
        }
        corps.add(ornement());
        JsonArray b = new JsonArray();
        b.add(bouton(boutonLabel, couleur, formulaire, null, 200));
        return fenetre((cle.equals("offres") ? "◈ " : "☰ ") + titre, corps, null, b, 1, true);
    }

    static JsonObject convocations(JsonObject d) {
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        JsonArray items = d != null && d.has("convocations") ? d.getAsJsonArray("convocations") : new JsonArray();
        corps.add(ornement());
        if (items.isEmpty()) corps.add(ligne(texte("Aucune convocation à venir.", PIERRE)));
        for (JsonElement e : items) {
            JsonObject c = e.getAsJsonObject();
            corps.add(objet("minecraft:bell", assembler(texteGras(s(c, "titre", "?"), ARCANE),
                    texte("\n" + s(c, "quand", ""), IVOIRE),
                    texte("\nPrésents " + s(c, "oui", "0") + " · Peut-être " + s(c, "peut", "0")
                            + " · Absents " + s(c, "non", "0"), PIERRE))));
            String id = s(c, "id", "0");
            b.add(bouton("Je viens : " + raccourcir(s(c, "titre", "?"), 18), ARCANE, "rsvp", id + ":oui", 150));
            b.add(bouton("Absent", PIERRE, "rsvp", id + ":non", 150));
        }
        corps.add(ornement());
        b.add(bouton("✦ Convoquer l'Atelier", OR, "form_convocation", null, 150));
        return fenetre("△ Convocations", corps, null, b, 2, true);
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
        JsonObject fen = fenetre("△ Vote de la Loge △", corps, null, b, 2, false);
        return fen;
    }

    static JsonObject formulaire(String titre, JsonArray champs, String envoi, String couleur) {
        JsonArray corps = new JsonArray();
        corps.add(ligne(texte("Ton message sera scellé sur Discord et annoncé en jeu.", PIERRE)));
        JsonArray b = new JsonArray();
        b.add(boutonFormulaire("Sceller et publier", couleur, envoi));
        return fenetre(titre, corps, champs, b, 1, true);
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
        c.add(champ("quand", "Quand", 60, false));
        c.add(champ("details", "Détails (facultatif)", 800, true));
        return c;
    }

    private static String raccourcir(String t, int n) {
        return t.length() > n ? t.substring(0, n - 1) + "…" : t;
    }

    static String s(JsonObject o, String cle, String defaut) {
        return o != null && o.has(cle) && !o.get(cle).isJsonNull() ? o.get(cle).getAsString() : defaut;
    }
}
