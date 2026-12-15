"""Stockage SQLite de LeFaçonneur."""
import sqlite3
from pathlib import Path

con = sqlite3.connect(Path(__file__).parent / "lefaconneur.db")
con.row_factory = sqlite3.Row
con.executescript("""
CREATE TABLE IF NOT EXISTS fiches (
  discord_id INTEGER PRIMARY KEY, mc_pseudo TEXT DEFAULT '', nom TEXT DEFAULT '',
  race TEXT DEFAULT '', ordre TEXT DEFAULT '', croyance TEXT DEFAULT '',
  tech INTEGER DEFAULT 50, metier TEXT DEFAULT '', traits TEXT DEFAULT '',
  devise TEXT DEFAULT '', histoire TEXT DEFAULT '', grade INTEGER DEFAULT 1);
CREATE TABLE IF NOT EXISTS creations (
  id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, nom TEXT, description TEXT,
  auteur_id INTEGER, statut TEXT DEFAULT 'attente');
CREATE TABLE IF NOT EXISTS annonces (
  id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT, auteur_id INTEGER, titre TEXT, contenu TEXT);
CREATE TABLE IF NOT EXISTS convocations (
  id INTEGER PRIMARY KEY AUTOINCREMENT, auteur_id INTEGER, titre TEXT, quand TEXT, details TEXT);
CREATE TABLE IF NOT EXISTS rsvp (
  conv_id INTEGER, user_id INTEGER, choix TEXT, PRIMARY KEY (conv_id, user_id));
CREATE TABLE IF NOT EXISTS galerie (
  id INTEGER PRIMARY KEY AUTOINCREMENT, auteur_id INTEGER, lien TEXT);
CREATE TABLE IF NOT EXISTS votes (
  galerie_id INTEGER, user_id INTEGER, PRIMARY KEY (galerie_id, user_id));
""")
for _sql in ("ALTER TABLE annonces ADD COLUMN auteur_nom TEXT DEFAULT ''",
             "ALTER TABLE convocations ADD COLUMN message_id INTEGER DEFAULT 0",
             "ALTER TABLE convocations ADD COLUMN auteur_nom TEXT DEFAULT ''"):
    try:
        con.execute(_sql)
    except sqlite3.OperationalError:
        pass
con.commit()


def fiche_par_pseudo(pseudo):
    return con.execute("SELECT * FROM fiches WHERE lower(mc_pseudo) = lower(?)", (pseudo,)).fetchone()


def q(sql, *args):
    return con.execute(sql, args).fetchall()


def q1(sql, *args):
    return con.execute(sql, args).fetchone()


def ex(sql, *args):
    cur = con.execute(sql, args)
    con.commit()
    return cur.lastrowid


CHAMPS_FICHE = {"mc_pseudo", "nom", "race", "ordre", "croyance", "tech", "metier",
                "traits", "devise", "histoire", "grade"}


def fiche(discord_id):
    ex("INSERT OR IGNORE INTO fiches (discord_id) VALUES (?)", discord_id)
    return q1("SELECT * FROM fiches WHERE discord_id = ?", discord_id)


def maj_fiche(discord_id, **champs):
    fiche(discord_id)
    for cle, val in champs.items():
        if cle not in CHAMPS_FICHE:
            raise ValueError(cle)
        ex(f"UPDATE fiches SET {cle} = ? WHERE discord_id = ?", val, discord_id)
