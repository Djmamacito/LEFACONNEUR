package fr.drogiland.lefaconneur;

import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.CustomClickActionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

/** LeFaconneur : relie le serveur Minecraft de Drogiland au bot Discord. Mod serveur uniquement. */
@Mod(LeFaconneur.MODID)
public final class LeFaconneur {
    public static final String MODID = "lefaconneur";
    public static final Logger LOG = LogUtils.getLogger();
    private static final String CLE_GRIMOIRE = "lefaconneur_grimoire";

    private static MinecraftServer serveur;
    private static Lien lien;
    private static Dimensions dimensions;
    /** Fenetre a ouvrir quand la reponse du bot arrive (cle : pseudo en minuscules). */
    private static final Map<String, String> EN_ATTENTE = new ConcurrentHashMap<>();

    public LeFaconneur() {
        NeoForge.EVENT_BUS.addListener(LeFaconneur::auDemarrage);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLArret);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::auChat);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLaConnexion);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLaDeconnexion);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLaMort);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::auChangementDeDimension);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::commandes);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::clicMenu);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::clicGrimoire);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::clicJoueur);
    }

    // --- Cycle de vie ---------------------------------------------------------------
    private static void auDemarrage(ServerStartedEvent event) {
        serveur = event.getServer();
        Reglages reglages = Reglages.charger();
        dimensions = new Dimensions();
        if (reglages.secret.isBlank()) {
            LOG.warn("[LeFaconneur] Secret de liaison vide : remplis config/lefaconneur.json puis redemarre.");
            return;
        }
        lien = new Lien(reglages.adresse, reglages.secret, LeFaconneur::messageDuBot);
        lien.demarrer();
        envoyer("server_start", null, null);
        lien.repeter(() -> serveur.execute(LeFaconneur::envoyerStatut), 60);
        Quetes.brancher(
                (joueur, infos) -> envoyer("quest", joueur, json -> {
                    json.addProperty("quest", infos[0]);
                    json.addProperty("progress", infos[1]);
                }),
                (joueur, titre) -> envoyer("pack_complete", joueur, json -> json.addProperty("quest", titre)));
    }

    private static void aLArret(ServerStoppingEvent event) {
        if (lien != null) {
            envoyer("server_stop", null, null);
            lien.arreter();
        }
    }

    // --- Evenements relayes vers Discord ---------------------------------------------
    private static void auChat(ServerChatEvent event) {
        envoyer("chat", event.getPlayer(), json -> json.addProperty("message", event.getRawText()));
    }

    private static void aLaConnexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joueur)) return;
        envoyer("join", joueur, null);
        if (dimensions != null && dimensions.premiereVisite(joueur.getStringUUID(), "lefaconneur:grimoire_offert")) {
            joueur.addItem(grimoire());
            joueur.sendSystemMessage(Charte.murmure("Frère, Sœur, reçois le Grimoire de l'Atelier. Clic droit pour l'ouvrir, ou /atelier."));
        }
    }

    private static void aLaDeconnexion(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer joueur) {
            envoyer("leave", joueur, null);
            EN_ATTENTE.remove(cle(joueur));
        }
    }

    private static void aLaMort(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer joueur) {
            String message = joueur.getCombatTracker().getDeathMessage().getString();
            envoyer("death", joueur, json -> json.addProperty("message", message));
        }
    }

    private static void auChangementDeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joueur) || dimensions == null) return;
        String id = event.getTo().identifier().toString();
        if (dimensions.premiereVisite(joueur.getStringUUID(), id)) {
            envoyer("dimension", joueur, json -> json.addProperty("dimension", Dimensions.nomLisible(id)));
        }
    }

    // --- Commande /atelier et Grimoire ------------------------------------------------
    private static void commandes(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("atelier")
                .executes(ctx -> {
                    demander(ctx.getSource().getPlayerOrException(), "menu");
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.literal("lier").executes(ctx -> {
                    ServerPlayer joueur = ctx.getSource().getPlayerOrException();
                    if (lien == null || !lien.estRelie()) {
                        joueur.sendSystemMessage(Charte.alerte("L'Œil est voilé pour l'instant, réessaie plus tard."));
                    } else {
                        envoyer("link_request", joueur, null);
                    }
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("position").executes(ctx -> {
                    ServerPlayer joueur = ctx.getSource().getPlayerOrException();
                    envoyer("position", joueur, json -> {
                        json.addProperty("x", joueur.getBlockX());
                        json.addProperty("y", joueur.getBlockY());
                        json.addProperty("z", joueur.getBlockZ());
                        json.addProperty("dimension", Dimensions.nomLisible(joueur.level().dimension().identifier().toString()));
                    });
                    joueur.sendSystemMessage(Charte.murmure("Ta position est gravée sur Discord."));
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("vote")
                        .then(Commands.literal("jour").executes(ctx -> lancerVote(ctx.getSource().getPlayerOrException(), "jour")))
                        .then(Commands.literal("nuit").executes(ctx -> lancerVote(ctx.getSource().getPlayerOrException(), "nuit")))
                        .then(Commands.literal("meteo").executes(ctx -> lancerVote(ctx.getSource().getPlayerOrException(), "meteo"))))
                .then(Commands.literal("grimoire").executes(ctx -> {
                    ctx.getSource().getPlayerOrException().addItem(grimoire());
                    return Command.SINGLE_SUCCESS;
                })));
    }

    static ItemStack grimoire() {
        ItemStack livre = new ItemStack(Items.BOOK);
        livre.set(DataComponents.ITEM_NAME, Charte.t("Grimoire de l'Atelier", Charte.OR));
        livre.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(CLE_GRIMOIRE, true);
        livre.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return livre;
    }

    private static boolean estGrimoire(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(CLE_GRIMOIRE);
    }

    private static void clicGrimoire(PlayerInteractEvent.RightClickItem event) {
        if (!estGrimoire(event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getEntity() instanceof ServerPlayer joueur) demander(joueur, "menu");
    }

    // --- Menus ---------------------------------------------------------------------------
    /** Demande les donnees fraiches au bot, puis ouvre la fenetre voulue. */
    private static void demander(ServerPlayer joueur, String vue) {
        if (lien != null && lien.estRelie()) {
            String k = cle(joueur);
            EN_ATTENTE.put(k, vue);
            envoyer("menu_request", joueur, null);
            // Filet de securite : si le bot ne repond pas en 3 s, on ouvre quand meme avec ce qu'on a.
            java.util.concurrent.CompletableFuture.delayedExecutor(3, java.util.concurrent.TimeUnit.SECONDS).execute(() ->
                    serveur.execute(() -> {
                        if (EN_ATTENTE.remove(k, vue)) {
                            LOG.warn("[LeFaconneur] Le bot n'a pas repondu a temps pour {} (bot a jour ?)", k);
                            ouvrirVue(joueur, vue);
                        }
                    }));
        } else {
            ouvrirVue(joueur, vue);
        }
    }

    /** Accroupi + clic droit sur un joueur : sa fiche s'affiche. */
    private static void clicJoueur(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer joueur) || !(event.getTarget() instanceof ServerPlayer cible)) return;
        if (!joueur.isShiftKeyDown()) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        String k = cle(joueur);
        String nomCible = cible.getName().getString();
        AUTRUI.put(k, nomCible.toLowerCase(java.util.Locale.ROOT));
        if (lien != null && lien.estRelie()) {
            EN_ATTENTE.put(k, "fiche_autre");
            JsonObject json = new JsonObject();
            json.addProperty("type", "menu_request");
            json.addProperty("player", nomCible);
            json.addProperty("pour", joueur.getName().getString());
            lien.envoyer(json.toString());
        } else {
            Menus.ouvrir(serveur, joueur, Menus.fiche(Menus.DONNEES.get(AUTRUI.get(k))));
        }
    }

    private static final Map<String, String> AUTRUI = new ConcurrentHashMap<>();

    // --- Votes en jeu ---------------------------------------------------------------------
    private static String voteType;
    private static final java.util.Set<String> VOTE_OUI = ConcurrentHashMap.newKeySet();
    private static final java.util.Set<String> VOTE_NON = ConcurrentHashMap.newKeySet();

    private static int lancerVote(ServerPlayer initiateur, String type) {
        if (voteType != null) {
            initiateur.sendSystemMessage(Charte.alerte("Un vote de la Loge est déjà en cours."));
            return 0;
        }
        voteType = type;
        VOTE_OUI.clear();
        VOTE_NON.clear();
        VOTE_OUI.add(cle(initiateur));
        String question = switch (type) {
            case "nuit" -> "Faire tomber la nuit ?";
            case "meteo" -> "Chasser la pluie et l'orage ?";
            default -> "Faire se lever le jour ?";
        };
        JsonObject fenetre = Menus.vote(question, initiateur.getName().getString());
        for (ServerPlayer p : serveur.getPlayerList().getPlayers()) {
            if (p != initiateur) Menus.ouvrir(serveur, p, fenetre);
        }
        diffuser(Charte.annonce("Vote de la Loge", initiateur.getName().getString() + " propose : " + question)
                .append(Charte.t(" (60 s, majorité des présents)", Charte.PIERRE)));
        verifierVote();
        java.util.concurrent.CompletableFuture.delayedExecutor(60, java.util.concurrent.TimeUnit.SECONDS)
                .execute(() -> serveur.execute(() -> conclureVote(false)));
        return Command.SINGLE_SUCCESS;
    }

    private static void voter(ServerPlayer joueur, String choix) {
        if (voteType == null) return;
        String k = cle(joueur);
        VOTE_OUI.remove(k);
        VOTE_NON.remove(k);
        ("oui".equals(choix) ? VOTE_OUI : VOTE_NON).add(k);
        verifierVote();
    }

    private static void verifierVote() {
        int total = serveur.getPlayerList().getPlayers().size();
        if (VOTE_OUI.size() * 2 > total) conclureVote(true);
        else if (VOTE_NON.size() * 2 >= total && total > 0) conclureVote(false);
    }

    private static void conclureVote(boolean adopte) {
        if (voteType == null) return;
        String type = voteType;
        voteType = null;
        if (adopte) {
            executer(switch (type) {
                case "nuit" -> "time set night";
                case "meteo" -> "weather clear";
                default -> "time set day";
            });
            diffuser(Charte.annonce("Vote de la Loge", "Adopté. La Loge a parlé."));
        } else {
            diffuser(Charte.t("△ Vote de la Loge · rejeté ou expiré.", Charte.PIERRE));
        }
    }

    static void executer(String commande) {
        try {
            serveur.getCommands().performPrefixedCommand(serveur.createCommandSourceStack(), commande);
        } catch (Exception e) {
            LOG.warn("[LeFaconneur] Commande impossible : {}", commande);
        }
    }

    private static void ouvrirVue(ServerPlayer joueur, String vue) {
        JsonObject d = Menus.DONNEES.get(cle(joueur));
        JsonObject fenetre = switch (vue) {
            case "fiche" -> Menus.fiche(d);
            case "grimoire" -> Menus.liste(d, "annonces", "Le Grimoire", "Aucune annonce pour l'instant.",
                    "Sceller une annonce", "form_annonce", Menus.IVOIRE);
            case "marche" -> Menus.liste(d, "offres", "Le Marché", "Aucune offre pour l'instant.",
                    "Proposer une offre", "form_offre", Menus.CUIVRE);
            case "convocations" -> Menus.convocations(d);
            default -> Menus.principal(d, enLigne(), lien != null && lien.estRelie());
        };
        Menus.ouvrir(serveur, joueur, fenetre);
    }

    private static void envoyerStatut() {
        long[] temps = serveur.getTickTimesNanos();
        double moyenne = 0;
        for (long t : temps) moyenne += t;
        moyenne = temps.length == 0 ? 0 : moyenne / temps.length / 1_000_000.0;
        double tps = Math.min(20.0, 1000.0 / Math.max(moyenne, 50.0));
        final double tpsFinal = Math.round(tps * 10) / 10.0;
        final double msptFinal = Math.round(moyenne * 10) / 10.0;
        envoyer("status", null, json -> {
            json.addProperty("tps", tpsFinal);
            json.addProperty("mspt", msptFinal);
            com.google.gson.JsonArray joueurs = new com.google.gson.JsonArray();
            for (String n : enLigne()) joueurs.add(n);
            json.add("players", joueurs);
        });
    }

    private static List<String> enLigne() {
        return serveur.getPlayerList().getPlayers().stream().map(p -> p.getName().getString()).toList();
    }

    private static void clicMenu(CustomClickActionEvent event) {
        String ns = event.getIdentifier().getNamespace();
        if (!MODID.equals(ns)) return;
        event.setCanceled(true);
        ServerPlayer joueur = event.getPlayer();
        if (joueur == null || serveur == null) return;
        String action = event.getIdentifier().getPath();
        Tag payload = event.getPayload();
        serveur.execute(() -> {
            switch (action) {
                case "menu" -> demander(joueur, "menu");
                case "fiche_maj" -> demander(joueur, "fiche");
                case "fiche", "grimoire", "marche", "convocations" -> ouvrirVue(joueur, action);
                case "form_annonce" -> Menus.ouvrir(serveur, joueur,
                        Menus.formulaire("Sceller une annonce", Menus.champsAnnonce(), "annonce_envoi", Menus.OR));
                case "form_offre" -> Menus.ouvrir(serveur, joueur,
                        Menus.formulaire("Offre au Marché", Menus.champsOffre(), "offre_envoi", Menus.CUIVRE));
                case "form_convocation" -> Menus.ouvrir(serveur, joueur,
                        Menus.formulaire("Convoquer l'Atelier", Menus.champsConvocation(), "convocation_envoi", Menus.ARCANE));
                case "annonce_envoi" -> formulaireEnvoye(joueur, "jeu_annonce", payload, "titre", "contenu");
                case "offre_envoi" -> formulaireEnvoye(joueur, "jeu_offre", payload, "propose", "demande", "details");
                case "convocation_envoi" -> formulaireEnvoye(joueur, "jeu_convocation", payload, "titre", "quand", "details");
                case "vote" -> voter(joueur, payload == null ? "" : payload.asString().orElse(""));
                case "rsvp" -> {
                    String[] p = payload == null ? new String[0] : payload.asString().orElse("").split(":");
                    if (p.length == 2) envoyer("jeu_rsvp", joueur, json -> {
                        json.addProperty("conv_id", p[0]);
                        json.addProperty("choix", p[1]);
                    });
                }
                default -> { }
            }
        });
    }

    private static void formulaireEnvoye(ServerPlayer joueur, String type, Tag payload, String... cles) {
        if (!(payload instanceof CompoundTag c)) return;
        if (c.getStringOr(cles[0], "").isBlank()) {
            joueur.sendSystemMessage(Charte.alerte("Le premier champ est vide : rien n'a été scellé."));
            return;
        }
        if (lien == null || !lien.estRelie()) {
            joueur.sendSystemMessage(Charte.alerte("L'Œil est voilé pour l'instant, réessaie plus tard."));
            return;
        }
        envoyer(type, joueur, json -> {
            for (String k : cles) json.addProperty(k, c.getStringOr(k, ""));
        });
        joueur.sendSystemMessage(Charte.murmure("Scellé ! Ton message rejoint le Grimoire de Discord."));
    }

    // --- Echanges avec le bot ---------------------------------------------------------
    private static String cle(ServerPlayer joueur) {
        return joueur.getName().getString().toLowerCase(java.util.Locale.ROOT);
    }

    private static void envoyer(String type, ServerPlayer joueur, java.util.function.Consumer<JsonObject> remplir) {
        if (lien == null) return;
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        if (joueur != null) json.addProperty("player", joueur.getName().getString());
        if (remplir != null) remplir.accept(json);
        lien.envoyer(json.toString());
    }

    /** Appele depuis le fil reseau : tout repasse sur le fil du serveur. */
    private static void messageDuBot(JsonObject json) {
        if (serveur == null || !json.has("type")) return;
        String type = json.get("type").getAsString();
        serveur.execute(() -> {
            switch (type) {
                case "discord_chat" -> diffuser(Charte.t("◈ ", Charte.BRONZE)
                        .append(Charte.t(Menus.s(json, "author", "?"), Charte.ARCANE))
                        .append(Charte.t(" · ", Charte.BRONZE))
                        .append(Charte.t(Menus.s(json, "content", ""), Charte.IVOIRE)));
                case "annonce_publiee" -> diffuser(Charte.t("☰ ", Charte.BRONZE)
                        .append(Charte.t(Menus.s(json, "lieu", "Grimoire"), Charte.OR))
                        .append(Charte.t(" · ", Charte.BRONZE))
                        .append(Charte.t(Menus.s(json, "auteur", "?"), Charte.ARCANE))
                        .append(Charte.t(" scelle « ", Charte.PIERRE))
                        .append(Charte.t(Menus.s(json, "titre", ""), Charte.IVOIRE))
                        .append(Charte.t(" »", Charte.PIERRE)));
                case "message_joueur" -> {
                    ServerPlayer p = serveur.getPlayerList().getPlayerByName(Menus.s(json, "player", ""));
                    if (p != null) p.sendSystemMessage(Charte.murmure(Menus.s(json, "text", "")));
                }
                case "annonce_jeu" -> diffuser(Charte.annonce(Menus.s(json, "titre", "LeFaçonneur"), Menus.s(json, "text", "")));
                case "menu_data" -> {
                    String nom = Menus.s(json, "player", "");
                    Menus.DONNEES.put(nom.toLowerCase(java.util.Locale.ROOT), json);
                    String pour = Menus.s(json, "pour", nom);
                    String k = pour.toLowerCase(java.util.Locale.ROOT);
                    String vue = EN_ATTENTE.remove(k);
                    ServerPlayer p = serveur.getPlayerList().getPlayerByName(pour);
                    if (vue == null || p == null) return;
                    if (vue.equals("fiche_autre")) Menus.ouvrir(serveur, p, Menus.fiche(json));
                    else ouvrirVue(p, vue);
                }
                case "executer" -> executer(Menus.s(json, "command", ""));
                case "titre" -> {
                    String cible = Menus.s(json, "player", "*");
                    if (!cible.equals("*") && !cible.matches("[A-Za-z0-9_]{1,16}")) return;
                    String sel = cible.equals("*") ? "@a" : cible;
                    JsonObject t = Menus.texte(Menus.s(json, "title", ""), Menus.OR);
                    JsonObject st = Menus.texte(Menus.s(json, "subtitle", ""), Menus.IVOIRE);
                    executer("title " + sel + " subtitle " + st);
                    executer("title " + sel + " title " + t);
                }
                default -> { }
            }
        });
    }

    private static void diffuser(Component ligne) {
        for (ServerPlayer p : serveur.getPlayerList().getPlayers()) p.sendSystemMessage(ligne);
    }
}
