package fr.drogiland.lefaconneur;

import java.util.List;

/**
 * v3.6 : les icones des menus dessines sont des glyphes de police places dans le titre de l'inventaire
 * (les textures d'objets du pack ne s'affichent pas sur tous les PC du modpack ; les polices, si).
 * Meme ordre que le pack (icones2.ORDRE).
 */
final class Glyphes {
    private Glyphes() {}

    static final List<String> ORDRE = List.of(
            "fil", "appels", "notifs", "repondeur", "reglages", "fiche", "grimoire", "marche", "convocations", "repere",
            "votes", "classement", "defi", "succes", "statut", "television", "messages", "contacts", "coffre", "radio",
            "boussole", "contenus", "des", "theme", "photo", "banque", "agenda",
            "verrou", "retour", "suivant", "precedent", "ajouter", "retirer", "actualiser", "fermer", "ecrire", "groupe",
            "decrocher", "raccrocher", "lien", "pack", "info", "ok", "silence", "page", "vide");

    static int index(String nom) {
        if (nom == null) return -1;
        return ORDRE.indexOf(nom.startsWith("app_") ? nom.substring(4) : nom);
    }

    /** Glyphe d'une icone pour une rangee (0 a 5) de la grille 9 x 6. */
    static char icone(int rangee, int index) {
        return (char) (0xE600 + rangee * 0x40 + index);
    }

    /** Pastille de notification : n de 1 a 9, au-dela « + ». */
    static char badge(int rangee, int n) {
        int i = Math.max(1, Math.min(10, n)) - 1;
        return (char) (0xE800 + rangee * 0x10 + i);
    }

    /** Deplacement horizontal (pixels d'interface) avec les espaces du pack : puissances de deux. */
    static String decale(int px) {
        StringBuilder sb = new StringBuilder();
        boolean neg = px < 0;
        int v = Math.abs(px);
        for (int k = 9; k >= 0; k--) {
            int p = 1 << k;
            while (v >= p) {
                sb.append((char) ((neg ? 0xF010 : 0xF020) + k));
                v -= p;
            }
        }
        return sb.toString();
    }
}
