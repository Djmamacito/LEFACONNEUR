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
    private String fond = null;
    private String texteTitre = "";
    private boolean images = false;
    private final Map<Integer, Integer> pastilles = new HashMap<>();
    private SimpleContainer contenu;
    private Menu menu;
    private ServerPlayer joueur;
    private int revele = 99;          // rangees d'icones deja apparues (animation d'ouverture)
    private boolean anime = true;
    private Runnable aLaFermeture;
    private String bandeau;

    /** Titre de l'appli dessine sur la carte d'en-tete (rangee 0, cases 1 a 7) : ces cases restent libres. */
    Ecran bandeau(String app) {
        this.bandeau = Glyphes.index(app) >= 0 ? app : null;
        return this;
    }

    Ecran sansAnimation() {
        anime = false;
        return this;
    }

    /** Change le fond dessine (ex. vitrine, roulette). */
    Ecran fond(String f) {
        this.fond = f;
        return this;
    }

    /** Met a jour une case de l'ecran deja ouvert (roulette, compteurs...). */
    void majCase(int case_, ItemStack st) {
        objets.set(case_, st);
        if (contenu != null) {
            contenu.setItem(case_, st);
            if (menu != null) menu.broadcastChanges();
        }
    }

    /** Nouveau texte de titre, renvoye a l'ecran ouvert sans le fermer. */
    void majTitre(String texte) {
        this.texteTitre = texte;
        if (!images) titre = Component.literal(texte);
        retitrer();
    }

    boolean ouvert() {
        return joueur != null && menu != null && joueur.containerMenu == menu;
    }

    /** Renvoie l'ecran avec un nouveau titre (meme fenetre : la souris ne bouge pas). */
    void retitrer() {
        if (!ouvert()) return;
        joueur.connection.send(new net.minecraft.network.protocol.game.ClientboundOpenScreenPacket(menu.containerId,
                MenuType.GENERIC_9x6, composer()));
        menu.sendAllDataToRemote();
    }

    static Ecran nouveau() {
        Ecran e = new Ecran();
        for (int i = 0; i < 54; i++) e.objets.add(ItemStack.EMPTY);
        return e;
    }

    Ecran titre(ServerPlayer p, String fond, String texte) {
        this.images = Telephone.images(p);
        this.fond = fond;
        this.texteTitre = texte;
        titre = Component.literal(texte);
        return this;
    }

    /** Pastille rouge (1 a 9, puis « + ») sur l'icone d'une case. */
    Ecran pastille(int case_, int n) {
        if (n > 0 && case_ >= 0 && case_ < 54) pastilles.put(case_, n);
        return this;
    }

    // --- Calque de texte (v3.8) : texte place sur n'importe quelle ligne des menus ----------------
    /** Jeu de caracteres de la police du pack (meme ordre que polices.JEU_TEXTE). */
    static final String JEU = " !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~"
            + "àâäçéèêëîïôöùûüÿœæÀÂÇÉÈÊËÎÏÔÖÙÛÜŒ€◈•·→←↑↓✦…«»’✔✕♥☆★✆✉⏰";

    private record Txt(int x, int rang, int style, String s, int couleur) {}

    private final List<Txt> textes = new ArrayList<>();
    private int presse = -1;

    static String filtrer(String s, int max) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(cp -> {
            String c = new String(Character.toChars(cp));
            if (cp == 0x2014 || cp == 0x2013) c = "-";
            sb.append(JEU.contains(c) && c.length() == 1 ? c : (Character.isWhitespace(cp) ? " " : ""));
        });
        String r = sb.toString().trim();
        return r.length() > max ? r.substring(0, Math.max(0, max - 1)) + "…" : r;
    }

    /**
     * Texte libre : x en pixels depuis le bord gauche de la grille (case c = 18 * c), rangee 0 a 5,
     * style 0 = petit en haut de la rangee, 1 = petit en bas, 2 = grand.
     */
    Ecran texte(int x, int rang, int style, String s, String couleur, int max) {
        String f = filtrer(s, max);
        if (!f.isEmpty()) textes.add(new Txt(x, rang, style, f, Integer.parseInt(couleur.substring(1), 16)));
        return this;
    }

    Ecran viderTextes() {
        textes.clear();
        return this;
    }

    private static Style police(String nom) {
        return Style.EMPTY.withFont(new net.minecraft.network.chat.FontDescription.Resource(
                Identifier.fromNamespaceAndPath("lefaconneur", nom))).withColor(0xFFFFFF);
    }

    /** Titre final, en calques : fond, bandeau, icones (glissent a l'ouverture), textes, pastilles, puis le titre. */
    private Component composer() {
        if (!images || fond == null) return titre;
        Style gui = police("gui");
        MutableComponent t = Component.empty();
        StringBuilder sb = new StringBuilder("\uF001").append(fond).append("\uF002");
        int image = revele;
        if (bandeau != null && image >= 0) {
            int dx = 18 + (image >= 99 ? 0 : -Math.max(0, 3 - image) * 8);
            sb.append(Glyphes.decale(dx)).append((char) (0xE900 + Glyphes.index(bandeau))).append(Glyphes.decale(-(dx + 125)));
        }
        for (int i = 0; i < 54; i++) {
            int idx = Glyphes.index(glyphe(objets.get(i)));
            if (idx < 0 || i / 9 > image) continue;
            int glisse = image >= 99 ? 0 : Math.max(0, i / 9 + 2 - image) * 6;
            int dx = 18 * (i % 9) + glisse;
            char g = i == presse ? (char) (0xEA00 + (i / 9) * 0x40 + idx) : Glyphes.icone(i / 9, idx);
            sb.append(Glyphes.decale(dx)).append(g).append(Glyphes.decale(-(dx + 17)));
        }
        if (revele >= 99) for (var en : pastilles.entrySet()) {
            int i = en.getKey();
            int dx = 18 * (i % 9) + 9;
            sb.append(Glyphes.decale(dx)).append(Glyphes.badge(i / 9, en.getValue())).append(Glyphes.decale(-(dx + 11)));
        }
        t.append(Component.literal(sb.toString()).withStyle(gui));
        for (Txt x : textes) {
            if (x.rang() > image) continue;
            int adv = x.style() == 2 ? 8 : 5;
            String f = x.style() == 2 ? "g" + x.rang() : "t" + x.rang() + (x.style() == 0 ? "a" : "b");
            int dx = x.x() + (image >= 99 ? 0 : Math.max(0, x.rang() + 2 - image) * 6);
            t.append(Component.literal(Glyphes.decale(dx)).withStyle(gui));
            t.append(Component.literal(x.s()).withStyle(police(f).withColor(x.couleur())));
            t.append(Component.literal(Glyphes.decale(-(dx + x.s().codePointCount(0, x.s().length()) * adv))).withStyle(gui));
        }
        t.append(Component.literal(texteTitre).withStyle(Style.EMPTY.withColor(0xEDE6D6)));
        return t;
    }

    static String glyphe(ItemStack st) {
        if (st == null || st.isEmpty()) return null;
        net.minecraft.world.item.component.CustomData d = st.get(DataComponents.CUSTOM_DATA);
        if (d == null) return null;
        String g = d.copyTag().getStringOr("lf_glyphe", "");
        return g.isEmpty() ? null : g;
    }

    Ecran poser(int case_, ItemStack objet, Consumer<Clic> action) {
        if (case_ < 0 || case_ >= 54) return this;
        objets.set(case_, objet);
        if (action != null) actions.put(case_, action);
        return this;
    }

    /** Zone cliquable de plusieurs cases (carte, bouton large) : cases invisibles avec la meme infobulle. */
    Ecran zone(int de, int a, ItemStack infobulle, Consumer<Clic> action) {
        for (int c = de; c <= a; c++) {
            ItemStack st = infobulle.copy();
            if (images || c != de) st.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("minecraft", "air"));
            st.remove(DataComponents.CUSTOM_DATA);
            poser(c, st, action);
        }
        return this;
    }

    /** Raccourci : une case qui lance une action du telephone. */
    Ecran action(int case_, ItemStack objet, String action, String payload) {
        return poser(case_, objet, c -> LeFaconneur.executerAction(c.joueur(), action, payload == null ? null : StringTag.valueOf(payload)));
    }

    void ouvrir(ServerPlayer p) {
        contenu = new SimpleContainer(54);
        for (int i = 0; i < 54; i++) contenu.setItem(i, objets.get(i));
        joueur = p;
        Ecran moi = this;
        boolean animer = anime && images;
        revele = animer ? -1 : 99;
        Component t = composer();
        p.openMenu(new SimpleMenuProvider((id, inv, j) -> {
            menu = new Menu(id, inv, contenu, moi);
            return menu;
        }, t));
        if (animer) {
            // Ouverture animee : les rangees d'icones apparaissent de haut en bas, puis les pastilles
            for (int f = 0; f <= 8; f++) {
                final int ff = f;
                Telephone.plus_tard(40L * (f + 1), () -> {
                    revele = ff == 8 ? 99 : ff;
                    retitrer();
                });
            }
            Telephone.bip(p, "minecraft:block.amethyst_block.step", 1.6);
        }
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
            if (ecran.images && Glyphes.index(glyphe(ecran.objets.get(case_))) >= 0) {
                ecran.presse = case_;
                ecran.retitrer();
                Telephone.plus_tard(120, () -> {
                    if (ecran.presse == case_) {
                        ecran.presse = -1;
                        ecran.retitrer();
                    }
                });
            }
            Telephone.bip(sp, "minecraft:ui.button.click", 1.5);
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

        @Override
        public void removed(Player joueur) {
            super.removed(joueur);
            if (ecran.aLaFermeture != null && ecran.joueur != null && ecran.joueur.containerMenu == this) ecran.aLaFermeture.run();
        }
    }

    // --- Fabrication des icones ---------------------------------------------------------------
    /** Icone d'appli : avec le pack, l'icone dessinee (papier + modele) ; sans, un objet vanilla reconnaissable. */
    static ItemStack icone(ServerPlayer p, String app, String nom, String couleur, String... lore) {
        ItemStack st = Telephone.images(p) && Glyphes.index(app) >= 0 ? invisible(app) : new ItemStack(vanilla(app));
        return nommer(st, nom, couleur, lore);
    }

    /** Bouton d'interface (verrou, retour, ajouter...) : glyphe avec le pack, objet vanilla sinon. */
    static ItemStack controle(ServerPlayer p, String glyphe, net.minecraft.world.item.Item repli, String nom, String couleur,
                              String... lore) {
        ItemStack st = Telephone.images(p) && Glyphes.index(glyphe) >= 0 ? invisible(glyphe) : new ItemStack(repli);
        return nommer(st, nom, couleur, lore);
    }

    /** Objet sans modele (rien a l'ecran, l'infobulle reste) : le glyphe du titre se voit a travers. */
    static ItemStack invisible(String glyphe) {
        ItemStack st = new ItemStack(Items.PAPER);
        st.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("minecraft", "air"));
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("lf_glyphe", glyphe);
        st.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        return st;
    }

    /** Garde le nom de l'objet et ajoute des lignes d'infobulle (objets reels : Marche, roulette). */
    static ItemStack annoter(ItemStack st, String... lore) {
        st = st.copy();
        List<Component> lignes = new ArrayList<>();
        ItemLore deja = st.get(DataComponents.LORE);
        if (deja != null) lignes.addAll(deja.lines());
        for (String l : lore) {
            if (l == null || l.isEmpty()) continue;
            for (String m : couper(l, 38)) lignes.add(Component.literal(m).withStyle(Style.EMPTY.withItalic(false).withColor(0xA39BAE)));
        }
        st.set(DataComponents.LORE, new ItemLore(lignes));
        return st;
    }

    /** Objet vanilla en quantite (ex. 16 emeraudes), nomme. */
    static ItemStack pile(net.minecraft.world.item.Item item, int n, String nom, String couleur, String... lore) {
        ItemStack st = nommer(new ItemStack(item), nom, couleur, lore);
        st.setCount(Math.max(1, Math.min(99, n)));
        st.set(DataComponents.MAX_STACK_SIZE, 99);
        return st;
    }

    /**
     * Choix d'un montant au cadran (+1, +10, +100, +1000), sans clavier ; le titre se met a jour en direct.
     */
    static void montant(ServerPlayer p, String titre, ItemStack vedette, int depart, String unite,
                        java.util.function.IntConsumer valider, Runnable annuler) {
        int[] v = {Math.max(0, depart)};
        Ecran e = nouveau().titre(p, Apps.fondVitrine(p), "  " + titre + " : " + v[0] + " " + unite);
        e.poser(13, vedette, null);
        int[] pas = {1, 10, 100, 1000};
        for (int i = 0; i < 4; i++) {
            final int d = pas[i];
            e.poser(28 + i, pile(net.minecraft.world.item.Items.LIME_DYE, Math.min(64, d), "+" + d, "#7BD88F"), c -> {
                v[0] = Math.min(1_000_000, v[0] + (c.maj() ? d * 10 : d));
                Telephone.bip(c.joueur(), "minecraft:block.note_block.hat", 1.4);
            });
            e.poser(37 + i, pile(net.minecraft.world.item.Items.RED_DYE, Math.min(64, d), "-" + d, "#E07A7A"), c -> {
                v[0] = Math.max(0, v[0] - (c.maj() ? d * 10 : d));
                Telephone.bip(c.joueur(), "minecraft:block.note_block.hat", 0.9);
            });
        }
        e.poser(33, controle(p, "ok", net.minecraft.world.item.Items.LIME_CONCRETE, "✔ Valider", "#7BD88F",
                "Maj + clic sur un chiffre : x10"), c -> {
            if (v[0] <= 0) {
                Telephone.bip(c.joueur(), "minecraft:block.note_block.bass", 0.6);
                return;
            }
            valider.accept(v[0]);
        });
        e.poser(42, controle(p, "actualiser", net.minecraft.world.item.Items.SUNFLOWER, "↺ Remettre à zéro", IVOIRE_HEX), c -> v[0] = 0);
        e.poser(45, controle(p, "retour", net.minecraft.world.item.Items.ARROW, "◁ Annuler", IVOIRE_HEX), c -> annuler.run());
        // apres chaque clic : titre a jour
        Map<Integer, Consumer<Clic>> avant = new HashMap<>(e.actions);
        for (var en : avant.entrySet()) {
            Consumer<Clic> a = en.getValue();
            e.actions.put(en.getKey(), c -> {
                a.accept(c);
                e.majTitre("  " + titre + " : " + v[0] + " " + unite);
            });
        }
        e.ouvrir(p);
    }

    static final String IVOIRE_HEX = "#EDE6D6";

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
            case "marche" -> Items.BARREL;
            case "fiche" -> Items.NAME_TAG;
            case "page", "info" -> Items.BOOK;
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
            default -> Items.BOOK; // jamais de papier : le pack le redefinit (damier sur certains PC)
        };
    }
}
