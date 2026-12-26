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
import net.minecraft.world.item.component.CustomData;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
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

    static MinecraftServer serveur;
    static Lien lien;
    private static Dimensions dimensions;
    /** Fenetre a ouvrir quand la reponse du bot arrive (cle : pseudo en minuscules). */
    private static final Map<String, String> EN_ATTENTE = new ConcurrentHashMap<>();

    public LeFaconneur(net.neoforged.bus.api.IEventBus busMod) {
        busMod.addListener(LeFaconneur::tachesDeConnexion);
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
        NeoForge.EVENT_BUS.addListener(LeFaconneur::clicBloc);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::clicTele);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::clicEtal);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::coupTele);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::objetsALaMort);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::objetsAuRetour);
    }

    // --- Cycle de vie ---------------------------------------------------------------
    private static void auDemarrage(ServerStartedEvent event) {
        serveur = event.getServer();
        Television.charger();
        Television.ambiance();
        Telephone.chargerSucces();
        Appels.charger();
        Coffre.charger();
        Marche.charger();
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
        lien.repeter(() -> envoyer("tv_request", null, null), 30);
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
        if (Appels.chatEnLigne(event.getPlayer(), event.getRawText())) {
            event.setCanceled(true);
            return;
        }
        Television.salon(event.getPlayer().getName().getString(), event.getRawText(), false);
        envoyer("chat", event.getPlayer(), json -> json.addProperty("message", event.getRawText()));
    }

    private static void aLaConnexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joueur)) return;
        envoyer("join", joueur, null);
        Telephone.connexion(joueur);
        Telephone.apparence(joueur);
        Telephone.plus_tard(6000, () -> {
            if (joueur.hasDisconnected() || Telephone.possede(joueur, "telephone")) return;
            if (dimensions != null && !dimensions.premiereVisite(joueur.getStringUUID(), "lefaconneur:telephone_rappel_" + java.time.LocalDate.now())) return;
            joueur.sendSystemMessage(Charte.t("📱 Tu n'as plus ton téléphone de la Loge.", Charte.IVOIRE)
                    .append(Telephone.boutons("En recevoir un", "/atelier telephone", "#D8B66A")));
        });
        if (dimensions != null && dimensions.premiereVisite(joueur.getStringUUID(), "lefaconneur:telephone_offert")) {
            Telephone.donnerTelephone(joueur);
            joueur.sendSystemMessage(Charte.murmure("Reçois le Téléphone de la Loge : clic droit pour l'allumer. Le Fil, les appels et toutes les applis de l'Atelier y sont."));
        }
        if (dimensions != null && dimensions.premiereVisite(joueur.getStringUUID(), "lefaconneur:grimoire_offert")) {
            donnerGrimoire(joueur);
            joueur.sendSystemMessage(Charte.murmure("Frère, Sœur, reçois le Grimoire de l'Atelier. Clic droit pour l'ouvrir, ou /atelier."));
        }
    }

    private static void aLaDeconnexion(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer joueur) {
            envoyer("leave", joueur, null);
            EN_ATTENTE.remove(cle(joueur));
            Camera.finir(joueur);
            Telephone.deconnexion(joueur);
        }
    }

    // --- Telephone et Grimoire lies a l'ame : gardes a la mort, rendus a la reapparition ----------
    private static final Map<String, List<ItemStack>> GARDES = new ConcurrentHashMap<>();

    private static void objetsALaMort(net.neoforged.neoforge.event.entity.living.LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joueur)) return;
        List<ItemStack> gardes = new java.util.ArrayList<>();
        event.getDrops().removeIf(e -> {
            String o = objet(e.getItem());
            boolean lie = o.equals("telephone") || o.equals("grimoire") || estGrimoire(e.getItem());
            if (lie) gardes.add(e.getItem().copy());
            return lie;
        });
        if (!gardes.isEmpty()) GARDES.put(cle(joueur), gardes);
    }

    private static void objetsAuRetour(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joueur)) return;
        List<ItemStack> gardes = GARDES.remove(cle(joueur));
        if (gardes == null) return;
        for (ItemStack st : gardes) if (!joueur.getInventory().add(st)) joueur.drop(st, false);
        Telephone.apparence(joueur);
        joueur.sendSystemMessage(Charte.murmure("Ton téléphone et ton Grimoire t'ont suivi au-delà de la mort."));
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
        event.getDispatcher().register(Commands.literal("tel").executes(ctx -> {
            Telephone.allumer(ctx.getSource().getPlayerOrException());
            return Command.SINGLE_SUCCESS;
        }));
        event.getDispatcher().register(Commands.literal("atelier")
                .executes(ctx -> {
                    ouvrirGrimoire(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.literal("telephone").executes(ctx -> {
                    ServerPlayer j = ctx.getSource().getPlayerOrException();
                    // v3.6 : sans telephone (perdu, oublie dans un coffre...), on en recoit un tout de suite
                    if (!Telephone.possede(j, "telephone") || attendreObjet(j)) {
                        Telephone.donnerTelephone(j);
                        j.sendSystemMessage(Charte.murmure("Voici ton Téléphone de la Loge. Clic droit pour l'allumer, ou /tel."));
                    }
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("photo").executes(ctx -> {
                    Apps.photoEcran(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }).then(Commands.literal("avant").executes(ctx -> {
                    Camera.prendre(ctx.getSource().getPlayerOrException(), false);
                    return Command.SINGLE_SUCCESS;
                })).then(Commands.literal("selfie").executes(ctx -> {
                    Camera.prendre(ctx.getSource().getPlayerOrException(), true);
                    return Command.SINGLE_SUCCESS;
                })).then(Commands.literal("fil").executes(ctx -> {
                    Camera.publier(ctx.getSource().getPlayerOrException(), "fil");
                    return Command.SINGLE_SUCCESS;
                })).then(Commands.literal("principal").executes(ctx -> {
                    Camera.publier(ctx.getSource().getPlayerOrException(), "principal");
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("oeil").executes(ctx -> {
                    ServerPlayer j = ctx.getSource().getPlayerOrException();
                    Telephone.prefs(j).images = null;
                    Telephone.prefs(j).objets = null;
                    Telephone.sauverPrefs();
                    Menus.ouvrir(serveur, j, Telephone.testAffichage());
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("marche").executes(ctx -> {
                    Marche.ecran(ctx.getSource().getPlayerOrException(), 0, false);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("etal").executes(ctx -> {
                    Marche.poserEtal(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }).then(Commands.literal("retirer").executes(ctx -> {
                    Marche.retirerEtal(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                })))
                .then(Commands.literal("tel").executes(ctx -> {
                    Telephone.allumer(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("decrocher").executes(ctx -> {
                    Appels.decrocher(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("refuser").executes(ctx -> {
                    Appels.refuser(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("repondre").executes(ctx -> {
                    Telephone.action(ctx.getSource().getPlayerOrException(), "reponse_discord_form", null);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("messages").executes(ctx -> {
                    Telephone.action(ctx.getSource().getPlayerOrException(), "app_sms", null);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("pack").executes(ctx -> {
                    Telephone.proposerPack(ctx.getSource().getPlayerOrException(), true);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("diagnostic").executes(ctx -> {
                    diagnostic(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("raccrocher").executes(ctx -> {
                    Appels.raccrocher(ctx.getSource().getPlayerOrException());
                    return Command.SINGLE_SUCCESS;
                }))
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
                    ServerPlayer j = ctx.getSource().getPlayerOrException();
                    if (!Telephone.possede(j, "grimoire") || attendreObjet(j)) donnerGrimoire(j);
                    return Command.SINGLE_SUCCESS;
                })));
    }

    private static final Map<String, Long> DERNIER_OBJET = new ConcurrentHashMap<>();

    /** Un telephone ou un Grimoire de remplacement toutes les 10 minutes au plus (anti-duplication). */
    private static boolean attendreObjet(ServerPlayer j) {
        long maintenant = System.currentTimeMillis();
        Long avant = DERNIER_OBJET.get(cle(j));
        if (avant != null && maintenant - avant < 600_000) {
            j.sendSystemMessage(Charte.alerte("Un nouvel exemplaire toutes les 10 minutes. Ils te suivent déjà à la mort."));
            return false;
        }
        DERNIER_OBJET.put(cle(j), maintenant);
        return true;
    }

    static void donnerGrimoire(ServerPlayer joueur) {
        executer("give " + joueur.getName().getString() + " " + Telephone.objetCommande("grimoire", "Grimoire de l'Atelier",
                "Clic droit : ta fiche, les annonces, le Marché", "et les convocations de l'Atelier") .replace(
                "custom_data={lefaconneur_objet:\"grimoire\"}", "custom_data={lefaconneur_objet:\"grimoire\",lefaconneur_grimoire:1b},"
                        + "enchantment_glint_override=true"));
        Telephone.apparence(joueur);
    }

    private static boolean estGrimoire(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(CLE_GRIMOIRE);
    }

    static String objet(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getStringOr("lefaconneur_objet", "");
    }

    private static void clicGrimoire(PlayerInteractEvent.RightClickItem event) {
        String o = objet(event.getItemStack());
        if (!estGrimoire(event.getItemStack()) && !o.equals("telephone") && !o.equals("television")) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer joueur)) return;
        joueur.inventoryMenu.sendAllDataToRemote();
        if (o.equals("television")) {
            joueur.sendSystemMessage(Charte.murmure("Vise un mur et fais clic droit pour installer la télévision."));
        } else if (o.equals("telephone")) {
            Telephone.allumer(joueur);
        } else {
            ouvrirGrimoire(joueur);
        }
    }

    private static void clicBloc(PlayerInteractEvent.RightClickBlock event) {
        if (!objet(event.getItemStack()).equals("television")) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (event.getEntity() instanceof ServerPlayer joueur && event.getHand() == InteractionHand.MAIN_HAND) {
            if (Television.installer(joueur, event.getPos(), event.getFace())) event.getItemStack().shrink(1);
        }
    }

    private static void clicTele(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer joueur)) return;
        Television.Poste t = Television.trouver(event.getTarget().entityTags());
        if (t == null) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (joueur.isShiftKeyDown()) Television.zoom(joueur, t);
        else Television.zapper(joueur, t);
    }

    /**
     * v3.8 : le pack est envoye pendant la phase de configuration (avant d'entrer dans le monde), comme le pack
     * d'un serveur vanilla : le rechargement se fait sur l'ecran de chargement, sans textures corrompues en jeu.
     */
    private static void tachesDeConnexion(net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent event) {
        String url = Telephone.packUrl();
        // Desactive par defaut : sur un gros modpack, recharger les textures depasse le delai de connexion (30 s).
        if (url.isEmpty() || !Telephone.packConnexion()) return;
        event.register(new net.minecraft.server.network.config.ServerResourcePackConfigurationTask(
                new MinecraftServer.ServerResourcePackInfo(Telephone.PACK_ID_PUBLIC, url, Telephone.packSha1(), false,
                        Charte.t("△ Pack de la Loge", Charte.OR).append(Charte.t(" : téléphone, menus dessinés et animés. Recommandé.",
                                Charte.IVOIRE)))));
    }

    private static void clicEtal(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer joueur)) return;
        if (Marche.clic(joueur, event.getTarget().entityTags())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    private static void coupTele(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joueur)) return;
        Television.Poste t = Television.trouver(event.getTarget().entityTags());
        if (t == null) return;
        event.setCanceled(true);
        if (joueur.isShiftKeyDown()) Television.retirer(joueur, t);
        else joueur.sendSystemMessage(Charte.murmure("Accroupi + coup pour retirer la télévision."));
    }

    // --- Menus ---------------------------------------------------------------------------
    /** D'ou vient le joueur (grimoire ou telephone), pour que « Retour » le ramene au bon endroit. */
    static final Map<String, String> ORIGINE = new ConcurrentHashMap<>();

    static void ouvrirGrimoire(ServerPlayer joueur) {
        ORIGINE.put(cle(joueur), "grimoire");
        Telephone.bip(joueur, Telephone.images(joueur) ? "lefaconneur:ui.grimoire" : "minecraft:item.book.page_turn", 1.0);
        executer("execute at " + joueur.getName().getString() + " run particle minecraft:enchant ~ ~1.6 ~ 0.5 0.4 0.5 0.6 30");
        demander(joueur, "menu");
    }

    /** /atelier diagnostic : l'etat de la liaison, du pack et les dernieres erreurs, pour depanner. */
    static void diagnostic(ServerPlayer j) {
        j.sendSystemMessage(Charte.annonce("△ Diagnostic LeFaçonneur", "version " + net.neoforged.fml.ModList.get()
                .getModContainerById("lefaconneur").map(m -> m.getModInfo().getVersion().toString()).orElse("?")));
        j.sendSystemMessage(Charte.murmure("Liaison au bot : " + (lien != null && lien.estRelie() ? "✔ reliée" : "✘ coupée (le bot est-il allumé ?)")));
        j.sendSystemMessage(Charte.murmure("Affichage : " + (Telephone.images(j) ? "images du pack" : "simple (sans pack)")
                + " · réglages reçus : " + (Telephone.REGLAGES.containsKey(cle(j)) ? "oui" : "non")));
        j.sendSystemMessage(Charte.murmure("Lignes ouvertes : " + Appels.LIGNES.size() + " · appels qui sonnent : " + Appels.SONNE.size()));
        if (Telephone.ERREURS.isEmpty()) j.sendSystemMessage(Charte.murmure("Aucune erreur récente."));
        for (String e : Telephone.ERREURS) j.sendSystemMessage(Charte.t("✘ " + e, Charte.CUIVRE));
    }

    static void retour(ServerPlayer joueur) {
        if ("telephone".equals(ORIGINE.get(cle(joueur)))) Telephone.action(joueur, "accueil", null);
        else ouvrirGrimoire(joueur);
    }
    /** Demande les donnees fraiches au bot, puis ouvre la fenetre voulue. */
    static boolean relie() {
        return lien != null && lien.estRelie();
    }

    static void demander(ServerPlayer joueur, String vue) {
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
            Menus.ouvrir(serveur, joueur, Menus.fiche(Menus.DONNEES.get(AUTRUI.get(k)), false));
        }
    }

    private static final Map<String, String> AUTRUI = new ConcurrentHashMap<>();

    // --- Votes en jeu ---------------------------------------------------------------------
    private static String voteType;
    private static int voteNumero = 0;
    private static final java.util.Set<String> VOTE_OUI = ConcurrentHashMap.newKeySet();
    private static final java.util.Set<String> VOTE_NON = ConcurrentHashMap.newKeySet();

    private static int lancerVote(ServerPlayer initiateur, String type) {
        if (voteType != null) {
            initiateur.sendSystemMessage(Charte.alerte("Un vote de la Loge est déjà en cours."));
            return 0;
        }
        voteType = type;
        Telephone.succes(initiateur.getName().getString(), "vote");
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
        final int numero = ++voteNumero;
        verifierVote();
        java.util.concurrent.CompletableFuture.delayedExecutor(60, java.util.concurrent.TimeUnit.SECONDS)
                .execute(() -> serveur.execute(() -> {
                    if (numero == voteNumero) conclureVote(adopteALaFin());
                }));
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

    /** A la fin du temps : adopte si plus de oui que de non, et au moins un tiers des presents a dit oui. */
    private static boolean adopteALaFin() {
        int total = serveur.getPlayerList().getPlayers().size();
        return VOTE_OUI.size() > VOTE_NON.size() && VOTE_OUI.size() * 3 >= total;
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
            serveur.getCommands().performPrefixedCommand(serveur.createCommandSourceStack().withSuppressedOutput(), commande);
        } catch (Exception e) {
            LOG.warn("[LeFaconneur] Commande impossible : {}", commande);
        }
    }

    private static void ouvrirVue(ServerPlayer joueur, String vue) {
        JsonObject d = Menus.DONNEES.get(cle(joueur));
        JsonObject fenetre = switch (vue) {
            case "fiche" -> Menus.fiche(d, true);
            case "grimoire" -> Menus.liste(d, "annonces", "Le Grimoire", "Aucune annonce pour l'instant.",
                    "Sceller une annonce", "form_annonce", Menus.IVOIRE);
            case "marche" -> Menus.liste(d, "offres", "Le Marché", "Aucune offre pour l'instant.",
                    "Proposer une offre", "form_offre", Menus.CUIVRE);
            case "convocations" -> Menus.convocations(d);
            default -> Menus.principal(d, enLigne(), lien != null && lien.estRelie());
        };
        Menus.ouvrir(serveur, joueur, fenetre);
    }

    static String santeServeur() {
        long[] temps = serveur.getTickTimesNanos();
        double moyenne = 0;
        for (long t : temps) moyenne += t;
        moyenne = temps.length == 0 ? 0 : moyenne / temps.length / 1_000_000.0;
        double tps = Math.min(20.0, 1000.0 / Math.max(moyenne, 50.0));
        String etat = tps >= 18 ? "stable" : tps >= 15 ? "ralenti" : "tremblant";
        return etat + " · " + Math.round(tps * 10) / 10.0 + " TPS";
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
        serveur.execute(() -> executerAction(joueur, action, payload));
    }

    /** Toutes les actions des menus (fenetres et menus dessines). */
    static void executerAction(ServerPlayer joueur, String action, Tag payload) {
        {
            if (Marche.ACTIONS.contains(action)) {
                Marche.action(joueur, action, payload);
                return;
            }
            // v3.8 : Banque, Photo, Agenda, Groupes... (oublies de la liste depuis la 3.5 : boutons sans effet)
            if (Apps.ACTIONS.contains(action)) {
                Apps.action(joueur, action, payload);
                return;
            }
            if (Telephone.ACTIONS.contains(action)) {
                Telephone.action(joueur, action, payload);
                return;
            }
            switch (action) {
                case "menu" -> ouvrirGrimoire(joueur);
                case "retour" -> retour(joueur);
                case "fiche", "grimoire", "marche", "convocations" -> demander(joueur, action);
                case "chroniques" -> Telephone.action(joueur, "app_classement", null);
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
        }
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

    static void envoyer(String type, ServerPlayer joueur, java.util.function.Consumer<JsonObject> remplir) {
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
            if (Telephone.messageDuBot(type, json)) return;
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
                    if (vue.equals("fiche_autre")) Menus.ouvrir(serveur, p, Menus.fiche(json, false));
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
