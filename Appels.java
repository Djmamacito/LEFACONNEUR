package fr.drogiland.lefaconneur;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Appels (a deux ou en groupe), appels Discord, contacts, messages prives et boussole. */
final class Appels {
    private Appels() {}

    /** Appel qui sonne : appele -> appelant. */
    static final Map<String, String> SONNE = new ConcurrentHashMap<>();
    /** Ligne ouverte : chaque membre pointe vers le meme ensemble partage. */
    static final Map<String, Set<String>> LIGNES = new ConcurrentHashMap<>();
    /** Dernier appel Discord recu : joueur -> {appel_id, nom}. */
    static final Map<String, String[]> DERNIER_DISCORD = new ConcurrentHashMap<>();

    private static final Path CONTACTS_FICHIER = Path.of("config", "lefaconneur-contacts.json");
    private static Map<String, List<String>> contacts = new HashMap<>();
    private static final Map<String, Integer> BOUSSOLE = new ConcurrentHashMap<>();

    static void charger() {
        contacts = Telephone.lireJson(CONTACTS_FICHIER, new TypeToken<Map<String, List<String>>>() {}.getType(), new HashMap<>());
    }

    static Set<String> groupe(ServerPlayer p) {
        return LIGNES.get(Telephone.cle(p));
    }

    static String nomDe(String cle) {
        ServerPlayer p = Telephone.joueur(cle);
        return p != null ? Telephone.nom(p) : cle;
    }

    // --- Aiguillage ---------------------------------------------------------------------------
    static void action(ServerPlayer p, String action, Tag payload) {
        switch (action) {
            case "app_appels" -> {
                try {
                    Apps.appels(p);
                } catch (Exception e) {
                    Telephone.erreur("appels", e);
                    Menus.ouvrir(LeFaconneur.serveur, p, appels(p));
                }
            }
            case "appeler" -> appeler(p, Telephone.texte(payload));
            case "appel_discord_form" -> Menus.ouvrir(LeFaconneur.serveur, p, formulaireDiscord(Telephone.texte(payload)));
            case "appel_discord" -> {
                String cible = Telephone.champ(payload, "cible");
                if (!cible.isBlank()) LeFaconneur.envoyer("appel_discord", p, j -> {
                    j.addProperty("cible", cible);
                    j.addProperty("texte", Telephone.champ(payload, "texte"));
                });
            }
            case "appel_discord_id" -> {
                String id = Telephone.texte(payload);
                LeFaconneur.envoyer("appel_discord", p, j -> {
                    j.addProperty("cible", "id:" + id);
                    j.addProperty("texte", "");
                });
            }
            case "reponse_discord_form" -> Menus.ouvrir(LeFaconneur.serveur, p, formulaireReponse(p));
            case "appel_reponse" -> {
                String[] d = DERNIER_DISCORD.get(Telephone.cle(p));
                String t = Telephone.champ(payload, "texte");
                if (d != null && !t.isBlank()) {
                    LeFaconneur.envoyer("appel_reponse", p, j -> {
                        j.addProperty("appel_id", d[0]);
                        j.addProperty("texte", t);
                    });
                    p.sendSystemMessage(Charte.murmure("Réponse envoyée à " + d[1] + " sur Discord."));
                }
            }
            case "decrocher" -> decrocher(p);
            case "refuser" -> refuser(p);
            case "raccrocher" -> raccrocher(p);
            case "repondeur_form" -> Menus.ouvrir(LeFaconneur.serveur, p, formulaireRepondeur(Telephone.texte(payload)));
            case "repondeur" -> {
                String vers = Telephone.champ(payload, "vers");
                String t = Telephone.champ(payload, "texte");
                if (!t.isBlank()) {
                    LeFaconneur.envoyer("repondeur", p, j -> {
                        j.addProperty("vers", vers);
                        j.addProperty("texte", t);
                    });
                    p.sendSystemMessage(Charte.murmure("Message laissé sur le répondeur de " + vers + "."));
                }
            }
            case "app_contacts" -> {
                try {
                    Apps.contacts(p);
                } catch (Exception e) {
                    Telephone.erreur("contacts", e);
                    Menus.ouvrir(LeFaconneur.serveur, p, contacts(p));
                }
            }
            case "contact_form" -> Menus.ouvrir(LeFaconneur.serveur, p, formulaireContact(p));
            case "contact_ajouter" -> {
                String n = Telephone.texte(payload);
                if (n.isEmpty()) n = Telephone.champ(payload, "nom");
                ajouterContact(p, n.trim());
                Menus.ouvrir(LeFaconneur.serveur, p, contacts(p));
            }
            case "contact_gerer" -> Menus.ouvrir(LeFaconneur.serveur, p, gererContacts(p));
            case "contact_retirer" -> {
                List<String> l = contacts.get(Telephone.cle(p));
                if (l != null) {
                    l.removeIf(c -> c.equalsIgnoreCase(Telephone.texte(payload)));
                    Telephone.ecrireJson(CONTACTS_FICHIER, contacts);
                }
                Menus.ouvrir(LeFaconneur.serveur, p, gererContacts(p));
            }
            case "app_sms" -> {
                LeFaconneur.envoyer("sms_request", p, null);
                Telephone.attendre(p, "sms");
            }
            case "sms_ouvrir" -> {
                String avec = Telephone.texte(payload);
                LeFaconneur.envoyer("sms_request", p, j -> j.addProperty("avec", avec));
                Telephone.attendre(p, "sms");
            }
            case "sms_form" -> Menus.ouvrir(LeFaconneur.serveur, p, formulaireSms(Telephone.texte(payload)));
            case "sms_envoyer" -> {
                String t = Telephone.champ(payload, "texte");
                if (t.isBlank()) return;
                LeFaconneur.envoyer("sms_envoyer", p, j -> {
                    j.addProperty("texte", t);
                    j.addProperty("vers", Telephone.champ(payload, "vers"));
                    j.addProperty("vers_cle", Telephone.champ(payload, "vers_cle"));
                });
                Telephone.attendre(p, "sms");
            }
            case "sms_effacer" -> {
                LeFaconneur.envoyer("sms_effacer", p, j -> j.addProperty("avec", Telephone.texte(payload)));
                Telephone.attendre(p, "sms");
            }
            case "app_boussole" -> Menus.ouvrir(LeFaconneur.serveur, p, boussole(p));
            case "boussole" -> suivre(p, Telephone.texte(payload));
            default -> { }
        }
    }

