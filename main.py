"""LeFaçonneur — bot Discord de Drogiland. Étape 2 : fiches, grades, Grimoire, Marché,
Convocations, Chambre noire et porte de liaison pour le serveur Minecraft."""
import json
import logging
import secrets
from pathlib import Path

import discord
import aiohttp
from aiohttp import web
from discord import app_commands

import db

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")
log = logging.getLogger("lefaconneur")

ICI = Path(__file__).parent
CONFIG_PATH = ICI / "config.json"
CONFIG = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
_avant = dict(CONFIG)
CONFIG.setdefault("grand_maitre_id", 0)
CONFIG.setdefault("link_port", 9025)
if not CONFIG.get("link_secret"):
    CONFIG["link_secret"] = secrets.token_urlsafe(32)
    log.info("Secret de liaison créé et enregistré dans config.json.")
if CONFIG != _avant:
    CONFIG_PATH.write_text(json.dumps(CONFIG, indent=2, ensure_ascii=False), encoding="utf-8")
CATALOGUE = json.loads((ICI / "catalogue.json").read_text(encoding="utf-8"))

# --- Charte -----------------------------------------------------------------
OR = discord.Color.from_str("#D8B66A")
CUIVRE = discord.Color.from_str("#C9824A")
ARCANE = discord.Color.from_str("#A78BFA")
PIERRE = discord.Color.from_str("#A39BAE")

GRADES = [
    "Apprenti de la Première Pierre",
    "Compagnon du Compas d'Airain",
    "Maître de l'Équerre Flamboyante",
    "Grand Architecte des Engrenages Sacrés",
    "Gardien Sublime de l'Œil Ardent",
    "Souverain Prince des Mondes Forgés",
    "Très Illustre Grand Façonneur de l'Univers",
]
ROMAINS = ["I", "II", "III", "IV", "V", "VI", "VII"]
COULEUR_GRADE = [PIERRE, PIERRE, CUIVRE, CUIVRE, ARCANE, OR, OR]

FIL_GRIMOIRE, FIL_MARCHE, FIL_CONVOC, FIL_GALERIE = (
    "📜 Le Grimoire", "⚖️ Le Marché", "🏛️ Convocations", "📷 Chambre noire")
FILS = [FIL_GRIMOIRE, FIL_MARCHE, FIL_CONVOC, FIL_GALERIE]
TYPES = {"race": "Race", "ordre": "Ordre", "croyance": "Croyance"}
AFFINITES = [(100, "Tech pure"), (75, "Tech dominante"), (50, "Équilibre tech et magie"),
             (25, "Magie dominante"), (0, "Magie pure")]
AUCUNE_MENTION = discord.AllowedMentions.none()
MENTION_MEMBRES = discord.AllowedMentions(users=True, roles=False, everyone=False)

intents = discord.Intents.default()
intents.message_content = True
intents.members = True


# --- Outils -----------------------------------------------------------------
def salon_principal() -> discord.TextChannel | None:
    salon = bot.get_channel(CONFIG["channel_id"])
    return salon if isinstance(salon, discord.TextChannel) else None


async def fil(nom: str) -> discord.Thread:
    salon = salon_principal()
    for t in salon.threads:
        if t.name == nom:
            return t
    async for t in salon.archived_threads(limit=100):
        if t.name == nom:
            await t.edit(archived=False)
            return t
    return await salon.create_thread(name=nom, type=discord.ChannelType.public_thread,
                                     auto_archive_duration=10080)


def grand_maitre_id() -> int:
    if CONFIG.get("grand_maitre_id"):
        return CONFIG["grand_maitre_id"]
    guild = bot.get_guild(CONFIG["guild_id"])
    return guild.owner_id if guild else 0


def carte_fiche(membre: discord.abc.User, f) -> discord.Embed:
    g = max(1, min(7, f["grade"])) - 1
    titre = f["nom"] or membre.display_name
    desc = f"**{ROMAINS[g]} · {GRADES[g]}**"
    if f["metier"]:
        desc += f"\n{f['metier']}"
    e = discord.Embed(title=titre, description=desc, color=COULEUR_GRADE[g])
    e.set_author(name="Fiche de l'Atelier", icon_url=membre.display_avatar.url)
    e.add_field(name="Race", value=f["race"] or "—")
    e.add_field(name="Ordre", value=f["ordre"] or "—")
    e.add_field(name="Croyance", value=f["croyance"] or "—")
    e.add_field(name="Affinité", value=f"Tech {f['tech']} · Magie {100 - f['tech']}")
    e.add_field(name="Traits", value=f["traits"] or "—")
    e.add_field(name="Devise", value=f"*« {f['devise']} »*" if f["devise"] else "—")
    if f["histoire"]:
        e.add_field(name="Histoire & objectif", value=f["histoire"][:1024], inline=False)
    photos = db.q1("SELECT COUNT(*) AS n FROM galerie WHERE auteur_id = ?", membre.id)["n"]
    if f["mc_pseudo"]:
        e.set_thumbnail(url=f"https://mc-heads.net/body/{f['mc_pseudo']}/right")
        e.set_footer(text=f"Joueur : {f['mc_pseudo']} · {photos} portrait(s) en Chambre noire")
    else:
        e.set_footer(text=f"Compte Minecraft non lié (/lier) · {photos} portrait(s)")
    return e


