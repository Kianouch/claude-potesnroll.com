#!/usr/bin/env python3
"""
pnr-push : notifications push instantanées pour l'appli Android d'un forum SMF 2.1.

Surveille la base SMF (alertes et messages privés) toutes les quelques secondes
et envoie chaque nouveauté au téléphone du membre via Firebase Cloud Messaging.

Usage :
  pnr_push.py                 service (lancé par systemd)
  pnr_push.py --test PSEUDO   envoie une notification de test à un membre (pseudo ou id)
  pnr_push.py --tokens        liste les téléphones enregistrés
"""
import html
import json
import logging
import os
import re
import sys
import time

import pymysql
import pymysql.cursors
from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

BOARDDIR = os.environ.get("BOARDDIR", ".")
SA_FILE = os.environ.get("SERVICE_ACCOUNT", "/etc/pnr-push/service-account.json")
STATE_DIR = os.environ.get("STATE_DIRECTORY", "/var/lib/pnr-push")
STATE_FILE = os.path.join(STATE_DIR, "state.json")
INTERVAL = float(os.environ.get("INTERVAL", "5"))

logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")
log = logging.getLogger("pnr-push")


# ---------------------------------------------------------------- SMF

def read_settings(path):
    """Lit les variables $db_* et $boardurl de Settings.php (sans exécuter de PHP)."""
    with open(path, encoding="utf-8", errors="replace") as f:
        txt = f.read()
    out = {}
    pattern = r"""^\s*\$(\w+)\s*=\s*(?:'((?:[^'\\]|\\.)*)'|"((?:[^"\\]|\\.)*)"|(-?\d+))\s*;"""
    for m in re.finditer(pattern, txt, re.M):
        if m.group(2) is not None:
            val = re.sub(r"\\(['\\])", r"\1", m.group(2))
        elif m.group(3) is not None:
            val = m.group(3)
        else:
            val = m.group(4)
        out.setdefault(m.group(1), val)
    return out


def connect(s):
    if s.get("db_type", "mysql") not in ("mysql", "mysqli"):
        sys.exit("Base %s non gérée (MySQL/MariaDB uniquement)" % s.get("db_type"))
    kw = dict(
        user=s["db_user"], password=s.get("db_passwd", ""), database=s["db_name"],
        charset="utf8mb4", autocommit=True, cursorclass=pymysql.cursors.DictCursor,
    )
    host = s.get("db_server", "localhost") or "localhost"
    sock = next((p for p in ("/run/mysqld/mysqld.sock", "/var/run/mysqld/mysqld.sock")
                 if os.path.exists(p)), None)
    if host == "localhost" and sock:
        kw["unix_socket"] = sock
    else:
        kw["host"] = host
        kw["port"] = int(s.get("db_port") or 0) or 3306
    return pymysql.connect(**kw)


def ensure_table(db, p):
    with db.cursor() as c:
        c.execute(
            f"""CREATE TABLE IF NOT EXISTS {p}pnr_push_tokens (
                token VARCHAR(255) CHARACTER SET ascii NOT NULL,
                id_member INT UNSIGNED NOT NULL,
                updated INT UNSIGNED NOT NULL,
                PRIMARY KEY (token),
                KEY id_member (id_member)
            ) ENGINE=InnoDB"""
        )


def unescape(s):
    return html.unescape(s or "").strip()


def subject_of(c, p, ctype, cid):
    try:
        if ctype == "msg":
            c.execute(f"SELECT subject FROM {p}messages WHERE id_msg = %s", (cid,))
        elif ctype == "topic":
            c.execute(
                f"SELECT m.subject FROM {p}topics t JOIN {p}messages m ON m.id_msg = t.id_first_msg "
                f"WHERE t.id_topic = %s", (cid,))
        else:
            return ""
        row = c.fetchone()
        return unescape(row["subject"]) if row else ""
    except Exception:
        return ""


def excerpt_of(body, limit=220):
    """Texte brut d'un message SMF (BBCode retiré, citations ignorées), tronqué."""
    t = body or ""
    for _ in range(5):  # citations imbriquées
        t2 = re.sub(r"(?is)\[quote[^\]]*\](?:(?!\[quote).)*?\[/quote\]", " ", t)
        if t2 == t:
            break
        t = t2
    t = re.sub(r"(?is)\[code[^\]]*\].*?\[/code\]", " (code) ", t)
    t = re.sub(r"(?is)\[img[^\]]*\].*?\[/img\]", " (image) ", t)
    t = re.sub(r"(?i)<br\s*/?>", " ", t)
    t = re.sub(r"\[/?[a-zA-Z*][^\]\n]{0,200}\]", "", t)
    t = re.sub(r"<[^>]{1,200}>", "", t)
    t = re.sub(r"\s+", " ", html.unescape(t)).strip()
    return t[:limit - 1].rstrip() + "…" if len(t) > limit else t