    // --- Appels entre joueurs (a deux ou en groupe) ------------------------------------------------
    static void appeler(ServerPlayer appelant, String nomAppele) {
        ServerPlayer appele = Telephone.joueur(nomAppele);
        if (appele == appelant || nomAppele.equalsIgnoreCase(Telephone.nom(appelant))) {
            appelant.sendSystemMessage(Charte.murmure("Ça sonne occupé : c'est ton propre numéro."));
            return;
        }
        if (appele == null) {
            Menus.ouvrir(LeFaconneur.serveur, appelant, formulaireRepondeur(nomAppele));
            return;
        }
        String a = Telephone.cle(appelant), b = Telephone.cle(appele);
        Set<String> sa = LIGNES.get(a);
        if (sa != null && sa.contains(b)) return;
        if (LIGNES.containsKey(b) || SONNE.containsKey(b) || Telephone.ndp(appele)) {
            appelant.sendSystemMessage(Charte.murmure(Telephone.nom(appele) + " est occupé. Laisse un message."));
            journal(appelant, appele, "manque");
            Menus.ouvrir(LeFaconneur.serveur, appelant, formulaireRepondeur(Telephone.nom(appele)));
            return;
        }
        SONNE.put(b, a);
        appelant.sendSystemMessage(Charte.murmure("✆ Ça sonne chez " + Telephone.nom(appele) + "…"));
        String detail = sa != null ? "t'invite sur une ligne à " + sa.size() : "Appel depuis le Temple";
        Hud.appelEntrant(appele, Telephone.nom(appelant), detail);
        presenterAppel(appele, appelEntrant(Telephone.nom(appelant), detail, false, Telephone.nom(appelant)),
                "✆ " + Telephone.nom(appelant) + " t'appelle", false);
        String son = Telephone.sonnerie(appele);
        for (int i = 0; i < 5; i++) {
            Telephone.plus_tard(i * 3000L, () -> {
                if (a.equals(SONNE.get(b))) Telephone.sonner(appele, son, Telephone.volume(appele));
            });
        }
        Telephone.plus_tard(16000, () -> {
            if (SONNE.remove(b, a)) {
                journal(appelant, appele, "manque");
                appelant.sendSystemMessage(Charte.murmure(Telephone.nom(appele) + " ne répond pas."));
                Menus.ouvrir(LeFaconneur.serveur, appelant, formulaireRepondeur(Telephone.nom(appele)));
            }
        });
    }

    private static void journal(ServerPlayer de, ServerPlayer vers, String etat) {
        LeFaconneur.envoyer("journal_appel", null, j -> {
            j.addProperty("de", Telephone.nom(de));
            j.addProperty("vers", Telephone.nom(vers));
            j.addProperty("etat", etat);
        });
    }