def options_catalogue(type_: str, actuel: str) -> list[discord.SelectOption]:
    noms = CATALOGUE[type_]["drogiland"] + CATALOGUE[type_]["fiction"]
    noms += [r["nom"] for r in db.q("SELECT nom FROM creations WHERE type = ? AND statut = 'ok'", type_)]
    opts = [discord.SelectOption(label=n[:100], value=n[:100], default=(n == actuel)) for n in noms[:24]]
    opts.append(discord.SelectOption(label="Forger le mien…", value="__forger__", emoji="⚒️"))
    return opts


# --- Fiche : création et édition ---------------------------------------------
class ChoixCatalogue(discord.ui.Select):
    def __init__(self, type_: str, actuel: str):
        super().__init__(placeholder=f"{TYPES[type_]} : {actuel or 'à choisir'}"[:150],
                         options=options_catalogue(type_, actuel))
        self.type_ = type_

    async def callback(self, interaction: discord.Interaction):
        choix = self.values[0]
        if choix == "__forger__":
            await interaction.response.send_modal(ForgeModal(self.type_))
            return
        db.maj_fiche(interaction.user.id, **{self.type_: choix})
        await interaction.response.edit_message(view=FicheView(interaction.user.id))


class ChoixAffinite(discord.ui.Select):
    def __init__(self, actuel: int):
        super().__init__(placeholder="Affinité tech / magie", options=[
            discord.SelectOption(label=f"{nom} (Tech {t} · Magie {100 - t})", value=str(t),
                                 default=(t == actuel)) for t, nom in AFFINITES])

    async def callback(self, interaction: discord.Interaction):
        db.maj_fiche(interaction.user.id, tech=int(self.values[0]))
        await interaction.response.edit_message(view=FicheView(interaction.user.id))


class FicheView(discord.ui.View):
    def __init__(self, user_id: int):
        super().__init__(timeout=900)
        f = db.fiche(user_id)
        for type_ in TYPES:
            self.add_item(ChoixCatalogue(type_, f[type_]))
        self.add_item(ChoixAffinite(f["tech"]))

    @discord.ui.button(label="Écrire mon histoire", style=discord.ButtonStyle.secondary, row=4)
    async def histoire(self, interaction: discord.Interaction, _):
        await interaction.response.send_modal(HistoireModal(interaction.user.id))

    @discord.ui.button(label="Sceller ma fiche", style=discord.ButtonStyle.success, row=4)
    async def sceller(self, interaction: discord.Interaction, _):
        f = db.fiche(interaction.user.id)
        await interaction.response.edit_message(content="Ta fiche est scellée.", embed=None, view=None)
        await salon_principal().send(content=f"**Le Grimoire s'ouvre** · {interaction.user.mention} a scellé sa fiche.",
                                     embed=carte_fiche(interaction.user, f), allowed_mentions=AUCUNE_MENTION)


class HistoireModal(discord.ui.Modal, title="Ton personnage"):
    def __init__(self, user_id: int):
        super().__init__()
        f = db.fiche(user_id)
        self.nom = discord.ui.TextInput(label="Nom du personnage", default=f["nom"], max_length=60)
        self.metier = discord.ui.TextInput(label="Métier", default=f["metier"], max_length=60, required=False)
        self.traits = discord.ui.TextInput(label="Traits de caractère", default=f["traits"], max_length=100, required=False)
        self.devise = discord.ui.TextInput(label="Devise", default=f["devise"], max_length=100, required=False)
        self.histoire = discord.ui.TextInput(label="Histoire et objectif", style=discord.TextStyle.paragraph,
                                             default=f["histoire"], max_length=1000, required=False)
        for champ in (self.nom, self.metier, self.traits, self.devise, self.histoire):
            self.add_item(champ)

    async def on_submit(self, interaction: discord.Interaction):
        db.maj_fiche(interaction.user.id, nom=self.nom.value, metier=self.metier.value,
                     traits=self.traits.value, devise=self.devise.value, histoire=self.histoire.value)
        await interaction.response.send_message("Ton histoire est gravée. Pense à sceller ta fiche.", ephemeral=True)


