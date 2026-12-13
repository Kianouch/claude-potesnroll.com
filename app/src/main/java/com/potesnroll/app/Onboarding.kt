package com.potesnroll.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton

object Onboarding {
    /** Vrai au tout premier lancement après une installation neuve. */
    fun needed(ctx: Context): Boolean {
        if (Prefs.flag(ctx, "onboarded")) return false
        if (Prefs.string(ctx, "ua") != null) {
            // Mise à jour d'une version précédente : l'appli est déjà réglée
            Prefs.setFlag(ctx, "onboarded")
            return false
        }
        return true
    }
}

/** Premier lancement : bienvenue, notifications, batterie. */
class OnboardingActivity : AppCompatActivity() {

    private enum class Step { WELCOME, NOTIFICATIONS, BATTERY }

    private val steps = mutableListOf<Step>()
    private var index = 0
    private var waitingBattery = false

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { next() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.setFlag(this, "onboarded")
        Prefs.setFlag(this, "asked_notif")
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_onboarding)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val side = (32 * resources.displayMetrics.density).toInt()
            v.setPadding(side + bars.left, bars.top, side + bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        steps += Step.WELCOME
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) steps += Step.NOTIFICATIONS
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) steps += Step.BATTERY

        index = savedInstanceState?.getInt("index") ?: 0
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("index", index)
    }

    override fun onResume() {
        super.onResume()
        if (waitingBattery) {
            waitingBattery = false
            next()
        }
    }

    private fun next() {
        index++
        if (index >= steps.size) finish() else show()
    }

    @SuppressLint("BatteryLife")
    private fun show() {
        val title = findViewById<TextView>(R.id.ob_title)
        val text = findViewById<TextView>(R.id.ob_text)
        val primary = findViewById<MaterialButton>(R.id.ob_primary)
        val secondary = findViewById<MaterialButton>(R.id.ob_secondary)
        findViewById<TextView>(R.id.ob_step).text =
            if (steps.size > 1) "${index + 1} / ${steps.size}" else ""
        secondary.visibility = View.VISIBLE
        secondary.text = "Plus tard"
        secondary.setOnClickListener { next() }

        when (steps[index]) {
            Step.WELCOME -> {
                title.text = "Bienvenue sur ${getString(R.string.app_name)}"
                text.text = BuildConfig.TAGLINE + "\n\n" +
                    "Connecte-toi avec ton compte du forum : l'appli te garde connecté pour t'envoyer tes notifications."
                primary.text = if (steps.size > 1) "Commencer" else "C'est parti"
                primary.setOnClickListener { next() }
                secondary.visibility = View.INVISIBLE
            }
            Step.NOTIFICATIONS -> {
                title.text = "Ne rate plus rien"
                text.text = "Reçois une notification quand un pote te répond, te cite ou t'envoie un message privé."
                primary.text = "Activer les notifications"
                primary.setOnClickListener {
                    if (Build.VERSION.SDK_INT >= 33) {
                        notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else next()
                }
            }
            Step.BATTERY -> {
                title.text = "Des notifications à l'heure"
                text.text = "Certains téléphones (Samsung, Xiaomi…) endorment les applis pour économiser la batterie. " +
                    "Autorise ${getString(R.string.app_name)} à rester éveillée pour recevoir tes notifications sans retard."
                primary.text = "Autoriser"
                primary.setOnClickListener {
                    try {
                        waitingBattery = true
                        startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (_: Exception) {
                        waitingBattery = false
                        next()
                    }
                }
            }
        }
    }
}