    /** Fenetre d'appel, sauf en mode discret ou en plein danger : alors une ligne cliquable dans le chat. */
    static void presenterAppel(ServerPlayer p, JsonObject fenetre, String resume, boolean discord) {
        if (!Telephone.prefs(p).discret && !Telephone.enDanger(p)) {
            Menus.ouvrir(LeFaconneur.serveur, p, fenetre);
            return;
        }
        p.sendSystemMessage(Charte.t(resume, Charte.OR).append(discord
                ? Telephone.boutons("✆ Répondre", "/atelier repondre", "#7BD88F")
                : Telephone.boutons("✆ Décrocher", "/atelier decrocher", "#7BD88F", "✕ Refuser", "/atelier refuser", "#E07A7A")));
    }

    static JsonObject appelEntrant(String de, String detail, boolean discord) {
        return appelEntrant(de, detail, discord, null);
    }

    static JsonObject appelEntrant(String de, String detail, boolean discord, String pseudo) {
        JsonArray corps = new JsonArray();
        JsonArray t = Menus.assembler(Menus.texteGras(de, Menus.OR), Menus.texte("\n" + detail, Menus.IVOIRE));
        corps.add(pseudo != null ? Menus.tete(pseudo, t) : Menus.objetPack("app_appels", t, 16, 16));
        JsonArray b = new JsonArray();
        if (discord) {
            b.add(Menus.bouton("✆ Décrocher", "#7BD88F", "ligne_discord", null, 150, "Ton chat part en MP Discord jusqu'à ce que tu raccroches"));
            b.add(Menus.bouton("✕ Ignorer", "#E07A7A", "fermer", null, 150));
        } else {
            b.add(Menus.bouton("✆ Décrocher", "#7BD88F", "decrocher", null, 150));
            b.add(Menus.bouton("✕ Refuser", "#E07A7A", "refuser", null, 150));
        }
        return Menus.fenetre("✆ Appel entrant", corps, null, b, 2, false);
    }

    private static void dire(Set<String> groupe, Component c) {
        for (String m : groupe) {
            ServerPlayer x = Telephone.joueur(m);
            if (x != null) x.sendSystemMessage(c);
        }
    }

    static void decrocher(ServerPlayer p) {
        String b = Telephone.cle(p);
        String a = SONNE.remove(b);
        ServerPlayer appelant = a == null ? null : Telephone.joueur(a);
        Telephone.couperSonnerie(p);
        if (appelant == null) {
            p.sendSystemMessage(Charte.murmure("Plus personne au bout du fil."));
            return;
        }
        Set<String> g = LIGNES.computeIfAbsent(a, k -> ConcurrentHashMap.newKeySet());
        g.add(a);
        g.add(b);
        LIGNES.put(b, g);
        List<String> noms = g.stream().map(Appels::nomDe).toList();
        dire(g, Charte.annonce("✆ En ligne", String.join(", ", noms)
                + " · écrivez simplement dans le chat : seule la ligne vous lit. /atelier raccrocher pour finir.")
                .append(Telephone.boutons("☎ Raccrocher", "/atelier raccrocher", "#E07A7A")));
        for (String m : g) {
            ServerPlayer x = Telephone.joueur(m);
            if (x != null) Hud.appelDebut(x, String.join(", ", g.stream().filter(o -> !o.equals(m)).map(Appels::nomDe).toList()), false);
        }
        journal(appelant, p, "decroche");
        if (g.size() >= 3) for (String m : g) Telephone.succes(nomDe(m), "conference");
    }

    static void refuser(ServerPlayer p) {
        Telephone.couperSonnerie(p);
        String a = SONNE.remove(Telephone.cle(p));
        ServerPlayer appelant = a == null ? null : Telephone.joueur(a);
        if (appelant != null) {
            appelant.sendSystemMessage(Charte.murmure(Telephone.nom(p) + " ne peut pas répondre."));
            journal(appelant, p, "refuse");
            if (!LIGNES.containsKey(a)) Menus.ouvrir(LeFaconneur.serveur, appelant, formulaireRepondeur(Telephone.nom(p)));
        }
    }

    static void raccrocher(ServerPlayer p) {
        String k = Telephone.cle(p);
        Hud.appelFin(p);
        if (LIGNE_DISCORD.remove(k) != null) {
            p.sendSystemMessage(Charte.murmure("☎ Ligne Discord fermée : ton chat redevient public."));
            if (!LIGNES.containsKey(k)) return;
        }
        Set<String> g = LIGNES.remove(k);
        if (g == null) {
            p.sendSystemMessage(Charte.murmure("Aucune ligne ouverte."));
            return;
        }
        g.remove(k);
        p.sendSystemMessage(Charte.murmure("☎ Tu as raccroché."));
        if (g.size() <= 1) {
            for (String m : g) {
                LIGNES.remove(m);
                ServerPlayer x = Telephone.joueur(m);
                if (x != null) Hud.appelFin(x);
                if (x != null) x.sendSystemMessage(Charte.murmure("☎ " + Telephone.nom(p) + " a raccroché : la ligne est coupée."));
            }
            g.clear();
        } else {
            dire(g, Charte.murmure("☎ " + Telephone.nom(p) + " a quitté la ligne (" + g.size() + " restants)."));
        }
    }

