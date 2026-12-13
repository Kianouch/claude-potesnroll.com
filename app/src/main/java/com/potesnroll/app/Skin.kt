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
return JSON.stringify({smf:!!q('#footer'),member:!!prof,
  user:prof?prof.textContent.replace(/\s+/g,' ').trim():'',
  profile:prof?prof.href:'',alerts:amt('#alerts_menu_top'),pms:amt('#pm_menu_top'),menu:menu});
}catch(e){return ''}})()"""

    fun parseState(raw: String?): PageState? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return try {
            val text = JSONTokener(raw).nextValue() as? String ?: return null
            if (text.isEmpty()) return null
            val o = JSONObject(text)
            val arr = o.optJSONArray("menu")
            val menu = buildList {
                if (arr != null) for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    add(MenuEntry(m.optString("t"), m.optString("u"), m.optInt("n")))
                }
            }
            PageState(
                smf = o.optBoolean("smf"),
                loggedIn = o.optBoolean("member"),
                user = o.optString("user"),
                alerts = o.optInt("alerts"),
                pms = o.optInt("pms"),
                profile = o.optString("profile"),
                menu = menu,
            )
        } catch (_: Exception) {
            null
        }
    }
}
