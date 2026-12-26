package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Les mini-applis du telephone (hors appels, messages et coffre). */
final class Applis {
    private Applis() {}

    // --- Le Fil ------------------------------------------------------------------------------
    static JsonObject fil(ServerPlayer p) {
        JsonObject d = Telephone.FIL.get(Telephone.cle(p));
        JsonArray posts = d != null && d.has("posts") ? d.getAsJsonArray("posts") : new JsonArray();
        int page = d != null && d.has("page") ? d.get("page").getAsInt() : 0;
        boolean suite = d != null && d.has("suite") && d.get("suite").getAsBoolean();
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("✎ Publier", Menus.OR, "fil_form", "", 150, "Écrire un post sur Le Fil"));
        b.add(Menus.bouton("↻ Actualiser", Menus.IVOIRE, "fil_page", String.valueOf(page), 150));
        if (posts.isEmpty()) corps.add(Menus.ligne(Menus.texte("Le Fil est calme. Sois le premier à publier !", Menus.PIERRE)));
        for (JsonElement e : posts) {
            JsonObject post = e.getAsJsonObject();
            boolean aime = post.has("aime") && post.get("aime").getAsBoolean();
            boolean moi = post.has("moi") && post.get("moi").getAsBoolean();
            String id = Menus.s(post, "id", "0");
            JsonArray t = Menus.assembler(Menus.texteGras(Menus.s(post, "auteur", "?"), Menus.ARCANE),
                    Menus.texte("  · " + Menus.s(post, "quand", ""), Menus.PIERRE),
                    Menus.texte("\n" + Menus.s(post, "texte", ""), Menus.IVOIRE),
                    Menus.texte("\n" + (aime ? "♥ " : "♡ ") + Menus.s(post, "likes", "0"), aime ? "#E07A9A" : Menus.PIERRE));
            if (post.has("reponses")) {
                for (JsonElement r : post.getAsJsonArray("reponses")) {
                    JsonObject rep = r.getAsJsonObject();
                    t.add(Menus.texte("\n   ↳ " + Menus.s(rep, "auteur", "?") + " : ", Menus.CUIVRE));
                    t.add(Menus.texte(Menus.s(rep, "texte", ""), Menus.PIERRE));
                }
            }
            corps.add(Menus.objetPack("app_fil", t, 16, 16));
            b.add(Menus.bouton((aime ? "♥ " : "♡ ") + Menus.raccourcir(Menus.s(post, "auteur", "?"), 12), "#E07A9A",
                    "fil_aimer", id, 150, aime ? "Ne plus aimer" : "Aimer ce post"));
            if (moi) {
                b.add(Menus.bouton("🗑 Mon post", "#E07A7A", "fil_suppr", id, 150, "Supprimer ce post"));
            } else {
                b.add(Menus.bouton("↳ Répondre", Menus.IVOIRE, "fil_form", id, 150, "Répondre à ce post"));
            }
        }
        if (page > 0) b.add(Menus.bouton("◁ Plus récents", Menus.CUIVRE, "fil_page", String.valueOf(page - 1), 150));
        if (suite) b.add(Menus.bouton("Plus anciens ▷", Menus.CUIVRE, "fil_page", String.valueOf(page + 1), 150));
        return Telephone.appFenetre("☰ Le Fil", "app_fil", Telephone.entete("Le Fil" + (page > 0 ? " · page " + (page + 1) : ""),
                "Le réseau social de Drogiland · 📷 = photo sur Discord"), corps, b, 2);
    }

    static JsonObject formulaireFil(String parent) {
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("texte", parent.isEmpty() ? "Ton post" : "Ta réponse", 500, true));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte(parent.isEmpty() ? "Ton post apparaîtra sur Discord et dans tous les téléphones."
                : "Ta réponse s'affichera sous le post.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        JsonObject bouton = Menus.boutonFormulaire("✔ Publier", Menus.OR, "fil_publier");
        if (!parent.isEmpty()) {
            JsonObject add = new JsonObject();
            add.addProperty("parent", parent);
            bouton.getAsJsonObject("action").add("additions", add);
        }
        b.add(bouton);
        JsonObject fen = Menus.fenetre(parent.isEmpty() ? "☰ Publier sur Le Fil" : "↳ Répondre", corps, champs, b, 1, false);
        fen.add("exit_action", Menus.bouton("◁ Le Fil", Menus.PIERRE, "app_fil", null, 120));
        return fen;
    }

    // --- Notifications -------------------------------------------------------------------------
    static JsonObject notifs(ServerPlayer p) {
        JsonObject d = Telephone.NOTIFS.get(Telephone.cle(p));
        JsonArray items = d != null && d.has("items") ? d.getAsJsonArray("items") : new JsonArray();
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        if (items.isEmpty()) corps.add(Menus.ligne(Menus.texte("Rien de nouveau. L'Œil veille.", Menus.PIERRE)));
        int actions = 0;
        for (JsonElement e : items) {
            JsonObject n = e.getAsJsonObject();
            String type = Menus.s(n, "type", "");
            String icone = switch (type) {
                case "repondeur" -> "app_repondeur";
                case "appel" -> "app_appels";
                case "fil" -> "app_fil";
                case "sms" -> "app_messages";
                default -> "app_notifs";
            };
            boolean lu = n.has("lu") && n.get("lu").getAsBoolean();
            corps.add(Menus.objetPack(icone, Menus.assembler(Menus.texte((lu ? "" : "● ") + Menus.s(n, "texte", ""),
                    lu ? Menus.PIERRE : Menus.IVOIRE), Menus.texte("\n" + Menus.s(n, "quand", ""), Menus.BRONZE_HEX)), 16, 16));
            String donnee = Menus.s(n, "donnee", "");
            if (actions >= 6 || donnee.length() < 3) continue;
            String qui = donnee.substring(2);
            if (donnee.startsWith("m:")) {
                b.add(Menus.bouton("↺ Rappeler " + Menus.raccourcir(qui, 10), Menus.OR, "appeler", qui, 150));
                actions++;
            } else if (donnee.startsWith("d:")) {
                b.add(Menus.bouton("↺ Rappeler sur Discord", Menus.ARCANE, "appel_discord_id", qui, 150));
                actions++;
            } else if (donnee.startsWith("s:")) {
                b.add(Menus.bouton("✉ Lire la conversation", Menus.ARCANE, "sms_ouvrir", qui, 150));
                actions++;
            }
        }
        b.add(Menus.bouton("✉ Messages", Menus.IVOIRE, "app_sms", null, 150));
        b.add(Menus.bouton("✆ Appels", Menus.IVOIRE, "app_appels", null, 150));
        return Telephone.appFenetre("🔔 Notifications", "app_notifs",
                Telephone.entete("Notifications", "Appels manqués, répondeur, messages, Le Fil"), corps, b, 2);
    }

    // --- Reglages ------------------------------------------------------------------------------
    static JsonObject reglages(ServerPlayer p) {
        JsonObject r = Telephone.REGLAGES.get(Telephone.cle(p));
        String actuelle = Telephone.sonnerie(p);
        boolean dnd = Telephone.ndp(p);
        int vol = Telephone.volume(p);
        String nomActuelle = actuelle;
        JsonArray b = new JsonArray();
        if (r != null && r.has("sonneries")) {
            for (JsonElement e : r.getAsJsonArray("sonneries")) {
                JsonObject s = e.getAsJsonObject();
                String id = Menus.s(s, "id", "carillon");
                if (id.equals(actuelle)) nomActuelle = Menus.s(s, "nom", id);
                b.add(Menus.bouton((id.equals(actuelle) ? "♪ " : "") + Menus.s(s, "nom", id),
                        id.equals(actuelle) ? Menus.OR : Menus.IVOIRE, "sonnerie", id, 150));
            }
        }
        b.add(Menus.bouton(dnd ? "☼ Redevenir joignable" : "☾ Ne pas déranger", Menus.ARCANE, "dnd", null, 150));
        b.add(Menus.boutonFormulaire("✔ Appliquer le volume", Menus.IVOIRE, "volume"));
        Telephone.Prefs pr = Telephone.prefs(p);
        for (String[] th : Telephone.THEMES) {
            boolean actif = th[0].equals(pr.theme);
            b.add(Menus.bouton((actif ? "◉ " : "○ ") + "Thème " + th[1], th[2], "theme", th[0], 150, "Fond d'écran et couleur d'accent"));
        }
        for (String[] c : Telephone.COQUES) {
            boolean actif = c[0].equals(pr.coque);
            b.add(Menus.bouton((actif ? "◉ " : "○ ") + "Coque " + c[1], actif ? Menus.OR : Menus.IVOIRE, "coque", c[0], 150,
                    "Change l'apparence de ton téléphone (avec le pack)"));
        }
        b.add(Menus.bouton("✎ Mon statut", Menus.IVOIRE, "statut_form", null, 150, "Une phrase visible par les autres"));
        b.add(Menus.bouton((pr.filChat ? "☑" : "☐") + " Le Fil dans le chat", Menus.IVOIRE, "opt_fil", null, 150,
                "Afficher les nouveaux posts du Fil dans ton chat"));
        b.add(Menus.bouton((pr.sonnerieAutour ? "☑" : "☐") + " Sonnerie audible autour", Menus.IVOIRE, "opt_sonnerie_autour", null, 150,
                "Les joueurs à moins de 16 blocs entendent ton téléphone sonner"));
        b.add(Menus.bouton((pr.discret ? "☑" : "☐") + " Appels discrets", Menus.IVOIRE, "opt_discret", null, 150,
                "Une ligne cliquable dans le chat au lieu d'une fenêtre (automatique en combat)"));
        b.add(Menus.bouton(Telephone.images(p) ? "◇ Passer en mode simple" : "✦ Refaire l'épreuve de l'Œil", Menus.PIERRE,
                Telephone.images(p) ? "affichage" : "affichage_test", "non", 150, "Images du pack ou affichage simple"));
        if (Telephone.images(p)) b.add(Menus.bouton(Telephone.objets(p) ? "▦ Objets : passer en vanilla" : "📱 Objets : essayer la 3D",
                Menus.PIERRE, "objets", Telephone.objets(p) ? "non" : "oui", 150,
                "Si ton téléphone s'affiche en damier violet et noir, garde les objets vanilla"));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.assembler(Menus.texte("Sonnerie : ", Menus.PIERRE), Menus.texte(nomActuelle, Menus.OR),
                Menus.texte("  · " + (dnd ? "☾ Ne pas déranger" : "☼ Joignable"), Menus.PIERRE))));
        corps.add(Menus.ligne(Menus.texte("Clique une sonnerie pour l'écouter et la choisir. Ceux à moins de 16 blocs "
                + "l'entendent quand on t'appelle. Ton propre son : /sonnerie sur Discord.", Menus.PIERRE)));
        JsonObject fen = Telephone.appFenetre("⚙ Réglages", "app_reglages",
                Telephone.entete("Réglages", "Sonnerie, volume et tranquillité"), corps, b, 2);
        JsonArray champs = new JsonArray();
        JsonObject vr = new JsonObject();
        vr.addProperty("type", "minecraft:number_range");
        vr.addProperty("key", "volume");
        vr.add("label", Menus.texte("Volume", Menus.IVOIRE));
        vr.addProperty("start", 0);
        vr.addProperty("end", 100);
        vr.addProperty("step", 10);
        vr.addProperty("initial", Math.round(vol / 10.0) * 10);
        vr.addProperty("width", 300);
        champs.add(vr);
        fen.add("inputs", champs);
        return fen;
    }

    static void changerCoque(ServerPlayer p) {
        int n = poserCoque(p);
        p.sendSystemMessage(Charte.murmure(n > 0 ? "Nouvelle coque posée. Elle se voit avec le pack de la Loge."
                : "Garde ton téléphone dans l'inventaire pour changer sa coque."));
    }

    static int poserCoque(ServerPlayer p) {
        String coque = Telephone.prefs(p).coque;
        String modele = coque.equals("cuivre") ? "lefaconneur:telephone" : "lefaconneur:telephone_" + coque;
        var inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (LeFaconneur.objet(st).equals("telephone")) {
                st.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(modele), List.of()));
                n++;
            }
        }
        p.inventoryMenu.sendAllDataToRemote();
        Telephone.apparence(p);
        return n;
    }

    static JsonObject formulaireStatut(ServerPlayer p) {
        JsonArray champs = new JsonArray();
        JsonObject c = Menus.champ("statut", "Ton statut (vide pour l'effacer)", 40, false);
        String actuel = Telephone.prefs(p).statut;
        if (!actuel.isEmpty()) c.addProperty("initial", actuel);
        champs.add(c);
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Ex. : « En expédition au Nether », « Forge ouverte, passez ! ». Visible dans le Temple et "
                + "les contacts.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("✔ Enregistrer", Menus.OR, "statut"));
        JsonObject fen = Menus.fenetre("✎ Mon statut", corps, champs, b, 1, false);
        fen.add("exit_action", Menus.bouton("◁ Réglages", Menus.PIERRE, "app_reglages", null, 120));
        return fen;
    }

    // --- Tableaux de la Loge ------------------------------------------------------------------------
    static final String[][] TABLEAUX = {
            {"oeil_architecte", "L'Œil du Grand Architecte", "2 × 2"},
            {"temple_aube", "Le Temple à l'Aube", "4 × 2"},
            {"forge_mondes", "La Forge des Mondes", "2 × 2"},
            {"abysses", "Les Abysses", "2 × 1"},
            {"compas_equerre", "Compas et Équerre", "1 × 2"},
            {"constellation", "Constellation de Drogiland", "3 × 2"},
    };
    private static final java.util.Map<String, Long> DERNIER_TABLEAU = new java.util.concurrent.ConcurrentHashMap<>();

    static JsonObject tableaux(ServerPlayer p) {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Six œuvres peintes pour l'Atelier. Clique pour recevoir le tableau, "
                + "puis pose-le comme une peinture. Il faut le pack de la Loge pour les admirer.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        for (int i = 0; i < TABLEAUX.length; i++) {
            String[] t = TABLEAUX[i];
            corps.add(Menus.image(String.valueOf((char) (0xE050 + i)), null));
            corps.add(Menus.ligne(Menus.assembler(Menus.texteGras(t[1], Menus.OR), Menus.texte("  " + t[2] + " blocs", Menus.PIERRE))));
            b.add(Menus.bouton("🖼 " + t[1], Menus.IVOIRE, "tableau", t[0], 150));
        }
        return Menus.page("\uE010", "🖼 Tableaux de la Loge", corps, null, b, 2, true);
    }

    static void donnerTableau(ServerPlayer p, String nom) {
        boolean connu = false;
        for (String[] t : TABLEAUX) connu |= t[0].equals(nom);
        if (!connu) return;
        long maintenant = System.currentTimeMillis();
        Long avant = DERNIER_TABLEAU.get(Telephone.cle(p));
        if (avant != null && maintenant - avant < 60_000) {
            p.sendSystemMessage(Charte.alerte("Les peintres de l'Atelier sèchent encore la toile : reviens dans une minute."));
            return;
        }
        DERNIER_TABLEAU.put(Telephone.cle(p), maintenant);
        LeFaconneur.executer("give " + Telephone.nom(p) + " minecraft:painting[minecraft:painting/variant=\"lefaconneur:" + nom + "\"]");
        LeFaconneur.executer("execute at " + Telephone.nom(p) + " run particle minecraft:wax_on ~ ~1 ~ 0.4 0.5 0.4 0 20");
        p.sendSystemMessage(Charte.murmure("Le tableau t'attend dans ton inventaire."));
    }

    // --- Premiers pas, repere ---------------------------------------------------------------------
    static JsonObject bienvenue() {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texteGras("Bienvenue dans la Loge, Frère, Sœur.", Menus.OR)));
        String[][] astuces = {
                {"messages", "Messages et Appels", "écris ou appelle n'importe qui, même hors ligne ou sur Discord."},
                {"fil", "Le Fil", "le réseau social de Drogiland, partagé avec Discord."},
                {"coffre", "Le Coffre", "un cadeau chaque jour ; ta série de jours améliore les chances."},
                {"reglages", "Réglages", "sonnerie, thème, coque, appels discrets, Fil dans le chat."},
        };
        for (String[] a : astuces) {
            corps.add(Menus.objetPack("app_" + a[0], Menus.assembler(Menus.texteGras(a[1], Menus.IVOIRE),
                    Menus.texte("\n" + a[2], Menus.PIERRE)), 16, 16));
        }
        corps.add(Menus.ligne(Menus.texte("Raccourcis : /tel ouvre le téléphone, /atelier le Grimoire. Ton téléphone et ton "
                + "Grimoire te suivent à la mort.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("✦ Allumer le téléphone", Menus.OR, "accueil", null, 200));
        return Menus.fenetre("△ Premiers pas △", corps, null, b, 1, false);
    }

    static JsonObject confirmerRepere(ServerPlayer p) {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Tes coordonnées (X " + p.getBlockX() + ", Y " + p.getBlockY() + ", Z " + p.getBlockZ()
                + ") seront publiées dans le salon Discord, visibles par tous. On continue ?", Menus.IVOIRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("◉ Publier ma position", Menus.OR, "repere_ok", null, 150));
        b.add(Menus.bouton("Non", Menus.IVOIRE, "retour", null, 150));
        return Menus.fenetre("◉ Repère", corps, null, b, 2, false);
    }

    // --- Des de la Loge --------------------------------------------------------------------------
    static JsonObject des() {
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("⚀ Dé à 6 faces", Menus.IVOIRE, "des", "6", 98));
        b.add(Menus.bouton("◆ Dé à 20 faces", Menus.ARCANE, "des", "20", 98));
        b.add(Menus.bouton("◐ Pile ou face", Menus.OR, "des", "piece", 98));
        b.add(Menus.bouton("⚃⚃ Deux dés", Menus.IVOIRE, "des", "2x6", 98));
        b.add(Menus.bouton("✦ Dé à 100", Menus.CUIVRE, "des", "100", 98));
        b.add(Menus.bouton("☰ Tirage du Destin", "#E07A9A", "des", "destin", 98));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Le résultat s'affiche pour toi et les joueurs à moins de 24 blocs : "
                + "idéal pour trancher un pari ou une scène de jeu de rôle.", Menus.PIERRE)));
        return Telephone.appFenetre("⚄ Dés de la Loge", "app_des", Telephone.entete("Dés de la Loge", "Le hasard, devant témoins"),
                corps, b, 3);
    }

    private static final String[] DESTIN = {"La Tour : tout s'effondre… pour mieux rebâtir.", "L'Étoile : l'espoir revient.",
            "Le Bateleur : un nouveau projet commence.", "La Roue : la chance tourne.", "Le Soleil : succès éclatant.",
            "La Lune : méfie-toi des apparences.", "La Force : le courage paiera.", "L'Ermite : cherche la réponse seul.",
            "Le Monde : l'œuvre s'accomplit.", "Le Mat : ose l'inconnu."};
    private static final java.util.Random HASARD = new java.util.Random();

    private static final java.util.Map<String, Long> DERNIERS_DES = new java.util.concurrent.ConcurrentHashMap<>();

    static void lancerDes(ServerPlayer p, String type) {
        long maintenant = System.currentTimeMillis();
        Long avant = DERNIERS_DES.put(Telephone.cle(p), maintenant);
        if (avant != null && maintenant - avant < 3000) {
            p.sendSystemMessage(Charte.alerte("Les dés roulent encore…"));
            return;
        }
        String r = switch (type) {
            case "20" -> "un d20 : " + (HASARD.nextInt(20) + 1);
            case "100" -> "un d100 : " + (HASARD.nextInt(100) + 1);
            case "piece" -> "une pièce : " + (HASARD.nextBoolean() ? "PILE" : "FACE");
            case "2x6" -> {
                int a = HASARD.nextInt(6) + 1, b = HASARD.nextInt(6) + 1;
                yield "deux dés : " + a + " + " + b + " = " + (a + b);
            }
            case "destin" -> "le Tirage du Destin : " + DESTIN[HASARD.nextInt(DESTIN.length)];
            default -> "un d6 : " + (HASARD.nextInt(6) + 1);
        };
        var ligne = Charte.t("⚄ ", Charte.BRONZE).append(Charte.t(Telephone.nom(p), Charte.ARCANE))
                .append(Charte.t(" lance " + r, Charte.IVOIRE));
        for (ServerPlayer x : Telephone.enLigne()) {
            if (x.level() == p.level() && x.distanceTo(p) <= 24) x.sendSystemMessage(ligne);
        }
        LeFaconneur.executer("execute at " + Telephone.nom(p) + " run playsound minecraft:block.note_block.basedrum master @a[distance=..24] ~ ~ ~ 0.6 1.4");
        LeFaconneur.executer("execute at " + Telephone.nom(p) + " run particle minecraft:crit ~ ~1.4 ~ 0.3 0.2 0.3 0.1 12");
        Telephone.plus_tard(150, () -> LeFaconneur.executer("execute at " + Telephone.nom(p)
                + " run playsound minecraft:block.note_block.hat master @a[distance=..24] ~ ~ ~ 0.6 1.8"));
    }

    // --- Classement, defi, succes, tele, votes, temple ---------------------------------------------
    static JsonObject classement(ServerPlayer p) {
        JsonObject c = Telephone.CLASSEMENT.get(Telephone.cle(p));
        JsonArray corps = new JsonArray();
        corps.add(Menus.objetPack("app_classement", Menus.assembler(Menus.texteGras("◷ Heures dans le Temple\n", Menus.CUIVRE),
                Menus.texte(Menus.s(c, "temps", "—"), Menus.IVOIRE)), 16, 16));
        corps.add(Menus.objetPack("app_succes", Menus.assembler(Menus.texteGras("✦ Chapitres accomplis\n", Menus.CUIVRE),
                Menus.texte(Menus.s(c, "chapitres", "—"), Menus.IVOIRE)), 16, 16));
        corps.add(Menus.objetPack("app_notifs", Menus.assembler(Menus.texteGras("☠ Prix Darwin\n", Menus.ARCANE),
                Menus.texte(Menus.s(c, "morts", "—"), Menus.IVOIRE)), 16, 16));
        return Telephone.appFenetre("✦ Classement", "app_classement", Telephone.entete("Cette semaine", "Le Temple en chiffres"),
                corps, new JsonArray(), 1);
    }

    static JsonObject defi() {
        String defi = Menus.s(Telephone.tv, "defi", "");
        JsonArray corps = new JsonArray();
        corps.add(Menus.objetPack("app_defi", Menus.assembler(Menus.texteGras("✦ Défi en cours\n", Menus.OR),
                Menus.texte(defi.isEmpty() ? "Aucun défi pour l'instant. Le Grand Maître en prépare un…" : defi, Menus.IVOIRE)), 16, 16));
        corps.add(Menus.ligne(Menus.texte("Relève-le, puis montre-le sur Discord : le Grand Maître le valide avec /defi_valider "
                + "et tu gagnes le succès « Défi relevé ».", Menus.PIERRE)));
        return Telephone.appFenetre("✦ Défi de la Loge", "app_defi", Telephone.entete("Défi de la Loge", "Gloire à qui le relève"),
                corps, new JsonArray(), 1);
    }

    static final String[][] SUCCES = {
            {"lie", "Le Lien", "Lier ton compte Discord"},
            {"fiche", "Le Grimoire s'ouvre", "Sceller ta fiche"},
            {"premier_appel", "Allô, la Loge ?", "Passer un premier appel"},
            {"decroche", "Toujours joignable", "Décrocher un appel"},
            {"repondeur", "Après le bip", "Laisser un message sur un répondeur"},
            {"premier_sms", "Petit mot", "Envoyer un premier message privé"},
            {"conference", "Tenue collective", "Être à 3 ou plus sur une même ligne"},
            {"premier_post", "Première parole", "Publier sur Le Fil"},
            {"star_du_fil", "Étoile du Fil", "Recevoir 10 ❤ sur un post"},
            {"televisionnaire", "Télévisionnaire", "Installer une télévision"},
            {"coffre", "Premier butin", "Ouvrir le Coffre de la Loge"},
            {"serie_7", "Fidèle", "Ouvrir le Coffre 7 jours de suite"},
            {"coffre_legendaire", "Élu de la Loge", "Obtenir un butin légendaire"},
            {"vote", "Voix de la Loge", "Lancer un vote"},
            {"pacte", "Pacte scellé", "Conclure un pacte au Marché"},
            {"defi", "Défi relevé", "Voir un défi validé"},
            {"voyageur", "Voyageur", "Fouler 5 mondes"},
            {"compagnon", "Compagnon", "Atteindre le grade de Compagnon"},
            {"maitre", "Maître", "Atteindre le grade de Maître"},
            {"souverain", "Souverain", "Atteindre le plus haut grade"},
            {"pantheon", "Panthéon", "Entrer au Panthéon"},
    };

    private static boolean fait(ServerPlayer p, String id) {
        try {
            AdvancementHolder h = LeFaconneur.serveur.getAdvancements().get(Identifier.fromNamespaceAndPath("lefaconneur", id));
            return h != null && p.getAdvancements().getOrStartProgress(h).isDone();
        } catch (Exception e) {
            return false;
        }
    }

    static JsonObject succes(ServerPlayer p) {
        JsonArray corps = new JsonArray();
        int n = 0;
        StringBuilder obtenus = new StringBuilder();
        StringBuilder restants = new StringBuilder();
        for (String[] s : SUCCES) {
            if (fait(p, s[0])) {
                n++;
                obtenus.append("✦ ").append(s[1]).append("\n");
            } else {
                restants.append("◇ ").append(s[1]).append(" · ").append(s[2]).append("\n");
            }
        }
        corps.add(Menus.objetPack("app_succes", Menus.assembler(Menus.texteGras("Obtenus\n", Menus.OR),
                Menus.texte(obtenus.length() == 0 ? "Aucun pour l'instant.\n" : obtenus.toString(), Menus.IVOIRE)), 16, 16));
        corps.add(Menus.ligne(Menus.assembler(Menus.texteGras("À conquérir\n", Menus.ARCANE),
                Menus.texte(restants.length() == 0 ? "Tous obtenus. Gloire à toi !" : restants.toString(), Menus.PIERRE))));
        return Telephone.appFenetre("🏆 Succès", "app_succes", Telephone.entete("La Loge de Drogiland",
                n + " / " + SUCCES.length + " succès · aussi dans Progrès (L)"), corps, new JsonArray(), 1);
    }

    static JsonObject tele() {
        JsonArray corps = new JsonArray();
        corps.add(Menus.objetPack("app_television", Menus.texte(
                "Recette : cuivre autour, lingot d'or en haut, verre teinté au centre, redstone en bas.\n"
                        + "Clic droit sur un mur pour l'installer. Clic droit dessus : chaîne suivante.\n"
                        + "Accroupi + coup : la retirer (elle revient dans l'inventaire).", Menus.IVOIRE), 16, 16));
        corps.add(Menus.ligne(Menus.assembler(Menus.texteGras("Chaînes\n", Menus.OR), Menus.texte(
                "☰ Le Fil · ◈ Le Salon (Discord et jeu en direct) · ◎ Le Temple · ✦ La Chronique · ☰ Le Grimoire", Menus.PIERRE))));
        return Telephone.appFenetre("📺 Télévision", "app_television", Telephone.entete("Télévision de la Loge",
                "Le direct de Drogiland sur tes murs"), corps, new JsonArray(), 1);
    }

    static JsonObject votes() {
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("☀ Le jour", Menus.OR, "vote_lancer", "jour", 100));
        b.add(Menus.bouton("☾ La nuit", Menus.ARCANE, "vote_lancer", "nuit", 100));
        b.add(Menus.bouton("☂ Beau temps", Menus.IVOIRE, "vote_lancer", "meteo", 100));
        return Telephone.appFenetre("☼ Votes", "app_votes", Telephone.entete("Votes de la Loge",
                "La majorité des présents décide en 60 secondes"), new JsonArray(), b, 3);
    }

    static JsonObject temple() {
        List<ServerPlayer> js = Telephone.enLigne();
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texteGras("Dans le Temple · " + js.size(), Menus.ARCANE)));
        for (ServerPlayer x : js) {
            Telephone.Prefs pr = Telephone.prefs(Telephone.nom(x));
            JsonArray t = Menus.assembler(Menus.texteGras(Telephone.nom(x), Menus.IVOIRE));
            if (Appels.groupe(x) != null) t.add(Menus.texte("  ✆ en ligne", "#7BD88F"));
            t.add(Menus.texte("\n" + (pr != null && !pr.statut.isEmpty() ? "« " + pr.statut + " »"
                    : Dimensions.nomLisible(x.level().dimension().identifier().toString())), Menus.PIERRE));
            corps.add(Menus.tete(Telephone.nom(x), t));
        }
        return Telephone.appFenetre("◎ Le Temple", "app_statut", Telephone.entete("Le Temple",
                "Santé : " + LeFaconneur.santeServeur()), corps, new JsonArray(), 1);
    }

    // --- Mes contenus et fiche ------------------------------------------------------------------
    static JsonObject contenus(ServerPlayer p) {
        JsonObject d = Telephone.CONTENUS.get(Telephone.cle(p));
        JsonArray items = d != null && d.has("items") ? d.getAsJsonArray("items") : new JsonArray();
        boolean lie = d != null && d.has("lie") && d.get("lie").getAsBoolean();
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        if (lie) {
            b.add(Menus.bouton("✎ Modifier ma fiche", Menus.OR, "fiche_form", null, 150, "Nom, métier, traits, devise, histoire"));
            b.add(Menus.bouton("✕ Effacer mon personnage", "#E07A7A", "fiche_effacer_confirmer", null, 150));
        } else {
            corps.add(Menus.ligne(Menus.texte("Lie ton compte (/atelier lier) pour modifier ta fiche depuis le téléphone.", Menus.CUIVRE)));
        }
        if (items.isEmpty()) corps.add(Menus.ligne(Menus.texte("Tu n'as encore rien publié.", Menus.PIERRE)));
        for (JsonElement e : items) {
            JsonObject i = e.getAsJsonObject();
            String type = Menus.s(i, "type", "?");
            String icone = switch (type) {
                case "Offre" -> "app_marche";
                case "Annonce" -> "app_grimoire";
                case "Convocation" -> "app_convocations";
                case "Photo", "Vidéo" -> "app_contenus";
                default -> "app_fil";
            };
            corps.add(Menus.objetPack(icone, Menus.assembler(Menus.texteGras(type, Menus.CUIVRE),
                    Menus.texte("  " + Menus.s(i, "quand", "") + "\n", Menus.PIERRE),
                    Menus.texte(Menus.s(i, "titre", ""), Menus.IVOIRE)), 16, 16));
            b.add(Menus.bouton("🗑 " + type + " · " + Menus.raccourcir(Menus.s(i, "titre", ""), 10), "#E07A7A",
                    "contenu_confirmer", Menus.s(i, "cle", ""), 150));
        }
        corps.add(Menus.ligne(Menus.texte("Photos et vidéos : poste-les dans le fil Galerie sur Discord. "
                + "Tout ce que tu supprimes ici disparaît aussi de Discord.", Menus.PIERRE)));
        return Telephone.appFenetre("◇ Mes contenus", "app_contenus", Telephone.entete("Mes contenus",
                "Ta fiche et tout ce que tu as publié"), corps, b, 2);
    }

    static JsonObject formulaireFiche(ServerPlayer p) {
        JsonObject d = Menus.DONNEES.get(Telephone.cle(p));
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : new JsonObject();
        JsonArray champs = new JsonArray();
        String[][] defs = {{"nom", "Nom du personnage", "60"}, {"metier", "Métier", "60"}, {"traits", "Traits de caractère", "100"},
                {"devise", "Devise", "100"}, {"histoire", "Histoire et objectif", "1000"}};
        for (String[] def : defs) {
            int max = Integer.parseInt(def[2]);
            JsonObject c = Menus.champ(def[0], def[1], max, def[0].equals("histoire"));
            String initial = Menus.s(f, def[0], "");
            if (initial.length() > max) initial = initial.substring(0, max);
            if (!initial.isEmpty()) c.addProperty("initial", initial);
            champs.add(c);
        }
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Race, ordre et croyance se choisissent sur Discord avec /fiche (listes du Grand Maître).",
                Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("✔ Enregistrer", Menus.OR, "fiche_maj"));
        JsonObject fen = Menus.fenetre("✎ Ma fiche", corps, champs, b, 1, false);
        fen.add("exit_action", Menus.bouton("◁ Mes contenus", Menus.PIERRE, "app_contenus", null, 120));
        return fen;
    }
}
