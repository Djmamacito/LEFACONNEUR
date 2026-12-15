package fr.drogiland.lefaconneur;

import com.google.gson.JsonObject;
import com.mojang.brigadier.Command;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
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
            joueur.sendSystemMessage(Component.literal("LeFaçonneur t'offre le Grimoire de l'Atelier. Clic droit pour l'ouvrir, ou /atelier.")
                    .withStyle(ChatFormatting.GOLD));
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
                .then(Commands.literal("grimoire").executes(ctx -> {
                    ctx.getSource().getPlayerOrException().addItem(grimoire());
                    return Command.SINGLE_SUCCESS;
                })));
    }

    static ItemStack grimoire() {
        ItemStack livre = new ItemStack(Items.BOOK);
        livre.set(DataComponents.ITEM_NAME, Component.literal("Grimoire de l'Atelier").withStyle(ChatFormatting.GOLD));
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
            EN_ATTENTE.put(cle(joueur), vue);
            envoyer("menu_request", joueur, null);
        } else {
            ouvrirVue(joueur, vue);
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
            joueur.sendSystemMessage(Component.literal("Le premier champ est vide : rien n'a été scellé.").withStyle(ChatFormatting.RED));
            return;
        }
        if (lien == null || !lien.estRelie()) {
            joueur.sendSystemMessage(Component.literal("LeFaçonneur est injoignable, réessaie plus tard.").withStyle(ChatFormatting.RED));
            return;
        }
        envoyer(type, joueur, json -> {
            for (String k : cles) json.addProperty(k, c.getStringOr(k, ""));
        });
        joueur.sendSystemMessage(Component.literal("Scellé ! LeFaçonneur le porte sur Discord.").withStyle(ChatFormatting.GOLD));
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
                case "discord_chat" -> diffuser(Component.literal("[Discord] ").withStyle(ChatFormatting.GOLD)
                        .append(Component.literal(Menus.s(json, "author", "?")).withStyle(ChatFormatting.LIGHT_PURPLE))
                        .append(Component.literal(" : " + Menus.s(json, "content", "")).withStyle(ChatFormatting.WHITE)));
                case "annonce_publiee" -> diffuser(Component.literal("[" + Menus.s(json, "lieu", "Grimoire") + "] ")
                        .withStyle(ChatFormatting.GOLD)
                        .append(Component.literal(Menus.s(json, "auteur", "?") + " : ").withStyle(ChatFormatting.LIGHT_PURPLE))
                        .append(Component.literal(Menus.s(json, "titre", "")).withStyle(ChatFormatting.WHITE)));
                case "message_joueur" -> {
                    ServerPlayer p = serveur.getPlayerList().getPlayerByName(Menus.s(json, "player", ""));
                    if (p != null) p.sendSystemMessage(Component.literal(Menus.s(json, "text", "")).withStyle(ChatFormatting.GOLD));
                }
                case "menu_data" -> {
                    String nom = Menus.s(json, "player", "");
                    String k = nom.toLowerCase(java.util.Locale.ROOT);
                    Menus.DONNEES.put(k, json);
                    String vue = EN_ATTENTE.remove(k);
                    ServerPlayer p = serveur.getPlayerList().getPlayerByName(nom);
                    if (vue != null && p != null) ouvrirVue(p, vue);
                }
                default -> { }
            }
        });
    }

    private static void diffuser(Component ligne) {
        for (ServerPlayer p : serveur.getPlayerList().getPlayers()) p.sendSystemMessage(ligne);
    }
}
