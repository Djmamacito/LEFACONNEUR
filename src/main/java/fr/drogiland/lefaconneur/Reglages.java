package fr.drogiland.lefaconneur;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reglages lus dans config/lefaconneur.json (cree au premier lancement). */
final class Reglages {
    private static final Path FICHIER = Path.of("config", "lefaconneur.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    String adresse = "ws://50.20.250.182:9025/lien";
    String secret = "";

    static Reglages charger() {
        try {
            if (Files.exists(FICHIER)) {
                Reglages r = GSON.fromJson(Files.readString(FICHIER, StandardCharsets.UTF_8), Reglages.class);
                if (r != null) {
                    if (r.adresse == null) r.adresse = new Reglages().adresse;
                    if (r.secret == null) r.secret = "";
                    return r;
                }
            }
            Reglages r = new Reglages();
            Files.createDirectories(FICHIER.getParent());
            Files.writeString(FICHIER, GSON.toJson(r), StandardCharsets.UTF_8);
            return r;
        } catch (Exception e) {
            LeFaconneur.LOG.error("[LeFaconneur] Impossible de lire config/lefaconneur.json", e);
            return new Reglages();
        }
    }
}
