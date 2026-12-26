package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * v3.6 : toute fenetre d'appli (sans champ a remplir) devient un vrai menu dessine.
 * En-tete (icone de l'appli + details), entrees de la fenetre (tetes, icones), puis les boutons
 * en icones cliquables ; Retour en bas a gauche. Les formulaires restent des fenetres.
 */
final class Rendu {
    private Rendu() {}

    private record Carte(ItemStack icone, String nom, String sous, String couleur, java.util.function.Consumer<Ecran.Clic> action) {}

    static boolean dessiner(ServerPlayer p, JsonObject json) {
        return dessiner(p, json, 0);
    }

    static boolean dessiner(ServerPlayer p, JsonObject json, int page) {
        if (!Telephone.images(p) || json.has("lf_dialogue") || json.has("lf_test")) return false;
        if (!"minecraft:multi_action".equals(Menus.s(json, "type", ""))) return false;
        if (json.has("inputs") && json.getAsJsonArray("inputs").size() > 0) return false;
        JsonArray actions = json.has("actions") ? json.getAsJsonArray("actions") : new JsonArray();
        String titre = texte(json.get("title")).trim();
        String icone = Menus.s(json, "lf_icone", "");
        if (icone.startsWith("app_")) icone = icone.substring(4);
        icone = switch (icone) {
            case "sms" -> "messages";
            case "temple" -> "statut";
            case "tele" -> "television";
            default -> icone;
        };
        if (Glyphes.index(icone) < 0) icone = "page";

        // Corps : texte libre (details) et entrees (tetes, icones-objets)
        List<String> lignes = new ArrayList<>();
        List<Carte> cartes = new ArrayList<>();
        JsonArray body = json.has("body") ? json.getAsJsonArray("body") : new JsonArray();
        for (JsonElement el : body) {
            if (!el.isJsonObject()) continue;
            JsonObject b = el.getAsJsonObject();
            String type = Menus.s(b, "type", "");
            if (type.equals("minecraft:item")) {
                String desc = b.has("description") ? texte(b.getAsJsonObject("description").get("contents")) : "";
                String[] parties = desc.split("\n", 2);
                String nom = parties[0].trim().isEmpty() ? "·" : parties[0].trim();
                String reste = parties.length > 1 ? parties[1] : "";
                JsonObject it = b.getAsJsonObject("item");
                String id = Menus.s(it, "id", "");
                if (id.equals("minecraft:player_head")) {
                    cartes.add(new Carte(Ecran.tete(pseudoDe(it), nom, Menus.OR, reste), nom, reste, Menus.OR, null));
                } else {
                    String g = cmd(it);
                    cartes.add(new Carte(Ecran.icone(p, g != null && Glyphes.index(g) >= 0 ? g : icone, nom, Menus.IVOIRE, reste),
                            nom, reste, Menus.IVOIRE, null));
                }
            } else {
                String t = texte(b.get("contents")).trim();
                if (!t.isEmpty()) lignes.add(t);
            }
        }
        int longueur = String.join(" ", lignes).length();
        if (longueur > 900 && actions.size() <= 2) return false; // page de lecture : la fenetre est plus lisible

        for (JsonElement el : actions) {
            JsonObject b = el.getAsJsonObject();
            JsonObject a = b.has("action") ? b.getAsJsonObject("action") : null;
            if (a == null) continue;
            String id = Menus.s(a, "id", "");
            if (!id.startsWith("lefaconneur:")) continue;
            String act = id.substring("lefaconneur:".length());
            String charge = a.has("payload") ? a.get("payload").getAsString() : null;
            String label = texte(b.get("label")).trim();
            String couleur = couleur(b.get("label"));
            String aide = b.has("tooltip") ? texte(b.get("tooltip")) : "";
            String g = glyphe(act, label, icone);
            cartes.add(new Carte(Ecran.controle(p, g, repli(g), label, couleur, aide), label, aide, couleur,
                    clic -> LeFaconneur.executerAction(clic.joueur(), act, charge == null ? null : StringTag.valueOf(charge))));
        }
        boolean desc = !lignes.isEmpty();
        int premiere = desc ? 2 : 1;
        boolean deux = cartes.stream().allMatch(ca -> Ecran.filtrer(ca.nom(), 99).length() <= 10);
        int parPage = (5 - premiere) * (deux ? 2 : 1);
        int pages = Math.max(1, (cartes.size() + parPage - 1) / parPage);
        int pg = Math.max(0, Math.min(page, pages - 1));

        Ecran e = Ecran.nouveau().titre(p, Apps.fondListe(p), "  " + Menus.raccourcir(titre, 24)
                + (pages > 1 ? " · " + (pg + 1) + "/" + pages : "")).bandeau(icone);
        String entete = lignes.isEmpty() ? "" : lignes.get(0);
        e.poser(0, Ecran.icone(p, icone, titre, Menus.OR, entete), null);
        if (lignes.size() > 1 || longueur > 52) {
            e.poser(8, Ecran.controle(p, "info", Items.BOOK, "📜 Détails", Menus.IVOIRE, String.join("\n", lignes)), null);
        }
        if (desc) {
            String tout = String.join(" · ", lignes).replace("\n", " ");
            String tf = Ecran.filtrer(tout, 999);
            e.texte(2, 1, 0, tf, "#EDE6D6", 31);
            if (tf.length() > 31) e.texte(2, 1, 1, tf.substring(30), "#A39BAE", 31);
        }
        for (int k = 0; k < parPage && pg * parPage + k < cartes.size(); k++) {
            Carte ca = cartes.get(pg * parPage + k);
            int rang = premiere + (deux ? k / 2 : k);
            int col = !deux || k % 2 == 0 ? 0 : 5;
            int fin = deux ? col + 3 : 8;
            int large = deux ? 10 : 29;
            int base = rang * 9 + col;
            e.poser(base, ca.icone(), ca.action());
            if (ca.action() != null) e.zone(base + 1, rang * 9 + fin, ca.icone(), ca.action());
            e.texte(18 * (col + 1) + 1, rang, 0, ca.nom(), ca.couleur(), large);
            if (!ca.sous().isBlank()) e.texte(18 * (col + 1) + 1, rang, 1, ca.sous(), "#A39BAE", large);
        }
        if (pg > 0) e.poser(46, Ecran.controle(p, "precedent", Items.ARROW, "◁ Page " + pg, Menus.IVOIRE),
                c -> dessiner(c.joueur(), json, pg - 1));
        if (pg < pages - 1) e.poser(52, Ecran.controle(p, "suivant", Items.ARROW, "Page " + (pg + 2) + " ▷", Menus.IVOIRE),
                c -> dessiner(c.joueur(), json, pg + 1));
        // Retour (action de sortie de la fenetre) et fermeture
        String retour = "retour";
        if (json.has("exit_action") && json.getAsJsonObject("exit_action").has("action")) {
            JsonObject a = json.getAsJsonObject("exit_action").getAsJsonObject("action");
            String id = Menus.s(a, "id", "lefaconneur:retour");
            if (id.startsWith("lefaconneur:")) retour = id.substring("lefaconneur:".length());
        }
        final String r = retour;
        e.poser(45, Ecran.controle(p, "retour", Items.ARROW, "◁ Retour", Menus.IVOIRE), clic -> LeFaconneur.executerAction(clic.joueur(), r, null));
        e.poser(53, Ecran.controle(p, "fermer", Items.BARRIER, "✕ Fermer", Menus.PIERRE), clic -> clic.joueur().closeContainer());
        e.ouvrir(p);
        return true;
    }

    /** Texte brut d'un composant JSON (sans les glyphes du pack). */
    static String texte(JsonElement e) {
        StringBuilder sb = new StringBuilder();
        texte(e, sb);
        return sb.toString().replace("\u00A0", " ");
    }

    private static void texte(JsonElement e, StringBuilder sb) {
        if (e == null || e.isJsonNull()) return;
        if (e.isJsonPrimitive()) {
            sb.append(e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) texte(x, sb);
        } else {
            JsonObject o = e.getAsJsonObject();
            String police = Menus.s(o, "font", "");
            boolean glyphes = police.equals("lefaconneur:ui") || police.equals("lefaconneur:gui");
            if (!glyphes && o.has("text")) sb.append(o.get("text").getAsString());
            if (o.has("extra")) texte(o.get("extra"), sb);
        }
    }

    private static String couleur(JsonElement e) {
        if (e != null && e.isJsonObject() && e.getAsJsonObject().has("color")) return e.getAsJsonObject().get("color").getAsString().startsWith("#")
                ? e.getAsJsonObject().get("color").getAsString() : Menus.IVOIRE;
        if (e != null && e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) {
                String c = couleur(x);
                if (!c.equals(Menus.IVOIRE)) return c;
            }
        }
        return Menus.IVOIRE;
    }

    private static String pseudoDe(JsonObject item) {
        try {
            JsonElement pr = item.getAsJsonObject("components").get("minecraft:profile");
            if (pr.isJsonPrimitive()) return pr.getAsString();
            return Menus.s(pr.getAsJsonObject(), "name", "");
        } catch (Exception ex) {
            return "";
        }
    }

    private static String cmd(JsonObject item) {
        try {
            String v = item.getAsJsonObject("components").getAsJsonObject("minecraft:custom_model_data").getAsJsonArray("strings")
                    .get(0).getAsString();
            return v.startsWith("lefaconneur:") ? v.substring(12) : null;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Icone d'un bouton selon son action. */
    static String glyphe(String act, String label, String defaut) {
        if (label.startsWith("☑") || label.startsWith("◉")) return "ok";
        if (label.startsWith("☐") || label.startsWith("○")) return "vide";
        if (act.startsWith("app_")) {
            String a = switch (act.substring(4)) {
                case "sms" -> "messages";
                case "temple" -> "statut";
                case "tele" -> "television";
                default -> act.substring(4);
            };
            if (Glyphes.index(a) >= 0) return a;
        }
        if (act.equals("appel_discord_form") || act.equals("appel_discord_id") || act.equals("appel_discord") || act.equals("ligne_discord")) return "lien";
        if (act.startsWith("appel")) return "appels";
        if (act.equals("decrocher")) return "decrocher";
        if (act.equals("refuser") || act.equals("raccrocher")) return "raccrocher";
        if (act.endsWith("_suppr") || act.contains("supprimer") || act.contains("effacer") || act.equals("contact_retirer")) return "retirer";
        if (act.endsWith("_form") || act.startsWith("form_") || act.equals("repondeur")) return "ecrire";
        if (act.startsWith("sms")) return "messages";
        if (act.equals("fil_aimer")) return "statut";
        if (act.startsWith("fil")) return "fil";
        if (act.equals("radio_stop") || act.equals("dnd")) return "silence";
        if (act.startsWith("contact")) return "contacts";
        if (act.startsWith("vote")) return "votes";
        if (act.startsWith("banque")) return "banque";
        if (act.startsWith("repere")) return "repere";
        if (act.startsWith("contenu")) return "contenus";
        if (act.startsWith("tableau")) return "contenus";
        if (act.startsWith("coffre")) return "coffre";
        if (act.startsWith("marche") || act.equals("offre_envoi")) return "marche";
        return switch (act) {
            case "radio" -> "radio";
            case "des" -> "des";
            case "boussole" -> "boussole";
            case "theme" -> "theme";
            case "coque" -> "fiche";
            case "sonnerie" -> "notifs";
            case "volume" -> "reglages";
            case "retour", "accueil" -> "retour";
            case "menu", "grimoire" -> "grimoire";
            case "fiche", "fiche_autre" -> "fiche";
            case "convocations", "rsvp" -> "convocations";
            case "affichage", "affichage_test", "objets" -> "info";
            case "pack_installer" -> "pack";
            case "statut" -> "ecrire";
            case "chroniques" -> "classement";
            default -> Glyphes.index(act) >= 0 ? act : defaut;
        };
    }

    static net.minecraft.world.item.Item repli(String g) {
        return switch (g) {
            case "retour", "precedent" -> Items.ARROW;
            case "ok" -> Items.LIME_DYE;
            case "vide" -> Items.GRAY_DYE;
            case "retirer", "fermer", "raccrocher" -> Items.BARRIER;
            case "ecrire" -> Items.FEATHER;
            case "lien" -> Items.ECHO_SHARD;
            case "info", "page" -> Items.BOOK;
            case "silence" -> Items.GRAY_DYE;
            default -> Ecran.vanilla(g);
        };
    }
}
