package fr.drogiland.lefaconneur;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import org.slf4j.Logger;

/** LeFaconneur : relie le serveur Minecraft de Drogiland au bot Discord. Mod serveur uniquement. */
@Mod(LeFaconneur.MODID)
public final class LeFaconneur {
    public static final String MODID = "lefaconneur";
    public static final Logger LOG = LogUtils.getLogger();

    private static MinecraftServer serveur;
    private static Lien lien;
    private static Dimensions dimensions;

    public LeFaconneur() {
        NeoForge.EVENT_BUS.addListener(LeFaconneur::auDemarrage);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLArret);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::auChat);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLaConnexion);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLaDeconnexion);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::aLaMort);
        NeoForge.EVENT_BUS.addListener(LeFaconneur::auChangementDeDimension);
    }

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

    private static void auChat(ServerChatEvent event) {
        envoyer("chat", event.getPlayer(), json -> json.addProperty("message", event.getRawText()));
    }

    private static void aLaConnexion(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer joueur) envoyer("join", joueur, null);
    }

    private static void aLaDeconnexion(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer joueur) envoyer("leave", joueur, null);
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

    private static void envoyer(String type, ServerPlayer joueur, java.util.function.Consumer<JsonObject> remplir) {
        if (lien == null) return;
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        if (joueur != null) json.addProperty("player", joueur.getName().getString());
        if (remplir != null) remplir.accept(json);
        lien.envoyer(json.toString());
    }

    /** Appele depuis le fil reseau : on repasse sur le fil du serveur. */
    private static void messageDuBot(JsonObject json) {
        if (serveur == null || !json.has("type")) return;
        if ("discord_chat".equals(json.get("type").getAsString())) {
            String auteur = json.has("author") ? json.get("author").getAsString() : "?";
            String contenu = json.has("content") ? json.get("content").getAsString() : "";
            Component ligne = Component.literal("[Discord] ").withStyle(ChatFormatting.GOLD)
                    .append(Component.literal(auteur).withStyle(ChatFormatting.LIGHT_PURPLE))
                    .append(Component.literal(" : " + contenu).withStyle(ChatFormatting.WHITE));
            serveur.execute(() -> {
                for (ServerPlayer p : serveur.getPlayerList().getPlayers()) p.sendSystemMessage(ligne);
            });
        }
    }
}
