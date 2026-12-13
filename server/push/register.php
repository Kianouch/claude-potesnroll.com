<?php
/**
 * Potes'n'Roll — enregistrement du jeton push (FCM) de l'appli Android.
 * Installé dans <forum>/pnr-push/register.php par install.sh.
 *
 * Le membre est identifié par sa session SMF (cookies envoyés par l'appli).
 * L'en-tête X-PnR-App bloque les requêtes venant d'autres sites (anti-CSRF).
 */
header('Content-Type: application/json');
header('Cache-Control: no-store');

function pnr_reply($code, $data)
{
	http_response_code($code);
	echo json_encode($data);
	exit;
}

if (($_SERVER['REQUEST_METHOD'] ?? '') !== 'POST' || ($_SERVER['HTTP_X_PNR_APP'] ?? '') !== '1')
	pnr_reply(400, array('ok' => false, 'reason' => 'bad_request'));

$token = isset($_POST['token']) ? (string) $_POST['token'] : '';
if (!preg_match('~^[A-Za-z0-9_:\-]{20,255}$~', $token))
	pnr_reply(400, array('ok' => false, 'reason' => 'bad_token'));

require_once(dirname(__DIR__) . '/SSI.php');
global $user_info, $smcFunc;

if (!empty($user_info['is_guest']) || empty($user_info['id']))
	pnr_reply(401, array('ok' => false, 'reason' => 'guest'));

// Si le service pnr-push n'a pas encore créé la table, on répond proprement
$smcFunc['db_insert']('replace',
	'{db_prefix}pnr_push_tokens',
	array('token' => 'string-255', 'id_member' => 'int', 'updated' => 'int'),
	array($token, (int) $user_info['id'], time()),
	array('token')
);

pnr_reply(200, array('ok' => true, 'member' => (int) $user_info['id']));
