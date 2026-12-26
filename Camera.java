package fr.drogiland.lefaconneur;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * v3.8 : appareil photo du telephone. Le serveur place une camera (entite d'affichage invisible) et y bascule la vue
 * du joueur : « avant » = ce que tu regardes, sans la main ; « selfie » = la camera face a toi, a bout de bras.
 * Minecraft ne laisse pas un serveur lire l'ecran : la capture se fait avec F2, puis le lien publie l'image.
 */
final class Camera {
    private Camera() {}

    private static final Map<String, UUID> ACTIVES = new ConcurrentHashMap<>();

    private static String f(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static String uuidNbt(UUID u) {
        long a = u.getMostSignificantBits(), b = u.getLeastSignificantBits();
        return "[I;" + (int) (a >> 32) + "," + (int) a + "," + (int) (b >> 32) + "," + (int) b + "]";
    }

    static void prendre(ServerPlayer p, boolean selfie) {
        String k = Telephone.cle(p);
        if (ACTIVES.containsKey(k)) return;
        p.closeContainer();
        Vec3 oeil = p.getEyePosition();
        float yaw = p.getYRot(), pitch = p.getXRot();
        double rad = Math.toRadians(yaw);
        Vec3 horiz = new Vec3(-Math.sin(rad), 0, Math.cos(rad));
        Vec3 pos;
        float cy, cp;
        if (selfie) {
            pos = oeil.add(horiz.scale(2.2)).add(0, 0.25, 0);
            cy = yaw + 180f;
            cp = 6f;
        } else {
            pos = oeil.add(p.getLookAngle().scale(0.35));
            cy = yaw;
            cp = pitch;
        }
        UUID id = UUID.randomUUID();
        String dim = p.level().dimension().identifier().toString();
        LeFaconneur.executer("execute in " + dim + " run summon item_display " + f(pos.x) + " " + f(pos.y) + " " + f(pos.z)
                + " {UUID:" + uuidNbt(id) + ",Rotation:[" + f(cy) + "f," + f(cp) + "f],Tags:[\"lf_camera\"]}");
        ACTIVES.put(k, id);
        String n = Telephone.nom(p);
        // laisser au client le temps de recevoir l'entite, puis basculer la vue
        Telephone.plus_tard(250, () -> {
            Entity cam = ((ServerLevel) p.level()).getEntity(id);
            if (cam == null) {
                finir(p);
                p.sendSystemMessage(Charte.alerte("L'appareil photo n'a pas pu s'allumer ici."));
                return;
            }
            p.connection.send(new ClientboundSetCameraPacket(cam));
            LeFaconneur.executer("title " + n + " times 0 200 10");
            if (Telephone.images(p)) {
                LeFaconneur.executer("title " + n + " title {text:\"\\uE410\",font:\"lefaconneur:ui\",color:\"#FFFFFF\"}");
            } else {
                LeFaconneur.executer("title " + n + " title " + Menus.texte(selfie ? "🤳 Selfie" : "📷 Caméra", Menus.OR));
            }
            Telephone.bip(p, "minecraft:block.note_block.hat", 1.6);
        });
        String[] compte = {"3", "2", "1"};
        for (int i = 0; i < 3; i++) {
            final String c = compte[i];
            final float hauteur = 1.0f + i * 0.2f;
            Telephone.plus_tard(700 + i * 800L, () -> {
                LeFaconneur.executer("title " + n + " subtitle " + Menus.texte((selfie ? "🤳 Souris… " : "📷 Cadre… ") + c, Menus.IVOIRE));
                Telephone.bip(p, "minecraft:block.note_block.pling", hauteur);
            });
        }
        Telephone.plus_tard(3100, () -> {
            LeFaconneur.executer("title " + n + " subtitle " + Menus.texte("✦ F2 : capture   ·   F1 : sans interface ✦", Menus.OR));
            LeFaconneur.executer("execute at " + n + " run playsound minecraft:block.dispenser.dispense master @a[distance=..12] ~ ~ ~ 0.8 2");
            LeFaconneur.executer("execute in " + dim + " run particle minecraft:flash{color:[1.0,1.0,1.0,1.0]} " + f(pos.x) + " " + f(pos.y) + " " + f(pos.z) + " 0 0 0 0 1");
        });
        Telephone.plus_tard(7600, () -> {
            finir(p);
            p.sendSystemMessage(Charte.t("📷 Capture prise avec F2 ? ", Charte.IVOIRE)
                    .append(Telephone.boutons("Publier dans le Fil photo", "/atelier photo fil", "#D8B66A",
                            "Publier dans le salon principal", "/atelier photo principal", "#A78BFA",
                            "Reprendre", selfie ? "/atelier photo selfie" : "/atelier photo avant", "#A39BAE")));
        });
    }

    static void finir(ServerPlayer p) {
        UUID id = ACTIVES.remove(Telephone.cle(p));
        if (id == null) return;
        if (!p.hasDisconnected()) {
            p.connection.send(new ClientboundSetCameraPacket(p));
            LeFaconneur.executer("title " + Telephone.nom(p) + " clear");
        }
        Entity cam = ((ServerLevel) p.level()).getEntity(id);
        if (cam != null) cam.discard();
    }

    /** Lien d'envoi : la capture choisie part dans le Fil photo (Galerie) ou le salon principal. */
    static void publier(ServerPlayer p, String dest) {
        String d = "principal".equals(dest) ? "principal" : "fil";
        if (!LeFaconneur.relie()) {
            p.sendSystemMessage(Charte.alerte("Le bot est hors ligne : réessaie plus tard."));
            return;
        }
        LeFaconneur.envoyer("photo_lien", p, j -> j.addProperty("dest", d));
        p.sendSystemMessage(Charte.murmure("📷 Préparation de ton lien d'envoi…"));
    }
}
