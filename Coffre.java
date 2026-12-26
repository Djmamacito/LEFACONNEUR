package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Coffre de la Loge (un cadeau par jour, avec roulette) et Radio du Temple. */
final class Coffre {
    private Coffre() {}

    /** Un lot : id d'objet (vanilla ou modde), quantite, nom affiche. */
    static final class Lot {
        String id;
        int nombre = 1;
        String nom;

        Lot() {}

        Lot(String id, int nombre, String nom) {
            this.id = id;
            this.nombre = nombre;
            this.nom = nom;
        }
    }

    static final class Suivi {
        String jour = "";
        int serie = 0;
        int ouverts = 0;
    }

    private static final Path LOTS = Path.of("config", "lefaconneur-coffre.json");
    private static final Path SUIVI = Path.of("config", "lefaconneur-coffre-joueurs.json");
    private static Map<String, List<Lot>> lots = new LinkedHashMap<>();
    private static Map<String, Suivi> suivi = new HashMap<>();
    private static final Set<String> EN_COURS = ConcurrentHashMap.newKeySet();
    private static final Random HASARD = new Random();

    static final String[] RARETES = {"commun", "rare", "epique", "legendaire"};
    static final String[] NOMS = {"Commun", "Rare", "Épique", "LÉGENDAIRE"};
    static final String[] COULEURS = {"#EDE6D6", "#6FB7E8", "#A78BFA", "#D8B66A"};

    static void charger() {
        if (!Files.exists(LOTS)) {
            Map<String, List<Lot>> d = new LinkedHashMap<>();
            d.put("commun", List.of(new Lot("minecraft:bread", 16, "16 pains"), new Lot("minecraft:torch", 32, "32 torches"),
                    new Lot("minecraft:cooked_beef", 12, "12 steaks"), new Lot("minecraft:iron_ingot", 8, "8 lingots de fer"),
                    new Lot("minecraft:coal", 24, "24 charbons"), new Lot("minecraft:arrow", 24, "24 flèches"),
                    new Lot("minecraft:golden_carrot", 8, "8 carottes dorées"), new Lot("minecraft:copper_ingot", 16, "16 lingots de cuivre")));
            d.put("rare", List.of(new Lot("minecraft:diamond", 3, "3 diamants"), new Lot("minecraft:golden_apple", 2, "2 pommes dorées"),
                    new Lot("minecraft:experience_bottle", 16, "16 fioles d'expérience"), new Lot("minecraft:emerald", 10, "10 émeraudes"),
                    new Lot("minecraft:ender_pearl", 6, "6 perles de l'End"), new Lot("minecraft:name_tag", 1, "1 étiquette")));
            d.put("epique", List.of(new Lot("minecraft:totem_of_undying", 1, "1 totem d'immortalité"),
                    new Lot("minecraft:diamond", 8, "8 diamants"), new Lot("minecraft:netherite_scrap", 2, "2 débris de netherite"),
                    new Lot("minecraft:experience_bottle", 48, "48 fioles d'expérience")));
            d.put("legendaire", List.of(new Lot("minecraft:netherite_ingot", 1, "1 lingot de netherite"),
                    new Lot("minecraft:enchanted_golden_apple", 1, "1 pomme dorée enchantée"),
                    new Lot("minecraft:diamond_block", 3, "3 blocs de diamant")));
            Telephone.ecrireJson(LOTS, d);
        }
        lots = Telephone.lireJson(LOTS, new TypeToken<LinkedHashMap<String, List<Lot>>>() {}.getType(), new LinkedHashMap<>());
        // Les lots dont l'objet n'existe pas (faute de frappe, mod retire) sont ecartes pour ne jamais "voler" un tirage
        for (List<Lot> l : lots.values()) {
            l.removeIf(lot -> {
                try {
                    boolean ok = net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .containsKey(net.minecraft.resources.Identifier.parse(lot.id));
                    if (!ok) LeFaconneur.LOG.warn("[LeFaconneur] Coffre : objet inconnu ignoré : {}", lot.id);
                    return !ok;
                } catch (Exception e) {
                    return true;
                }
            });
        }
        suivi = Telephone.lireJson(SUIVI, new TypeToken<HashMap<String, Suivi>>() {}.getType(), new HashMap<>());
    }

