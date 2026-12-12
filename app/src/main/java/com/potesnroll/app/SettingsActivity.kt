package com.potesnroll.app

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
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
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager
import com.google.android.material.appbar.MaterialToolbar

class SettingsActivity : AppCompatActivity() {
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
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settings_container, SettingsFragment())
                .commit()
        }
    }

    class SettingsFragment : PreferenceFragmentCompat() {

        private val notifPermission =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            val ctx = context ?: return@OnSharedPreferenceChangeListener
            when (key) {
                "theme" -> ThemeHelper.apply(Prefs.theme(ctx))
                "update_auto" -> Updates.schedule(ctx)
                "notif_enabled", "notif_interval", "notif_posts" -> {
                    updatePushStatus()
                    ForumWorker.schedule(ctx)
                    if (key == "notif_enabled" && Prefs.notifEnabled(ctx)) askPermission()
                }
            }
        }

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)

            findPreference<androidx.preference.Preference>("version")?.summary = BuildConfig.VERSION_NAME

            findPreference<androidx.preference.Preference>("push_status")?.setOnPreferenceClickListener {
                Push.refresh(requireContext(), force = true)
                Toast.makeText(requireContext(), "Enregistrement push relancé…", Toast.LENGTH_SHORT).show()
                view?.postDelayed({ updatePushStatus() }, 3000)
                true
            }
            findPreference<androidx.preference.Preference>("notif_test")?.setOnPreferenceClickListener {
                askPermission()
                ForumWorker.runNow(requireContext())
                Toast.makeText(requireContext(), "Vérification lancée…", Toast.LENGTH_SHORT).show()
                true
            }
            findPreference<androidx.preference.Preference>("update_check")?.apply {
                summary = "Version installée : ${BuildConfig.VERSION_NAME}"
                setOnPreferenceClickListener {
                    startActivity(
                        Intent(requireContext(), MainActivity::class.java)
                            .setAction(MainActivity.ACTION_UPDATE)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                    requireActivity().finish()
                    true
                }
            }
            findPreference<androidx.preference.Preference>("battery")?.setOnPreferenceClickListener {
                tryStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                true
            }
            findPreference<androidx.preference.Preference>("notif_system")?.setOnPreferenceClickListener {
                tryStart(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
                )
                true
            }
        }

        private fun askPermission() {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        private fun tryStart(intent: Intent) {
            try {
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(requireContext(), "Réglage indisponible sur ce téléphone", Toast.LENGTH_SHORT).show()
            }
        }

        private fun updatePushStatus() {
            val ctx = context ?: return
            findPreference<androidx.preference.Preference>("push_status")?.summary = Push.status(ctx)
            val chosen = Prefs.intervalMinutes(ctx)
            val eff = ForumWorker.effectiveMinutes(ctx)
            fun every(m: Int) = when {
                m == 60 -> "toutes les heures"
                m > 60 -> "toutes les ${m / 60} h"
                else -> "toutes les $m min"
            }
            findPreference<androidx.preference.Preference>("notif_interval")?.summary = when {
                eff != chosen ->
                    "Push actif : vérification de secours ${every(eff)}. Ton choix (${every(chosen)}) reprend si le push tombe."
                Push.active(ctx) && Prefs.notifPosts(ctx) ->
                    "${every(chosen).replaceFirstChar { it.uppercase() }} : nécessaire pour « Tous les nouveaux messages », qui ne passe pas par le push"
                else ->
                    "${every(chosen).replaceFirstChar { it.uppercase() }} : prend le relais quand le push instantané ne fonctionne pas"
            }
        }

        override fun onResume() {
            super.onResume()
            updatePushStatus()
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                .registerOnSharedPreferenceChangeListener(listener)
        }

        override fun onPause() {
            PreferenceManager.getDefaultSharedPreferences(requireContext())
                .unregisterOnSharedPreferenceChangeListener(listener)
            super.onPause()
        }
    }
}