class ForgeModal(discord.ui.Modal):
    def __init__(self, type_: str):
        super().__init__(title=f"Forger : {TYPES[type_].lower()}")
        self.type_ = type_
        self.nom = discord.ui.TextInput(label="Nom", max_length=60)
        self.description = discord.ui.TextInput(label="Description", style=discord.TextStyle.paragraph, max_length=400)
        self.add_item(self.nom)
        self.add_item(self.description)

    async def on_submit(self, interaction: discord.Interaction):
        cid = db.ex("INSERT INTO creations (type, nom, description, auteur_id) VALUES (?, ?, ?, ?)",
                    self.type_, self.nom.value, self.description.value, interaction.user.id)
        db.maj_fiche(interaction.user.id, **{self.type_: f"{self.nom.value} (en attente)"})
        e = discord.Embed(title=f"Nouvelle création : {TYPES[self.type_].lower()}",
                          description=f"**{self.nom.value}**\n{self.description.value}", color=OR)
        e.set_footer(text=f"Forgée par {interaction.user.display_name}")
        vue = discord.ui.View(timeout=None)
        vue.add_item(BoutonCreation(cid, "ok"))
        vue.add_item(BoutonCreation(cid, "non"))
        gm = await bot.fetch_user(grand_maitre_id())
        try:
            await gm.send(embed=e, view=vue)
        except discord.Forbidden:
            await salon_principal().send(content=f"<@{gm.id}>, une création attend ton jugement.",
                                         embed=e, view=vue, allowed_mentions=MENTION_MEMBRES)
        await interaction.response.send_message(
            "Ta création est soumise au Grand Maître. Elle rejoindra ta fiche dès sa validation.", ephemeral=True)


class BoutonCreation(discord.ui.DynamicItem[discord.ui.Button], template=r"creation:(?P<cid>\d+):(?P<act>ok|non)"):
    def __init__(self, cid: int, act: str):
        super().__init__(discord.ui.Button(
            label="Valider" if act == "ok" else "Refuser",
            style=discord.ButtonStyle.success if act == "ok" else discord.ButtonStyle.danger,
            custom_id=f"creation:{cid}:{act}"))
        self.cid, self.act = cid, act

    @classmethod
    async def from_custom_id(cls, interaction, item, match):
        return cls(int(match["cid"]), match["act"])

    async def callback(self, interaction: discord.Interaction):
        if interaction.user.id != grand_maitre_id():
            await interaction.response.send_message("Seul le Grand Maître peut juger.", ephemeral=True)
            return
        c = db.q1("SELECT * FROM creations WHERE id = ?", self.cid)
        if not c or c["statut"] != "attente":
            await interaction.response.send_message("Déjà jugée.", ephemeral=True)
            return
        if self.act == "ok":
            db.ex("UPDATE creations SET statut = 'ok' WHERE id = ?", self.cid)
            db.maj_fiche(c["auteur_id"], **{c["type"]: c["nom"]})
            e = discord.Embed(title=f"Une nouvelle {TYPES[c['type']].lower()} est née : {c['nom']}",
                              description=c["description"], color=OR)
            e.set_footer(text="Désormais ouverte à tous les Frères et Sœurs de l'Atelier")
            await salon_principal().send(content=f"Forgée par <@{c['auteur_id']}>", embed=e,
                                         allowed_mentions=AUCUNE_MENTION)
            resultat = "Validée ✅"
        else:
            db.ex("UPDATE creations SET statut = 'non' WHERE id = ?", self.cid)
            db.maj_fiche(c["auteur_id"], **{c["type"]: ""})
            resultat = "Refusée ❌"
        await interaction.response.edit_message(content=resultat, view=None)


