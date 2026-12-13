package com.potesnroll.app

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import com.google.android.material.appbar.MaterialToolbar

/** Réglages : l'essentiel sur le premier écran, le technique dans « Réglages avancés ». */
class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_settings)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById<View>(R.id.root)) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val light = resources.getBoolean(R.bool.light_theme)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        fun title() {
            toolbar.title = getString(
                if (supportFragmentManager.backStackEntryCount > 0) R.string.settings_advanced else R.string.settings
            )
        }
        supportFragmentManager.addOnBackStackChangedListener { title() }
        title()

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settings_container, MainFragment())
                .commit()
        }
    }

    override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
        val name = pref.fragment ?: return false
        val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, name)
        supportFragmentManager.beginTransaction()
            .replace(R.id.settings_container, fragment)
            .addToBackStack(null)
            .commit()
        return true
    }

    /** Base commune : écoute les changements de réglages tant que l'écran est affiché. */
    abstract class Base : PreferenceFragmentCompat() {
        private val notifPermission =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (context != null && key != null) onChanged(key)
        }

        protected open fun onChanged(key: String) {}
        protected open fun refresh() {}

        protected fun pref(key: String): Preference? = findPreference(key)

        protected fun askPermission() {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        protected fun tryStart(intent: Intent) {
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Indisponible sur ce téléphone", Toast.LENGTH_SHORT).show()
            }
        }

        override fun onResume() {
            super.onResume()
            refresh()
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                .registerOnSharedPreferenceChangeListener(listener)
        }

        override fun onPause() {
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                .unregisterOnSharedPreferenceChangeListener(listener)
            super.onPause()
        }
    }

    class MainFragment : Base() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            pref("update_check")?.apply {
                isVisible = Updates.available
                summary = "Version installée : ${BuildConfig.VERSION_NAME}"
                setOnPreferenceClickListener {
                    startActivity(
                        Intent(requireContext(), MainActivity::class.java)
                            .setAction(MainActivity.ACTION_UPDATE)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                    true
                }
            }
        }

        override fun onChanged(key: String) {
            val ctx = requireContext()
            when (key) {
                "theme" -> ThemeHelper.apply(Prefs.theme(ctx))
                "notif_enabled" -> {
                    ForumWorker.schedule(ctx)
                    if (Prefs.notifEnabled(ctx)) askPermission()
                }
                "notif_posts" -> ForumWorker.schedule(ctx)
            }
        }
    }

    class AdvancedFragment : Base() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences_advanced, rootKey)
            pref("version")?.summary = BuildConfig.VERSION_NAME
            pref("update_auto")?.isVisible = Updates.available
            pref("changelog")?.isVisible = Updates.available
            pref("push_status")?.setOnPreferenceClickListener {
                Push.refresh(requireContext(), force = true)
                Toast.makeText(requireContext(), "Enregistrement push relancé…", Toast.LENGTH_SHORT).show()
                view?.postDelayed({ if (isAdded) refresh() }, 3000)
                true
            }
            pref("notif_test")?.setOnPreferenceClickListener {
                askPermission()
                ForumWorker.runNow(requireContext())
                Toast.makeText(requireContext(), "Vérification lancée…", Toast.LENGTH_SHORT).show()
                true
            }
            pref("battery")?.setOnPreferenceClickListener {
                tryStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                true
            }
            pref("notif_system")?.setOnPreferenceClickListener {
                tryStart(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
                )
                true
            }
            pref("changelog")?.setOnPreferenceClickListener {
                tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(Forum.CHANGELOG)))
                true
            }
        }

        override fun onChanged(key: String) {
            val ctx = requireContext()
            when (key) {
                "update_auto" -> Updates.schedule(ctx)
                "notif_interval" -> {
                    ForumWorker.schedule(ctx)
                    refresh()
                }
            }
        }

        override fun refresh() {
            val ctx = context ?: return
            pref("push_status")?.summary = Push.status(ctx)
            val chosen = Prefs.intervalMinutes(ctx)
            val eff = ForumWorker.effectiveMinutes(ctx)
            fun every(m: Int) = when {
                m == 60 -> "toutes les heures"
                m > 60 -> "toutes les ${m / 60} h"
                else -> "toutes les $m min"
            }
            pref("notif_interval")?.summary = when {
                eff != chosen ->
                    "Push actif : vérification ${every(eff)}. Ton choix (${every(chosen)}) reprend si le push tombe."
                Push.active(ctx) && Prefs.notifPosts(ctx) ->
                    "${every(chosen).replaceFirstChar { it.uppercase() }} : nécessaire pour « Tous les nouveaux messages »"
                else ->
                    "${every(chosen).replaceFirstChar { it.uppercase() }} : prend le relais si le push ne fonctionne pas"
            }
        }
    }
}
