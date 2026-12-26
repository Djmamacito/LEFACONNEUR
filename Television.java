package fr.drogiland.lefaconneur;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

/**
 * Television de la Loge : un cadre 3D (item_display, modele du pack), un ecran de texte (text_display,
 * visible meme sans pack) et une zone cliquable (interaction). Clic droit : zapper. Accroupi + coup : retirer.
 */
final class Television {
    private Television() {}

    static final class Poste {
        int id;
        String dimension;
        double x, y, z;
        float yaw;
        int chaine;
        boolean grand;
    }

    private static final Path FICHIER = Path.of("config", "lefaconneur-tv.json");
    private static final Gson GSON = new Gson();
    private static List<Poste> postes = new ArrayList<>();
    static final String[] CHAINES = {"Le Fil", "Le Salon", "Le Temple", "La Chronique", "Le Grimoire"};
    /** Le Salon : derniers messages du chat (Discord et jeu), en direct. */
    private static final java.util.Deque<String[]> SALON = new java.util.ArrayDeque<>();
    private static long derniereMaj = 0;

    static synchronized void salon(String auteur, String texte, boolean discord) {
        SALON.addLast(new String[] {auteur, texte.length() > 80 ? texte.substring(0, 79) + "…" : texte, discord ? "d" : "j"});
        while (SALON.size() > 7) SALON.removeFirst();
        long maintenant = System.currentTimeMillis();
        if (maintenant - derniereMaj < 1500) return;
        derniereMaj = maintenant;
        for (Poste t : postes) if (t.chaine == 1) actualiser(t);
    }

    static void charger() {
        try {
            if (Files.exists(FICHIER)) {
                List<Poste> lu = GSON.fromJson(Files.readString(FICHIER, StandardCharsets.UTF_8),
                        new TypeToken<List<Poste>>() {}.getType());
                if (lu != null) postes = lu;
            }
        } catch (Exception e) {
            LeFaconneur.LOG.warn("[LeFaconneur] Fichier des télévisions illisible.");
        }
    }