# --- Grimoire, Marché, Convocations ------------------------------------------
class BoutonInteret(discord.ui.DynamicItem[discord.ui.Button], template=r"interet:(?P<aid>\d+)"):
    def __init__(self, aid: int, label: str = "Je suis intéressé"):
        super().__init__(discord.ui.Button(label=label, style=discord.ButtonStyle.primary,
                                           custom_id=f"interet:{aid}"))
        self.aid = aid

    @classmethod
    async def from_custom_id(cls, interaction, item, match):
        return cls(int(match["aid"]), item.label)

    async def callback(self, interaction: discord.Interaction):
        a = db.q1("SELECT * FROM annonces WHERE id = ?", self.aid)
        if not a:
            await interaction.response.send_message("Annonce introuvable.", ephemeral=True)
            return
        verbe = "veut conclure le pacte" if a["type"] == "offre" else "est intéressé"
        auteur = f"<@{a['auteur_id']}>" if a["auteur_id"] else f"**{a['auteur_nom']}**"
        await interaction.response.send_message("Le message est transmis.", ephemeral=True)
        await interaction.channel.send(f"{interaction.user.mention} {verbe} · « {a['titre']} » de {auteur}",
                                       allowed_mentions=MENTION_MEMBRES)
        if not a["auteur_id"] and a["auteur_nom"]:
            await diffuser({"type": "message_joueur", "player": a["auteur_nom"],
                            "text": f"{interaction.user.display_name} {verbe} par « {a['titre']} » (voir Discord)."})


def nom_auteur(user: discord.abc.User | None, pseudo: str = "") -> str:
    if user is not None:
        return db.fiche(user.id)["nom"] or user.display_name
    f = db.fiche_par_pseudo(pseudo) if pseudo else None
    return (f["nom"] if f and f["nom"] else pseudo) or "?"


async def publier_annonce(type_: str, auteur_id: int, auteur_nom: str, icone: str | None,
                          titre: str, contenu: str, propose: str = "", demande: str = "", depuis_jeu: bool = False):
    aid = db.ex("INSERT INTO annonces (type, auteur_id, titre, contenu, auteur_nom) VALUES (?, ?, ?, ?, ?)",
                type_, auteur_id, titre, contenu, auteur_nom)
    vue = discord.ui.View(timeout=None)
    origine = " · scellée en jeu" if depuis_jeu else ""
    if type_ == "offre":
        e = discord.Embed(description=contenu or None, color=CUIVRE)
        e.set_author(name=f"Le Marché · offre de {auteur_nom}{origine}", icon_url=icone)
        e.add_field(name="Propose", value=propose)
        e.add_field(name="Demande", value=demande)
        vue.add_item(BoutonInteret(aid, "Conclure le pacte"))
        salon, lieu = await fil(FIL_MARCHE), "Marché"
    else:
        e = discord.Embed(title=titre, description=contenu, color=OR)
        e.set_author(name=f"Le Grimoire · annonce{origine}", icon_url=icone)
        e.set_footer(text=f"Scellée par {auteur_nom}")
        vue.add_item(BoutonInteret(aid))
        salon, lieu = await fil(FIL_GRIMOIRE), "Grimoire"
    msg = await salon.send(embed=e, view=vue)
    await diffuser({"type": "annonce_publiee", "lieu": lieu, "auteur": auteur_nom, "titre": titre})
    return msg


class AnnonceModal(discord.ui.Modal, title="Sceller une annonce"):
    titre = discord.ui.TextInput(label="Titre", max_length=100)
    contenu = discord.ui.TextInput(label="Message", style=discord.TextStyle.paragraph, max_length=1500)

    async def on_submit(self, interaction: discord.Interaction):
        msg = await publier_annonce("annonce", interaction.user.id, nom_auteur(interaction.user),
                                    interaction.user.display_avatar.url, self.titre.value, self.contenu.value)
        await interaction.response.send_message(f"Annonce scellée : {msg.jump_url}", ephemeral=True)


class OffreModal(discord.ui.Modal, title="Offre au Marché"):
    propose = discord.ui.TextInput(label="Je propose", max_length=150)
    demande = discord.ui.TextInput(label="Je demande", max_length=150)
    details = discord.ui.TextInput(label="Détails (facultatif)", style=discord.TextStyle.paragraph,
                                   max_length=500, required=False)

    async def on_submit(self, interaction: discord.Interaction):
        titre = f"{self.propose.value} contre {self.demande.value}"[:200]
        msg = await publier_annonce("offre", interaction.user.id, nom_auteur(interaction.user),
                                    interaction.user.display_avatar.url, titre, self.details.value,
                                    self.propose.value, self.demande.value)
        await interaction.response.send_message(f"Offre publiée : {msg.jump_url}", ephemeral=True)


