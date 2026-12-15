package fr.drogiland.lefaconneur;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Charte graphique de LeFaconneur : techno-magie mystique (nuit, cuivre, or ancien, arcane, ivoire). */
final class Charte {
    static final int OR = 0xD8B66A;
    static final int CUIVRE = 0xC9824A;
    static final int ARCANE = 0xA78BFA;
    static final int IVOIRE = 0xEDE6D6;
    static final int PIERRE = 0xA39BAE;
    static final int BRONZE = 0x8A6A3A;

    private Charte() {}

    static MutableComponent t(String texte, int couleur) {
        return Component.literal(texte).withColor(couleur);
    }

    /** « △ Titre · » en or, suivi du message en ivoire. */
    static MutableComponent annonce(String titre, String message) {
        return t("△ ", BRONZE).append(t(titre, OR)).append(t(" · ", BRONZE)).append(t(message, IVOIRE));
    }

    /** Message personnel de LeFaconneur au joueur. */
    static MutableComponent murmure(String message) {
        return t("✦ ", BRONZE).append(t("LeFaçonneur", OR)).append(t(" · ", BRONZE)).append(t(message, IVOIRE));
    }

    static MutableComponent alerte(String message) {
        return t("✦ ", BRONZE).append(t("LeFaçonneur", OR)).append(t(" · ", BRONZE)).append(t(message, CUIVRE));
    }
}
