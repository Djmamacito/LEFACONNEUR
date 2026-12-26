package fr.drogiland.lefaconneur;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;

/**
 * « Vrais menus » du telephone : un inventaire 9 x 6 dont le fond est dessine par le pack (un glyphe
 * de 176 x 222 place dans le titre). Les icones sont des objets ; un clic lance une action du telephone.
 * Sans le pack : le meme inventaire, avec des objets vanilla reconnaissables a la place des icones.
 */
final class Ecran {
    private Ecran() {}

    /** Un clic : gauche ou droit, avec ou sans Maj. */
    record Clic(ServerPlayer joueur, boolean droit, boolean maj) {}

    private final List<ItemStack> objets = new ArrayList<>();
    private final Map<Integer, Consumer<Clic>> actions = new HashMap<>();
    private Component titre = Component.literal("");

    static Ecran nouveau() {
        Ecran e = new Ecran();
        for (int i = 0; i < 54; i++) e.objets.add(ItemStack.EMPTY);
        return e;
    }

    Ecran titre(ServerPlayer p, String fond, String texte) {
        if (Telephone.images(p)) {
            MutableComponent t = Component.literal("\uF001" + fond + "\uF002")
                    .withStyle(Style.EMPTY.withFont(new net.minecraft.network.chat.FontDescription.Resource(
                            Identifier.fromNamespaceAndPath("lefaconneur", "gui"))).withColor(0xFFFFFF));
            t.append(Component.literal(texte).withStyle(Style.EMPTY.withColor(0xEDE6D6)));
            titre = t;
        } else {
            titre = Component.literal(texte);
        }
        return this;
    }

    Ecran poser(int case_, ItemStack objet, Consumer<Clic> action) {
        if (case_ < 0 || case_ >= 54) return this;
        objets.set(case_, objet);
        if (action != null) actions.put(case_, action);
        return this;
    }

    /** Raccourci : une case qui lance une action du telephone. */
    Ecran action(int case_, ItemStack objet, String action, String payload) {
        return poser(case_, objet, c -> Telephone.action(c.joueur(), action, payload == null ? null : StringTag.valueOf(payload)));
    }

    void ouvrir(ServerPlayer p) {
        SimpleContainer contenu = new SimpleContainer(54);
        for (int i = 0; i < 54; i++) contenu.setItem(i, objets.get(i));
        Ecran moi = this;
        p.openMenu(new SimpleMenuProvider((id, inv, joueur) -> new Menu(id, inv, contenu, moi), titre));
    }

    /** Le menu : rien ne bouge, chaque clic est redirige vers l'action de la case. */
    static final class Menu extends ChestMenu {
        private final Ecran ecran;

        Menu(int id, Inventory inv, SimpleContainer contenu, Ecran ecran) {
            super(MenuType.GENERIC_9x6, id, inv, contenu, 6);
            this.ecran = ecran;
        }

        @Override
        public void clicked(int case_, int bouton, ContainerInput entree, Player joueur) {
            this.sendAllDataToRemote();
            if (!(joueur instanceof ServerPlayer sp) || case_ < 0 || case_ >= 54) return;
            Consumer<Clic> a = ecran.actions.get(case_);
            if (a == null) return;
            boolean maj = entree == ContainerInput.QUICK_MOVE;
            LeFaconneur.serveur.execute(() -> {
                try {
                    a.accept(new Clic(sp, bouton == 1, maj));
                } catch (Exception e) {
                    LeFaconneur.LOG.warn("[LeFaconneur] Clic d'ecran : {}", e.toString());
                }
            });
        }

        @Override
        public ItemStack quickMoveStack(Player joueur, int case_) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player joueur) {
            return true;
        }
    }

    // --- Fabrication des icones ---------------------------------------------------------------
    /** Icone d'appli : avec le pack, l'icone dessinee (papier + modele) ; sans, un objet vanilla reconnaissable. */
    static ItemStack icone(ServerPlayer p, String app, String nom, String couleur, String... lore) {
        ItemStack st;
        if (Telephone.images(p)) {
            st = new ItemStack(Items.PAPER);
            st.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of("lefaconneur:app_" + app), List.of()));
        } else {
            st = new ItemStack(vanilla(app));
        }
        return nommer(st, nom, couleur, lore);
    }

    static ItemStack tete(String pseudo, String nom, String couleur, String... lore) {
        ItemStack st = new ItemStack(Items.PLAYER_HEAD);
        if (pseudo != null && pseudo.matches("[A-Za-z0-9_]{1,16}")) {
            try {
                st.set(DataComponents.PROFILE, ResolvableProfile.createUnresolved(pseudo));
            } catch (Exception ignored) {
            }
        }
        return nommer(st, nom, couleur, lore);
    }

    static ItemStack objet(net.minecraft.world.item.Item item, String nom, String couleur, String... lore) {
        return nommer(new ItemStack(item), nom, couleur, lore);
    }

    static ItemStack nommer(ItemStack st, String nom, String couleur, String... lore) {
        st.set(DataComponents.CUSTOM_NAME, Component.literal(nom).withStyle(Style.EMPTY.withItalic(false)
                .withColor(Integer.parseInt(couleur.substring(1), 16))));
        List<Component> lignes = new ArrayList<>();
        for (String l : lore) {
            for (String morceau : couper(l, 38)) {
                lignes.add(Component.literal(morceau).withStyle(Style.EMPTY.withItalic(false).withColor(0xA39BAE)));
            }
        }
        if (!lignes.isEmpty()) st.set(DataComponents.LORE, new ItemLore(lignes));
        st.set(DataComponents.MAX_STACK_SIZE, 64);
        return st;
    }

    /** Coupe un texte en lignes d'infobulle. Une ligne qui commence par « §a » etc. n'est pas traitee : texte brut. */
    static List<String> couper(String texte, int largeur) {
        List<String> r = new ArrayList<>();
        for (String para : texte.split("\n")) {
            StringBuilder l = new StringBuilder();
            for (String mot : para.split(" ")) {
                if (l.length() + mot.length() + 1 > largeur && l.length() > 0) {
                    r.add(l.toString());
                    l.setLength(0);
                }
                if (l.length() > 0) l.append(' ');
                l.append(mot);
            }
            r.add(l.toString());
        }
        return r;
    }

    static net.minecraft.world.item.Item vanilla(String app) {
        return switch (app) {
            case "fil" -> Items.WRITABLE_BOOK;
            case "messages" -> Items.FEATHER;
            case "appels" -> Items.BELL;
            case "contacts" -> Items.PLAYER_HEAD;
            case "notifs" -> Items.GLOW_INK_SAC;
            case "coffre" -> Items.CHEST;
            case "grimoire" -> Items.ENCHANTED_BOOK;
            case "classement" -> Items.GOLD_INGOT;
            case "defi" -> Items.IRON_SWORD;
            case "succes" -> Items.NETHER_STAR;
            case "radio" -> Items.JUKEBOX;
            case "des" -> Items.BONE;
            case "boussole" -> Items.COMPASS;
            case "repere" -> Items.FILLED_MAP;
            case "votes" -> Items.LECTERN;
            case "statut" -> Items.ENDER_EYE;
            case "television" -> Items.PAINTING;
            case "reglages" -> Items.COMPARATOR;
            case "contenus" -> Items.BUNDLE;
            case "theme" -> Items.AMETHYST_SHARD;
            case "photo" -> Items.SPYGLASS;
            case "banque" -> Items.EMERALD;
            case "agenda" -> Items.CLOCK;
            case "repondeur" -> Items.NOTE_BLOCK;
            default -> Items.PAPER;
        };
    }
}