def carte_convocation(cid: int) -> discord.Embed:
    c = db.q1("SELECT * FROM convocations WHERE id = ?", cid)
    e = discord.Embed(title=c["titre"], description=c["details"] or None, color=ARCANE)
    e.set_author(name=f"Convocation · {c['quand']}")
    for choix, nom in (("oui", "Présents"), ("peut", "Peut-être"), ("non", "Absents")):
        ids = [r["user_id"] for r in db.q("SELECT user_id FROM rsvp WHERE conv_id = ? AND choix = ?", cid, choix)]
        e.add_field(name=f"{nom} · {len(ids)}", value=" ".join(f"<@{i}>" for i in ids)[:1024] or "—")
    e.set_footer(text=f"Proposée par {c['auteur_nom'] or 'un Frère de l’Atelier'}")
    return e


class BoutonRsvp(discord.ui.DynamicItem[discord.ui.Button], template=r"rsvp:(?P<cid>\d+):(?P<choix>oui|peut|non)"):
    LABELS = {"oui": ("Présent", discord.ButtonStyle.success), "peut": ("Peut-être", discord.ButtonStyle.secondary),
              "non": ("Absent", discord.ButtonStyle.secondary)}

    def __init__(self, cid: int, choix: str):
        label, style = self.LABELS[choix]
        super().__init__(discord.ui.Button(label=label, style=style, custom_id=f"rsvp:{cid}:{choix}"))
        self.cid, self.choix = cid, choix

    @classmethod
    async def from_custom_id(cls, interaction, item, match):
        return cls(int(match["cid"]), match["choix"])

    async def callback(self, interaction: discord.Interaction):
        db.ex("INSERT OR REPLACE INTO rsvp (conv_id, user_id, choix) VALUES (?, ?, ?)",
              self.cid, interaction.user.id, self.choix)
        await interaction.response.edit_message(embed=carte_convocation(self.cid))


def vue_convocation(cid: int) -> discord.ui.View:
    vue = discord.ui.View(timeout=None)
    for choix in ("oui", "peut", "non"):
        vue.add_item(BoutonRsvp(cid, choix))
    return vue


async def publier_convocation(auteur_id: int, auteur_nom: str, titre: str, quand: str, details: str):
    cid = db.ex("INSERT INTO convocations (auteur_id, titre, quand, details, auteur_nom) VALUES (?, ?, ?, ?, ?)",
                auteur_id, titre, quand, details, auteur_nom)
    msg = await (await fil(FIL_CONVOC)).send(embed=carte_convocation(cid), view=vue_convocation(cid))
    db.ex("UPDATE convocations SET message_id = ? WHERE id = ?", msg.id, cid)
    await diffuser({"type": "annonce_publiee", "lieu": "Convocation", "auteur": auteur_nom, "titre": f"{titre} · {quand}"})
    return msg


async def maj_convocation(cid: int):
    c = db.q1("SELECT message_id FROM convocations WHERE id = ?", cid)
    if c and c["message_id"]:
        try:
            msg = await (await fil(FIL_CONVOC)).fetch_message(c["message_id"])
            await msg.edit(embed=carte_convocation(cid))
        except discord.HTTPException:
            pass


class ConvocationModal(discord.ui.Modal, title="Convoquer l'Atelier"):
    titre = discord.ui.TextInput(label="Titre", max_length=100, placeholder="Tenue de ce soir")
    quand = discord.ui.TextInput(label="Quand", max_length=60, placeholder="Ce soir 21h")
    details = discord.ui.TextInput(label="Détails (facultatif)", style=discord.TextStyle.paragraph,
                                   max_length=800, required=False)

    async def on_submit(self, interaction: discord.Interaction):
        msg = await publier_convocation(interaction.user.id, nom_auteur(interaction.user),
                                        self.titre.value, self.quand.value, self.details.value)
        await interaction.response.send_message(f"Convocation envoyée : {msg.jump_url}", ephemeral=True)


# --- Chambre noire ------------------------------------------------------------
class BoutonVote(discord.ui.DynamicItem[discord.ui.Button], template=r"vote:(?P<gid>\d+)"):
    def __init__(self, gid: int, n: int = 0):
        super().__init__(discord.ui.Button(label=f"Voter · {n}", style=discord.ButtonStyle.secondary,
                                           custom_id=f"vote:{gid}"))
        self.gid = gid

    @classmethod
    async def from_custom_id(cls, interaction, item, match):
        return cls(int(match["gid"]))

    async def callback(self, interaction: discord.Interaction):
        deja = db.q1("SELECT 1 FROM votes WHERE galerie_id = ? AND user_id = ?", self.gid, interaction.user.id)
        if deja:
            db.ex("DELETE FROM votes WHERE galerie_id = ? AND user_id = ?", self.gid, interaction.user.id)
        else:
            db.ex("INSERT INTO votes (galerie_id, user_id) VALUES (?, ?)", self.gid, interaction.user.id)
        n = db.q1("SELECT COUNT(*) AS n FROM votes WHERE galerie_id = ?", self.gid)["n"]
        vue = discord.ui.View(timeout=None)
        vue.add_item(BoutonVote(self.gid, n))
        await interaction.response.edit_message(view=vue)


