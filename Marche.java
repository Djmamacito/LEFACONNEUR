package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.mojang.serialization.JsonOps;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * v3.6 : Marche de la Loge relie a la Banque. Un joueur met en vente l'objet qu'il tient (l'objet est garde par la Loge),
 * un acheteur paie en ecus depuis son compte (le bot fait le virement), l'objet lui est remis. Etals 3D dans le monde.
 */
final class Marche {
    private Marche() {}

    static final class Offre {
        String id;
        String vendeur;
        String objet;   // ItemStack en JSON
        String nom;
        int nombre = 1;
        String idObjet = "minecraft:paper";
        int prix;
        long ts;
    }

    static final class Etal {
        String id;
        String dimension;
        double x, y, z;
        String proprio;
    }

    private static final Path FICHIER = Path.of("config", "lefaconneur-marche.json");
    private static final Path ETALS = Path.of("config", "lefaconneur-etals.json");
    private static List<Offre> offres = new ArrayList<>();
    private static List<Etal> etals = new ArrayList<>();
    private static final Map<String, Long> EN_COURS = new ConcurrentHashMap<>();
    private static int angle = 0;

    static final Set<String> ACTIONS = Set.of("app_marche", "marche_vendre", "marche_mes", "marche_annonces");

    static void charger() {
        offres = Telephone.lireJson(FICHIER, new TypeToken<ArrayList<Offre>>() {}.getType(), new ArrayList<>());
        etals = Telephone.lireJson(ETALS, new TypeToken<ArrayList<Etal>>() {}.getType(), new ArrayList<>());
        tourner();
    }

    private static void sauver() {
        Telephone.ecrireJson(FICHIER, offres);
        catalogue();
    }

    // --- objets <-> JSON ------------------------------------------------------------------------
    static String encoder(ItemStack st) {
        return ItemStack.CODEC.encodeStart(LeFaconneur.serveur.registryAccess().createSerializationContext(JsonOps.INSTANCE), st)
                .result().map(Object::toString).orElse(null);
    }

    static ItemStack decoder(Offre o) {
        try {
            return ItemStack.CODEC.parse(LeFaconneur.serveur.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                    JsonParser.parseString(o.objet)).result().orElse(ItemStack.EMPTY);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    static Offre trouver(String id) {
        for (Offre o : offres) if (o.id.equals(id)) return o;
        return null;
    }

    static void action(ServerPlayer p, String action, Tag payload) {
        switch (action) {
            case "app_marche" -> ecran(p, 0, false);
            case "marche_mes" -> ecran(p, 0, true);
            case "marche_vendre" -> vendre(p);
            case "marche_annonces" -> LeFaconneur.demander(p, "marche");
            default -> { }
        }
    }

    // --- ecrans ---------------------------------------------------------------------------------
    static void ecran(ServerPlayer p, int page, boolean miennes) {
        List<Offre> l = new ArrayList<>();
        for (Offre o : offres) if (!miennes || o.vendeur.equalsIgnoreCase(Telephone.nom(p))) l.add(o);
        l.sort((a, b) -> Long.compare(b.ts, a.ts));
        int pages = Math.max(1, (l.size() + 35) / 36);
        int pg = Math.max(0, Math.min(page, pages - 1));
        Ecran e = Ecran.nouveau().titre(p, Apps.fondListe(p), "  ◈ " + (miennes ? "Mes ventes" : "Marché de la Loge")
                + (pages > 1 ? " · " + (pg + 1) + "/" + pages : "")).bandeau("marche");
        e.poser(0, Ecran.icone(p, "marche", miennes ? "Mes ventes" : "Le Marché de la Loge", Menus.OR,
                "Objets réels, payés en écus depuis la Banque.", l.size() + " offre" + (l.size() > 1 ? "s" : "")), null);
        e.action(47, Ecran.icone(p, "banque", "◈ Ma banque", Menus.IVOIRE, "Solde, dépôts, retraits, virements"), "app_banque", null);
        e.poser(8, Ecran.controle(p, "ajouter", Items.EMERALD, "➕ Vendre l'objet en main", "#7BD88F",
                "Tiens l'objet, clique ici, choisis le prix.", "La Loge le garde jusqu'à la vente."), c -> vendre(c.joueur()));
        int i = 9;
        for (int k = pg * 36; k < l.size() && i < 45; k++) {
            Offre o = l.get(k);
            ItemStack st = decoder(o);
            if (st.isEmpty()) continue;
            boolean moi = o.vendeur.equalsIgnoreCase(Telephone.nom(p));
            e.poser(i++, Ecran.annoter(st, "", "◈ " + o.prix + " écus", "Vendu par " + o.vendeur,
                    moi ? "Clic : retirer mon offre" : "Clic : acheter"), c -> {
                if (moi) retirer(c.joueur(), o);
                else confirmer(c.joueur(), o);
            });
        }
        if (l.isEmpty()) e.poser(22, Ecran.icone(p, "marche", miennes ? "Tu ne vends rien" : "Aucune offre", Menus.PIERRE,
                "Tiens un objet et clique sur ➕ pour le vendre."), null);
        e.action(45, Ecran.controle(p, "retour", Items.ARROW, "◁ Accueil", Menus.IVOIRE), "accueil", null);
        if (pg > 0) e.poser(46, Ecran.controle(p, "precedent", Items.ARROW, "◁ Page précédente", Menus.IVOIRE),
                c -> ecran(c.joueur(), pg - 1, miennes));
        e.poser(48, Ecran.controle(p, miennes ? "marche" : "page", Items.CHEST, miennes ? "◈ Tout le Marché" : "☰ Mes ventes",
                Menus.IVOIRE), c -> ecran(c.joueur(), 0, !miennes));
        e.action(50, Ecran.controle(p, "convocations", Items.PAPER, "✉ Petites annonces", Menus.IVOIRE,
                "Échanges et pactes du Grimoire (Discord)"), "marche_annonces", null);
        if (pg < pages - 1) e.poser(52, Ecran.controle(p, "suivant", Items.ARROW, "Page suivante ▷", Menus.IVOIRE),
                c -> ecran(c.joueur(), pg + 1, miennes));
        e.poser(53, Ecran.controle(p, "actualiser", Items.SUNFLOWER, "↻ Actualiser", Menus.IVOIRE), c -> ecran(c.joueur(), pg, miennes));
        e.ouvrir(p);
    }

    static void confirmer(ServerPlayer p, Offre o) {
        ItemStack st = decoder(o);
        Ecran e = Ecran.nouveau().titre(p, Apps.fondVitrine(p), "  ◈ " + o.prix + " écus · " + o.vendeur);
        e.poser(13, Ecran.annoter(st, "", "Vendu par " + o.vendeur), null);
        e.poser(4, Ecran.icone(p, "banque", "Prix : " + o.prix + " écus", Menus.OR, "Prélevés sur ton compte de la Banque",
                "et versés à " + o.vendeur + "."), null);
        e.poser(30, Ecran.controle(p, "ok", Items.LIME_CONCRETE, "✔ Acheter pour " + o.prix + " écus", "#7BD88F"), c -> acheter(c.joueur(), o));
        e.poser(32, Ecran.controle(p, "fermer", Items.BARRIER, "✕ Annuler", "#E07A7A"), c -> ecran(c.joueur(), 0, false));
        e.poser(45, Ecran.controle(p, "retour", Items.ARROW, "◁ Marché", Menus.IVOIRE), c -> ecran(c.joueur(), 0, false));
        e.ouvrir(p);
    }

    // --- vente ----------------------------------------------------------------------------------
    static void vendre(ServerPlayer p) {
        ItemStack main = p.getMainHandItem();
        if (main.isEmpty() || !LeFaconneur.objet(main).isEmpty()) {
            p.closeContainer();
            p.sendSystemMessage(Charte.alerte("Tiens en main l'objet à vendre (pas le téléphone ni le Grimoire), puis rouvre le Marché."));
            return;
        }
        ItemStack apercu = main.copy();
        Ecran.montant(p, "Prix de vente", Ecran.annoter(apercu, "", "Choisis ton prix en écus"), 10, "écus", prix -> {
            ItemStack tenu = p.getMainHandItem();
            if (tenu.isEmpty() || !ItemStack.isSameItemSameComponents(tenu, apercu)) {
                p.sendSystemMessage(Charte.alerte("L'objet n'est plus dans ta main : vente annulée."));
                p.closeContainer();
                return;
            }
            String json = encoder(tenu);
            if (json == null) {
                p.sendSystemMessage(Charte.alerte("Cet objet ne peut pas être mis en vente."));
                return;
            }
            Offre o = new Offre();
            o.id = UUID.randomUUID().toString().substring(0, 8);
            o.vendeur = Telephone.nom(p);
            o.objet = json;
            o.nom = tenu.getHoverName().getString();
            o.nombre = tenu.getCount();
            o.idObjet = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(tenu.getItem()).toString();
            o.prix = prix;
            o.ts = System.currentTimeMillis();
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            offres.add(o);
            sauver();
            LeFaconneur.envoyer("marche_vente", p, j -> {
                j.addProperty("nom", o.nom);
                j.addProperty("nombre", o.nombre);
                j.addProperty("prix", o.prix);
            });
            Telephone.bip(p, "minecraft:entity.villager.yes", 1.1);
            p.sendSystemMessage(Charte.murmure("◈ " + o.nombre + " × " + o.nom + " en vente pour " + prix + " écus. La Loge garde l'objet."));
            actualiserEtals();
            ecran(p, 0, true);
        }, () -> ecran(p, 0, false));
    }

    static void retirer(ServerPlayer p, Offre o) {
        if (!offres.remove(o)) return;
        sauver();
        donner(p, decoder(o));
        p.sendSystemMessage(Charte.murmure("Offre retirée : " + o.nom + " te revient."));
        actualiserEtals();
        ecran(p, 0, true);
    }

    private static void donner(ServerPlayer p, ItemStack st) {
        if (st.isEmpty()) return;
        if (!p.getInventory().add(st)) p.drop(st, false);
        p.inventoryMenu.sendAllDataToRemote();
    }

    // --- achat : le bot fait le virement, puis l'objet est remis ---------------------------------
    static void acheter(ServerPlayer p, Offre o) {
        if (trouver(o.id) == null) {
            p.sendSystemMessage(Charte.alerte("Trop tard : cette offre n'existe plus."));
            ecran(p, 0, false);
            return;
        }
        Long t = EN_COURS.get(o.id);
        if (t != null && System.currentTimeMillis() - t < 15000) {
            p.sendSystemMessage(Charte.alerte("Quelqu'un est déjà en train de l'acheter."));
            return;
        }
        if (!LeFaconneur.relie()) {
            p.sendSystemMessage(Charte.alerte("La Banque est fermée (bot hors ligne) : réessaie plus tard."));
            return;
        }
        EN_COURS.put(o.id, System.currentTimeMillis());
        LeFaconneur.envoyer("marche_achat", p, j -> {
            j.addProperty("id", o.id);
            j.addProperty("vendeur", o.vendeur);
            j.addProperty("prix", o.prix);
            j.addProperty("objet", o.nombre + " × " + o.nom);
        });
        p.closeContainer();
        p.sendSystemMessage(Charte.murmure("◈ Paiement en cours…"));
    }

    static boolean messageDuBot(String type, JsonObject json) {
        if (!type.equals("marche_regle")) return false;
        String id = Menus.s(json, "id", "");
        EN_COURS.remove(id);
        ServerPlayer p = Telephone.joueur(Menus.s(json, "player", ""));
        boolean ok = json.has("ok") && json.get("ok").getAsBoolean();
        Offre o = trouver(id);
        if (!ok || o == null) {
            if (p != null) p.sendSystemMessage(Charte.alerte(Menus.s(json, "text", "Achat impossible.")));
            return true;
        }
        offres.remove(o);
        sauver();
        if (p != null) {
            donner(p, decoder(o));
            p.sendSystemMessage(Charte.murmure("◈ Acheté : " + o.nombre + " × " + o.nom + " pour " + o.prix + " écus."));
            Telephone.bip(p, "minecraft:entity.experience_orb.pickup", 1.2);
            LeFaconneur.executer("execute at " + Telephone.nom(p) + " run particle minecraft:happy_villager ~ ~1 ~ 0.4 0.5 0.4 0 12");
        }
        ServerPlayer v = Telephone.joueur(o.vendeur);
        if (v != null) {
            v.sendSystemMessage(Charte.murmure("◈ Vendu ! " + o.nom + " → " + Menus.s(json, "player", "?") + " · +" + o.prix + " écus à la Banque."));
            Hud.toast(v, "marche", "◈ Vendu !", o.nom + " · +" + o.prix + " écus");
        }
        actualiserEtals();
        return true;
    }

    /** Le catalogue part aussi au bot (commande /marche sur Discord). */
    static void catalogue() {
        LeFaconneur.envoyer("marche_catalogue", null, j -> {
            JsonArray a = new JsonArray();
            for (Offre o : offres) {
                JsonObject x = new JsonObject();
                x.addProperty("nom", o.nom);
                x.addProperty("nombre", o.nombre);
                x.addProperty("prix", o.prix);
                x.addProperty("vendeur", o.vendeur);
                a.add(x);
            }
            j.add("offres", a);
        });
    }

    // --- Etals 3D (entites d'affichage : aucun pack necessaire) ---------------------------------
    private static String f(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static String bloc(String block, double tx, double ty, double tz, double sx, double sy, double sz, String tags) {
        return "{block_state:{Name:\"minecraft:" + block + "\"},brightness:{sky:15,block:12},Tags:[" + tags + "],"
                + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[" + f(tx) + "f," + f(ty)
                + "f," + f(tz) + "f],scale:[" + f(sx) + "f," + f(sy) + "f," + f(sz) + "f]}}";
    }

    static void poserEtal(ServerPlayer p) {
        // un etal par joueur : le nouveau remplace l'ancien
        for (Etal e : new ArrayList<>(etals)) if (e.proprio.equalsIgnoreCase(Telephone.nom(p))) enlever(e);
        Etal e = new Etal();
        e.id = UUID.randomUUID().toString().substring(0, 6);
        e.dimension = p.level().dimension().identifier().toString();
        e.x = Math.floor(p.getX());
        e.y = Math.floor(p.getY());
        e.z = Math.floor(p.getZ());
        e.proprio = Telephone.nom(p);
        etals.add(e);
        Telephone.ecrireJson(ETALS, etals);
        construire(e);
        actualiser(e);
        p.sendSystemMessage(Charte.murmure("◈ Étal du Marché installé. Il montre les dernières offres, clic droit pour acheter. "
                + "/atelier etal retirer pour l'enlever."));
    }

    static void retirerEtal(ServerPlayer p) {
        boolean ok = false;
        for (Etal e : new ArrayList<>(etals)) {
            if (e.proprio.equalsIgnoreCase(Telephone.nom(p))) {
                enlever(e);
                ok = true;
            }
        }
        p.sendSystemMessage(Charte.murmure(ok ? "Étal retiré." : "Tu n'as pas d'étal."));
    }

    private static void enlever(Etal e) {
        LeFaconneur.executer("execute in " + e.dimension + " run kill @e[tag=lf_etal_" + e.id + "]");
        etals.remove(e);
        Telephone.ecrireJson(ETALS, etals);
    }

    private static void construire(Etal e) {
        String dans = "execute in " + e.dimension + " run summon block_display " + f(e.x) + " " + f(e.y) + " " + f(e.z) + " ";
        String t = "\"lf_etal\",\"lf_etal_" + e.id + "\"";
        LeFaconneur.executer(dans + bloc("dark_oak_planks", 0, 0, 0.1, 3, 0.9, 0.8, t));
        LeFaconneur.executer(dans + bloc("polished_blackstone_slab", -0.05, 0.85, 0.05, 3.1, 0.3, 0.9, t));
        LeFaconneur.executer(dans + bloc("gold_block", -0.06, 0.82, 0.04, 3.12, 0.04, 0.92, t));
        for (double x : new double[]{0.02, 2.83}) {
            LeFaconneur.executer(dans + bloc("stripped_dark_oak_log", x, 0, 0.75, 0.15, 3.0, 0.15, t));
        }
        for (int i = 0; i < 6; i++) {
            LeFaconneur.executer(dans + bloc(i % 2 == 0 ? "purple_wool" : "yellow_wool", i * 0.5, 3.0 - 0.06 * 0, -0.25, 0.5, 0.12, 1.25, t));
        }
        LeFaconneur.executer(dans + bloc("lantern", 2.55, 1.0, 0.25, 0.45, 0.45, 0.45, t));
        LeFaconneur.executer(dans + bloc("amethyst_cluster", 0.1, 1.0, 0.25, 0.4, 0.4, 0.4, t));
        LeFaconneur.executer("execute in " + e.dimension + " run summon text_display " + f(e.x + 1.5) + " " + f(e.y + 3.35) + " "
                + f(e.z + 0.4) + " {Tags:[" + t + "],billboard:\"center\",background:-15726574,brightness:{sky:15,block:15},"
                + "text:[{text:\"△ \",color:\"#8A6A3A\"},{text:\"MARCHÉ DE LA LOGE\",color:\"#D8B66A\",bold:true},{text:\" △\",color:\"#8A6A3A\"},"
                + "{text:\"\\nétal de " + e.proprio + "\",color:\"#A39BAE\"}]}");
    }

    static void actualiserEtals() {
        for (Etal e : etals) actualiser(e);
    }

    private static void actualiser(Etal e) {
        String dans = "execute in " + e.dimension + " run ";
        LeFaconneur.executer(dans + "kill @e[tag=lf_etal_dyn_" + e.id + "]");
        List<Offre> l = new ArrayList<>(offres);
        l.sort((a, b) -> Long.compare(b.ts, a.ts));
        for (int i = 0; i < 3; i++) {
            double x = e.x + 0.5 + i, y = e.y + 1.0, z = e.z + 0.5;
            String t = "\"lf_etal\",\"lf_etal_" + e.id + "\",\"lf_etal_dyn_" + e.id + "\"";
            if (i < l.size()) {
                Offre o = l.get(i);
                LeFaconneur.executer(dans + "summon item_display " + f(x) + " " + f(y + 0.45) + " " + f(z) + " {Tags:[" + t
                        + ",\"lf_etal_objet\"],item:{id:\"" + o.idObjet + "\",count:1},brightness:{sky:15,block:15},"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[0.55f,0.55f,0.55f]}}");
                LeFaconneur.executer(dans + "summon text_display " + f(x) + " " + f(y + 0.95) + " " + f(z) + " {Tags:[" + t
                        + "],billboard:\"center\",background:-1442840576,brightness:{sky:15,block:15},"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[0.6f,0.6f,0.6f]},"
                        + "text:[{text:\"" + echapper(Menus.raccourcir(o.nom, 18)) + (o.nombre > 1 ? " ×" + o.nombre : "") + "\",color:\"#EDE6D6\"},"
                        + "{text:\"\\n◈ " + o.prix + " écus\",color:\"#D8B66A\"}]}");
                LeFaconneur.executer(dans + "summon interaction " + f(x) + " " + f(y) + " " + f(z) + " {Tags:[" + t + ",\"lf_offre_" + o.id
                        + "\"],width:0.9f,height:1.2f,response:true}");
            } else {
                LeFaconneur.executer(dans + "summon interaction " + f(x) + " " + f(y) + " " + f(z) + " {Tags:[" + t
                        + ",\"lf_etal_vide\"],width:0.9f,height:1.2f,response:true}");
            }
        }
    }

    private static String echapper(String s) {
        return s.replace("\\", "").replace("\"", "'");
    }

    /** Les objets des etals tournent lentement (interpolation : rotation fluide). */
    private static void tourner() {
        Telephone.plus_tard(2000, () -> {
            try {
                if (!etals.isEmpty()) {
                    angle = (angle + 1) % 4;
                    double a = angle * Math.PI / 2;
                    for (String dim : etals.stream().map(x -> x.dimension).distinct().toList()) {
                        LeFaconneur.executer("execute in " + dim + " as @e[type=item_display,tag=lf_etal_objet] run data merge entity @s "
                                + "{start_interpolation:0,interpolation_duration:40,transformation:{left_rotation:{angle:" + f(a)
                                + "f,axis:[0f,1f,0f]},right_rotation:[0f,0f,0f,1f],translation:[0f," + (angle % 2 == 0 ? "0f" : "0.08f")
                                + ",0f],scale:[0.55f,0.55f,0.55f]}}");
                    }
                }
            } catch (Exception ignored) {
            }
            tourner();
        });
    }

    /** Clic droit sur un etal. */
    static boolean clic(ServerPlayer p, java.util.Set<String> tags) {
        for (String t : tags) {
            if (t.startsWith("lf_offre_")) {
                Offre o = trouver(t.substring(9));
                if (o == null) ecran(p, 0, false);
                else if (o.vendeur.equalsIgnoreCase(Telephone.nom(p))) ecran(p, 0, true);
                else confirmer(p, o);
                return true;
            }
            if (t.equals("lf_etal_vide")) {
                ecran(p, 0, false);
                return true;
            }
        }
        return false;
    }
}