    private static LocalDate aujourdhui() {
        return LocalDate.now(Telephone.PARIS);
    }

    static boolean disponible(ServerPlayer p) {
        Suivi s = suivi.get(Telephone.cle(p));
        return s == null || !aujourdhui().toString().equals(s.jour);
    }

    private static int serieProchaine(ServerPlayer p) {
        Suivi s = suivi.get(Telephone.cle(p));
        if (s == null || s.jour.isEmpty()) return 1;
        return aujourdhui().minusDays(1).toString().equals(s.jour) ? s.serie + 1 : 1;
    }

    /** Chances (en %) selon la serie de jours : plus elle est longue, plus c'est beau. */
    static double[] chances(int serie) {
        int bonus = Math.min(serie, 7);
        double leg = 2 + bonus * 0.5, epi = 8 + bonus * 1.5, rare = 25 + bonus * 2;
        return new double[] {100 - leg - epi - rare, rare, epi, leg};
    }

    static void action(ServerPlayer p, String action, Tag payload) {
        switch (action) {
            case "app_coffre" -> Menus.ouvrir(LeFaconneur.serveur, p, ecran(p));
            case "coffre_ouvrir" -> ouvrir(p);
            case "coffre_lots" -> Menus.ouvrir(LeFaconneur.serveur, p, listeLots());
            case "app_radio" -> {
                if (Telephone.images(p)) radioEcran(p);
                else Menus.ouvrir(LeFaconneur.serveur, p, radio());
            }
            case "radio" -> jouer(p, Telephone.texte(payload));
            case "radio_stop" -> {
                LeFaconneur.executer("stopsound " + Telephone.nom(p) + " record");
                p.sendSystemMessage(Charte.murmure("♫ Radio coupée."));
            }
            default -> { }
        }
    }

    static JsonObject ecran(ServerPlayer p) {
        boolean dispo = disponible(p);
        int serie = dispo ? serieProchaine(p) : suivi.get(Telephone.cle(p)).serie;
        double[] c = chances(serie);
        JsonArray corps = new JsonArray();
        String attente;
        if (dispo) {
            attente = "Il t'attend ! Ouvre-le pour découvrir ton cadeau du jour.";
        } else {
            long minutes = ChronoUnit.MINUTES.between(LocalDateTime.now(Telephone.PARIS), aujourdhui().plusDays(1).atStartOfDay());
            attente = "Déjà ouvert aujourd'hui. Prochain coffre dans " + (minutes / 60) + " h " + (minutes % 60) + " min.";
        }
        corps.add(Menus.image(dispo ? "\uE020" : "\uE021", null));
        corps.add(Menus.objetPack("app_coffre", Menus.assembler(Menus.texteGras(attente + "\n", dispo ? Menus.OR : Menus.IVOIRE),
                Menus.texte("Série : " + serie + " jour" + (serie > 1 ? "s" : "") + (serie % 7 == 0 ? " · bonus de la semaine : rare garanti !" : ""),
                        Menus.CUIVRE)), 16, 16));
        JsonArray t = new JsonArray();
        for (int i = 3; i >= 0; i--) {
            t.add(Menus.texte((i < 3 ? "  " : "") + NOMS[i] + " " + String.format(java.util.Locale.ROOT, "%.1f", c[i]) + " %", COULEURS[i]));
        }
        corps.add(Menus.ligne(t));
        corps.add(Menus.ligne(Menus.texte("Reviens chaque jour : ta série augmente les chances de butin épique et légendaire.",
                Menus.PIERRE)));
        JsonArray b = new JsonArray();
        if (dispo) b.add(Menus.bouton("🎁 Ouvrir le coffre", Menus.OR, "coffre_ouvrir", null, 200));
        b.add(Menus.bouton("☰ Voir les lots", Menus.IVOIRE, "coffre_lots", null, 200));
        return Telephone.appFenetre("🎁 Coffre de la Loge", "app_coffre", Telephone.entete("Coffre de la Loge", "Un cadeau par jour"),
                corps, b, 1);
    }