    static void deconnexion(ServerPlayer p) {
        if (LIGNES.containsKey(Telephone.cle(p)) || LIGNE_DISCORD.containsKey(Telephone.cle(p))) raccrocher(p);
        String k = Telephone.cle(p);
        SONNE.remove(k);
        SONNE.entrySet().removeIf(e -> e.getValue().equals(k)); // ses appels en cours cessent de sonner
        BOUSSOLE.remove(k);
    }

    /** @return true si le message part dans la ligne privee (et ne doit pas aller dans le chat public). */
    /** Ligne Discord : apres avoir decroche un appel Discord, le chat du joueur part en MP au membre. */
    static final Map<String, String[]> LIGNE_DISCORD = new ConcurrentHashMap<>();

    static void ligneDiscord(ServerPlayer p) {
        String[] d = DERNIER_DISCORD.get(Telephone.cle(p));
        if (d == null) {
            p.sendSystemMessage(Charte.murmure("Aucun appel Discord en attente."));
            return;
        }
        Telephone.couperSonnerie(p);
        LIGNE_DISCORD.put(Telephone.cle(p), d);
        p.sendSystemMessage(Charte.annonce("✆ En ligne avec " + d[1] + " (Discord)",
                "écris simplement dans le chat : tes messages lui arrivent en MP, ses réponses s'affichent ici.")
                .append(Telephone.boutons("☎ Raccrocher", "/atelier raccrocher", "#E07A7A")));
        Hud.appelDebut(p, d[1], true);
    }

    static boolean chatEnLigne(ServerPlayer p, String message) {
        String[] dd = LIGNE_DISCORD.get(Telephone.cle(p));
        if (dd != null && !LIGNES.containsKey(Telephone.cle(p))) {
            LeFaconneur.envoyer("appel_reponse", p, j -> {
                j.addProperty("appel_id", dd[0]);
                j.addProperty("texte", message);
            });
            p.sendSystemMessage(Charte.t("✆ Toi → " + dd[1] + " · ", Charte.BRONZE).append(Charte.t(message, Charte.IVOIRE)));
            return true;
        }
        Set<String> g = LIGNES.get(Telephone.cle(p));
        if (g == null) return false;
        dire(g, Charte.t("✆ ", Charte.BRONZE).append(Charte.t(Telephone.nom(p), Charte.ARCANE))
                .append(Charte.t(" · ", Charte.BRONZE)).append(Charte.t(message, Charte.IVOIRE)));
        return true;
    }

    static JsonObject appels(ServerPlayer p) {
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        Set<String> g = groupe(p);
        if (g != null) {
            corps.add(Menus.objetPack("app_appels", Menus.assembler(Menus.texteGras("En ligne · " + g.size() + "\n", Menus.ARCANE),
                    Menus.texte(String.join(", ", g.stream().map(Appels::nomDe).toList()), Menus.IVOIRE)), 16, 16));
            b.add(Menus.bouton("☎ Raccrocher", "#E07A7A", "raccrocher", null, 150));
        }
        int n = 0;
        for (ServerPlayer autre : Telephone.enLigne()) {
            if (autre == p || (g != null && g.contains(Telephone.cle(autre)))) continue;
            b.add(Menus.bouton((g != null ? "➕ " : "✆ ") + Telephone.nom(autre), Menus.IVOIRE, "appeler", Telephone.nom(autre), 150,
                    g != null ? "L'inviter sur la ligne" : "Appeler dans le Temple"));
            n++;
        }
        if (n == 0 && g == null) corps.add(Menus.ligne(Menus.texte("Personne d'autre dans le Temple. Appelle un membre Discord, "
                + "ou laisse un message à un contact.", Menus.PIERRE)));
        if (g != null) corps.add(Menus.ligne(Menus.texte("➕ : ajoute un joueur à la ligne. À 3, c'est une tenue collective !", Menus.PIERRE)));
        b.add(Menus.bouton("◈ Membre Discord…", Menus.ARCANE, "appel_discord_form", "", 150, "Il reçoit un MP avec Répondre"));
        b.add(Menus.bouton("♥ Contacts", Menus.IVOIRE, "app_contacts", null, 150));
        return Telephone.appFenetre("✆ Appels", "app_appels", Telephone.entete("Appels",
                g != null ? "Ligne ouverte" : "Joueurs du Temple ou membres du Discord"), corps, b, 2);
    }

