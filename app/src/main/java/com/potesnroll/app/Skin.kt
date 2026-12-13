package com.potesnroll.app

import android.content.Context
import org.json.JSONObject
import org.json.JSONTokener

/** Une entrée du menu principal du forum (Rechercher, Admin, Membres…). */
data class MenuEntry(val title: String, val url: String, val count: Int)

/** Ce que l'appli lit dans la page affichée : connexion, compteurs, menu. */
data class PageState(
    val smf: Boolean = false,
    val loggedIn: Boolean = false,
    val user: String = "",
    val alerts: Int = 0,
    val pms: Int = 0,
    val profile: String = "",
    val menu: List<MenuEntry> = emptyList(),
    /** Sujet affiché (vide ailleurs). */
    val topicId: String = "",
    val topicTitle: String = "",
    /** Bouton « Notifier » de SMF : libellé courant et choix proposés (sujet ou section). */
    val notifyLabel: String = "",
    val notifyBoard: Boolean = false,
    val notifyOptions: List<MenuEntry> = emptyList(),
    /** Sections visibles sur la page (accueil du forum). */
    val boards: List<MenuEntry> = emptyList(),
)

/**
 * Habillage du forum dans l'appli : la feuille de style (jour + nuit) et le script
 * assets/inject.js, exécutés au tout début du chargement de chaque page du forum.
 */
object Skin {
    val ORIGINS = setOf("https://www.potesnroll.com", "https://potesnroll.com")

    private fun asset(ctx: Context, name: String): String =
        ctx.assets.open(name).bufferedReader().use { it.readText() }

    fun script(ctx: Context, dark: Boolean, member: Boolean): String {
        val css = buildString {
            append(asset(ctx, "pnr.css"))
            if (dark) {
                append('\n').append(asset(ctx, "pnr-dark.css"))
                append('\n').append(asset(ctx, "pnr-dark-extra.css"))
            }
        }
        return asset(ctx, "inject.js").trim() + "(" + dark + "," + member + "," + JSONObject.quote(css) + ");"
    }

    /** Lit l'état de la page (sans interface JavaScript exposée au site). */
    const val STATE_JS = """(function(){try{
var q=function(s){return document.querySelector(s)};
var amt=function(s){var e=q(s+' .amt');return e?(parseInt(e.textContent,10)||0):0};
var prof=q('#profile_menu_top');
var menu=[];
document.querySelectorAll('#main_menu ul.dropmenu > li > a').forEach(function(a){
  var t=a.querySelector('.textmenu'),c=a.querySelector('.amt');
  var label=(t?t.textContent:a.textContent);
  if(c){label=label.replace(c.textContent,'')}
  label=label.replace(/\s+/g,' ').trim();
  if(label){menu.push({t:label,u:a.href,n:c?(parseInt(c.textContent,10)||0):0})}
});
var list=function(sel,fn){var out=[],seen={};document.querySelectorAll(sel).forEach(function(a){
  var e=fn(a);if(e&&e.t&&e.u&&!seen[e.u]){seen[e.u]=1;out.push(e)}});return out};
var tm=(location.search||'').match(/topic=(\d+)/);
var ts=q('#top_subject');
var nb=q('a.button_strip_notify');
var nopts=list('.notify_dropdown a[href*="action=notify"]',function(a){
  var s=a.querySelector('strong');return {t:(s?s.textContent:a.textContent).replace(/\s+/g,' ').trim(),u:a.href,n:0}});
var boards=list('a.subject[href*="board="]',function(a){
  return {t:a.textContent.replace(/\s+/g,' ').trim(),u:a.href,n:0}});
return JSON.stringify({smf:!!q('#footer'),member:!!prof,
  topic:(tm&&ts)?tm[1]:'',title:ts?ts.textContent.replace(/\s+/g,' ').trim():'',
  notify:nb?nb.textContent.replace(/\s+/g,' ').trim():'',nopts:nopts,boards:boards,
  user:prof?prof.textContent.replace(/\s+/g,' ').trim():'',
  profile:prof?prof.href:'',alerts:amt('#alerts_menu_top'),pms:amt('#pm_menu_top'),menu:menu});
}catch(e){return ''}})()"""

    fun parseState(raw: String?): PageState? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val text = JSONTokener(raw).nextValue() as? String ?: return null
            if (text.isEmpty()) return null
            val o = JSONObject(text)
            fun entries(key: String): List<MenuEntry> = buildList {
                val arr = o.optJSONArray(key) ?: return@buildList
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    add(MenuEntry(m.optString("t"), m.optString("u"), m.optInt("n")))
                }
            }
            val menu = entries("menu")
            val notifyOptions = entries("nopts")
            PageState(
                smf = o.optBoolean("smf"),
                loggedIn = o.optBoolean("member"),
                user = o.optString("user"),
                alerts = o.optInt("alerts"),
                pms = o.optInt("pms"),
                profile = o.optString("profile"),
                menu = menu,
                topicId = o.optString("topic"),
                topicTitle = o.optString("title"),
                notifyLabel = o.optString("notify"),
                notifyBoard = notifyOptions.any { it.url.contains("action=notifyboard") },
                notifyOptions = notifyOptions,
                boards = entries("boards"),
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Remplit le formulaire de message avec un texte partagé depuis une autre appli. */
    fun fillScript(text: String, subject: String): String =
        """(function(t,s){var m=document.querySelector('textarea[name="message"]');if(!m)return false;
var ed=null;try{if(window.sceditor&&sceditor.instance)ed=sceditor.instance(m)}catch(e){}
var cur='';try{cur=String(ed?ed.val():m.value)}catch(e){cur=String(m.value)}
if(t&&cur.indexOf(t)<0){var v=cur?(cur.replace(/\s+${'$'}/,'')+'\n\n'+t):t;try{if(ed)ed.val(v)}catch(e){}m.value=v;
  m.dispatchEvent(new Event('input',{bubbles:true}))}
var sub=document.querySelector('input[name="subject"]');if(s&&sub&&!sub.value)sub.value=s;
return true})(""" + JSONObject.quote(text) + "," + JSONObject.quote(subject) + ")"
}

/** Liste des sections du forum, pour « Partager vers le forum ». */
object Boards {
    private const val KEY = "boards_json"

    fun save(ctx: Context, boards: List<MenuEntry>) {
        if (boards.isEmpty()) return
        val arr = org.json.JSONArray()
        boards.forEach { arr.put(JSONObject().put("t", it.title).put("u", it.url)) }
        Prefs.setString(ctx, KEY, arr.toString())
    }

    /** (numéro, nom) des sections connues. */
    fun cached(ctx: Context): List<Pair<String, String>> = try {
        val arr = org.json.JSONArray(Prefs.string(ctx, KEY) ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val b = arr.getJSONObject(i)
                val id = Regex("board=(\\d+)").find(b.optString("u"))?.groupValues?.get(1) ?: continue
                if (none { it.first == id }) add(id to b.optString("t"))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    /** Lit l'accueil du forum avec la session de l'appli (à appeler hors du fil principal). */
    fun fetch(ctx: Context): List<Pair<String, String>> {
        val conn = org.jsoup.Jsoup.connect(Forum.INDEX).userAgent(Prefs.userAgent(ctx)).timeout(20_000)
        android.webkit.CookieManager.getInstance().getCookie(Forum.INDEX)?.let { conn.header("Cookie", it) }
        val found = conn.get().select("a.subject[href*=board=]").map {
            MenuEntry(it.text().trim(), it.absUrl("href"), 0)
        }
        save(ctx, found)
        return cached(ctx)
    }
}