def message_excerpt(c, p, a):
    """Extrait du message lié à une alerte (réponse, citation, mention)."""
    try:
        msg = None
        if a.get("content_type") == "msg":
            msg = a["content_id"]
        elif a.get("content_type") == "topic":
            extra = json.loads(a.get("extra") or "{}")
            m = re.search(r"msg=?(\d+)", str(extra.get("content_link", ""))) if isinstance(extra, dict) else None
            if m:
                msg = m.group(1)
            else:
                c.execute(f"SELECT id_last_msg FROM {p}topics WHERE id_topic = %s", (a["content_id"],))
                row = c.fetchone()
                msg = row["id_last_msg"] if row else None
        if not msg:
            return ""
        c.execute(f"SELECT body FROM {p}messages WHERE id_msg = %s", (msg,))
        row = c.fetchone()
        return excerpt_of(row["body"]) if row else ""
    except Exception:
        return ""


def topic_of(c, p, a):
    """Sujet concerné par l'alerte (pour le bouton « Répondre » de l'appli)."""
    try:
        if a.get("content_type") == "topic":
            return int(a["content_id"])
        if a.get("content_type") == "msg":
            c.execute(f"SELECT id_topic FROM {p}messages WHERE id_msg = %s", (a["content_id"],))
            row = c.fetchone()
            return int(row["id_topic"]) if row else None
    except Exception:
        pass
    return None


def alert_text(c, p, a):
    try:
        extra = json.loads(a.get("extra") or "{}")
        if not isinstance(extra, dict):
            extra = {}
    except ValueError:
        extra = {}
    who = unescape(a.get("member_name")) or "Quelqu'un"
    ctype, action = a.get("content_type"), a.get("content_action")
    subj = unescape(extra.get("content_subject")) or subject_of(c, p, ctype, a.get("content_id"))
    q = f" « {subj} »" if subj else ""
    texts = {
        ("topic", "reply"): f"{who} a répondu à{q}",
        ("topic", "topic"): f"{who} a créé le sujet{q}",
        ("board", "topic"): f"{who} a créé le sujet{q}",
        ("msg", "quote"): f"{who} t'a cité dans{q}",
        ("msg", "mention"): f"{who} t'a mentionné dans{q}",
        ("msg", "like"): f"{who} aime ton message{q}",
        ("member", "buddy_request"): f"{who} t'a ajouté en ami",
        ("member", "report"): f"{who} a été signalé",
        ("msg", "report"): f"Message signalé{q}",
    }
    if (ctype, action) in texts:
        return texts[(ctype, action)]
    if ctype == "member" and (action or "").startswith("register"):
        return f"Nouvel inscrit sur le forum : {who}"
    return f"Nouvelle alerte de {who}"


# ---------------------------------------------------------------- FCM

class FCM:
    def __init__(self, path):
        with open(path) as f:
            self.project = json.load(f)["project_id"]
        creds = service_account.Credentials.from_service_account_file(
            path, scopes=["https://www.googleapis.com/auth/firebase.messaging"])
        self.session = AuthorizedSession(creds)
        self.url = f"https://fcm.googleapis.com/v1/projects/{self.project}/messages:send"

    def send(self, token, data):
        """Renvoie False si le jeton est périmé (appli désinstallée)."""
        msg = {"message": {"token": token,
                           "data": {k: str(v) for k, v in data.items()},
                           "android": {"priority": "HIGH", "ttl": "86400s"}}}
        r = self.session.post(self.url, json=msg, timeout=15)
        if r.status_code == 200:
            return True
        body = r.text
        if r.status_code == 404 or "UNREGISTERED" in body or (
                r.status_code == 400 and "registration token" in body.lower()):
            return False
        log.warning("FCM %s : %s", r.status_code, body[:300])
        return True


def send_member(c, p, fcm, member, data):
    c.execute(f"SELECT token FROM {p}pnr_push_tokens WHERE id_member = %s", (member,))
    for row in c.fetchall():
        try:
            if not fcm.send(row["token"], data):
                c.execute(f"DELETE FROM {p}pnr_push_tokens WHERE token = %s", (row["token"],))
                log.info("Jeton périmé supprimé (membre %s)", member)
        except Exception as e:
            log.warning("Envoi impossible au membre %s : %s", member, e)


# ---------------------------------------------------------------- boucle

def load_state():
    try:
        with open(STATE_FILE) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


def save_state(state):
    tmp = STATE_FILE + ".tmp"
    with open(tmp, "w") as f:
        json.dump(state, f)
    os.replace(tmp, STATE_FILE)