    private static int tirer(double[] c) {
        double x = HASARD.nextDouble() * 100, cumul = 0;
        for (int i = 3; i >= 0; i--) {
            cumul += c[i];
            if (x < cumul) return i;
        }
        return 0;
    }

    private static Lot lotAuHasard(int rarete) {
        for (int r = rarete; r >= 0; r--) {
            List<Lot> l = lots.get(RARETES[r]);
            if (l != null && !l.isEmpty()) return l.get(HASARD.nextInt(l.size()));
        }
        return new Lot("minecraft:bread", 8, "8 pains");
    }

    static JsonObject listeLots() {
        JsonArray corps = new JsonArray();
        for (int r = 3; r >= 0; r--) {
            List<Lot> l = lots.get(RARETES[r]);
            if (l == null || l.isEmpty()) continue;
            JsonArray t = Menus.assembler(Menus.texteGras(NOMS[r] + "\n", COULEURS[r]));
            StringBuilder noms = new StringBuilder();
            for (Lot lot : l) noms.append(noms.length() > 0 ? " · " : "").append(lot.nom);
            t.add(Menus.texte(noms.toString(), Menus.IVOIRE));
            corps.add(Menus.ligne(t));
        }
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("◁ Coffre", Menus.IVOIRE, "app_coffre", null, 150));
        return Telephone.appFenetre("☰ Lots du Coffre", "app_coffre", Telephone.entete("Les lots possibles",
                "Le Grand Maître peut les changer"), corps, b, 1);
    }

    static void ouvrir(ServerPlayer p) {
        String k = Telephone.cle(p);
        if (!disponible(p) || !EN_COURS.add(k)) return;
        int serie = serieProchaine(p);
        Suivi s = suivi.computeIfAbsent(k, x -> new Suivi());
        s.jour = aujourdhui().toString();
        s.serie = serie;
        s.ouverts++;
        Telephone.ecrireJson(SUIVI, suivi);

        int rarete = tirer(chances(serie));
        if (serie % 7 == 0 && rarete == 0) rarete = 1;
        Lot gain = lotAuHasard(rarete);
        final int r = rarete;
        LeFaconneur.executer("execute at " + Telephone.nom(p) + " run playsound minecraft:block.chest.open master "
                + Telephone.nom(p) + " ~ ~ ~ 1 0.8");

        // Roulette : 22 tirages qui ralentissent, puis le vrai gain.
        List<Integer> rar = new ArrayList<>();
        for (int i = 0; i < 21; i++) rar.add(tirer(chances(serie + 3)));
        if (Telephone.images(p)) {
            roulette(p, gain, r, serie, k);
            return;
        }
        long t = 400;
        for (int i = 0; i < 22; i++) {
            final int etape = i;
            final Lot affiche = i == 21 ? gain : lotAuHasard(rar.get(i));
            final int ra = i == 21 ? r : rar.get(i);
            Telephone.plus_tard(t, () -> {
                if (p.isRemoved()) return;
                Telephone.barre(p, Charte.t("🎁 ", Charte.OR).append(Charte.t("▸ ", Charte.BRONZE))
                        .append(Charte.t(affiche.nom, Integer.parseInt(COULEURS[ra].substring(1), 16)))
                        .append(Charte.t(" ◂", Charte.BRONZE)));
                Telephone.bip(p, "minecraft:block.note_block.hat", 0.8 + etape * 0.05);
            });
            t += 60 + (long) i * i * 2;
        }
        Telephone.plus_tard(t + 700, () -> {
            EN_COURS.remove(k);
            if (p.isRemoved()) {
                rendreAPlusTard(k, gain);
                return;
            }
            recompenser(p, gain, r, serie);
        });
    }

    // --- Roulette dessinee (v3.6, facon « case opening ») -----------------------------------------
    static net.minecraft.world.item.ItemStack pileLot(Lot l, int rarete) {
        net.minecraft.world.item.Item it = net.minecraft.world.item.Items.CHEST;
        try {
            it = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(l.id));
        } catch (Exception ignored) {
        }
        return Ecran.pile(it, Math.max(1, l.nombre), l.nom, COULEURS[rarete], NOMS[rarete]);
    }

    private static void roulette(ServerPlayer p, Lot gain, int r, int serie, String k) {
        int n = 34, cible = 28;
        List<Lot> bande = new ArrayList<>();
        List<Integer> rars = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int ra = i == cible ? r : tirer(chances(serie + 3));
            rars.add(ra);
            bande.add(i == cible ? gain : lotAuHasard(ra));
        }
        Ecran e = Ecran.nouveau().sansAnimation().titre(p, Apps.fondRoulette(p), "  🎁 Coffre de la Loge · série " + serie);
        e.poser(4, Ecran.icone(p, "coffre", "Coffre du jour", Menus.OR, "Série : " + serie + " jour" + (serie > 1 ? "s" : "")), null);
        for (int c = 0; c < 9; c++) e.poser(18 + c, pileLot(bande.get(c), rars.get(c)), null);
        e.poser(45, Ecran.controle(p, "retour", net.minecraft.world.item.Items.ARROW, "◁ Accueil", Menus.IVOIRE),
                c -> LeFaconneur.executerAction(c.joueur(), "accueil", null));
        e.ouvrir(p);
        long t = 300;
        int pas = cible - 4;
        for (int s = 1; s <= pas; s++) {
            final int pos = s;
            Telephone.plus_tard(t, () -> {
                for (int c = 0; c < 9; c++) e.majCase(18 + c, pileLot(bande.get(pos + c), rars.get(pos + c)));
                Telephone.bip(p, "minecraft:block.note_block.hat", 0.8 + pos * 0.04);
            });
            t += 45 + (long) s * s / 2 * 3;
        }
        final long fin = t + 500;
        Telephone.plus_tard(fin, () -> {
            EN_COURS.remove(k);
            if (p.isRemoved()) {
                rendreAPlusTard(k, gain);
                return;
            }
            e.majCase(13, pileLot(gain, r));
            e.majCase(31, pileLot(gain, r));
            e.majTitre("  ✦ " + NOMS[r] + " ✦ " + gain.nom);
            recompenser(p, gain, r, serie);
        });
    }

    // --- Radio dessinee : les vrais disques ----------------------------------------------------
    static void radioEcran(ServerPlayer p) {
        Ecran e = Ecran.nouveau().titre(p, Apps.fondListe(p), "  ♫ Radio du Temple").bandeau("radio");
        e.poser(0, Ecran.icone(p, "radio", "Radio du Temple", Menus.OR, "Seul toi l'entends.",
                "Volume : curseur « Juke-box / blocs musicaux »."), null);
        int i = 10;
        for (String[] d : DISQUES) {
            if (i == 17 || i == 26) i += 2;
            net.minecraft.world.item.Item it = net.minecraft.world.item.Items.MUSIC_DISC_CAT;
            try {
                it = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                        net.minecraft.resources.Identifier.parse("minecraft:music_disc_" + d[0]));
            } catch (Exception ignored) {
            }
            String id = d[0];
            e.poser(i++, Ecran.pile(it, 1, "♫ " + d[1], Menus.IVOIRE, "Clic : écouter"), c -> jouer(c.joueur(), id));
        }
        e.poser(40, Ecran.controle(p, "silence", net.minecraft.world.item.Items.BARRIER, "■ Couper", "#E07A7A"),
                c -> LeFaconneur.executerAction(c.joueur(), "radio_stop", null));
        e.poser(45, Ecran.controle(p, "retour", net.minecraft.world.item.Items.ARROW, "◁ Accueil", Menus.IVOIRE),
                c -> LeFaconneur.executerAction(c.joueur(), "accueil", null));
        e.ouvrir(p);
    }

    private static final Map<String, List<Lot>> A_RENDRE = new ConcurrentHashMap<>();

    private static void rendreAPlusTard(String k, Lot gain) {
        A_RENDRE.computeIfAbsent(k, x -> new ArrayList<>()).add(gain);
    }

    static void deconnexion(ServerPlayer p) {
        // Le gain en cours sera rendu a la reconnexion (voir connexion()).
    }

    static void connexion(ServerPlayer p) {
        List<Lot> l = A_RENDRE.remove(Telephone.cle(p));
        if (l != null) for (Lot gain : l) LeFaconneur.executer("give " + Telephone.nom(p) + " " + gain.id + " " + gain.nombre);
    }

    private static void recompenser(ServerPlayer p, Lot gain, int r, int serie) {
        String n = Telephone.nom(p);
        LeFaconneur.executer("give " + n + " " + gain.id + " " + Math.max(1, gain.nombre));
        LeFaconneur.executer("title " + n + " times 5 50 15");
        LeFaconneur.executer("title " + n + " subtitle " + Menus.texte(gain.nom, Menus.IVOIRE));
        LeFaconneur.executer("title " + n + " title " + Menus.texte("✦ " + NOMS[r] + " ✦", COULEURS[r]));
        String son = switch (r) {
            case 3 -> "minecraft:ui.toast.challenge_complete";
            case 2 -> "minecraft:entity.player.levelup";
            case 1 -> "minecraft:entity.experience_orb.pickup";
            default -> "minecraft:entity.item.pickup";
        };
        LeFaconneur.executer("execute at " + n + " run playsound " + son + " master " + n + " ~ ~ ~ 1 1");
        if (r >= 2) {
            LeFaconneur.executer("execute at " + n + " run particle minecraft:totem_of_undying ~ ~1 ~ 0.5 1 0.5 0.3 60");
            Component ligne = Charte.t("🎁 ", Charte.OR).append(Charte.t(n, Charte.ARCANE))
                    .append(Charte.t(" ouvre le Coffre de la Loge : ", Charte.IVOIRE))
                    .append(Charte.t(NOMS[r] + " · " + gain.nom, Integer.parseInt(COULEURS[r].substring(1), 16)));
            for (ServerPlayer x : Telephone.enLigne()) x.sendSystemMessage(ligne);
        } else {
            p.sendSystemMessage(Charte.murmure("Coffre du jour : " + gain.nom + ". Série : " + serie + " jour" + (serie > 1 ? "s" : "") + "."));
        }
        Telephone.succes(n, "coffre");
        if (serie >= 7) Telephone.succes(n, "serie_7");
        if (r == 3) Telephone.succes(n, "coffre_legendaire");
        LeFaconneur.envoyer("coffre", p, j -> {
            j.addProperty("rarete", RARETES[r]);
            j.addProperty("objet", gain.nom);
            j.addProperty("serie", serie);
        });
    }

    // --- Radio du Temple ----------------------------------------------------------------------
    static final String[][] DISQUES = {
            {"cat", "Cat"}, {"blocks", "Blocks"}, {"chirp", "Chirp"}, {"far", "Far"}, {"mall", "Mall"}, {"mellohi", "Mellohi"},
            {"stal", "Stal"}, {"strad", "Strad"}, {"ward", "Ward"}, {"wait", "Wait"}, {"pigstep", "Pigstep"},
            {"otherside", "Otherside"}, {"relic", "Relic"}, {"creator", "Creator"}, {"precipice", "Precipice"}, {"13", "13 (étrange)"},
    };

    static JsonObject radio() {
        JsonArray b = new JsonArray();
        for (String[] d : DISQUES) b.add(Menus.bouton("♫ " + d[1], Menus.IVOIRE, "radio", d[0], 98));
        b.add(Menus.bouton("■ Couper", "#E07A7A", "radio_stop", null, 98));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Seul toi l'entends. Le volume suit le curseur « Juke-box / blocs musicaux » "
                + "de tes options de son.", Menus.PIERRE)));
        return Telephone.appFenetre("♫ Radio du Temple", "app_radio", Telephone.entete("Radio du Temple",
                "Les disques de Minecraft, dans ta poche"), corps, b, 3);
    }

    static void jouer(ServerPlayer p, String disque) {
        if (!disque.matches("[a-z0-9_]{1,20}")) return;
        String n = Telephone.nom(p);
        LeFaconneur.executer("stopsound " + n + " record");
        LeFaconneur.executer("execute at " + n + " run playsound minecraft:music_disc." + disque + " record " + n + " ~ ~ ~ 1 1 1");
        for (String[] d : DISQUES) {
            if (d[0].equals(disque)) Telephone.barre(p, Charte.t("♫ Radio du Temple · ", Charte.BRONZE).append(Charte.t(d[1], Charte.OR)));
        }
    }
}
