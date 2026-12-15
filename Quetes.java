package fr.drogiland.lefaconneur;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.function.BiConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Ecoute FTB Quests sans en dependre a la compilation (par reflexion) :
 * si FTB Quests change ou disparait, le mod continue de tourner sans planter.
 */
final class Quetes {
    private Quetes() {}

    /** @param surChapitre appele avec (joueur, [titre du chapitre, progression %]) */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void brancher(BiConsumer<ServerPlayer, String[]> surChapitre, BiConsumer<ServerPlayer, String> surPack) {
        try {
            Class chapitre = Class.forName("dev.ftb.mods.ftbquests.api.neoforge.FTBQuestsEvent$ChapterProgress");
            Class fichier = Class.forName("dev.ftb.mods.ftbquests.api.neoforge.FTBQuestsEvent$FileProgress");
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, chapitre,
                    (java.util.function.Consumer<Event>) e -> traiter(e, false, surChapitre, surPack));
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, fichier,
                    (java.util.function.Consumer<Event>) e -> traiter(e, true, surChapitre, surPack));
            LeFaconneur.LOG.info("[LeFaconneur] FTB Quests detecte : chapitres et progression suivis.");
        } catch (Throwable t) {
            LeFaconneur.LOG.warn("[LeFaconneur] FTB Quests introuvable, suivi des quetes desactive ({}).", t.toString());
        }
    }

    private static void traiter(Event e, boolean pack, BiConsumer<ServerPlayer, String[]> surChapitre,
                                BiConsumer<ServerPlayer, String> surPack) {
        try {
            Object data = appel(e, "getEventData");
            if (!"COMPLETED".equals(String.valueOf(appel(data, "type")))) return;
            Object progres = appel(data, "progressData");
            Object objet = appel(progres, "object");
            Object equipe = appel(progres, "teamData");
            Collection<?> membres = (Collection<?>) appel(progres, "onlineMembers");
            String titre = ((Component) appel(objet, "getTitle")).getString();
            String pourcent = "?";
            try {
                Object questFile = appel(objet, "getQuestFile");
                Method m = trouver(equipe.getClass(), "getRelativeProgress");
                pourcent = String.valueOf(m.invoke(equipe, questFile));
            } catch (Throwable ignored) {
            }
            for (Object m : membres) {
                if (!(m instanceof ServerPlayer joueur)) continue;
                if (pack) surPack.accept(joueur, titre);
                else surChapitre.accept(joueur, new String[]{titre, pourcent});
            }
        } catch (Throwable t) {
            LeFaconneur.LOG.debug("[LeFaconneur] Evenement de quete illisible : {}", t.toString());
        }
    }

    private static Object appel(Object cible, String nom) throws Exception {
        Method m = trouver(cible.getClass(), nom);
        m.setAccessible(true);
        return m.invoke(cible);
    }

    private static Method trouver(Class<?> c, String nom) throws NoSuchMethodException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(nom) && (m.getParameterCount() == 0 || nom.equals("getRelativeProgress"))) {
                    if (nom.equals("getRelativeProgress") && m.getParameterCount() != 1) continue;
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        for (Method m : c.getMethods()) if (m.getName().equals(nom)) return m;
        throw new NoSuchMethodException(nom);
    }
}