# --- Le bot ---------------------------------------------------------------------
class LeFaconneur(discord.Client):
    def __init__(self):
        super().__init__(intents=intents, allowed_mentions=AUCUNE_MENTION)
        self.tree = app_commands.CommandTree(self)
        self.liens: set[web.WebSocketResponse] = set()

    async def setup_hook(self):
        self.add_dynamic_items(BoutonCreation, BoutonInteret, BoutonRsvp, BoutonVote)
        guild = discord.Object(id=CONFIG["guild_id"])
        self.tree.copy_global_to(guild=guild)
        await self.tree.sync(guild=guild)
        await demarrer_porte()
        log.info("Commandes synchronisées sur Drogiland.")

    async def on_ready(self):
        log.info("LeFaçonneur s'éveille en tant que %s", self.user)
        await self.change_presence(activity=discord.Game("veiller sur Drogiland"))

    async def on_message(self, message: discord.Message):
        if message.author.bot or not message.guild:
            return
        if isinstance(message.channel, discord.Thread) and message.channel.name == FIL_GALERIE:
            images = [a for a in message.attachments if (a.content_type or "").startswith("image/")]
            if images:
                gid = db.ex("INSERT INTO galerie (auteur_id, lien) VALUES (?, ?)", message.author.id, message.jump_url)
                vue = discord.ui.View(timeout=None)
                vue.add_item(BoutonVote(gid))
                await message.reply("Rangé dans la fiche de l'auteur.", view=vue, mention_author=False)
            return
        if message.channel.id == CONFIG["channel_id"] and message.content:
            await diffuser({"type": "discord_chat", "author": message.author.display_name,
                            "content": message.clean_content[:256]})


bot = LeFaconneur()


# --- Commandes -------------------------------------------------------------------
@bot.tree.command(name="ping", description="Vérifie que LeFaçonneur veille.")
async def ping(interaction: discord.Interaction):
    relie = "relié" if bot.liens else "non relié"
    await interaction.response.send_message(
        f"L'Œil est ouvert. Latence : {round(bot.latency * 1000)} ms · Serveur Minecraft {relie}.", ephemeral=True)


@bot.tree.command(name="eveil", description="Prépare le salon de LeFaçonneur (admin).")
@app_commands.default_permissions(administrator=True)
async def eveil(interaction: discord.Interaction):
    await interaction.response.defer(ephemeral=True)
    fils = [await fil(nom) for nom in FILS]
    e = discord.Embed(title="△ L'Atelier de LeFaçonneur s'ouvre △", color=OR, description=(
        "Frères et Sœurs de Drogiland, l'Œil veille désormais sur notre monde.\n"
        "Ici s'écriront vos exploits, vos pactes et vos portraits.\n\n" + "\n".join(f"• {f.mention}" for f in fils)))
    e.set_footer(text="Apprenti de la Première Pierre… jusqu'au Très Illustre Grand Façonneur de l'Univers")
    await salon_principal().send(embed=e)
    await interaction.followup.send("Le salon est prêt.", ephemeral=True)


@bot.tree.command(name="fiche", description="Créer ou modifier ta fiche de personnage.")
async def cmd_fiche(interaction: discord.Interaction):
    await interaction.response.send_message(
        "**Façonne ta fiche** : choisis tes origines, écris ton histoire, puis scelle-la.",
        view=FicheView(interaction.user.id), ephemeral=True)


@bot.tree.command(name="profil", description="Voir la fiche d'un Frère ou d'une Sœur.")
@app_commands.describe(membre="Le joueur (toi par défaut)")
async def profil(interaction: discord.Interaction, membre: discord.Member | None = None):
    membre = membre or interaction.user
    await interaction.response.send_message(embed=carte_fiche(membre, db.fiche(membre.id)))


@bot.tree.command(name="lier", description="Relier ton pseudo Minecraft à ta fiche.")
@app_commands.describe(pseudo="Ton pseudo exact sur le serveur")
async def lier(interaction: discord.Interaction, pseudo: app_commands.Range[str, 3, 16]):
    db.maj_fiche(interaction.user.id, mc_pseudo=pseudo)
    await interaction.response.send_message(f"Ta fiche est reliée à **{pseudo}**.", ephemeral=True)


