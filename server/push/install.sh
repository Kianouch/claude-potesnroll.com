#!/bin/bash
# Installe le service push de l'appli Android sur le serveur du forum SMF (Debian/Ubuntu, MySQL/MariaDB).
# Usage : bash install.sh [dossier_du_forum]
set -euo pipefail

# Dossier du forum : en argument, ou celui de l'installation précédente
BOARDDIR="${1:-}"
if [ -z "$BOARDDIR" ] && [ -f /etc/pnr-push/pnr-push.env ]; then
  BOARDDIR="$(grep -oP '^BOARDDIR=\K.*' /etc/pnr-push/pnr-push.env || true)"
fi
[ -n "$BOARDDIR" ] || { echo "Usage : bash install.sh /chemin/du/forum   (le dossier qui contient Settings.php)"; exit 1; }
SRC="$(cd "$(dirname "$0")" && pwd)"
CONF=/etc/pnr-push
SA="$CONF/service-account.json"

[ "$(id -u)" = 0 ] || { echo "À lancer en root."; exit 1; }
[ -f "$BOARDDIR/Settings.php" ] || { echo "Settings.php introuvable dans $BOARDDIR"; exit 1; }
[ -f "$BOARDDIR/SSI.php" ] || { echo "SSI.php introuvable dans $BOARDDIR"; exit 1; }

echo "==> Paquets Python (Debian)"
apt-get install -y -q python3-pymysql python3-google-auth python3-requests >/dev/null

# Utilisateur du service : www-data s'il peut lire Settings.php, sinon le propriétaire du fichier
SVC_USER=www-data
if ! runuser -u www-data -- test -r "$BOARDDIR/Settings.php"; then
  SVC_USER="$(stat -c %U "$BOARDDIR/Settings.php")"
fi
SVC_GROUP="$(id -gn "$SVC_USER")"
echo "==> Le service tournera en tant que $SVC_USER"

echo "==> Script dans /opt/pnr-push"
install -d -m 755 /opt/pnr-push
install -m 755 "$SRC/pnr_push.py" /opt/pnr-push/pnr_push.py

echo "==> Configuration dans $CONF"
install -d -m 750 -o root -g "$SVC_GROUP" "$CONF"
cat > "$CONF/pnr-push.env" <<EOF
BOARDDIR=$BOARDDIR
SERVICE_ACCOUNT=$SA
INTERVAL=5
EOF
if [ -f "$SA" ]; then
  chown root:"$SVC_GROUP" "$SA"; chmod 640 "$SA"
fi

echo "==> Point d'enregistrement dans $BOARDDIR/pnr-push/"
OWNER="$(stat -c %U:%G "$BOARDDIR/index.php")"
install -d -m 755 "$BOARDDIR/pnr-push"
install -m 644 "$SRC/register.php" "$BOARDDIR/pnr-push/register.php"
chown -R "$OWNER" "$BOARDDIR/pnr-push"

echo "==> Commande pnr-push (tests)"
cat > /usr/local/bin/pnr-push <<EOF
#!/bin/sh
set -a; . $CONF/pnr-push.env; set +a
exec runuser -u $SVC_USER -- /usr/bin/python3 /opt/pnr-push/pnr_push.py "\$@"
EOF
chmod 755 /usr/local/bin/pnr-push

echo "==> Service systemd"
cat > /etc/systemd/system/pnr-push.service <<EOF
[Unit]
Description=Notifications push de l'appli Android du forum (pnr-push)
After=network-online.target mariadb.service mysql.service
Wants=network-online.target

[Service]
User=$SVC_USER
Group=$SVC_GROUP
EnvironmentFile=$CONF/pnr-push.env
ExecStart=/usr/bin/python3 /opt/pnr-push/pnr_push.py
StateDirectory=pnr-push
Restart=always
RestartSec=10
NoNewPrivileges=true
ProtectSystem=full
ProtectHome=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload

if [ ! -f "$SA" ]; then
  echo
  echo "!! Clé Firebase absente : copie le fichier du compte de service dans $SA puis relance ce script."
  exit 0
fi

systemctl enable --now pnr-push
systemctl restart pnr-push
sleep 2
systemctl --no-pager --lines=5 status pnr-push || true
echo
echo "OK. Suivi en direct :  journalctl -fu pnr-push"
echo "Test :           pnr-push --test TON_PSEUDO"
echo "Téléphones :     pnr-push --tokens"
