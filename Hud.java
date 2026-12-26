package fr.drogiland.lefaconneur;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

/**
 * Overlays du telephone a l'ecran : bandeau d'appel en cours (minuteur), notifications facon smartphone
 * (barre en haut de l'ecran qui se vide) et grand visuel d'appel entrant.
 */
final class Hud {
    private Hud() {}

    private static final Map<String, ServerBossEvent> APPEL = new ConcurrentHashMap<>();
    private static final Map<String, Long> DEBUT = new ConcurrentHashMap<>();
    private static final Map<String, ServerBossEvent> TOAST = new ConcurrentHashMap<>();
    private static final Map<String, Integer> JETON_TOAST = new ConcurrentHashMap<>();

    static Component icone(ServerPlayer p, String app) {
        String g = Telephone.glypheMini(app);
        if (!Telephone.images(p) || g.isEmpty()) return Component.empty();
        return Component.literal(g + " ").withStyle(Style.EMPTY.withFont(
                new net.minecraft.network.chat.FontDescription.Resource(Identifier.fromNamespaceAndPath("lefaconneur", "ui")))
                .withColor(0xFFFFFF));
    }

    // --- Appel en cours --------------------------------------------------------------------------
    static void appelDebut(ServerPlayer p, String avec, boolean discord) {
        appelFin(p);
        String k = Telephone.cle(p);
        ServerBossEvent b = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.GREEN,
                BossEvent.BossBarOverlay.PROGRESS);
        b.setProgress(1f);
        b.addPlayer(p);
        APPEL.put(k, b);
        DEBUT.put(k, System.currentTimeMillis());
        rafraichirAppel(p, avec, discord);
        LeFaconneur.executer("title " + Telephone.nom(p) + " times 5 50 10");
        LeFaconneur.executer("title " + Telephone.nom(p) + " subtitle " + Menus.texte("Écris dans le chat : seul " + avec
                + " te lit · /atelier raccrocher pour finir", Menus.IVOIRE));
        LeFaconneur.executer("title " + Telephone.nom(p) + " title " + Menus.texte("✆ En ligne", "#7BD88F"));
    }

    private static void rafraichirAppel(ServerPlayer p, String avec, boolean discord) {
        String k = Telephone.cle(p);
        ServerBossEvent b = APPEL.get(k);
        Long d = DEBUT.get(k);
        if (b == null || d == null || p.isRemoved()) return;
        long s = (System.currentTimeMillis() - d) / 1000;
        MutableComponent nom = Component.empty().append(icone(p, "appels"))
                .append(Component.literal("En ligne avec " + avec + (discord ? " (Discord)" : "")).withStyle(Style.EMPTY.withColor(0x7BD88F)))
                .append(Component.literal(String.format("  %02d:%02d", s / 60, s % 60)).withStyle(Style.EMPTY.withColor(0xEDE6D6)))
                .append(Component.literal("  · écris dans le chat pour parler").withStyle(Style.EMPTY.withColor(0xA39BAE)));
        b.setName(nom);
        Telephone.plus_tard(1000, () -> rafraichirAppel(p, avec, discord));
    }

    static void appelFin(ServerPlayer p) {
        String k = Telephone.cle(p);
        ServerBossEvent b = APPEL.remove(k);
        DEBUT.remove(k);
        if (b != null) b.removeAllPlayers();
    }

    // --- Notifications facon smartphone ----------------------------------------------------------
    /** Une carte en haut de l'ecran, 6 secondes, la barre se vide. */
    static void toast(ServerPlayer p, String app, String titre, String texte) {
        String k = Telephone.cle(p);
        ServerBossEvent ancien = TOAST.remove(k);
        if (ancien != null) ancien.removeAllPlayers();
        ServerBossEvent b = new ServerBossEvent(UUID.randomUUID(), Component.empty().append(icone(p, app))
                .append(Component.literal(titre).withStyle(Style.EMPTY.withColor(0xD8B66A).withBold(true)))
                .append(Component.literal("  " + (texte.length() > 70 ? texte.substring(0, 69) + "…" : texte))
                        .withStyle(Style.EMPTY.withColor(0xEDE6D6))),
                BossEvent.BossBarColor.PURPLE, BossEvent.BossBarOverlay.NOTCHED_6);
        b.setProgress(1f);
        b.addPlayer(p);
        TOAST.put(k, b);
        int jeton = JETON_TOAST.merge(k, 1, Integer::sum);
        for (int i = 1; i <= 12; i++) {
            final float reste = 1f - i / 12f;
            final boolean fin = i == 12;
            Telephone.plus_tard(i * 500L, () -> {
                if (!Integer.valueOf(jeton).equals(JETON_TOAST.get(k))) return;
                if (fin) {
                    b.removeAllPlayers();
                    TOAST.remove(k, b);
                } else {
                    b.setProgress(Math.max(0f, reste));
                }
            });
        }
    }

    // --- Appel entrant ---------------------------------------------------------------------------
    static void appelEntrant(ServerPlayer p, String de, String detail) {
        String n = Telephone.nom(p);
        LeFaconneur.executer("title " + n + " times 5 70 10");
        if (Telephone.images(p)) {
            LeFaconneur.executer("title " + n + " subtitle " + Menus.texte("✆ " + de + " · " + detail, Menus.OR));
            LeFaconneur.executer("title " + n + " title {\"text\":\"\\uE400\",\"font\":\"lefaconneur:ui\",\"color\":\"#FFFFFF\"}");
        } else {
            LeFaconneur.executer("title " + n + " subtitle " + Menus.texte(detail, Menus.IVOIRE));
            LeFaconneur.executer("title " + n + " title " + Menus.texte("✆ " + de, Menus.OR));
        }
    }

    static void deconnexion(ServerPlayer p) {
        appelFin(p);
        ServerBossEvent t = TOAST.remove(Telephone.cle(p));
        if (t != null) t.removeAllPlayers();
    }
}