    // --- Appels Discord -----------------------------------------------------------------------
    static void messageDuBot(String type, JsonObject json) {
        String pseudo = Menus.s(json, "player", "");
        ServerPlayer p = Telephone.joueur(pseudo);
        if (p == null) return;
        String k = Telephone.cle(p);
        switch (type) {
            case "sms_recu" -> {
                p.sendSystemMessage(Charte.t("✉ ", Charte.BRONZE).append(Charte.t(Menus.s(json, "de", "?"), Charte.ARCANE))
                        .append(Charte.t(" · ", Charte.BRONZE)).append(Charte.t(Menus.s(json, "texte", ""), Charte.IVOIRE))
                        .append(Telephone.boutons("✉ Lire", "/atelier messages", "#A78BFA")));
                if (!Telephone.ndp(p)) {
                    Telephone.bip(p, Telephone.images(p) ? "lefaconneur:ui.sms" : "minecraft:block.note_block.bell", Telephone.images(p) ? 1.0 : 1.8);
                    Hud.toast(p, "messages", "✉ " + Menus.s(json, "de", "?"), Menus.s(json, "texte", ""));
                }
            }
            case "appel_entrant" -> {
                String de = Menus.s(json, "de", "?");
                DERNIER_DISCORD.put(k, new String[] {Menus.s(json, "appel_id", "0"), de});
                int vol = json.has("volume") ? json.get("volume").getAsInt() : Telephone.volume(p);
                String son = Menus.s(json, "sonnerie", "carillon");
                for (int i = 0; i < 3; i++) Telephone.plus_tard(i * 3000L, () -> Telephone.sonner(p, son, vol));
                Hud.appelEntrant(p, de, "depuis Discord");
                p.sendSystemMessage(Charte.t("✆ ", Charte.BRONZE).append(Charte.t(de, Charte.ARCANE))
                        .append(Charte.t(" (Discord) · ", Charte.BRONZE)).append(Charte.t(Menus.s(json, "texte", ""), Charte.IVOIRE)));
                presenterAppel(p, appelEntrant(de, "Depuis Discord : " + Menus.s(json, "texte", ""), true), "✆ " + de + " (Discord)", true);
            }
            case "appel_message" -> {
                DERNIER_DISCORD.put(k, new String[] {Menus.s(json, "appel_id", "0"), Menus.s(json, "de", "?")});
                p.sendSystemMessage(Charte.t("✆ ", Charte.BRONZE).append(Charte.t(Menus.s(json, "de", "?"), Charte.ARCANE))
                        .append(Charte.t(" (Discord) · ", Charte.BRONZE)).append(Charte.t(Menus.s(json, "texte", ""), Charte.IVOIRE)));
                Telephone.bip(p, "minecraft:block.note_block.chime", 1.4);
                if (!Telephone.prefs(p).discret && !Telephone.enDanger(p)) {
                    Menus.ouvrir(LeFaconneur.serveur, p, appelEntrant(Menus.s(json, "de", "?"), Menus.s(json, "texte", ""), true));
                } else {
                    p.sendSystemMessage(Telephone.boutons("↳ Répondre", "/atelier repondre", "#7BD88F"));
                }
            }
            default -> { }
        }
    }