@bot.tree.command(name="annonce", description="Sceller une annonce dans le Grimoire.")
async def annonce(interaction: discord.Interaction):
    await interaction.response.send_modal(AnnonceModal())


@bot.tree.command(name="offre", description="Proposer un échange au Marché.")
async def offre(interaction: discord.Interaction):
    await interaction.response.send_modal(OffreModal())


@bot.tree.command(name="convocation", description="Proposer un événement à l'Atelier.")
async def convocation(interaction: discord.Interaction):
    await interaction.response.send_modal(ConvocationModal())


@bot.tree.command(name="elever", description="Élever un membre à un grade (admin).")
@app_commands.default_permissions(administrator=True)
@app_commands.describe(membre="Le membre", grade="Le grade (1 à 7)")
async def elever(interaction: discord.Interaction, membre: discord.Member, grade: app_commands.Range[int, 1, 7]):
    await interaction.response.defer(ephemeral=True)
    db.maj_fiche(membre.id, grade=grade)
    roles_grades = []
    for i, nom in enumerate(GRADES):
        role = discord.utils.get(interaction.guild.roles, name=nom)
        if role is None:
            role = await interaction.guild.create_role(name=nom, colour=COULEUR_GRADE[i], hoist=True)
        roles_grades.append(role)
    await membre.remove_roles(*[r for r in roles_grades if r in membre.roles])
    await membre.add_roles(roles_grades[grade - 1])
    e = discord.Embed(title=f"{ROMAINS[grade - 1]} · {GRADES[grade - 1]}", color=COULEUR_GRADE[grade - 1],
                      description=f"Par la volonté de la Loge, {membre.mention} est élevé à ce grade.")
    e.set_author(name="Élévation")
    if grade == 7:
        e.set_footer(text="Son nom est gravé à jamais au Panthéon de Drogiland")
    await salon_principal().send(embed=e)
    await interaction.followup.send("Élévation proclamée.", ephemeral=True)


@bot.tree.command(name="pantheon", description="Les Très Illustres Grands Façonneurs de l'Univers.")
async def pantheon(interaction: discord.Interaction):
    ids = [r["discord_id"] for r in db.q("SELECT discord_id FROM fiches WHERE grade = 7")]
    e = discord.Embed(title="△ Le Panthéon de Drogiland △", color=OR,
                      description="\n".join(f"• <@{i}>" for i in ids) or "Aucun nom n'y est encore gravé.")
    await interaction.response.send_message(embed=e)


# --- Porte de liaison avec le serveur Minecraft ---------------------------------
async def diffuser(donnees: dict):
    texte = json.dumps(donnees, ensure_ascii=False)
    for ws in list(bot.liens):
        try:
            await ws.send_str(texte)
        except Exception:
            bot.liens.discard(ws)


def donnees_menu(pseudo: str) -> dict:
    f = db.fiche_par_pseudo(pseudo)
    fiche = None
    if f:
        g = max(1, min(7, f["grade"])) - 1
        fiche = {"nom": f["nom"] or pseudo, "grade": GRADES[g], "grade_romain": ROMAINS[g], "metier": f["metier"],
                 "race": f["race"], "ordre": f["ordre"], "croyance": f["croyance"],
                 "affinite": f"Tech {f['tech']} · Magie {100 - f['tech']}", "traits": f["traits"],
                 "devise": f["devise"], "histoire": f["histoire"]}

    def annonces(type_):
        return [{"titre": a["titre"], "contenu": a["contenu"] or "", "auteur": a["auteur_nom"] or "?"}
                for a in db.q("SELECT * FROM annonces WHERE type = ? ORDER BY id DESC LIMIT 5", type_)]

    convocs = []
    for c in db.q("SELECT * FROM convocations ORDER BY id DESC LIMIT 4"):
        n = {k: db.q1("SELECT COUNT(*) AS n FROM rsvp WHERE conv_id = ? AND choix = ?", c["id"], k)["n"]
             for k in ("oui", "peut", "non")}
        convocs.append({"id": str(c["id"]), "titre": c["titre"], "quand": c["quand"],
                        "oui": str(n["oui"]), "peut": str(n["peut"]), "non": str(n["non"])})
    return {"type": "menu_data", "player": pseudo, "fiche": fiche,
            "annonces": annonces("annonce"), "offres": annonces("offre"), "convocations": convocs}


