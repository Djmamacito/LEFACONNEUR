package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.LocalTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** v3.5 : interfaces dessinees (accueil, contacts, messages), Photo, Agenda, Banque, Groupes. */
final class Apps {
    private Apps() {}

    static final Map<String, JsonObject> AGENDA = new ConcurrentHashMap<>();
    static final Map<String, JsonObject> BANQUE = new ConcurrentHashMap<>();

    static String fondAccueil(ServerPlayer p) {
        String t = Telephone.prefs(p).theme;
        int i = switch (t) {
            case "forge" -> 1;
            case "aube" -> 2;
            case "abysses" -> 3;
            default -> 0;
        };
        return String.valueOf((char) (0xE500 + i));
    }

    static String fondListe(ServerPlayer p) {
        return String.valueOf((char) (fondAccueil(p).charAt(0) + 0x10));
    }

    /** v3.6 : vitrine (objet en vedette sur un socle, en case 13) et roulette (bande en rangee 2). */
    static String fondVitrine(ServerPlayer p) {
        return String.valueOf((char) (fondAccueil(p).charAt(0) + 0x20));
    }

    static String fondRoulette(ServerPlayer p) {
        return String.valueOf((char) (fondAccueil(p).charAt(0) + 0x30));
    }

    // --- Accueil dessine ---------------------------------------------------------------------------
    static void accueil(ServerPlayer p) {
        JsonObject r = Telephone.REGLAGES.get(Telephone.cle(p));
        int nonLus = r != null && r.has("non_lus") ? r.get("non_lus").getAsInt() : 0;
        JsonObject d = Menus.DONNEES.get(Telephone.cle(p));
        JsonObject f = d != null && d.has("fiche") && d.get("fiche").isJsonObject() ? d.getAsJsonObject("fiche") : null;
        String heure = LocalTime.now(Telephone.PARIS).toString().substring(0, 5);
        var monde = LeFaconneur.serveur.overworld();
        String meteo = monde.isThundering() ? "Orage" : monde.isRaining() ? "Pluie" : "Ciel clair";
        Telephone.Prefs pr = Telephone.prefs(p);

        Ecran e = Ecran.nouveau().titre(p, fondAccueil(p), "  " + heure + "   ◈ " + soldeCourt(p)
                + (Telephone.images(p) ? "" : "        " + (nonLus > 0 ? "🔔 " + nonLus : "")));
        e.action(0, Ecran.tete(Telephone.nom(p), f != null ? Menus.s(f, "nom", Telephone.nom(p)) : Telephone.nom(p), Menus.OR,
                f != null ? Menus.s(f, "grade_romain", "I") + " · " + Menus.s(f, "grade", "") : "Pas encore de fiche",
                pr.statut.isEmpty() ? "" : "« " + pr.statut + " »", "Clic : ma fiche"), "fiche", null);
        e.action(4, Ecran.icone(p, "agenda", heure + " · " + meteo, Menus.IVOIRE, "Clic : l'agenda de la Loge"), "app_agenda", null);
        e.action(8, Ecran.icone(p, "notifs", nonLus > 0 ? nonLus + " notification" + (nonLus > 1 ? "s" : "") : "Notifications",
                nonLus > 0 ? "#E07A9A" : Menus.IVOIRE, "Appels manqués, messages, répondeur"), "app_notifs", null);
        String[][] apps = {
                {"coffre", "Coffre du jour" + (Coffre.disponible(p) ? " ✦" : ""), "app_coffre", "Un cadeau par jour"},
                {"grimoire", "Grimoire", "menu", "Fiche, annonces, Marché, convocations"},
                {"photo", "Photo", "app_photo", "Envoie une capture dans la Galerie Discord"},
                {"agenda", "Agenda", "app_agenda", "Les convocations à venir, avec rappel"},
                {"banque", "Banque", "app_banque", "Ton compte, dépôts, virements"},
                {"classement", "Classement", "app_classement", "La semaine dans le Temple"},
                {"defi", "Défi", "app_defi", "Le défi de la Loge"},
                {"succes", "Succès", "app_succes", "La Loge de Drogiland"},
                {"radio", "Radio", "app_radio", "Les disques du Temple"},
                {"des", "Dés", "app_des", "Dés et Tirage du Destin"},
                {"boussole", "Boussole", "app_boussole", "Retrouver un contact"},
                {"repere", "Repère", "app_repere", "Partager ta position"},
                {"votes", "Votes", "app_votes", "Jour, nuit ou beau temps"},
                {"statut", "Temple", "app_temple", "Qui est là"},
                {"television", "Télé", "app_tele", "Installer la télévision"},
                {"contenus", "Mes contenus", "app_contenus", "Modifier ta fiche, tes publications"},
                {"reglages", "Réglages", "app_reglages", "Sonnerie, thème, coque, options"},
                {"marche", "Marché", "app_marche", "Acheter et vendre des objets en écus"},
                {"fiche", "Ma fiche", "fiche", "Ton personnage dans la Loge"},
        };
        int[] cases = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 29, 31, 33, 30, 32};
        for (int i = 0; i < apps.length && i < cases.length; i++) {
            e.action(cases[i], Ecran.icone(p, apps[i][0], apps[i][1], Menus.IVOIRE, apps[i][3]), apps[i][2], null);
        }
        e.action(47, Ecran.icone(p, "fil", "Le Fil", Menus.OR, "Le réseau social de Drogiland"), "app_fil", null);
        e.action(48, Ecran.icone(p, "messages", "Messages", Menus.OR, "Privés et groupes"), "app_sms", null);
        e.pastille(8, nonLus);
        int smsNonLus = smsNonLus(p);
        e.pastille(48, smsNonLus);
        e.poser(49, Ecran.controle(p, "verrou", Items.ECHO_SHARD, "⏻ Verrouiller", Menus.PIERRE), c -> {
            c.joueur().closeContainer();
            Telephone.action(c.joueur(), "fermer", null);
        });
        e.action(50, Ecran.icone(p, "appels", "Appels", Menus.OR, "Joueurs, groupes, Discord"), "app_appels", null);
        e.action(51, Ecran.icone(p, "contacts", "Contacts", Menus.OR, "Tes favoris"), "app_contacts", null);
        e.ouvrir(p);
    }

    // --- Contacts dessines ---------------------------------------------------------------------
    static void contacts(ServerPlayer p) {
        Ecran e = Ecran.nouveau().titre(p, fondListe(p), "  ♥ Contacts").bandeau("contacts");
        e.poser(0, Ecran.icone(p, "contacts", "Contacts", Menus.OR, "Clic gauche : appeler · clic droit : écrire"), null);
        List<String> l = Appels.mesContacts(p);
        for (int i = 0; i < l.size() && i < 36; i++) {
            String c = l.get(i);
            ServerPlayer x = Telephone.joueur(c);
            Telephone.Prefs pr = Telephone.prefs(c);
            boolean mutuel = x != null && Appels.seSuivent(p, x);
            e.poser(9 + i, Ecran.tete(c, c, x != null ? "#7BD88F" : Menus.IVOIRE, x != null ? "● en ligne" : "○ absent",
                    pr != null && !pr.statut.isEmpty() ? "« " + pr.statut + " »" : "",
                    "Clic gauche : appeler", "Clic droit : écrire", mutuel ? "Maj + clic : boussole" : ""), clic -> {
                if (clic.maj() && mutuel) Appels.suivre(clic.joueur(), c);
                else if (clic.droit()) Telephone.action(clic.joueur(), "sms_form", net.minecraft.nbt.StringTag.valueOf(c));
                else Appels.appeler(clic.joueur(), c);
            });
        }
        barre(e, p);
        e.action(47, Ecran.controle(p, "ajouter", Items.NAME_TAG, "➕ Ajouter", Menus.OR, "Un joueur en ligne ou un pseudo"), "contact_form", null);
        e.action(49, Ecran.controle(p, "retirer", Items.BARRIER, "✕ Retirer…", Menus.PIERRE), "contact_gerer", null);
        e.action(51, Ecran.icone(p, "messages", "Messages", Menus.IVOIRE), "app_sms", null);
        e.action(53, Ecran.icone(p, "boussole", "Boussole", Menus.IVOIRE), "app_boussole", null);
        e.ouvrir(p);
    }

    static void barre(Ecran e, ServerPlayer p) {
        e.action(45, Ecran.controle(p, "retour", Items.ARROW, "◁ Accueil", Menus.IVOIRE), "accueil", null);
    }

    // --- Messages dessines ---------------------------------------------------------------------
    static void messages(ServerPlayer p) {
        JsonObject d = Telephone.SMS.get(Telephone.cle(p));
        JsonArray fils = d != null && d.has("fils") ? d.getAsJsonArray("fils") : new JsonArray();
        Ecran e = Ecran.nouveau().titre(p, fondListe(p), "  ✉ Messages").bandeau("messages");
        e.poser(0, Ecran.icone(p, "messages", "Messages", Menus.OR, "Privés, groupes et Discord"), null);
        int i = 9;
        for (JsonElement el : fils) {
            if (i >= 45) break;
            JsonObject f = el.getAsJsonObject();
            String cle = Menus.s(f, "cle", "");
            String nom = Menus.s(f, "nom", "?");
            String nonLus = Menus.s(f, "non_lus", "0");
            boolean nouveau = !nonLus.equals("0");
            String titre = (nouveau ? "● " : "") + nom + (nouveau ? " (" + nonLus + ")" : "");
            String[] lore = {Menus.s(f, "dernier", ""), Menus.s(f, "quand", ""), "Clic : ouvrir la conversation"};
            ItemStack st = cle.startsWith("g:") ? Ecran.icone(p, "contacts", titre, nouveau ? Menus.OR : Menus.IVOIRE, lore)
                    : cle.startsWith("m:") ? Ecran.tete(cle.substring(2), titre, nouveau ? Menus.OR : Menus.IVOIRE, lore)
                    : Ecran.icone(p, "messages", titre, nouveau ? Menus.OR : Menus.IVOIRE, lore);
            try {
                e.pastille(i, Integer.parseInt(nonLus));
            } catch (NumberFormatException ignored) {
            }
            e.action(i++, st, "sms_ouvrir", cle);
        }
        if (fils.isEmpty()) {
            e.poser(22, Ecran.icone(p, "messages", "Aucune conversation", Menus.PIERRE,
                    "Écris à un joueur (même hors ligne) ou à un membre Discord."), null);
        }
        barre(e, p);
        e.action(47, Ecran.controle(p, "ecrire", Items.FEATHER, "✎ Nouveau message", Menus.OR), "sms_form", "");
        e.action(49, Ecran.controle(p, "groupe", Items.PLAYER_HEAD, "👥 Nouveau groupe", Menus.OR,
                "Une conversation à plusieurs, reliée à Discord"), "groupe_form", null);
        e.action(51, Ecran.icone(p, "contacts", "Contacts", Menus.IVOIRE), "app_contacts", null);
        e.action(53, Ecran.controle(p, "actualiser", Items.SUNFLOWER, "↻ Actualiser", Menus.IVOIRE), "app_sms", null);
        e.ouvrir(p);
    }

    static String soldeCourt(ServerPlayer p) {
        JsonObject b = BANQUE.get(Telephone.cle(p));
        return b == null ? "…" : Menus.s(b, "solde", "0") + " " + Menus.s(b, "unite", "écus");
    }

    static int smsNonLus(ServerPlayer p) {
        JsonObject d = Telephone.SMS.get(Telephone.cle(p));
        if (d == null || !d.has("fils")) return 0;
        int n = 0;
        for (JsonElement el : d.getAsJsonArray("fils")) {
            try {
                n += Integer.parseInt(Menus.s(el.getAsJsonObject(), "non_lus", "0"));
            } catch (NumberFormatException ignored) {
            }
        }
        return n;
    }

    // --- Notifications dessinees (v3.6) ------------------------------------------------------------
    static void notifs(ServerPlayer p) {
        JsonObject d = Telephone.NOTIFS.get(Telephone.cle(p));
        JsonArray items = d != null && d.has("items") ? d.getAsJsonArray("items") : new JsonArray();
        Ecran e = Ecran.nouveau().titre(p, fondListe(p), "  🔔 Notifications").bandeau("notifs");
        e.poser(0, Ecran.icone(p, "notifs", "Notifications", Menus.OR, "Appels manqués, messages, répondeur"), null);
        int i = 9;
        for (JsonElement el : items) {
            if (i >= 45) break;
            JsonObject n = el.getAsJsonObject();
            String type = Menus.s(n, "type", "");
            String glyphe = switch (type) {
                case "repondeur" -> "repondeur";
                case "appel" -> "appels";
                case "fil" -> "fil";
                case "sms" -> "messages";
                default -> "notifs";
            };
            boolean lu = n.has("lu") && n.get("lu").getAsBoolean();
            String donnee = Menus.s(n, "donnee", "");
            String aide = donnee.startsWith("m:") ? "Clic : rappeler" : donnee.startsWith("d:") ? "Clic : rappeler sur Discord"
                    : donnee.startsWith("s:") ? "Clic : lire la conversation" : "";
            ItemStack st = Ecran.icone(p, glyphe, (lu ? "" : "● ") + Menus.raccourcir(Menus.s(n, "texte", ""), 40),
                    lu ? Menus.PIERRE : Menus.IVOIRE, Menus.s(n, "texte", ""), Menus.s(n, "quand", ""), aide);
            if (donnee.length() > 2) {
                String qui = donnee.substring(2);
                String act = donnee.startsWith("m:") ? "appeler" : donnee.startsWith("d:") ? "appel_discord_id"
                        : donnee.startsWith("s:") ? "sms_ouvrir" : null;
                if (act != null) {
                    e.action(i++, st, act, qui);
                    continue;
                }
            }
            e.poser(i++, st, null);
        }
        if (items.isEmpty()) e.poser(22, Ecran.icone(p, "notifs", "Rien de nouveau", Menus.PIERRE, "L'Œil veille."), null);
        barre(e, p);
        e.action(47, Ecran.icone(p, "messages", "Messages", Menus.IVOIRE), "app_sms", null);
        e.pastille(47, smsNonLus(p));
        e.action(49, Ecran.icone(p, "appels", "Appels", Menus.IVOIRE), "app_appels", null);
        e.action(51, Ecran.icone(p, "repondeur", "Répondeur", Menus.IVOIRE, "Laisser un message à un contact"), "app_contacts", null);
        e.action(53, Ecran.controle(p, "actualiser", Items.SUNFLOWER, "↻ Actualiser", Menus.IVOIRE), "app_notifs", null);
        e.ouvrir(p);
    }

    // --- Appels dessines (v3.6) --------------------------------------------------------------------
    static void appels(ServerPlayer p) {
        java.util.Set<String> g = Appels.groupe(p);
        Ecran e = Ecran.nouveau().titre(p, fondListe(p), g != null ? "  ✆ Ligne ouverte · " + g.size() : "  ✆ Appels").bandeau("appels");
        e.poser(0, Ecran.icone(p, "appels", "Appels", Menus.OR, "Clic : appeler · clic droit : écrire"), null);
        int i = 9;
        if (g != null) {
            for (String m : g) {
                if (i >= 18) break;
                e.poser(i++, Ecran.tete(Appels.nomDe(m), "✆ " + Appels.nomDe(m), "#7BD88F", "Sur la ligne"), null);
            }
            i = 18;
        }
        for (ServerPlayer autre : Telephone.enLigne()) {
            if (i >= 45) break;
            if (autre == p || (g != null && g.contains(Telephone.cle(autre)))) continue;
            String n = Telephone.nom(autre);
            e.poser(i++, Ecran.tete(n, (g != null ? "➕ " : "✆ ") + n, Menus.IVOIRE,
                    g != null ? "Clic : l'inviter sur la ligne" : "Clic : l'appeler", "Clic droit : lui écrire"), c -> {
                if (c.droit()) Telephone.action(c.joueur(), "sms_form", net.minecraft.nbt.StringTag.valueOf(n));
                else Appels.appeler(c.joueur(), n);
            });
        }
        if (i == 9) e.poser(22, Ecran.icone(p, "appels", "Personne d'autre dans le Temple", Menus.PIERRE,
                "Appelle un membre Discord, ou laisse un message à un contact."), null);
        barre(e, p);
        e.action(47, Ecran.controle(p, "lien", Items.ECHO_SHARD, "◈ Membre Discord…", Menus.ARCANE, "Il reçoit un MP avec Répondre"),
                "appel_discord_form", "");
        e.action(49, Ecran.icone(p, "contacts", "♥ Contacts", Menus.IVOIRE), "app_contacts", null);
        if (g != null) e.action(51, Ecran.controle(p, "raccrocher", Items.BARRIER, "☎ Raccrocher", "#E07A7A"), "raccrocher", null);
        e.action(53, Ecran.controle(p, "actualiser", Items.SUNFLOWER, "↻ Actualiser", Menus.IVOIRE), "app_appels", null);
        e.ouvrir(p);
    }

    static JsonObject formulaireGroupe() {
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("nom", "Nom du groupe (ex. Ordre des Bâtisseurs)", 40, false));
        champs.add(Menus.champ("membres", "Membres : pseudos ou noms Discord, séparés par des virgules", 300, true));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Un fil Discord privé est créé pour le groupe : ce qui s'y écrit arrive dans vos téléphones.",
                Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("👥 Créer le groupe", Menus.OR, "groupe_creer"));
        JsonObject fen = Menus.fenetre("👥 Nouveau groupe", corps, champs, b, 1, false);
        fen.add("exit_action", Menus.bouton("◁ Messages", Menus.PIERRE, "app_sms", null, 120));
        return fen;
    }

    // --- Photo -----------------------------------------------------------------------------
    // --- Appli Photo dessinee (v3.8) : deux cameras, puis publication ---------------------------
    static void photoEcran(ServerPlayer p) {
        Ecran e = Ecran.nouveau().titre(p, fondVitrine(p), "  📷 Photo");
        e.poser(13, Ecran.icone(p, "photo", "Appareil photo de la Loge", Menus.OR,
                "1. Choisis une caméra : ta vue bascule 7 secondes.", "2. Pendant le décompte, F1 masque l'interface, F2 capture.",
                "3. Publie la capture : Fil photo ou salon principal."), null);
        e.poser(29, Ecran.controle(p, "photo", Items.SPYGLASS, "📷 Caméra avant", Menus.OR, "Ce que tu regardes, sans ta main"),
                c -> Camera.prendre(c.joueur(), false));
        e.poser(31, Ecran.controle(p, "contacts", Items.PLAYER_HEAD, "🤳 Selfie", Menus.OR, "La caméra face à toi, à bout de bras.",
                "Bouge la souris pour prendre la pose !"), c -> Camera.prendre(c.joueur(), true));
        e.poser(33, Ecran.controle(p, "pack", Items.PAPER, "⬆ Publier une capture", Menus.IVOIRE,
                "Clic gauche : Fil photo (Galerie)", "Clic droit : salon principal"),
                c -> Camera.publier(c.joueur(), c.droit() ? "principal" : "fil"));
        e.poser(39, Ecran.controle(p, "contenus", Items.ITEM_FRAME, "🖼 Fil photo", Menus.IVOIRE, "Publier dans la Galerie Discord"),
                c -> Camera.publier(c.joueur(), "fil"));
        e.poser(41, Ecran.controle(p, "messages", Items.OAK_SIGN, "💬 Salon principal", Menus.IVOIRE, "Publier dans le salon principal"),
                c -> Camera.publier(c.joueur(), "principal"));
        barre(e, p);
        e.ouvrir(p);
    }

    static void photo(ServerPlayer p, String url, String dest) {
        boolean principal = "principal".equals(dest);
        p.sendSystemMessage(Charte.t("📷 ", Charte.OR).append(Telephone.boutons(
                principal ? "Choisir la capture · salon principal" : "Choisir la capture · Fil photo", "url:" + url, "#D8B66A")));
        Hud.toast(p, "photo", "📷 Lien prêt", "Clique dans le chat pour choisir ta capture");
        JsonObject fen = photoFenetre(url, principal);
        fen.addProperty("lf_dialogue", true);
        Menus.ouvrir(LeFaconneur.serveur, p, fen);
    }

    static JsonObject photoFenetre(String url, boolean principal) {
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Ta capture est dans le dossier « screenshots » de Minecraft. Ouvre la page, choisis "
                + "l'image, ajoute une légende : elle part " + (principal ? "dans le salon principal." : "dans le Fil photo (Galerie)."),
                Menus.IVOIRE)));
        corps.add(Menus.ligne(Menus.texte("Lien personnel, valable 30 minutes, une photo.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        JsonObject ouvrir = new JsonObject();
        ouvrir.add("label", Menus.texte("📷 Ouvrir la page d'envoi", Menus.OR));
        ouvrir.addProperty("width", 200);
        JsonObject act = new JsonObject();
        act.addProperty("type", "open_url");
        act.addProperty("url", url);
        ouvrir.add("action", act);
        b.add(ouvrir);
        return Telephone.appFenetre("📷 Photo", "app_photo", Telephone.entete("Photo", "Publier une capture"), corps, b, 1);
    }

    static void photo(ServerPlayer p, String url) {
        JsonArray corps = new JsonArray();
        corps.add(Menus.objetPack("app_photo", Menus.assembler(Menus.texteGras("Ta photo dans la Galerie\n", Menus.OR),
                Menus.texte("1. Appuie sur F2 en jeu : la capture va dans ton dossier « screenshots ».\n"
                        + "2. Ouvre le lien, choisis l'image, ajoute une légende.\n"
                        + "3. Elle part dans la Galerie Discord avec ton nom, prête pour les votes.", Menus.IVOIRE)), 16, 16));
        corps.add(Menus.ligne(Menus.texte("Lien personnel, valable 15 minutes et pour une seule photo.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        JsonObject ouvrir = new JsonObject();
        ouvrir.add("label", Menus.texte("📷 Ouvrir la page d'envoi", Menus.OR));
        ouvrir.addProperty("width", 200);
        JsonObject act = new JsonObject();
        act.addProperty("type", "open_url");
        act.addProperty("url", url);
        ouvrir.add("action", act);
        b.add(ouvrir);
        Menus.ouvrir(LeFaconneur.serveur, p, Telephone.appFenetre("📷 Photo", "app_photo",
                Telephone.entete("Photo", "Envoie une capture dans la Galerie"), corps, b, 1));
        p.sendSystemMessage(Charte.t("📷 ", Charte.OR).append(Telephone.boutons("Ouvrir la page d'envoi", "url:" + url, "#D8B66A")));
    }

    // --- Agenda ----------------------------------------------------------------------------
    static JsonObject agenda(ServerPlayer p) {
        JsonObject d = AGENDA.get(Telephone.cle(p));
        JsonArray items = d != null && d.has("items") ? d.getAsJsonArray("items") : new JsonArray();
        JsonArray sans = d != null && d.has("sans_date") ? d.getAsJsonArray("sans_date") : new JsonArray();
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        if (items.isEmpty()) corps.add(Menus.ligne(Menus.texte("Aucune tenue datée à venir.", Menus.PIERRE)));
        for (JsonElement el : items) {
            JsonObject c = el.getAsJsonObject();
            corps.add(Menus.objetPack("app_agenda", Menus.assembler(Menus.texteGras(Menus.s(c, "titre", "?"), Menus.OR),
                    Menus.texte("  " + Menus.s(c, "dans", ""), "#7BD88F"),
                    Menus.texte("\n" + Menus.s(c, "date", "") + " · ✔ " + Menus.s(c, "oui", "0") + " · ~ " + Menus.s(c, "peut", "0"),
                            Menus.IVOIRE)), 16, 16));
            String id = Menus.s(c, "id", "0");
            b.add(Menus.bouton("✔ Présent · " + Menus.raccourcir(Menus.s(c, "titre", "?"), 14), Menus.ARCANE, "rsvp", id + ":oui", 150));
            b.add(Menus.bouton("~ Peut-être", Menus.IVOIRE, "rsvp", id + ":peut", 150));
        }
        for (JsonElement el : sans) {
            JsonObject c = el.getAsJsonObject();
            corps.add(Menus.ligne(Menus.assembler(Menus.texte("◇ " + Menus.s(c, "titre", "?"), Menus.IVOIRE),
                    Menus.texte("  " + Menus.s(c, "quand", "") + " (sans date précise)", Menus.PIERRE))));
        }
        corps.add(Menus.ligne(Menus.texte("Rappel à l'écran et sur Discord 10 minutes avant chaque tenue datée. "
                + "Date à donner au format JJ/MM HH:MM en convoquant.", Menus.PIERRE)));
        b.add(Menus.bouton("✦ Convoquer l'Atelier", Menus.OR, "form_convocation", null, 150));
        return Telephone.appFenetre("🗓 Agenda", "app_agenda", Telephone.entete("Agenda de la Loge", "Les prochaines tenues"),
                corps, b, 2);
    }

    // --- Banque -------------------------------------------------------------------------------
    static JsonObject banque(ServerPlayer p) {
        JsonObject d = BANQUE.get(Telephone.cle(p));
        String unite = d != null ? Menus.s(d, "unite", "écus") : "écus";
        JsonArray corps = new JsonArray();
        corps.add(Menus.objetPack("app_banque", Menus.assembler(Menus.texteGras((d != null ? Menus.s(d, "solde", "0") : "…") + " " + unite, Menus.OR),
                Menus.texte("\n1 émeraude déposée = 1 " + unite.replaceAll("s$", "") + " · émeraudes en poche : "
                        + compter(p), Menus.PIERRE)), 16, 16));
        if (d != null && d.has("mouvements")) {
            JsonArray t = new JsonArray();
            for (JsonElement el : d.getAsJsonArray("mouvements")) {
                JsonObject m = el.getAsJsonObject();
                boolean entrant = m.has("entrant") && m.get("entrant").getAsBoolean();
                t.add(Menus.texte((t.isEmpty() ? "" : "\n") + Menus.s(m, "texte", ""), entrant ? "#7BD88F" : Menus.IVOIRE));
                t.add(Menus.texte("  " + Menus.s(m, "quand", ""), Menus.BRONZE_HEX));
            }
            if (!t.isEmpty()) corps.add(Menus.ligne(t));
        }
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("montant", "Montant", 9, false));
        champs.add(Menus.champ("vers", "Virement : à qui (pseudo, personnage, Discord)", 40, false));
        champs.add(Menus.champ("motif", "Motif du virement (facultatif)", 80, false));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("⬇ Déposer", "#7BD88F", "banque_depot"));
        b.add(Menus.boutonFormulaire("⬆ Retirer", Menus.IVOIRE, "banque_retrait"));
        b.add(Menus.boutonFormulaire("➤ Virer", Menus.OR, "banque_virement"));
        JsonObject fen = Telephone.appFenetre("◈ Banque de la Loge", "app_banque", Telephone.entete("Banque de la Loge",
                "Dépôts et retraits en émeraudes · virements vers tous"), corps, b, 3);
        fen.add("inputs", champs);
        return fen;
    }

    // --- Banque dessinee (v3.8) : solde en grand, puces de montant, virements par tete, releve ---------
    private static final Map<String, Integer> SOLDE_AFFICHE = new ConcurrentHashMap<>();

    static void banqueEcran(ServerPlayer p) {
        JsonObject d = BANQUE.get(Telephone.cle(p));
        String unite = d != null ? Menus.s(d, "unite", "écus") : "écus";
        int solde = -1;
        try {
            if (d != null) solde = Integer.parseInt(Menus.s(d, "solde", "0"));
        } catch (NumberFormatException ignored) {
        }
        int poche = compter(p);
        Ecran e = Ecran.nouveau().titre(p, fondListe(p), "  ◈ Banque de la Loge").bandeau("banque");
        e.poser(0, Ecran.icone(p, "banque", "Banque de la Loge", Menus.OR, "1 émeraude déposée = 1 " + unite.replaceAll("s$", "")), null);
        e.action(8, Ecran.icone(p, "marche", "◈ Le Marché", Menus.IVOIRE, "Dépense tes écus : objets des joueurs"), "app_marche", null);
        // rangee 1 : solde en grand + poche
        String texteSolde = solde < 0 ? "Banque fermée" : solde + " " + unite;
        e.texte(2, 1, 2, texteSolde, solde < 0 ? "#E07A7A" : "#F3DDA0", 17);
        e.texte(110, 1, 0, "En poche", "#A39BAE", 9);
        e.texte(110, 1, 1, poche + " émeraude" + (poche > 1 ? "s" : ""), "#7BD88F", 9);
        // rangee 2 : deposer
        e.texte(1, 2, 0, "DÉPOSER", "#7BD88F", 6);
        e.texte(1, 2, 1, "→ banque", "#A39BAE", 6);
        int[] montants = {1, 8, 16, 32, 64};
        for (int k = 0; k < montants.length; k++) {
            int n = montants[k];
            e.poser(20 + k, Ecran.pile(Items.EMERALD, n, "Déposer " + n, poche >= n ? "#7BD88F" : Menus.PIERRE,
                    poche >= n ? "Clic : " + n + " émeraude" + (n > 1 ? "s" : "") + " vers ton compte" : "Pas assez d'émeraudes en poche"),
                    c -> operation(c.joueur(), "banque_depot", n));
        }
        e.poser(26, Ecran.pile(Items.EMERALD_BLOCK, Math.max(1, Math.min(64, poche)), "Tout déposer (" + poche + ")", "#7BD88F"),
                c -> operation(c.joueur(), "banque_depot", compter(c.joueur())));
        // rangee 3 : retirer
        e.texte(1, 3, 0, "RETIRER", "#F3DDA0", 6);
        e.texte(1, 3, 1, "→ poche", "#A39BAE", 6);
        for (int k = 0; k < montants.length; k++) {
            int n = montants[k];
            boolean ok = solde < 0 || solde >= n;
            e.poser(29 + k, Ecran.pile(Items.EMERALD, n, "Retirer " + n, ok ? Menus.OR : Menus.PIERRE,
                    ok ? "Clic : " + n + " émeraude" + (n > 1 ? "s" : "") + " dans ton inventaire" : "Solde insuffisant"),
                    c -> operation(c.joueur(), "banque_retrait", n));
        }
        final String u = unite;
        e.poser(35, Ecran.controle(p, "ecrire", Items.WRITABLE_BOOK, "Autre montant…", Menus.IVOIRE), c ->
                Ecran.montant(c.joueur(), "Retirer", Ecran.pile(Items.EMERALD, 1, "Retrait", Menus.OR), 10, u,
                        n -> operation(c.joueur(), "banque_retrait", n), () -> banqueEcran(c.joueur())));
        // rangee 4 : virer (tetes des joueurs en ligne) + absent
        e.texte(1, 4, 0, "VIRER", "#C9B6FF", 6);
        e.texte(1, 4, 1, "à…", "#A39BAE", 6);
        int i2 = 38;
        for (ServerPlayer x : Telephone.enLigne()) {
            if (x == p || i2 > 43) continue;
            String n = Telephone.nom(x);
            e.poser(i2++, Ecran.tete(n, "➤ Virer à " + n, Menus.IVOIRE, "Clic : choisir le montant"), c ->
                    Ecran.montant(c.joueur(), "Virement à " + n, Ecran.tete(n, n, Menus.OR), 10, u, m -> {
                        LeFaconneur.envoyer("banque_virement", c.joueur(), j -> {
                            j.addProperty("montant", m);
                            j.addProperty("vers", n);
                            j.addProperty("motif", "Virement depuis le téléphone");
                        });
                        Telephone.bip(c.joueur(), "minecraft:block.amethyst_block.resonate", 1.2);
                        Telephone.attendre(c.joueur(), "banque");
                    }, () -> banqueEcran(c.joueur())));
        }
        e.poser(44, Ecran.controle(p, "lien", Items.ECHO_SHARD, "➤ Quelqu'un d'absent…", Menus.ARCANE,
                "Pseudo, personnage ou membre Discord"), c -> Menus.ouvrir(LeFaconneur.serveur, c.joueur(), banque(c.joueur())));
        // barre d'outils
        barre(e, p);
        e.poser(49, Ecran.controle(p, "page", Items.PAPER, "☰ Relevé de compte", Menus.IVOIRE, "Les derniers mouvements"),
                c -> releve(c.joueur()));
        e.poser(53, Ecran.controle(p, "actualiser", Items.SUNFLOWER, "↻ Actualiser", Menus.IVOIRE), c -> {
            LeFaconneur.envoyer("banque_request", c.joueur(), null);
            Telephone.attendre(c.joueur(), "banque");
        });
        e.ouvrir(p);
        // animation : le solde defile jusqu'a sa nouvelle valeur
        Integer avant = SOLDE_AFFICHE.put(Telephone.cle(p), solde);
        if (solde >= 0 && avant != null && avant >= 0 && avant != solde) {
            final int fin = solde, debut = avant;
            for (int f = 1; f <= 10; f++) {
                final int ff = f;
                Telephone.plus_tard(420 + f * 55L, () -> {
                    int v = debut + (fin - debut) * ff / 10;
                    e.viderTextes();
                    e.texte(2, 1, 2, v + " " + u, ff == 10 ? "#F3DDA0" : (fin > debut ? "#7BD88F" : "#E07A7A"), 17);
                    e.texte(110, 1, 0, "En poche", "#A39BAE", 9);
                    e.texte(110, 1, 1, compter(p) + " émeraudes", "#7BD88F", 9);
                    for (String[] l : new String[][]{{"DÉPOSER", "→ banque", "#7BD88F", "2"}, {"RETIRER", "→ poche", "#F3DDA0", "3"},
                            {"VIRER", "à…", "#C9B6FF", "4"}}) {
                        e.texte(1, Integer.parseInt(l[3]), 0, l[0], l[2], 6);
                        e.texte(1, Integer.parseInt(l[3]), 1, l[1], "#A39BAE", 6);
                    }
                    e.retitrer();
                    if (ff == 10) Telephone.bip(p, fin > debut ? "minecraft:entity.experience_orb.pickup" : "minecraft:block.chain.place", 1.3);
                });
            }
        }
    }

    /** Releve de compte : 8 lignes de texte (2 par rangee). */
    static void releve(ServerPlayer p) {
        JsonObject d = BANQUE.get(Telephone.cle(p));
        Ecran e = Ecran.nouveau().titre(p, fondListe(p), "  ☰ Relevé de compte").bandeau("banque");
        e.poser(0, Ecran.icone(p, "banque", "Relevé", Menus.OR, "Derniers mouvements"), null);
        int k = 0;
        if (d != null && d.has("mouvements")) for (JsonElement el : d.getAsJsonArray("mouvements")) {
            if (k >= 8) break;
            JsonObject m = el.getAsJsonObject();
            String t = Menus.s(m, "texte", "");
            boolean plus = t.startsWith("+");
            int rang = 1 + k / 2;
            e.texte(2, rang, k % 2, t, plus ? "#7BD88F" : "#E07A7A", 19);
            e.texte(122, rang, k % 2, Menus.s(m, "quand", ""), "#A39BAE", 7);
            k++;
        }
        if (k == 0) e.texte(2, 2, 0, "Aucun mouvement pour l'instant.", "#A39BAE", 26);
        e.poser(45, Ecran.controle(p, "retour", Items.ARROW, "◁ Banque", Menus.IVOIRE), c -> banqueEcran(c.joueur()));
        e.ouvrir(p);
    }

    /** Depot ou retrait direct, sans formulaire. */
    static void operation(ServerPlayer p, String type, int n) {
        if (!LeFaconneur.relie()) {
            p.sendSystemMessage(Charte.alerte("La Banque est fermée (bot hors ligne) : réessaie plus tard."));
            return;
        }
        if (type.equals("banque_depot")) {
            int pris = prendre(p, Math.min(n, compter(p)));
            if (pris <= 0) {
                Telephone.bip(p, "minecraft:block.note_block.bass", 0.6);
                p.sendSystemMessage(Charte.alerte("Pas d'émeraudes à déposer."));
                return;
            }
            LeFaconneur.envoyer("banque_depot", p, j -> j.addProperty("montant", pris));
            LeFaconneur.executer("execute at " + Telephone.nom(p) + " run particle minecraft:happy_villager ~ ~1.2 ~ 0.4 0.4 0.4 0 10");
            Telephone.bip(p, "minecraft:block.amethyst_block.resonate", 1.4);
        } else {
            if (n <= 0 || n > 2304) return;
            LeFaconneur.envoyer("banque_retrait", p, j -> j.addProperty("montant", n));
        }
        Telephone.attendre(p, "banque");
    }

    static int compter(ServerPlayer p) {
        int n = 0;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.EMERALD) && !st.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)) n += st.getCount();
        }
        return n;
    }

    /** Retire n emeraudes de l'inventaire et renvoie combien ont vraiment ete retirees. */
    static int prendre(ServerPlayer p, int n) {
        int reste = n;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize() && reste > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (st.is(Items.EMERALD) && !st.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)) {
                int k = Math.min(reste, st.getCount());
                st.shrink(k);
                reste -= k;
            }
        }
        p.inventoryMenu.sendAllDataToRemote();
        return n - reste;
    }

    private static int montant(Tag payload) {
        try {
            return Math.max(0, Integer.parseInt(Telephone.champ(payload, "montant").trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // --- Aiguillage ----------------------------------------------------------------------------
    static final java.util.Set<String> ACTIONS = java.util.Set.of("app_photo", "app_agenda", "app_banque", "banque_depot",
            "banque_retrait", "banque_virement", "groupe_form", "groupe_creer", "ligne_discord", "pack_installer");

    static void action(ServerPlayer p, String action, Tag payload) {
        switch (action) {
            case "app_photo" -> photoEcran(p);
            case "app_agenda" -> {
                LeFaconneur.envoyer("agenda_request", p, null);
                Telephone.attendre(p, "agenda");
            }
            case "app_banque" -> {
                LeFaconneur.envoyer("banque_request", p, null);
                Telephone.attendre(p, "banque");
            }
            case "banque_depot" -> {
                int n = Math.min(montant(payload), compter(p));
                if (n <= 0) {
                    p.sendSystemMessage(Charte.alerte("Aucune émeraude à déposer (ou montant vide)."));
                    return;
                }
                int pris = prendre(p, n);
                LeFaconneur.envoyer("banque_depot", p, j -> j.addProperty("montant", pris));
            LeFaconneur.executer("execute at " + Telephone.nom(p) + " run particle minecraft:happy_villager ~ ~1.2 ~ 0.4 0.4 0.4 0 10");
                p.sendSystemMessage(Charte.murmure("◈ " + pris + " émeraude(s) déposée(s) à la Banque de la Loge."));
                Telephone.bip(p, "minecraft:block.amethyst_block.resonate", 1.4);
                Telephone.attendre(p, "banque");
            }
            case "banque_retrait" -> {
                int n = montant(payload);
                if (n <= 0 || n > 2304) {
                    p.sendSystemMessage(Charte.alerte("Montant entre 1 et 2304."));
                    return;
                }
                LeFaconneur.envoyer("banque_retrait", p, j -> j.addProperty("montant", n));
                Telephone.attendre(p, "banque");
            }
            case "banque_virement" -> {
                int n = montant(payload);
                String vers = Telephone.champ(payload, "vers");
                if (n <= 0 || vers.isBlank()) {
                    p.sendSystemMessage(Charte.alerte("Indique un montant et un destinataire."));
                    return;
                }
                LeFaconneur.envoyer("banque_virement", p, j -> {
                    j.addProperty("montant", n);
                    j.addProperty("vers", vers);
                    j.addProperty("motif", Telephone.champ(payload, "motif"));
                });
                Telephone.attendre(p, "banque");
            }
            case "groupe_form" -> Menus.ouvrir(LeFaconneur.serveur, p, formulaireGroupe());
            case "groupe_creer" -> {
                LeFaconneur.envoyer("groupe_creer", p, j -> {
                    j.addProperty("nom", Telephone.champ(payload, "nom"));
                    j.addProperty("membres", Telephone.champ(payload, "membres"));
                });
                Telephone.attendre(p, "sms");
            }
            case "ligne_discord" -> Appels.ligneDiscord(p);
            case "pack_installer" -> Telephone.proposerPack(p, true);
            default -> { }
        }
    }

    /** Messages du bot propres a la v3.5. */
    static boolean messageDuBot(String type, JsonObject json) {
        String pseudo = Menus.s(json, "player", "");
        String k = pseudo.toLowerCase(Locale.ROOT);
        ServerPlayer p = Telephone.joueur(pseudo);
        switch (type) {
            case "agenda_data" -> {
                AGENDA.put(k, json);
                Telephone.donneesRecues(pseudo, "agenda");
            }
            case "banque_data" -> {
                BANQUE.put(k, json);
                Telephone.donneesRecues(pseudo, "banque");
            }
            case "banque_donner" -> {
                int n = json.has("montant") ? json.get("montant").getAsInt() : 0;
                if (p != null && n > 0) {
                    LeFaconneur.executer("give " + pseudo + " minecraft:emerald " + n);
                    p.sendSystemMessage(Charte.murmure("◈ " + n + " émeraude(s) retirée(s) de la Banque de la Loge."));
                    Telephone.bip(p, "minecraft:entity.experience_orb.pickup", 1.2);
                }
            }
            case "photo_lien" -> {
                if (p == null) return true;
                String url = Menus.s(json, "url", "");
                if (json.has("pret") && !json.get("pret").getAsBoolean() || !url.startsWith("http")) {
                    p.sendSystemMessage(Charte.alerte("Le bot n'a pas d'adresse publique (adresse_publique dans config.json) : "
                            + "la page d'envoi n'est pas joignable."));
                    return true;
                }
                photo(p, url, Menus.s(json, "dest", "fil"));
            }
            case "rappel" -> {
                for (ServerPlayer x : Telephone.enLigne()) {
                    Hud.toast(x, "agenda", "⏰ " + Menus.s(json, "titre", "Tenue"), Menus.s(json, "text", ""));
                    x.sendSystemMessage(Charte.annonce("⏰ " + Menus.s(json, "titre", "Tenue"), Menus.s(json, "text", "")));
                    Telephone.bip(x, "minecraft:block.bell.use", 1.0);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }
}