    static JsonObject formulaireDiscord(String cible) {
        JsonArray champs = new JsonArray();
        JsonObject c = Menus.champ("cible", "Nom Discord, nom de personnage ou pseudo", 40, false);
        if (cible != null && !cible.isEmpty()) c.addProperty("initial", cible);
        champs.add(c);
        champs.add(Menus.champ("texte", "Message (facultatif)", 200, true));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Le membre reçoit un message privé de LeFaçonneur avec un bouton Répondre.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("✆ Appeler", Menus.ARCANE, "appel_discord"));
        JsonObject fen = Menus.fenetre("✆ Appeler sur Discord", corps, champs, b, 1, false);
        fen.add("exit_action", Menus.bouton("◁ Appels", Menus.PIERRE, "app_appels", null, 120));
        return fen;
    }

    static JsonObject formulaireReponse(ServerPlayer p) {
        String[] d = DERNIER_DISCORD.get(Telephone.cle(p));
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("texte", "Ta réponse", 500, true));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte(d == null ? "Aucun appel Discord à qui répondre." : "Réponse à " + d[1]
                + " : il la reçoit en MP et peut te répondre encore.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("✆ Envoyer", "#7BD88F", "appel_reponse"));
        return Menus.fenetre("✆ Répondre sur Discord", corps, champs, b, 1, false);
    }

    static JsonObject formulaireRepondeur(String vers) {
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("texte", "Ton message", 300, true));
        JsonArray corps = new JsonArray();
        corps.add(Menus.objetPack("app_repondeur", Menus.texte(vers + " ne répond pas. Laisse un message après le bip…", Menus.IVOIRE), 16, 16));
        JsonArray b = new JsonArray();
        JsonObject bouton = Menus.boutonFormulaire("☎ Laisser le message", Menus.OR, "repondeur");
        JsonObject add = new JsonObject();
        add.addProperty("vers", vers);
        bouton.getAsJsonObject("action").add("additions", add);
        b.add(bouton);
        return Menus.fenetre("☎ Répondeur", corps, champs, b, 1, false);
    }

    // --- Contacts -------------------------------------------------------------------------------
    static List<String> mesContacts(ServerPlayer p) {
        return contacts.getOrDefault(Telephone.cle(p), List.of());
    }

    static boolean seSuivent(ServerPlayer a, ServerPlayer b) {
        return mesContacts(a).stream().anyMatch(c -> c.equalsIgnoreCase(Telephone.nom(b)))
                && mesContacts(b).stream().anyMatch(c -> c.equalsIgnoreCase(Telephone.nom(a)));
    }

    static void ajouterContact(ServerPlayer p, String nom) {
        if (!nom.matches("[A-Za-z0-9_]{2,16}") || nom.equalsIgnoreCase(Telephone.nom(p))) {
            p.sendSystemMessage(Charte.alerte("Pseudo Minecraft invalide."));
            return;
        }
        List<String> l = contacts.computeIfAbsent(Telephone.cle(p), k -> new ArrayList<>());
        if (l.stream().anyMatch(c -> c.equalsIgnoreCase(nom))) return;
        if (l.size() >= 24) {
            p.sendSystemMessage(Charte.alerte("24 contacts maximum."));
            return;
        }
        ServerPlayer x = Telephone.joueur(nom);
        l.add(x != null ? Telephone.nom(x) : nom);
        Telephone.ecrireJson(CONTACTS_FICHIER, contacts);
        p.sendSystemMessage(Charte.murmure(nom + " rejoint tes contacts."));
    }

    static JsonObject contacts(ServerPlayer p) {
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        List<String> l = mesContacts(p);
        if (l.isEmpty()) corps.add(Menus.ligne(Menus.texte("Aucun contact. Ajoute tes Frères et Sœurs pour les joindre en un clic.", Menus.PIERRE)));
        for (String c : l) {
            ServerPlayer x = Telephone.joueur(c);
            Telephone.Prefs pr = Telephone.prefs(c);
            corps.add(Menus.tete(c, Menus.assembler(Menus.texteGras(c, x != null ? "#7BD88F" : Menus.IVOIRE),
                    Menus.texte(x != null ? "  ● en ligne" : "  ○ absent", x != null ? "#7BD88F" : Menus.PIERRE),
                    Menus.texte(pr != null && !pr.statut.isEmpty() ? "\n« " + pr.statut + " »" : "", Menus.PIERRE))));
            b.add(Menus.bouton((x != null ? "✆ " : "☎ ") + Menus.raccourcir(c, 12), x != null ? "#7BD88F" : Menus.IVOIRE,
                    "appeler", c, 98, x != null ? "Appeler" : "Absent : laisser un message"));
            b.add(Menus.bouton("✉ Écrire", Menus.ARCANE, "sms_form", c, 98, "Message privé"));
            b.add(x != null && seSuivent(p, x)
                    ? Menus.bouton("◎ Trouver", Menus.OR, "boussole", c, 98, "Boussole vers ce contact")
                    : Menus.bouton("◎ —", Menus.PIERRE, "app_boussole", null, 98, "Boussole : en ligne et contacts mutuels"));
        }

        b.add(Menus.bouton("➕ Ajouter", Menus.OR, "contact_form", null, 98));
        b.add(Menus.bouton("✕ Retirer…", Menus.PIERRE, "contact_gerer", null, 98));
        b.add(Menus.bouton("✉ Messages", Menus.IVOIRE, "app_sms", null, 98));
        return Telephone.appFenetre("♥ Contacts", "app_contacts", Telephone.entete("Contacts",
                "● en ligne · ○ absent (répondeur et messages)"), corps, b, 3);
    }

    static JsonObject formulaireContact(ServerPlayer p) {
        JsonArray b = new JsonArray();
        for (ServerPlayer x : Telephone.enLigne()) {
            if (x != p && mesContacts(p).stream().noneMatch(c -> c.equalsIgnoreCase(Telephone.nom(x)))) {
                b.add(Menus.bouton("➕ " + Telephone.nom(x), Menus.IVOIRE, "contact_ajouter", Telephone.nom(x), 150));
            }
        }
        b.add(Menus.boutonFormulaire("✔ Ajouter ce pseudo", Menus.OR, "contact_ajouter"));
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("nom", "Pseudo Minecraft (même hors ligne)", 16, false));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Clique un joueur en ligne, ou tape un pseudo.", Menus.PIERRE)));
        JsonObject fen = Menus.fenetre("➕ Nouveau contact", corps, champs, b, 2, false);
        fen.add("exit_action", Menus.bouton("◁ Contacts", Menus.PIERRE, "app_contacts", null, 120));
        return fen;
    }

    static JsonObject gererContacts(ServerPlayer p) {
        JsonArray b = new JsonArray();
        for (String c : mesContacts(p)) b.add(Menus.bouton("✕ " + c, "#E07A7A", "contact_retirer", c, 150));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte(b.isEmpty() ? "Aucun contact." : "Clique un contact pour le retirer.", Menus.PIERRE)));
        if (b.isEmpty()) b.add(Menus.bouton("◁ Contacts", Menus.IVOIRE, "app_contacts", null, 150));
        JsonObject fen = Menus.fenetre("✕ Retirer un contact", corps, null, b, 2, false);
        fen.add("exit_action", Menus.bouton("◁ Contacts", Menus.PIERRE, "app_contacts", null, 120));
        return fen;
    }

    // --- Messages prives ---------------------------------------------------------------------------
    static JsonObject sms(ServerPlayer p) {
        JsonObject d = Telephone.SMS.get(Telephone.cle(p));
        String avec = d != null ? Menus.s(d, "avec", "") : "";
        return avec.isEmpty() ? smsListe(p, d) : smsConversation(d, avec);
    }

    private static JsonObject smsListe(ServerPlayer p, JsonObject d) {
        JsonArray fils = d != null && d.has("fils") ? d.getAsJsonArray("fils") : new JsonArray();
        JsonArray corps = new JsonArray();
        JsonArray b = new JsonArray();
        b.add(Menus.bouton("✎ Nouveau message", Menus.OR, "sms_form", "", 150));
        b.add(Menus.bouton("♥ Contacts", Menus.IVOIRE, "app_contacts", null, 150));
        if (fils.isEmpty()) corps.add(Menus.ligne(Menus.texte("Aucune conversation. Écris à un joueur (même hors ligne) "
                + "ou à un membre Discord.", Menus.PIERRE)));
        for (JsonElement e : fils) {
            JsonObject f = e.getAsJsonObject();
            String nonLus = Menus.s(f, "non_lus", "0");
            boolean nouveau = !nonLus.equals("0");
            corps.add(Menus.objetPack("app_messages", Menus.assembler(Menus.texteGras(Menus.s(f, "nom", "?"), Menus.ARCANE),
                    Menus.texte("  · " + Menus.s(f, "quand", "") + (nouveau ? "  ● " + nonLus : "") + "\n", nouveau ? Menus.OR : Menus.PIERRE),
                    Menus.texte(Menus.s(f, "dernier", ""), Menus.IVOIRE)), 16, 16));
            b.add(Menus.bouton((nouveau ? "● " : "✉ ") + Menus.raccourcir(Menus.s(f, "nom", "?"), 14), nouveau ? Menus.OR : Menus.IVOIRE,
                    "sms_ouvrir", Menus.s(f, "cle", ""), 150));
        }
        return Telephone.appFenetre("✉ Messages", "app_messages", Telephone.entete("Messages",
                "Privés · joueurs et membres Discord · même hors ligne"), corps, b, 2);
    }

    private static JsonObject smsConversation(JsonObject d, String avec) {
        String nomAvec = Menus.s(d, "avec_nom", "?");
        JsonArray conv = d.has("conv") ? d.getAsJsonArray("conv") : new JsonArray();
        JsonArray corps = new JsonArray();
        JsonArray t = new JsonArray();
        for (JsonElement e : conv) {
            JsonObject m = e.getAsJsonObject();
            boolean moi = m.has("moi") && m.get("moi").getAsBoolean();
            t.add(Menus.texte((t.isEmpty() ? "" : "\n") + (moi ? "Toi › " : nomAvec + " › "), moi ? Menus.CUIVRE : Menus.ARCANE));
            t.add(Menus.texte(Menus.s(m, "texte", ""), Menus.IVOIRE));
            t.add(Menus.texte("  " + Menus.s(m, "quand", ""), Menus.BRONZE_HEX));
        }
        if (t.isEmpty()) t.add(Menus.texte("Aucun message.", Menus.PIERRE));
        corps.add(Menus.ligne(t));
        JsonArray champs = new JsonArray();
        champs.add(Menus.champ("texte", "Ton message", 500, true));
        JsonArray b = new JsonArray();
        JsonObject envoyer = Menus.boutonFormulaire("➤ Envoyer", Menus.OR, "sms_envoyer");
        JsonObject add = new JsonObject();
        add.addProperty("vers_cle", avec);
        envoyer.getAsJsonObject("action").add("additions", add);
        b.add(envoyer);
        b.add(Menus.bouton("🗑 Effacer", "#E07A7A", "sms_effacer", avec, 150, "Effacer cette conversation de ton téléphone"));
        JsonObject fen = Menus.fenetre("✉ " + nomAvec, corps, champs, b, 2, false);
        fen.add("exit_action", Menus.bouton("◁ Messages", Menus.PIERRE, "app_sms", null, 120));
        return fen;
    }

    static JsonObject formulaireSms(String vers) {
        JsonArray champs = new JsonArray();
        JsonObject c = Menus.champ("vers", "À : pseudo, nom de personnage ou nom Discord", 40, false);
        if (vers != null && !vers.isEmpty()) c.addProperty("initial", vers);
        champs.add(c);
        champs.add(Menus.champ("texte", "Message", 500, true));
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("Absent du Temple ? Il le lira à sa connexion, ou en MP Discord s'il est lié.", Menus.PIERRE)));
        JsonArray b = new JsonArray();
        b.add(Menus.boutonFormulaire("➤ Envoyer", Menus.OR, "sms_envoyer"));
        JsonObject fen = Menus.fenetre("✉ Nouveau message", corps, champs, b, 1, false);
        fen.add("exit_action", Menus.bouton("◁ Messages", Menus.PIERRE, "app_sms", null, 120));
        return fen;
    }

    // --- Boussole ---------------------------------------------------------------------------------
    static JsonObject boussole(ServerPlayer p) {
        JsonArray b = new JsonArray();
        for (String c : mesContacts(p)) {
            ServerPlayer x = Telephone.joueur(c);
            if (x != null && seSuivent(p, x)) b.add(Menus.bouton("◎ " + c, Menus.OR, "boussole", c, 150));
        }
        JsonArray corps = new JsonArray();
        corps.add(Menus.ligne(Menus.texte("La boussole pointe vers un contact pendant 60 s, au-dessus de ta barre d'objets. "
                + "Par respect, elle ne marche qu'entre contacts mutuels (chacun a l'autre dans ses contacts) et en ligne.", Menus.PIERRE)));
        if (b.isEmpty()) corps.add(Menus.ligne(Menus.texte("Aucun contact mutuel en ligne pour l'instant.", Menus.CUIVRE)));
        return Telephone.appFenetre("◎ Boussole", "app_boussole", Telephone.entete("Boussole", "Retrouver un Frère ou une Sœur"),
                corps, b, 2);
    }

    private static final String[] FLECHES = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    static void suivre(ServerPlayer p, String nomCible) {
        ServerPlayer cible = Telephone.joueur(nomCible);
        if (cible == null || !seSuivent(p, cible)) {
            p.sendSystemMessage(Charte.alerte("Boussole indisponible : il faut être contacts mutuels et en ligne."));
            return;
        }
        String k = Telephone.cle(p);
        int jeton = BOUSSOLE.merge(k, 1, Integer::sum);
        cible.sendSystemMessage(Charte.murmure(Telephone.nom(p) + " utilise la boussole pour te rejoindre."));
        for (int i = 0; i <= 60; i++) {
            final int seconde = i;
            Telephone.plus_tard(i * 1000L, () -> {
                if (!Integer.valueOf(jeton).equals(BOUSSOLE.get(k)) || p.isRemoved() || cible.isRemoved()) return;
                if (seconde == 60) {
                    Telephone.barre(p, Charte.t("◎ Boussole éteinte", Charte.PIERRE));
                    return;
                }
                if (!p.level().dimension().equals(cible.level().dimension())) {
                    Telephone.barre(p, Charte.t("◎ " + Telephone.nom(cible) + " est dans un autre monde : "
                            + Dimensions.nomLisible(cible.level().dimension().identifier().toString()), Charte.CUIVRE));
                    return;
                }
                double dx = cible.getX() - p.getX(), dz = cible.getZ() - p.getZ();
                int distance = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
                double cap = Math.toDegrees(Math.atan2(-dx, dz));
                double rel = ((cap - p.getYRot()) % 360 + 540) % 360 - 180;
                String fleche = FLECHES[(int) Math.round(rel / 45.0 + 8) % 8];
                int dy = (int) Math.round(cible.getY() - p.getY());
                Telephone.barre(p, Charte.t("◎ ", Charte.BRONZE).append(Charte.t(Telephone.nom(cible) + "  ", Charte.ARCANE))
                        .append(Charte.t(fleche + " " + distance + " blocs", Charte.OR))
                        .append(Charte.t(Math.abs(dy) > 4 ? (dy > 0 ? "  ▲ " : "  ▼ ") + Math.abs(dy) : "", Charte.IVOIRE)));
            });
        }
    }
}
