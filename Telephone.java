package fr.drogiland.lefaconneur;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/** Le Telephone de la Loge : objet, ecran d'accueil, aiguillage des applis, pack et succes. */
final class Telephone {
    private Telephone() {}

    static final Gson GSON = new Gson();
    static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    // Donnees recues du bot, par joueur (cle : pseudo en minuscules)
    static final Map<String, JsonObject> REGLAGES = new ConcurrentHashMap<>();
    static final Map<String, JsonObject> FIL = new ConcurrentHashMap<>();
    static final Map<String, JsonObject> NOTIFS = new ConcurrentHashMap<>();
    static final Map<String, JsonObject> CLASSEMENT = new ConcurrentHashMap<>();
    static final Map<String, JsonObject> SMS = new ConcurrentHashMap<>();
    static final Map<String, JsonObject> CONTENUS = new ConcurrentHashMap<>();
    static volatile JsonObject tv = new JsonObject();

    private static volatile boolean packConnexion = false;

    static boolean packConnexion() {
        return packConnexion;
    }

    static String packUrl() {
        return packUrl;
    }

    static String packSha1() {
        return packSha1;
    }

    static final UUID PACK_ID_PUBLIC = UUID.nameUUIDFromBytes("lefaconneur:pack".getBytes(StandardCharsets.UTF_8));
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("lefaconneur:pack".getBytes(StandardCharsets.UTF_8));
    private static volatile String packUrl = "";
    private static volatile String packSha1 = "";
    private static volatile boolean packAuto = false;
    private static volatile String packLien = "";

    private static final Path SUCCES_FICHIER = Path.of("config", "lefaconneur-succes.json");
    private static final Path PREFS_FICHIER = Path.of("config", "lefaconneur-joueurs.json");

    /** Preferences du telephone, par joueur. */
    static final class Prefs {
        Boolean images;          // null = pas encore teste
        Boolean objets;          // v3.6 : les objets du pack s'affichent-ils (pas de damier) ? null = pas encore teste
        String theme = "arcane";
        String coque = "cuivre";
        String statut = "";
        boolean filChat = true;        // nouveaux posts du Fil dans le chat
        boolean sonnerieAutour = true; // les joueurs proches entendent la sonnerie
        boolean discret = false;       // appels : ligne cliquable dans le chat au lieu d'une fenetre
        boolean bienvenue = false;     // page « Premiers pas » deja vue
        int epreuve = 0;               // version de l'epreuve de l'Oeil deja passee
    }

    /** Depuis la 3.5 le pack n'est plus impose : on refait passer l'epreuve de l'Oeil a tout le monde une fois. */
    static final int EPREUVE = 39;

    private static Map<String, Prefs> prefs = new HashMap<>();

    static Prefs prefs(ServerPlayer p) {
        return prefs.computeIfAbsent(cle(p), k -> new Prefs());
    }

    static Prefs prefs(String pseudo) {
        return prefs.get(pseudo.toLowerCase(Locale.ROOT));
    }

    static void sauverPrefs() {
        ecrireJson(PREFS_FICHIER, prefs);
    }

    static void chargerPrefs() {
        prefs = lireJson(PREFS_FICHIER, new TypeToken<HashMap<String, Prefs>>() {}.getType(), new HashMap<>());
    }

    /** Les objets 3D du pack (telephone, Grimoire, tele) s'affichent-ils sans damier ? */
    static boolean objets(ServerPlayer p) {
        Prefs pr = prefs.get(cle(p));
        return pr != null && Boolean.TRUE.equals(pr.images) && Boolean.TRUE.equals(pr.objets);
    }