async def traiter_jeu(d: dict, joueur: str):
    t = d.get("type")
    if t == "menu_request":
        await diffuser(donnees_menu(joueur))
        return True
    if t not in ("jeu_annonce", "jeu_offre", "jeu_convocation", "jeu_rsvp"):
        return False
    f = db.fiche_par_pseudo(joueur)
    auteur_id = f["discord_id"] if f else 0
    nom = nom_auteur(None, joueur)
    icone = f"https://mc-heads.net/avatar/{joueur}"
    if t == "jeu_annonce":
        await publier_annonce("annonce", auteur_id, nom, icone, d.get("titre", "")[:100], d.get("contenu", "")[:1500],
                              depuis_jeu=True)
    elif t == "jeu_offre":
        titre = f"{d.get('propose', '')} contre {d.get('demande', '')}"[:200]
        await publier_annonce("offre", auteur_id, nom, icone, titre, d.get("details", "")[:500],
                              d.get("propose", "")[:150], d.get("demande", "")[:150], depuis_jeu=True)
    elif t == "jeu_convocation":
        await publier_convocation(auteur_id, nom, d.get("titre", "")[:100], d.get("quand", "")[:60],
                                  d.get("details", "")[:800])
    elif t == "jeu_rsvp":
        if not auteur_id:
            await diffuser({"type": "message_joueur", "player": joueur,
                            "text": "Lie d'abord ton compte : /lier sur Discord avec ton pseudo Minecraft."})
            return True
        try:
            cid = int(d.get("conv_id", 0))
        except ValueError:
            return True
        choix = d.get("choix") if d.get("choix") in ("oui", "peut", "non") else "oui"
        if db.q1("SELECT 1 FROM convocations WHERE id = ?", cid):
            db.ex("INSERT OR REPLACE INTO rsvp (conv_id, user_id, choix) VALUES (?, ?, ?)", cid, auteur_id, choix)
            await maj_convocation(cid)
            await diffuser({"type": "message_joueur", "player": joueur, "text": "Ta réponse est gravée."})
    return True


async def traiter_evenement(d: dict):
    if await traiter_jeu(d, str(d.get("player", ""))):
        return
    salon = salon_principal()
    if not salon:
        return
    joueur = discord.utils.escape_markdown(str(d.get("player", "?")))
    t = d.get("type")
    if t == "chat":
        texte = f"**{joueur}** : {discord.utils.escape_mentions(str(d.get('message', '')))[:1500]}"
    elif t == "join":
        texte = f"**Entrée dans le Temple** · {joueur} s'est connecté."
    elif t == "leave":
        texte = f"**Sortie du Temple** · {joueur} s'est déconnecté."
    elif t == "death":
        texte = f"**Le voile est tombé** · {discord.utils.escape_markdown(str(d.get('message', joueur)))}"
    elif t == "quest":
        texte = f"**Œuvre accomplie** · {joueur} termine « {d.get('quest', '?')} »."
    elif t == "dimension":
        texte = f"**L'Œil a vu** · {joueur} a franchi le portail de {d.get('dimension', '?')}."
    elif t in ("server_start", "server_stop"):
        texte = "**Le Temple s'ouvre** · le serveur est en ligne." if t == "server_start" \
            else "**Le Temple se ferme** · le serveur s'arrête."
    else:
        return
    await salon.send(texte, allowed_mentions=AUCUNE_MENTION)


async def page_accueil(_request):
    return web.Response(text="LeFaçonneur veille.")


async def porte(request: web.Request):
    if not secrets.compare_digest(request.headers.get("Authorization", ""), f"Bearer {CONFIG['link_secret']}"):
        return web.Response(status=401, text="Accès refusé.")
    ws = web.WebSocketResponse(heartbeat=30)
    await ws.prepare(request)
    bot.liens.add(ws)
    log.info("Serveur Minecraft relié.")
    try:
        async for msg in ws:
            if msg.type == aiohttp.WSMsgType.TEXT:
                try:
                    await traiter_evenement(json.loads(msg.data))
                except Exception:
                    log.exception("Événement illisible : %s", msg.data[:200])
    finally:
        bot.liens.discard(ws)
        log.info("Serveur Minecraft délié.")
    return ws


async def demarrer_porte():
    app = web.Application()
    app.router.add_get("/", page_accueil)
    app.router.add_get("/lien", porte)
    runner = web.AppRunner(app)
    await runner.setup()
    await web.TCPSite(runner, "0.0.0.0", CONFIG["link_port"]).start()
    log.info("Porte de liaison ouverte sur le port %s.", CONFIG["link_port"])


if __name__ == "__main__":
    bot.run(CONFIG["token"], log_handler=None)