    private static synchronized void sauver() {
        try {
            Files.createDirectories(FICHIER.getParent());
            Files.writeString(FICHIER, GSON.toJson(postes), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    /** Pose une television sur la face d'un bloc (murs seulement). */
    static boolean installer(ServerPlayer p, BlockPos bloc, Direction face) {
        if (face == null || face.getAxis().isVertical()) {
            p.sendSystemMessage(Charte.alerte("Pose la télévision contre un mur."));
            return false;
        }
        Poste t = new Poste();
        t.id = postes.stream().mapToInt(q -> q.id).max().orElse(0) + 1;
        t.dimension = p.level().dimension().identifier().toString();
        t.x = bloc.getX() + 0.5 + face.getStepX() * 0.62;
        t.y = bloc.getY() + 0.9;
        t.z = bloc.getZ() + 0.5 + face.getStepZ() * 0.62;
        t.yaw = switch (face) {
            case NORTH -> 180f;
            case WEST -> 90f;
            case EAST -> -90f;
            default -> 0f;
        };
        t.chaine = 0;
        double ex = face.getStepX() * 0.32, ez = face.getStepZ() * 0.32;
        String dans = "execute in " + t.dimension + " run ";
        String tag = "Tags:[\"lefaconneur_tv\",\"lftv_" + t.id + "\"]";
        // v3.6 : poste en blocs d'affichage (3D vanilla, visible sans pack ni damier)
        String[][] pieces = {
                {"polished_blackstone", "-1.5", "-1.0", "-0.1", "3", "2", "0.2"},
                {"black_concrete", "-1.35", "-0.85", "0.1", "2.7", "1.7", "0.02"},
                {"black_concrete", "-1.35", "-0.85", "-0.12", "2.7", "1.7", "0.02"},
                {"gold_block", "-1.52", "-1.05", "-0.12", "3.04", "0.07", "0.24"},
                {"gold_block", "-1.52", "0.98", "-0.12", "3.04", "0.07", "0.24"},
                {"lightning_rod", "-0.2", "1.0", "-0.2", "0.4", "0.7", "0.4"},
                {"amethyst_cluster", "1.1", "-0.98", "0.12", "0.3", "0.3", "0.3"},
        };
        for (String[] b : pieces) {
            LeFaconneur.executer(dans + "summon block_display " + f(t.x) + " " + f(t.y) + " " + f(t.z)
                    + " {" + tag + ",Rotation:[" + t.yaw + "f,0f],block_state:{Name:\"minecraft:" + b[0] + "\"},brightness:{sky:15,block:13},"
                    + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[" + b[1] + "f," + b[2] + "f,"
                    + b[3] + "f],scale:[" + b[4] + "f," + b[5] + "f," + b[6] + "f]}}");
        }
        LeFaconneur.executer(dans + "summon text_display " + f(t.x + ex) + " " + f(t.y - 0.62) + " " + f(t.z + ez)
                + " {" + tag + ",Rotation:[" + t.yaw + "f,0f],billboard:\"fixed\",line_width:260,background:-15726574,"
                + "text_opacity:255,alignment:\"left\",brightness:{sky:15,block:15},"
                + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[0.55f,0.55f,0.55f]},"
                + "text:{text:\"△ LeFaçonneur TV\",color:\"#D8B66A\"}}");
        LeFaconneur.executer(dans + "summon interaction " + f(t.x) + " " + f(t.y - 1.0) + " " + f(t.z)
                + " {" + tag + ",width:2.6f,height:2.2f,response:true}");
        postes.add(t);
        sauver();
        actualiser(t);
        LeFaconneur.envoyer("tv_request", null, null);
        p.sendSystemMessage(Charte.murmure("Télévision installée. Clic droit : zapper · accroupi + clic droit : grand écran · "
                + "accroupi + coup : la retirer."));
        Telephone.succes(p.getName().getString(), "televisionnaire");
        return true;
    }

    static Poste trouver(java.util.Set<String> tags) {
        for (String tag : tags) {
            if (tag.startsWith("lftv_")) {
                try {
                    int id = Integer.parseInt(tag.substring(5));
                    for (Poste t : postes) if (t.id == id) return t;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    static void zapper(ServerPlayer p, Poste t) {
        t.chaine = (t.chaine + 1) % CHAINES.length;
        sauver();
        actualiser(t);
        Telephone.bip(p, "minecraft:block.note_block.hat", 1.8);
        p.sendSystemMessage(Charte.t("📺 ", Charte.BRONZE).append(Charte.t("Chaîne : " + CHAINES[t.chaine], Charte.OR)));
    }

    /** Accroupi + clic droit : grand ecran (texte plus gros, plus lisible de loin). */
    static void zoom(ServerPlayer p, Poste t) {
        t.grand = !t.grand;
        sauver();
        String e = t.grand ? "0.75f" : "0.55f";
        LeFaconneur.executer("execute in " + t.dimension + " run data merge entity @e[type=text_display,tag=lftv_" + t.id
                + ",limit=1] {line_width:" + (t.grand ? 200 : 260) + ",transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                + "translation:[0f,0f,0f],scale:[" + e + "," + e + "," + e + "]}}");
        Telephone.bip(p, "minecraft:block.note_block.bit", t.grand ? 1.4 : 0.9);
        p.sendSystemMessage(Charte.murmure(t.grand ? "Grand écran." : "Écran normal."));
    }

    static void retirer(ServerPlayer p, Poste t) {
        LeFaconneur.executer("execute in " + t.dimension + " run kill @e[tag=lftv_" + t.id + "]");
        postes.remove(t);
        sauver();
        Telephone.donnerTelevision(p);
        p.sendSystemMessage(Charte.murmure("Télévision retirée et rangée dans ton inventaire."));
    }

    /** Halo de l'orbe et parasites lumineux autour des televisions, toutes les 4 secondes. */
    static void ambiance() {
        try {
            for (Poste t : postes) {
                double oy = t.y + 1.95;
                LeFaconneur.executer("execute in " + t.dimension + " positioned " + f(t.x) + " " + f(oy) + " " + f(t.z)
                        + " if entity @a[distance=..24] run particle minecraft:end_rod ~ ~ ~ 0.06 0.06 0.06 0.005 1");
                if (t.chaine == 1) LeFaconneur.executer("execute in " + t.dimension + " positioned " + f(t.x) + " " + f(t.y - 0.6)
                        + " " + f(t.z) + " if entity @a[distance=..16] run particle minecraft:glow ~ ~ ~ 0.8 0.4 0.8 0 1");
            }
        } catch (Exception ignored) {
        }
        Telephone.plus_tard(4000, Television::ambiance);
    }

    static void actualiser() {
        for (Poste t : postes) actualiser(t);
    }

    private static void actualiser(Poste t) {
        JsonArray texte = ecran(t.chaine);
        JsonObject racine = new JsonObject();
        racine.addProperty("text", "");
        racine.add("extra", texte);
        LeFaconneur.executer("execute in " + t.dimension + " run data merge entity @e[type=text_display,tag=lftv_"
                + t.id + ",limit=1] {text:" + racine + "}");
    }

    private static JsonObject l(String texte, String couleur) {
        return Menus.texte(texte, couleur);
    }

    private static JsonArray ecran(int chaine) {
        JsonObject tv = Telephone.tv;
        JsonArray a = new JsonArray();
        a.add(Menus.texteGras("△ " + CHAINES[chaine].toUpperCase(Locale.ROOT) + "\n", Menus.OR));
        a.add(l("✦ ─────────── ✦\n", Menus.BRONZE_HEX));
        switch (chaine) {
            case 0 -> {
                JsonArray fil = tv.has("fil") ? tv.getAsJsonArray("fil") : new JsonArray();
                if (fil.isEmpty()) a.add(l("Le Fil est calme…\n", Menus.PIERRE));
                for (JsonElement e : fil) {
                    JsonObject p = e.getAsJsonObject();
                    a.add(l("◈ " + Menus.s(p, "auteur", "?"), Menus.ARCANE));
                    a.add(l("  ♥ " + Menus.s(p, "likes", "0") + "\n", "#E07A9A"));
                    a.add(l(Menus.s(p, "texte", "") + "\n", Menus.IVOIRE));
                }
            }
            case 1 -> {
                if (SALON.isEmpty()) a.add(l("Le salon est silencieux…\n", Menus.PIERRE));
                synchronized (Television.class) {
                    for (String[] m : SALON) {
                        a.add(l((m[2].equals("d") ? "◈ " : "◇ ") + m[0] + " ", m[2].equals("d") ? Menus.ARCANE : Menus.CUIVRE));
                        a.add(l(m[1] + "\n", Menus.IVOIRE));
                    }
                }
            }
            case 2 -> {
                List<String> noms = LeFaconneur.serveur.getPlayerList().getPlayers().stream()
                        .map(p -> p.getName().getString()).toList();
                a.add(l("Dans le Temple · " + noms.size() + "\n", Menus.ARCANE));
                a.add(l((noms.isEmpty() ? "Personne" : String.join(", ", noms)) + "\n\n", Menus.IVOIRE));
                a.add(l("Santé : " + LeFaconneur.santeServeur() + "\n", Menus.PIERRE));
            }
            case 3 -> {
                String defi = Menus.s(tv, "defi", "");
                a.add(l("✦ Défi de la Loge\n", Menus.ARCANE));
                a.add(l((defi.isEmpty() ? "Aucun défi en cours" : defi) + "\n\n", Menus.IVOIRE));
                a.add(l("◷ Heures cette semaine\n", Menus.CUIVRE));
                a.add(l(Menus.s(tv, "temps", "—") + "\n\n", Menus.IVOIRE));
                a.add(l("✦ Chapitres accomplis\n", Menus.CUIVRE));
                a.add(l(Menus.s(tv, "chapitres", "—") + "\n", Menus.IVOIRE));
            }
            default -> {
                JsonArray ann = tv.has("annonces") ? tv.getAsJsonArray("annonces") : new JsonArray();
                if (ann.isEmpty()) a.add(l("Aucune annonce.\n", Menus.PIERRE));
                for (JsonElement e : ann) {
                    JsonObject p = e.getAsJsonObject();
                    a.add(l("☰ " + Menus.s(p, "titre", "?") + "\n", Menus.IVOIRE));
                    a.add(l("   par " + Menus.s(p, "auteur", "?") + "\n", Menus.PIERRE));
                }
            }
        }
        a.add(l("\n◉ Clic droit : chaîne suivante", Menus.BRONZE_HEX));
        return a;
    }
}