    /**
     * Apparence des objets de la Loge dans l'inventaire : modeles du pack si le joueur les voit,
     * sinon un objet vanilla ressemblant (horloge, livre, tableau) au lieu du damier violet et noir.
     */
    static void apparence(ServerPlayer p) {
        boolean ok = objets(p);
        var inv = p.getInventory();
        boolean change = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            String o = LeFaconneur.objet(st);
            String repli = switch (o) {
                case "telephone" -> "clock";
                case "grimoire" -> "knowledge_book";
                case "television" -> "painting";
                default -> null;
            };
            if (repli == null) continue;
            if (ok) {
                if (st.has(DataComponents.ITEM_MODEL)) {
                    st.remove(DataComponents.ITEM_MODEL);
                    change = true;
                }
            } else {
                st.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", repli));
                change = true;
            }
        }
        if (change) p.inventoryMenu.sendAllDataToRemote();
    }

    /** Le joueur a-t-il cet objet de la Loge (inventaire ou coffre de l'Ender) ? */
    static boolean possede(ServerPlayer p, String objet) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (LeFaconneur.objet(inv.getItem(i)).equals(objet)) return true;
        var ender = p.getEnderChestInventory();
        for (int i = 0; i < ender.getContainerSize(); i++) if (LeFaconneur.objet(ender.getItem(i)).equals(objet)) return true;
        return false;
    }

    /** Le joueur voit-il les images du pack ? */
    static boolean images(ServerPlayer p) {
        Prefs pr = prefs.get(cle(p));
        return pr != null && Boolean.TRUE.equals(pr.images);
    }

    // Themes : nom, couleur d'accent, glyphe du fond d'ecran
    static final String[][] THEMES = {
            {"arcane", "Nuit arcane", "#A78BFA", "\uE000"},
            {"forge", "Forge de cuivre", "#E0925A", "\uE001"},
            {"aube", "Aube dorée", "#E6C276", "\uE002"},
            {"abysses", "Abysses", "#5EC8D8", "\uE003"},
    };
    static final String[][] COQUES = {
            {"cuivre", "Cuivre et laiton"}, {"or", "Or du Temple"}, {"obsidienne", "Obsidienne"}, {"amethyste", "Améthyste"},
    };

    static String[] theme(ServerPlayer p) {
        String t = prefs(p).theme;
        for (String[] th : THEMES) if (th[0].equals(t)) return th;
        return THEMES[0];
    }

    static String accent(ServerPlayer p) {
        return theme(p)[2];
    }

    // Icones d'applis en grand (police du pack), dans le meme ordre que le pack
    static final List<String> ICONES = List.of("fil", "appels", "notifs", "repondeur", "reglages", "fiche", "grimoire", "marche",
            "convocations", "repere", "votes", "classement", "defi", "succes", "statut", "television", "messages", "contacts",
            "coffre", "radio", "boussole", "contenus", "des", "theme", "photo", "banque", "agenda");

    /** Petite icone (hauteur d'une ligne de texte), pour les boutons. */
    static String glypheMini(String nom) {
        int i = ICONES.indexOf(nom.startsWith("app_") ? nom.substring(4) : nom);
        return i < 0 ? "" : String.valueOf((char) (0xE200 + i));
    }

    static String glypheIcone(String nom) {
        int i = ICONES.indexOf(nom.startsWith("app_") ? nom.substring(4) : nom);
        return i < 0 ? "" : String.valueOf((char) (0xE100 + i));
    }
    private static Map<String, List<String>> succesEnAttente = new HashMap<>();

    // --- Outils ------------------------------------------------------------------------------
    static String cle(ServerPlayer p) {
        return p.getName().getString().toLowerCase(Locale.ROOT);
    }

    static String nom(ServerPlayer p) {
        return p.getName().getString();
    }

    static ServerPlayer joueur(String nom) {
        return nom == null || nom.isEmpty() ? null : LeFaconneur.serveur.getPlayerList().getPlayerByName(nom);
    }

    static List<ServerPlayer> enLigne() {
        return LeFaconneur.serveur.getPlayerList().getPlayers();
    }

    static String texte(Tag payload) {
        return payload == null ? "" : payload.asString().orElse("");
    }

    static String champ(Tag payload, String cle) {
        if (!(payload instanceof CompoundTag c)) return "";
        Tag t = c.get(cle);
        if (t == null) return "";
        Optional<String> s = t.asString();
        if (s.isPresent()) return s.get();
        return t.asNumber().map(n -> String.valueOf(n.intValue())).orElse("");
    }

    static void plus_tard(long millis, Runnable r) {
        CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS).execute(() -> LeFaconneur.serveur.execute(r));
    }

    static <T> T lireJson(Path fichier, Type type, T defaut) {
        try {
            if (Files.exists(fichier)) {
                T lu = GSON.fromJson(Files.readString(fichier, StandardCharsets.UTF_8), type);
                if (lu != null) return lu;
            }
        } catch (Exception e) {
            LeFaconneur.LOG.warn("[LeFaconneur] {} illisible : {}", fichier, e.toString());
        }
        return defaut;
    }

    static void ecrireJson(Path fichier, Object donnees) {
        try {
            Files.createDirectories(fichier.getParent());
            Files.writeString(fichier, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(donnees),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            LeFaconneur.LOG.warn("[LeFaconneur] Ecriture impossible de {}", fichier);
        }
    }

    static final java.util.Deque<String> ERREURS = new java.util.concurrent.ConcurrentLinkedDeque<>();

    static void erreur(String ou, Exception e) {
        ERREURS.addFirst(java.time.LocalTime.now(PARIS).toString().substring(0, 8) + " · " + ou + " · " + e);
        while (ERREURS.size() > 8) ERREURS.removeLast();
        LeFaconneur.LOG.warn("[LeFaconneur] {} : {}", ou, e.toString());
    }

    static boolean ndp(ServerPlayer p) {
        JsonObject r = REGLAGES.get(cle(p));
        return r != null && r.has("dnd") && r.get("dnd").getAsBoolean();
    }

    static int volume(ServerPlayer p) {
        JsonObject r = REGLAGES.get(cle(p));
        try {
            return r != null && r.has("volume") ? r.get("volume").getAsInt() : 80;
        } catch (Exception e) {
            return 80;
        }
    }

    static String sonnerie(ServerPlayer p) {
        JsonObject r = REGLAGES.get(cle(p));
        return r != null ? Menus.s(r, "sonnerie", "carillon") : "carillon";
    }

    private static String sonValide(String id) {
        return id == null || !id.matches("[a-z0-9_]{1,40}") ? "carillon" : id;
    }

    /** Fait sonner le telephone : le joueur et ceux a moins de 16 blocs l'entendent. */
    static void sonner(ServerPlayer p, String sonnerie, int volume) {
        double v = Math.max(0.05, volume / 100.0);
        String qui = prefs(p).sonnerieAutour ? "@a[distance=..16]" : nom(p);
        LeFaconneur.executer("execute at " + nom(p) + " run playsound lefaconneur:sonnerie." + sonValide(sonnerie)
                + " master " + qui + " ~ ~ ~ " + v + " 1");
        LeFaconneur.executer("execute at " + nom(p) + " run particle minecraft:note ~ ~2.2 ~ 0.4 0.15 0.4 1 3");
    }

    /** Coupe uniquement la sonnerie (pas la musique ni les autres sons des joueurs autour). */
    static void couperSonnerie(ServerPlayer p) {
        LeFaconneur.executer("execute at " + nom(p) + " run stopsound @a[distance=..16] master lefaconneur:sonnerie."
                + sonValide(sonnerie(p)));
    }

    /** Le joueur est-il occupe (combat, chute, lave, feu) ? Alors pas de fenetre qui vole la souris. */
    static boolean enDanger(ServerPlayer p) {
        return p.hurtTime > 0 || p.isOnFire() || p.isInLava() || p.fallDistance > 3 || p.isUnderWater();
    }

    /** Ligne de chat avec des boutons cliquables (commandes /atelier ...). */
    static Component boutons(String... libelleEtCommande) {
        net.minecraft.network.chat.MutableComponent c = Component.empty();
        for (int i = 0; i + 2 < libelleEtCommande.length; i += 3) {
            String libelle = libelleEtCommande[i], commande = libelleEtCommande[i + 1], couleur = libelleEtCommande[i + 2];
            net.minecraft.network.chat.ClickEvent clic = commande.startsWith("url:")
                    ? new net.minecraft.network.chat.ClickEvent.OpenUrl(java.net.URI.create(commande.substring(4)))
                    : new net.minecraft.network.chat.ClickEvent.RunCommand(commande);
            String aide = commande.startsWith("url:") ? "Ouvrir dans le navigateur" : commande;
            c.append(Component.literal(" [" + libelle + "]").withStyle(s -> s
                    .withColor(net.minecraft.network.chat.TextColor.parseColor(couleur).result().orElse(null))
                    .withClickEvent(clic)
                    .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(Component.literal(aide)))));
        }
        return c;
    }

    /** Apercu d'une sonnerie dans les Reglages : seul le joueur l'entend. */
    static void ecouter(ServerPlayer p, String sonnerie) {
        LeFaconneur.executer("execute at " + nom(p) + " run playsound lefaconneur:sonnerie." + sonValide(sonnerie)
                + " master " + nom(p) + " ~ ~ ~ " + Math.max(0.05, volume(p) / 100.0) + " 1");
    }

    static void bip(ServerPlayer p, String son, double hauteur) {
        LeFaconneur.executer("execute at " + nom(p) + " run playsound " + son + " master " + nom(p) + " ~ ~ ~ 0.7 " + hauteur);
    }

    static void barre(ServerPlayer p, Component c) {
        p.sendSystemMessage(c, true);
    }

    // --- Objets ------------------------------------------------------------------------------
    // Base : motif de banniere « Flux ». Il n'entre dans aucune recette de l'etabli et n'a aucune action au clic droit :
    // le telephone ne peut ni etre « mange » par un craft, ni disparaitre a l'usage.
    static final String BASE = "minecraft:flow_banner_pattern";

    static String objetCommande(String id, String nomAffiche, String lore1, String lore2) {
        // « !provides_banner_patterns » retire le motif : l'objet ne peut pas servir au metier a tisser
        return BASE + "[!minecraft:provides_banner_patterns,custom_model_data={strings:[\"lefaconneur:" + id + "\"]},"
                + "item_name={text:\"" + nomAffiche + "\",color:\"#D8B66A\"},max_stack_size=1,rarity=\"rare\","
                + "custom_data={lefaconneur_objet:\"" + id + "\"},"
                + "lore=[{text:\"" + lore1 + "\",color:\"#A39BAE\",italic:false},"
                + "{text:\"" + lore2 + "\",color:\"#A39BAE\",italic:false}]]";
    }

    static void donnerTelephone(ServerPlayer p) {
        LeFaconneur.executer("give " + nom(p) + " " + objetCommande("telephone", "Téléphone de la Loge",
                "Clic droit pour l'allumer", "△ Appels · Messages · Le Fil · Applis de l'Atelier"));
        if (!"cuivre".equals(prefs(p).coque)) Applis.poserCoque(p);
        apparence(p);
    }

    static void donnerTelevision(ServerPlayer p) {
        LeFaconneur.executer("give " + nom(p) + " " + objetCommande("television", "Télévision de la Loge",
                "Clic droit sur un mur pour l'installer", "Clic droit dessus : changer de chaîne"));
    }

    // --- Resource pack ---------------------------------------------------------------------------
    static void pack(JsonObject json) {
        if (!json.has("actif") || !json.get("actif").getAsBoolean()) return;
        boolean premier = packUrl.isEmpty();
        boolean change = !packSha1.isEmpty() && !packSha1.equals(Menus.s(json, "sha1", ""));
        packUrl = Menus.s(json, "url", "");
        packSha1 = Menus.s(json, "sha1", "");
        packAuto = json.has("auto") && json.get("auto").getAsBoolean();
        packConnexion = json.has("connexion") && json.get("connexion").getAsBoolean();
        packLien = Menus.s(json, "telechargement", packUrl);
        if (!packAuto) return;
        if (premier) {
            for (ServerPlayer p : enLigne()) envoyerPack(p);
        } else if (change) {
            // Pas de fenetre en pleine partie : le nouveau pack sera propose a la prochaine connexion.
            for (ServerPlayer p : enLigne()) {
                p.sendSystemMessage(Charte.murmure("Nouvelle sonnerie dans la Loge : reconnecte-toi quand tu veux pour l'entendre."));
            }
        }
    }

    /**
     * Le pack charge en pleine connexion fait recharger toutes les textures du modpack, ce qui donne des textures
     * violettes ou melangees sur certains PC. Par defaut, on propose donc de l'installer une fois pour toutes.
     */
    static void proposerPack(ServerPlayer p, boolean maintenant) {
        if (packUrl.isEmpty()) return;
        if (packAuto || maintenant) {
            envoyerPack(p);
            return;
        }
        p.sendSystemMessage(Charte.t("△ Pack de la Loge ", Charte.OR)
                .append(Charte.t("(téléphone 3D, icônes, menus dessinés) : ", Charte.IVOIRE))
                .append(boutons("⬇ Télécharger", "url:" + packLien, "#D8B66A", "▶ Charger maintenant", "/atelier pack", "#A78BFA")));
        p.sendSystemMessage(Charte.murmure("Le plus stable : télécharge-le, mets-le dans le dossier resourcepacks de ton instance, "
                + "active-le dans Options › Packs de ressources. Si des textures bugguent après « Charger maintenant » : F3 + T."));
    }

    static void envoyerPack(ServerPlayer p) {
        if (packUrl.isEmpty()) return;
        try {
            p.connection.send(new ClientboundResourcePackPushPacket(PACK_ID, packUrl, packSha1, false,
                    Optional.of(Charte.t("△ LeFaçonneur ", Charte.OR)
                            .append(Charte.t("propose son pack : téléphone et télévision en 3D, sonneries, icônes. "
                                    + "Facultatif, tout marche sans.", Charte.IVOIRE)))));
        } catch (Exception e) {
            LeFaconneur.LOG.warn("[LeFaconneur] Envoi du pack impossible : {}", e.toString());
        }
    }

    // --- Succes ------------------------------------------------------------------------------
    static void chargerSucces() {
        chargerPrefs();
        succesEnAttente = lireJson(SUCCES_FICHIER, new TypeToken<Map<String, List<String>>>() {}.getType(), new HashMap<>());
    }

    static synchronized void succes(String pseudo, String id) {
        if (pseudo == null || pseudo.isBlank() || !id.matches("[a-z_0-9]{1,40}")) return;
        ServerPlayer p = joueur(pseudo);
        if (p != null) {
            LeFaconneur.executer("advancement grant " + nom(p) + " only lefaconneur:" + id);
        } else {
            succesEnAttente.computeIfAbsent(pseudo.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(id);
            ecrireJson(SUCCES_FICHIER, succesEnAttente);
        }
    }

    // --- Connexion / deconnexion -----------------------------------------------------------------
    static synchronized void connexion(ServerPlayer p) {
        LeFaconneur.executer("advancement grant " + nom(p) + " only lefaconneur:racine");
        List<String> attente = succesEnAttente.remove(cle(p));
        if (attente != null) {
            for (String id : attente) LeFaconneur.executer("advancement grant " + nom(p) + " only lefaconneur:" + id);
            ecrireJson(SUCCES_FICHIER, succesEnAttente);
        }
        Coffre.connexion(p);
        plus_tard(4000, () -> proposerPack(p, false));
        plus_tard(6000, () -> {
            if (Coffre.disponible(p)) {
                p.sendSystemMessage(Charte.t("🎁 ", Charte.OR).append(Charte.t("Le Coffre de la Loge t'attend dans ton téléphone.", Charte.IVOIRE)));
            }
        });
    }

    static void deconnexion(ServerPlayer p) {
        Appels.deconnexion(p);
        Hud.deconnexion(p);
        Coffre.deconnexion(p);
    }

    // --- Ecran d'accueil -------------------------------------------------------------------------
    static void allumer(ServerPlayer p) {
        LeFaconneur.ORIGINE.put(cle(p), "telephone");
        LeFaconneur.envoyer("reglages_request", p, null);
        LeFaconneur.envoyer("menu_request", p, null);
        LeFaconneur.envoyer("banque_request", p, null);
        LeFaconneur.envoyer("tv_request", null, null);
        bip(p, images(p) ? "lefaconneur:ui.allumer" : "minecraft:block.amethyst_block.chime", 1.2);
        LeFaconneur.executer("execute at " + nom(p) + " run particle minecraft:electric_spark ~ ~1.2 ~ 0.25 0.2 0.25 0.05 6");
        if (prefs(p).epreuve < EPREUVE) {
            prefs(p).images = null;
            prefs(p).epreuve = EPREUVE;
            sauverPrefs();
        }
        if (prefs(p).images == null) {
            Menus.ouvrir(LeFaconneur.serveur, p, testAffichage());
        } else if (Boolean.TRUE.equals(prefs(p).images) && prefs(p).objets == null) {
            Menus.ouvrir(LeFaconneur.serveur, p, testObjets());
        } else if (REGLAGES.containsKey(cle(p))) {
            ouvrirAccueil(p);
        } else {
            attendre(p, "accueil");
        }
    }

    /** Accueil dessine (inventaire) ; en cas de souci, l'accueil en fenetre. */
    static void ouvrirAccueil(ServerPlayer p) {
        try {
            Apps.accueil(p);
        } catch (Exception e) {
            erreur("accueil", e);
            Menus.ouvrir(LeFaconneur.serveur, p, accueil(p));
        }
    }

    /** « L'épreuve de l'Œil » : le joueur dit s'il voit le sceau du pack ou un carré. */
    static JsonObject testAffichage() {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Avant d'allumer ton téléphone, l'épreuve de l'Œil :", Menus.IVOIRE)));
        JsonObject sceau = new JsonObject();
        sceau.addProperty("text", "\uE4F9" + "\n ".repeat(5)); // sonde : uniquement dans le pack 3.8.1
        sceau.addProperty("font", "lefaconneur:ui");
        sceau.addProperty("color", "#FFFFFF");
        corps.add(Menus.ligne(sceau));
        corps.add(Menus.ligne(Menus.texte("Vois-tu un sceau doré au-dessus, ou un simple carré ?", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("✦ Je vois le sceau", Menus.OR, "affichage", "oui", 150, "Le pack est actif : images, polices et icônes"));
        b.add(Menus.bouton("□ Un carré / rien", Menus.IVOIRE, "affichage", "non", 150, "Mode simple, tout fonctionne"));
        JsonObject fen = Menus.fenetre("△ L'épreuve de l'Œil △", corps, null, b, 2, false);
        fen.add("exit_action", Menus.bouton("Plus tard", Menus.PIERRE, "affichage", "non", 120));
        return fen;
    }

    /** Deuxieme etape de l'Œil (v3.6) : le telephone 3D s'affiche-t-il, ou un damier violet et noir ? */
    static JsonObject testObjets() {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Deuxième épreuve : regarde l'objet ci-dessous.", Menus.IVOIRE)));
        corps.add(Menus.objetPack("telephone_cuivre", Menus.assembler(Menus.texteGras("Le Téléphone de la Loge\n", Menus.OR),
                Menus.texte("Cuivre, laiton et écran violet ?", Menus.PIERRE)), 16, 16));
        corps.add(Menus.ligne(Menus.texte("Si tu vois un carré violet et noir, choisis « Damier » : ton téléphone prendra "
                + "l'allure d'une horloge, et les menus garderont leurs icônes dessinées.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("📱 Je vois le téléphone", Menus.OR, "objets", "oui", 150, "Objets 3D du pack"));
        b.add(Menus.bouton("▦ Un damier violet/noir", Menus.IVOIRE, "objets", "non", 150, "Objets vanilla, menus dessinés"));
        JsonObject fen = Menus.fenetre("△ L'épreuve de l'Œil · 2/2 △", corps, null, b, 2, false);
        fen.add("exit_action", Menus.bouton("Plus tard", Menus.PIERRE, "objets", "non", 120));
        fen.addProperty("lf_test", true);
        return fen;
    }

    static JsonObject accueil(ServerPlayer p) {
        JsonObject r = REGLAGES.get(cle(p));
        int nonLus = r != null && r.has("non_lus") ? r.get("non_lus").getAsInt() : 0;
        String heure = LocalTime.now(PARIS).toString().substring(0, 5);
        var monde = LeFaconneur.serveur.overworld();
        long jour = monde.getOverworldClockTime() / 24000L + 1;
        long tic = monde.getOverworldClockTime() % 24000L;
        String moment = tic < 1000 ? "☼ Aube" : tic < 12000 ? "☀ Jour" : tic < 13000 ? "☾ Crépuscule" : "★ Nuit";
        String meteo = monde.isThundering() ? "⛈ Orage" : monde.isRaining() ? "☂ Pluie" : "Ciel clair";
        JsonObject d = Menus.DONNEES.get(cle(p));
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : null;
        String acc = accent(p);
        Prefs pr = prefs(p);

        JsonArray corps = new JsonArray();
        // Barre d'etat (heure de Paris, jour du monde, moment, meteo)
        corps.add(Menus.ligne(Menus.assembler(Menus.texteGras(heure, Menus.IVOIRE),
                Menus.texte("   Jour " + jour + " · " + moment + " · " + meteo, Menus.PIERRE),
                Menus.texte(ndp(p) ? "   ☾" : "", acc))));
        // Fond d'ecran du theme (pack) ; sans pack : rien
        corps.add(Menus.image(theme(p)[3], null));
        // Carte d'identite
        JsonArray carte = Menus.assembler(Menus.texteGras(f != null ? Menus.s(f, "nom", nom(p)) : nom(p), Menus.OR),
                Menus.texte(f != null ? "  " + Menus.s(f, "grade_romain", "I") + " · " + Menus.s(f, "grade", "") : "", acc));
        if (!pr.statut.isEmpty()) carte.add(Menus.texte("\n« " + pr.statut + " »", Menus.PIERRE));
        carte.add(Menus.texte("\n" + (nonLus > 0 ? "🔔 " + nonLus + " notification" + (nonLus > 1 ? "s" : "") + " non lue" + (nonLus > 1 ? "s" : "")
                : "✓ Tout est lu"), nonLus > 0 ? acc : Menus.PIERRE));
        if (Appels.groupe(p) != null) carte.add(Menus.texte("\n✆ Ligne ouverte (" + Appels.groupe(p).size() + ")", "#7BD88F"));
        if (Coffre.disponible(p)) carte.add(Menus.texte("\n🎁 Ton coffre du jour t'attend", Menus.OR));
        corps.add(Menus.objetPack("telephone_" + pr.coque, carte, 16, 16));
        corps.add(Menus.image("\uE012", Menus.ornement()));

        JsonArray b = new JsonArray();
        String[][] apps = {
                {"☰ Le Fil", "app_fil", "Le réseau social de Drogiland", "fil"},
                {"✉ Messages", "app_sms", "Messages privés, même hors ligne", "messages"},
                {"✆ Appels", "app_appels", "Appeler, appels de groupe", "appels"},
                {"♥ Contacts", "app_contacts", "Tes favoris en un clic", "contacts"},
                {"🔔 Notifs" + (nonLus > 0 ? " · " + nonLus : ""), "app_notifs", "Appels manqués, répondeur, messages", "notifs"},
                {"🎁 Coffre" + (Coffre.disponible(p) ? " ✦" : ""), "app_coffre", "Un cadeau par jour", "coffre"},
                {"✠ Grimoire", "menu", "Fiche, annonces, Marché, convocations", "grimoire"},
                {"✦ Classement", "app_classement", "La semaine dans le Temple", "classement"},
                {"✦ Défi", "app_defi", "Le défi de la Loge", "defi"},
                {"🏆 Succès", "app_succes", "La Loge de Drogiland", "succes"},
                {"♫ Radio", "app_radio", "Les disques du Temple", "radio"},
                {"⚄ Dés", "app_des", "Dés et pile ou face, devant témoins", "des"},
                {"◎ Boussole", "app_boussole", "Retrouver un contact", "boussole"},
                {"◉ Repère", "app_repere", "Partager ta position sur Discord", "repere"},
                {"☼ Votes", "app_votes", "Jour, nuit ou beau temps", "votes"},
                {"◎ Temple", "app_temple", "Qui est là, leurs statuts, la santé du serveur", "statut"},
                {"📺 Télé", "app_tele", "Installer et utiliser la télévision", "television"},
                {"⚙ Réglages", "app_reglages", "Sonnerie, thème, coque, statut, affichage", "reglages"},
        };
        for (String[] a : apps) b.add(Menus.boutonIcone(a[0], a[3], Menus.IVOIRE, a[1], null, 98, a[2]));
        JsonObject fen = Menus.fenetre("△ Téléphone de la Loge △", corps, null, b, 3, false);
        fen.add("title", Menus.titre("TÉLÉPHONE DE LA LOGE", "ecran", Menus.OR));
        fen.add("exit_action", Menus.bouton("⏻ Verrouiller", Menus.PIERRE, "fermer", null, 120));
        return fen;
    }

    /** Fenetre standard d'une appli : icone + titre, contenu, boutons, et retour a l'accueil. */
    static JsonObject appFenetre(String titre, String icone, JsonArray entete, JsonArray corps, JsonArray boutons, int colonnes) {
        JsonArray tout = new JsonArray();
        // Avec le pack : grande icone gravee + titre ; sans : icone d'objet + titre
        JsonArray grand = new JsonArray();
        grand.add("");
        JsonObject g = new JsonObject();
        g.addProperty("text", glypheIcone(icone) + " ");
        g.addProperty("font", "lefaconneur:ui");
        g.addProperty("color", "#FFFFFF");
        grand.add(g);
        for (JsonElement e : entete) if (!e.isJsonPrimitive()) grand.add(e);
        JsonObject enteteImage = Menus.ligne(grand);
        enteteImage.add("lf_alt", Menus.objetPack(icone, entete, 16, 16));
        tout.add(enteteImage);
        tout.add(Menus.image("\uE012", Menus.ornement()));
        tout.addAll(corps);
        if (boutons.isEmpty()) boutons.add(Menus.bouton("◁ Retour", Menus.IVOIRE, "retour", null, 150));
        JsonObject fen = Menus.fenetre(titre, tout, null, boutons, colonnes, false);
        fen.add("title", Menus.titre(titre, "ecran", Menus.OR));
        fen.add("exit_action", Menus.bouton("◁ Retour", Menus.PIERRE, "retour", null, 120));
        fen.addProperty("lf_icone", icone);
        return fen;
    }

    static JsonArray entete(String titre, String sousTitre) {
        return Menus.assembler(Menus.texteGras(titre, Menus.OR), Menus.texte("\n" + sousTitre, Menus.PIERRE));
    }

    static JsonObject confirmation(String titre, String question, String action, String payload) {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte(question, Menus.IVOIRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("🗑 Oui, supprimer", "#E07A7A", action, payload, 150));
        b.add(Menus.bouton("Non, garder", Menus.IVOIRE, "retour", null, 150));
        JsonObject fen = Menus.fenetre(titre, corps, null, b, 2, false);
        fen.add("exit_action", Menus.bouton("Annuler", Menus.PIERRE, "retour", null, 120));
        return fen;
    }

    // --- Attente des donnees du bot ------------------------------------------------------------
    static final Map<String, String> EN_ATTENTE = new ConcurrentHashMap<>();

    static void attendre(ServerPlayer p, String vue) {
        String k = cle(p);
        EN_ATTENTE.put(k, vue);
        plus_tard(3000, () -> {
            if (EN_ATTENTE.remove(k, vue)) ouvrirVue(p, vue);
        });
    }

    static void donneesRecues(String pseudo, String vue) {
        String k = pseudo.toLowerCase(Locale.ROOT);
        if (vue.equals(EN_ATTENTE.get(k)) && EN_ATTENTE.remove(k, vue)) {
            ServerPlayer p = joueur(pseudo);
            if (p != null) ouvrirVue(p, vue);
        }
    }

    static void ouvrirVue(ServerPlayer p, String vue) {
        if (vue.equals("banque") && images(p)) {
            try {
                Apps.banqueEcran(p);
                return;
            } catch (Exception e) {
                erreur("banque", e);
            }
        }
        if (vue.equals("notifs")) {
            try {
                Apps.notifs(p);
                return;
            } catch (Exception e) {
                erreur("notifs", e);
            }
        }
        if (vue.equals("sms")) {
            JsonObject d = SMS.get(cle(p));
            if (d == null || Menus.s(d, "avec", "").isEmpty()) {
                try {
                    Apps.messages(p);
                    return;
                } catch (Exception e) {
                    erreur("messages", e);
                }
            }
        }
        JsonObject f = switch (vue) {
            case "fil" -> Applis.fil(p);
            case "notifs" -> Applis.notifs(p);
            case "classement" -> Applis.classement(p);
            case "sms" -> Appels.sms(p);
            case "agenda" -> Apps.agenda(p);
            case "banque" -> Apps.banque(p);
            case "contenus" -> Applis.contenus(p);
            default -> accueil(p);
        };
        Menus.ouvrir(LeFaconneur.serveur, p, f);
    }

    // --- Aiguillage des clics ------------------------------------------------------------------
    static final Set<String> ACTIONS = Set.of("accueil", "fermer",
            "app_fil", "fil_page", "fil_aimer", "fil_form", "fil_publier", "fil_suppr",
            "app_sms", "sms_ouvrir", "sms_form", "sms_envoyer", "sms_effacer",
            "app_appels", "appeler", "appel_discord_form", "appel_discord", "appel_discord_id", "decrocher", "refuser",
            "raccrocher", "repondeur_form", "repondeur", "reponse_discord_form", "appel_reponse",
            "app_contacts", "contact_ajouter", "contact_form", "contact_retirer", "contact_gerer",
            "app_notifs", "app_reglages", "sonnerie", "dnd", "volume",
            "app_coffre", "coffre_ouvrir", "app_radio", "radio", "radio_stop", "app_boussole", "boussole",
            "app_classement", "app_defi", "app_succes", "app_tele", "app_repere", "app_votes", "vote_lancer", "app_temple",
            "app_contenus", "contenu_confirmer", "contenu_supprimer", "fiche_form", "fiche_maj", "fiche_effacer_confirmer",
            "fiche_effacer", "affichage", "affichage_test", "objets", "theme", "coque", "statut_form", "statut", "app_des", "des", "tableaux", "tableau",
            "opt_fil", "opt_sonnerie_autour", "opt_discret", "repere_ok", "coffre_lots");

    static void action(ServerPlayer p, String action, Tag payload) {
        if (Apps.ACTIONS.contains(action)) {
            Apps.action(p, action, payload);
            return;
        }
        switch (action) {
            case "accueil" -> {
                LeFaconneur.ORIGINE.put(cle(p), "telephone");
                ouvrirAccueil(p);
            }
            case "menu" -> LeFaconneur.ouvrirGrimoire(p);
            case "fiche" -> {
                LeFaconneur.ORIGINE.put(cle(p), "telephone");
                LeFaconneur.demander(p, "fiche");
            }
            case "fermer" -> bip(p, images(p) ? "lefaconneur:ui.verrouiller" : "minecraft:block.wooden_button.click_off", 1.0);
            case "affichage" -> {
                prefs(p).images = "oui".equals(texte(payload));
                prefs(p).objets = images(p) ? null : Boolean.FALSE;
                sauverPrefs();
                if (images(p)) {
                    Menus.ouvrir(LeFaconneur.serveur, p, testObjets());
                    return;
                }
                apparence(p);
                p.sendSystemMessage(Charte.murmure(images(p) ? "Mode images activé : bienvenue dans la Loge." :
                        "Mode simple activé. Tu pourras refaire l'épreuve dans Réglages."));
                if (!prefs(p).bienvenue) {
                    prefs(p).bienvenue = true;
                    sauverPrefs();
                    Menus.ouvrir(LeFaconneur.serveur, p, Applis.bienvenue());
                } else {
                    allumer(p);
                }
            }
            case "affichage_test" -> Menus.ouvrir(LeFaconneur.serveur, p, testAffichage());
            case "objets" -> {
                prefs(p).objets = "oui".equals(texte(payload));
                sauverPrefs();
                apparence(p);
                p.sendSystemMessage(Charte.murmure(objets(p) ? "Objets 3D et menus dessinés : bienvenue dans la Loge."
                        : "Menus dessinés, objets à l'allure vanilla. Tu pourras refaire l'épreuve dans Réglages."));
                if (!prefs(p).bienvenue) {
                    prefs(p).bienvenue = true;
                    sauverPrefs();
                    Menus.ouvrir(LeFaconneur.serveur, p, Applis.bienvenue());
                } else {
                    allumer(p);
                }
            }
            case "theme" -> {
                prefs(p).theme = texte(payload);
                sauverPrefs();
                Menus.ouvrir(LeFaconneur.serveur, p, Applis.reglages(p));
            }
            case "coque" -> {
                prefs(p).coque = texte(payload).matches("[a-z]{2,12}") ? texte(payload) : "cuivre";
                sauverPrefs();
                Applis.changerCoque(p);
                Menus.ouvrir(LeFaconneur.serveur, p, Applis.reglages(p));
            }
            case "statut_form" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.formulaireStatut(p));
            case "statut" -> {
                String t = champ(payload, "statut").replaceAll("[\\n\\r]", " ").trim();
                prefs(p).statut = t.length() > 40 ? t.substring(0, 40) : t;
                sauverPrefs();
                p.sendSystemMessage(Charte.murmure(t.isEmpty() ? "Statut effacé." : "Statut : « " + prefs(p).statut + " »"));
                Menus.ouvrir(LeFaconneur.serveur, p, accueil(p));
            }
            case "app_des" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.des());
            case "tableaux" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.tableaux(p));
            case "tableau" -> Applis.donnerTableau(p, texte(payload));
            case "des" -> Applis.lancerDes(p, texte(payload));
            case "app_fil", "fil_page" -> {
                String page = texte(payload);
                LeFaconneur.envoyer("fil_request", p, j -> j.addProperty("page", page.isEmpty() ? "0" : page));
                attendre(p, "fil");
            }
            case "fil_aimer" -> {
                LeFaconneur.envoyer("fil_aimer", p, j -> j.addProperty("post_id", texte(payload)));
                attendre(p, "fil");
            }
            case "fil_form" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.formulaireFil(texte(payload)));
            case "fil_publier" -> {
                String t = champ(payload, "texte");
                if (!t.isBlank()) {
                    LeFaconneur.envoyer("fil_publier", p, j -> {
                        j.addProperty("texte", t);
                        j.addProperty("parent", champ(payload, "parent"));
                    });
                    attendre(p, "fil");
                }
            }
            case "fil_suppr" -> Menus.ouvrir(LeFaconneur.serveur, p, confirmation("🗑 Supprimer ce post",
                    "Supprimer ce post du Fil (et ses réponses), sur Discord aussi ? C'est définitif.", "contenu_supprimer",
                    "post:" + texte(payload)));
            case "app_contenus" -> {
                LeFaconneur.envoyer("contenus_request", p, null);
                attendre(p, "contenus");
            }
            case "contenu_confirmer" -> Menus.ouvrir(LeFaconneur.serveur, p, confirmation("🗑 Supprimer",
                    "Supprimer ce contenu, sur Discord aussi ? C'est définitif.", "contenu_supprimer", texte(payload)));
            case "contenu_supprimer" -> {
                LeFaconneur.envoyer("contenu_supprimer", p, j -> j.addProperty("cle", texte(payload)));
                attendre(p, "contenus");
            }
            case "fiche_form" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.formulaireFiche(p));
            case "fiche_maj" -> {
                LeFaconneur.envoyer("fiche_maj", p, j -> {
                    for (String k : new String[] {"nom", "metier", "traits", "devise", "histoire"}) j.addProperty(k, champ(payload, k));
                });
                plus_tard(800, () -> LeFaconneur.demander(p, "fiche"));
            }
            case "fiche_effacer_confirmer" -> {
                JsonObject fen = confirmation("✕ Effacer mon personnage",
                        "Nom, race, ordre, croyance, métier, traits, devise et histoire seront vidés. "
                                + "Ton grade et ta liaison restent.", "fiche_effacer", "");
                Menus.ouvrir(LeFaconneur.serveur, p, fen);
            }
            case "fiche_effacer" -> {
                LeFaconneur.envoyer("fiche_effacer", p, null);
                plus_tard(800, () -> LeFaconneur.demander(p, "fiche"));
            }
            case "app_notifs" -> {
                LeFaconneur.envoyer("notifs_request", p, null);
                attendre(p, "notifs");
            }
            case "app_reglages" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.reglages(p));
            case "sonnerie" -> {
                String id = texte(payload);
                ecouter(p, id);
                LeFaconneur.envoyer("reglages_set", p, j -> j.addProperty("sonnerie", id));
                JsonObject r = REGLAGES.get(cle(p));
                if (r != null) r.addProperty("sonnerie", id);
                Menus.ouvrir(LeFaconneur.serveur, p, Applis.reglages(p));
            }
            case "dnd" -> {
                boolean nouveau = !ndp(p);
                LeFaconneur.envoyer("reglages_set", p, j -> j.addProperty("dnd", nouveau));
                JsonObject r = REGLAGES.get(cle(p));
                if (r != null) r.addProperty("dnd", nouveau);
                Menus.ouvrir(LeFaconneur.serveur, p, Applis.reglages(p));
            }
            case "volume" -> {
                String v = champ(payload, "volume");
                LeFaconneur.envoyer("reglages_set", p, j -> j.addProperty("volume", v.isBlank() ? "80" : v));
                JsonObject r = REGLAGES.get(cle(p));
                if (r != null && !v.isBlank()) r.addProperty("volume", Integer.parseInt(v));
                p.sendSystemMessage(Charte.murmure("Volume de la sonnerie : " + v + " %"));
            }
            case "app_classement" -> {
                LeFaconneur.envoyer("classement_request", p, null);
                attendre(p, "classement");
            }
            case "app_defi" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.defi());
            case "app_succes" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.succes(p));
            case "app_tele" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.tele());
            case "app_repere" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.confirmerRepere(p));
            case "repere_ok" -> LeFaconneur.executer("execute as " + nom(p) + " run atelier position");
            case "opt_fil", "opt_sonnerie_autour", "opt_discret" -> {
                Prefs pr = prefs(p);
                if (action.equals("opt_fil")) pr.filChat = !pr.filChat;
                else if (action.equals("opt_sonnerie_autour")) pr.sonnerieAutour = !pr.sonnerieAutour;
                else pr.discret = !pr.discret;
                sauverPrefs();
                Menus.ouvrir(LeFaconneur.serveur, p, Applis.reglages(p));
            }
            case "app_votes" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.votes());
            case "vote_lancer" -> LeFaconneur.executer("execute as " + nom(p) + " run atelier vote " + texte(payload));
            case "app_temple" -> Menus.ouvrir(LeFaconneur.serveur, p, Applis.temple());
            case "app_coffre", "coffre_ouvrir", "app_radio", "radio", "radio_stop", "coffre_lots" -> Coffre.action(p, action, payload);
            default -> Appels.action(p, action, payload);
        }
    }

    // --- Messages du bot ----------------------------------------------------------------------
    static boolean messageDuBot(String type, JsonObject json) {
        if (Marche.messageDuBot(type, json)) return true;
        if (Apps.messageDuBot(type, json)) return true;
        String pseudo = Menus.s(json, "player", "");
        String k = pseudo.toLowerCase(Locale.ROOT);
        switch (type) {
            case "pack" -> pack(json);
            case "reglages" -> {
                REGLAGES.put(k, json);
                donneesRecues(pseudo, "accueil");
            }
            case "succes" -> succes(pseudo, Menus.s(json, "id", ""));
            case "fil_data" -> {
                FIL.put(k, json);
                donneesRecues(pseudo, "fil");
            }
            case "notifs_data" -> {
                NOTIFS.put(k, json);
                JsonObject r = REGLAGES.get(k);
                if (r != null) r.addProperty("non_lus", 0);
                donneesRecues(pseudo, "notifs");
            }
            case "classement_data" -> {
                CLASSEMENT.put(k, json);
                donneesRecues(pseudo, "classement");
            }
            case "sms_data" -> {
                SMS.put(k, json);
                donneesRecues(pseudo, "sms");
            }
            case "contenus_data" -> {
                CONTENUS.put(k, json);
                donneesRecues(pseudo, "contenus");
            }
            case "tv_data" -> {
                tv = json;
                Television.actualiser();
            }
            case "discord_chat" -> {
                Television.salon(Menus.s(json, "author", "?"), Menus.s(json, "content", ""), true);
                return false; // LeFaconneur l'affiche aussi dans le chat
            }
            case "notif" -> {
                ServerPlayer p = joueur(pseudo);
                JsonObject r = REGLAGES.get(k);
                if (r != null && json.has("non_lus")) r.add("non_lus", json.get("non_lus"));
                if (p != null) {
                    p.sendSystemMessage(Charte.t("🔔 ", Charte.BRONZE).append(Charte.t(Menus.s(json, "text", ""), Charte.IVOIRE)));
                    if (!ndp(p)) {
                        bip(p, images(p) ? "lefaconneur:ui.notif" : "minecraft:block.note_block.chime", 1.0);
                        Hud.toast(p, "notifs", "Notification", Menus.s(json, "text", ""));
                    }
                }
            }
            case "fil_nouveau" -> {
                Component ligne = Charte.t("☰ ", Charte.BRONZE).append(Charte.t("Le Fil", Charte.OR))
                        .append(Charte.t(" · ", Charte.BRONZE)).append(Charte.t(Menus.s(json, "auteur", "?"), Charte.ARCANE))
                        .append(Charte.t(" : " + Menus.s(json, "texte", ""), Charte.IVOIRE));
                for (ServerPlayer p : enLigne()) if (prefs(p).filChat) p.sendSystemMessage(ligne);
            }
            case "sms_recu", "appel_entrant", "appel_message" -> Appels.messageDuBot(type, json);
            default -> {
                return false;
            }
        }
        return true;
    }
}
