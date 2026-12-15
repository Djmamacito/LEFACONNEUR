package fr.drogiland.lefaconneur;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Retient les dimensions deja visitees par chaque joueur, pour n'annoncer que les premieres fois. */
final class Dimensions {
    private static final Path FICHIER = Path.of("config", "lefaconneur-dimensions.json");
    private static final Gson GSON = new Gson();
    private final Map<String, Set<String>> visites;

    Dimensions() {
        Map<String, Set<String>> lu = null;
        try {
            if (Files.exists(FICHIER)) {
                lu = GSON.fromJson(Files.readString(FICHIER, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, Set<String>>>() {}.getType());
            }
        } catch (Exception e) {
            LeFaconneur.LOG.warn("[LeFaconneur] Fichier des dimensions illisible, on repart de zero.");
        }
        visites = lu != null ? lu : new HashMap<>();
    }

    synchronized boolean premiereVisite(String joueur, String dimension) {
        if (dimension.equals("minecraft:overworld")) return false;
        boolean nouvelle = visites.computeIfAbsent(joueur, k -> new HashSet<>()).add(dimension);
        if (nouvelle) {
            try {
                Files.createDirectories(FICHIER.getParent());
                Files.writeString(FICHIER, GSON.toJson(visites), StandardCharsets.UTF_8);
            } catch (Exception e) {
                LeFaconneur.LOG.warn("[LeFaconneur] Impossible d'enregistrer les dimensions.", e);
            }
        }
        return nouvelle;
    }

    static String nomLisible(String id) {
        return switch (id) {
            case "minecraft:the_nether" -> "du Nether";
            case "minecraft:the_end" -> "de l'End";
            default -> {
                String chemin = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
                chemin = chemin.substring(chemin.lastIndexOf('/') + 1).replace('_', ' ');
                yield chemin.isEmpty() ? id : "de " + Character.toUpperCase(chemin.charAt(0)) + chemin.substring(1);
            }
        };
    }
}