def tick(db, p, fcm, board, state):
    with db.cursor() as c:
        if "alert" not in state or "pm" not in state:
            # Premier lancement : on part de maintenant, pas d'avalanche
            c.execute(f"SELECT COALESCE(MAX(id_alert), 0) AS m FROM {p}user_alerts")
            state["alert"] = int(c.fetchone()["m"])
            c.execute(f"SELECT COALESCE(MAX(id_pm), 0) AS m FROM {p}personal_messages")
            state["pm"] = int(c.fetchone()["m"])
            log.info("Départ : alerte %s, MP %s", state["alert"], state["pm"])
            return

        c.execute(
            f"SELECT id_alert, id_member, member_name, content_type, content_id, content_action, "
            f"is_read, extra FROM {p}user_alerts WHERE id_alert > %s ORDER BY id_alert LIMIT 200",
            (state["alert"],))
        for a in c.fetchall():
            state["alert"] = int(a["id_alert"])
            if a["is_read"]:
                continue
            text = alert_text(c, p, a)
            data = {
                "type": "alert", "id": a["id_alert"], "text": text,
                "url": f"{board}/index.php?action=profile;area=showalerts;alert={a['id_alert']}",
            }
            topic = topic_of(c, p, a)
            if a.get("content_action") in ("reply", "topic", "quote", "mention"):
                if topic:
                    data["topic"] = topic
                excerpt = message_excerpt(c, p, a)
                if excerpt:
                    data["excerpt"] = excerpt
            send_member(c, p, fcm, a["id_member"], data)
            log.info("Alerte %s -> membre %s : %s", a["id_alert"], a["id_member"], text)

        c.execute(f"SELECT COALESCE(MAX(id_pm), 0) AS m FROM {p}personal_messages")
        max_pm = int(c.fetchone()["m"])
        if max_pm > state["pm"]:
            c.execute(
                f"SELECT pr.id_pm, pr.id_member, pm.id_member_from, pm.from_name, pm.subject, pm.body "
                f"FROM {p}pm_recipients pr JOIN {p}personal_messages pm ON pm.id_pm = pr.id_pm "
                f"WHERE pr.id_pm > %s AND pr.id_pm <= %s AND pr.is_read = 0 AND pr.deleted = 0 "
                f"ORDER BY pr.id_pm", (state["pm"], max_pm))
            for m in c.fetchall():
                sender = unescape(m["from_name"]) or "Quelqu'un"
                send_member(c, p, fcm, m["id_member"], {
                    "type": "pm", "id": m["id_pm"],
                    "title": f"MP de {sender}", "text": unescape(m["subject"]),
                    "url": f"{board}/index.php?action=pm#msg{m['id_pm']}",
                    "from_id": m["id_member_from"], "from_name": sender,
                    "excerpt": excerpt_of(m["body"]),
                })
                log.info("MP %s -> membre %s", m["id_pm"], m["id_member"])
            state["pm"] = max_pm


def find_member(c, p, who):
    if who.isdigit():
        c.execute(f"SELECT id_member, real_name FROM {p}members WHERE id_member = %s", (who,))
    else:
        c.execute(f"SELECT id_member, real_name FROM {p}members WHERE member_name = %s OR real_name = %s",
                  (who, who))
    return c.fetchone()


def main():
    s = read_settings(os.path.join(BOARDDIR, "Settings.php"))
    p = s.get("db_prefix", "smf_")
    board = (s.get("boardurl") or "").rstrip("/")
    if not board:
        sys.exit("boardurl introuvable dans %s/Settings.php (variable BOARDDIR)" % BOARDDIR)
    db = connect(s)
    ensure_table(db, p)

    if len(sys.argv) > 1 and sys.argv[1] == "--tokens":
        with db.cursor() as c:
            c.execute(f"SELECT m.real_name, t.id_member, FROM_UNIXTIME(t.updated) AS maj "
                      f"FROM {p}pnr_push_tokens t LEFT JOIN {p}members m USING (id_member) ORDER BY maj DESC")
            rows = c.fetchall()
        for r in rows:
            print(f"{r['real_name']} (id {r['id_member']}) — enregistré le {r['maj']}")
        print(f"{len(rows)} téléphone(s) enregistré(s)")
        return

    fcm = FCM(SA_FILE)

    if len(sys.argv) > 2 and sys.argv[1] == "--test":
        with db.cursor() as c:
            m = find_member(c, p, sys.argv[2])
            if not m:
                sys.exit("Membre introuvable : " + sys.argv[2])
            c.execute(f"SELECT COUNT(*) AS n FROM {p}pnr_push_tokens WHERE id_member = %s", (m["id_member"],))
            n = c.fetchone()["n"]
            if not n:
                sys.exit(f"{m['real_name']} n'a aucun téléphone enregistré (ouvrir l'appli connecté).")
            send_member(c, p, fcm, m["id_member"],
                        {"type": "test", "text": f"Salut {unescape(m['real_name'])}, le push marche !"})
        print(f"Test envoyé à {m['real_name']} ({n} téléphone(s)).")
        return

    os.makedirs(STATE_DIR, exist_ok=True)
    state = load_state()
    log.info("pnr-push démarré (projet Firebase %s, forum %s)", fcm.project, board)
    while True:
        try:
            db.ping(reconnect=True)
            tick(db, p, fcm, board, state)
            save_state(state)
            time.sleep(INTERVAL)
        except pymysql.err.OperationalError as e:
            log.warning("Base indisponible : %s", e)
            time.sleep(30)
        except Exception:
            log.exception("Erreur inattendue")
            time.sleep(30)


if __name__ == "__main__":
    main()
