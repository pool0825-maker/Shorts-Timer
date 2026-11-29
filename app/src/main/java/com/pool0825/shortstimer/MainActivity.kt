package com.pool0825.shortstimer

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * 설정 화면.
 * 접근성 권한 상태, 감지 대상 앱, 제한 시간, 종료 방식을 설정하고 SharedPreferences에 저장한다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences

    /** 화면 값을 코드로 채우는 동안에는 리스너가 저장을 하지 않도록 막는 플래그 */
    private var bindingUi = false

    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusDetail: TextView
    private lateinit var switchMaster: MaterialSwitch
    private lateinit var switchYoutube: MaterialSwitch
    private lateinit var switchInstagram: MaterialSwitch
    private lateinit var tvYoutubeState: TextView
    private lateinit var tvInstagramState: TextView
    private lateinit var groupLimit: MaterialButtonToggleGroup
    private lateinit var tvLimitSummary: TextView
    private lateinit var groupExit: RadioGroup
    private lateinit var tvVersion: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = Prefs.get(this)

        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvStatusDetail = findViewById(R.id.tvStatusDetail)
        switchMaster = findViewById(R.id.switchMaster)
        switchYoutube = findViewById(R.id.switchYoutube)
        switchInstagram = findViewById(R.id.switchInstagram)
        tvYoutubeState = findViewById(R.id.tvYoutubeState)
        tvInstagramState = findViewById(R.id.tvInstagramState)
        groupLimit = findViewById(R.id.groupLimit)
        tvLimitSummary = findViewById(R.id.tvLimitSummary)
        groupExit = findViewById(R.id.groupExit)
        tvVersion = findViewById(R.id.tvVersion)

        findViewById<MaterialButton>(R.id.btnOpenSettings).setOnClickListener {
            openAccessibilitySettings()
        }

        // 앱 전체 ON/OFF
        switchMaster.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            if (checked && !isServiceEnabled()) {
                // 접근성 권한이 없으면 켤 수 없다.
                bindingUi = true
                switchMaster.isChecked = false
                bindingUi = false
                Toast.makeText(this, R.string.toast_permission_needed, Toast.LENGTH_SHORT).show()
                updateStatus()
                return@setOnCheckedChangeListener
            }
            prefs.edit().putBoolean(Prefs.KEY_ENABLED, checked).apply()
            updateStatus()
        }

        switchYoutube.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            prefs.edit().putBoolean(Prefs.KEY_YOUTUBE, checked).apply()
            ensureAtLeastOneTarget(switchYoutube, tableChecked = checked)
        }

        switchInstagram.setOnCheckedChangeListener { _, checked ->
            if (bindingUi) return@setOnCheckedChangeListener
            prefs.edit().putBoolean(Prefs.KEY_INSTAGRAM, checked).apply()
            ensureAtLeastOneTarget(switchInstagram, tableChecked = checked)
        }

        // 제한 시간
        groupLimit.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (bindingUi || !isChecked) return@addOnButtonCheckedListener
            val seconds = findViewById<MaterialButton>(checkedId).tag?.toString()?.toIntOrNull()
                ?: Prefs.DEFAULT_LIMIT_SECONDS
            prefs.edit().putInt(Prefs.KEY_LIMIT_SECONDS, seconds).apply()
            updateLimitSummary()
        }

        // 종료 방식
        groupExit.setOnCheckedChangeListener { _, checkedId ->
            if (bindingUi) return@setOnCheckedChangeListener
            val action = if (checkedId == R.id.rbHome) Prefs.ACTION_HOME else Prefs.ACTION_BACK
            prefs.edit().putString(Prefs.KEY_EXIT_ACTION, action).apply()
        }

        tvVersion.text = getString(R.string.version_label, appVersionName())
        updateInstalledStates()
    }

    override fun onResume() {
        super.onResume()
        // 접근성 설정 화면에서 돌아오면 권한 상태가 바뀌어 있을 수 있으므로 다시 읽는다.
        bindUiFromPrefs()
        updateStatus()
    }

    // ---------------------------------------------------------------- 화면 ↔ 설정

    private fun bindUiFromPrefs() {
        bindingUi = true

        switchMaster.isChecked = prefs.getBoolean(Prefs.KEY_ENABLED, true)
        switchYoutube.isChecked = prefs.getBoolean(Prefs.KEY_YOUTUBE, true)
        switchInstagram.isChecked = prefs.getBoolean(Prefs.KEY_INSTAGRAM, true)

        val seconds = Prefs.limitSeconds(prefs)
        val buttonId = when (seconds) {
            60 -> R.id.btnLimit1
            300 -> R.id.btnLimit5
            600 -> R.id.btnLimit10
            else -> R.id.btnLimit3
        }
        groupLimit.check(buttonId)

        if (Prefs.exitAction(prefs) == Prefs.ACTION_HOME) {
            groupExit.check(R.id.rbHome)
        } else {
            groupExit.check(R.id.rbBack)
        }

        bindingUi = false

        updateLimitSummary()
    }

    private fun updateLimitSummary() {
        val seconds = Prefs.limitSeconds(prefs)
        val minutes = (seconds / 60).coerceAtLeast(1)
        tvLimitSummary.text = getString(R.string.limit_summary_minutes, minutes)
    }

    private fun ensureAtLeastOneTarget(changed: MaterialSwitch, tableChecked: Boolean) {
        if (tableChecked) return
        if (!switchYoutube.isChecked && !switchInstagram.isChecked) {
            bindingUi = true
            changed.isChecked = true
            bindingUi = false
            Toast.makeText(this, R.string.toast_target_needed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateInstalledStates() {
        tvYoutubeState.text = appStateText(
            ShortsTimerAccessibilityService.PKG_YOUTUBE,
            R.string.youtube_pkg
        )
        tvInstagramState.text = appStateText(
            ShortsTimerAccessibilityService.PKG_INSTAGRAM,
            R.string.instagram_pkg
        )
    }

    private fun appStateText(pkg: String, labelRes: Int): String {
        val label = getString(labelRes)
        val state = if (isInstalled(pkg)) R.string.app_installed else R.string.app_not_installed
        return "$label · ${getString(state)}"
    }

    private fun isInstalled(pkg: String): Boolean = try {
        packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun appVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"
    } catch (e: Exception) {
        "1.0"
    }

    // ---------------------------------------------------------------- 권한 상태

    private fun updateStatus() {
        val serviceOn = isServiceEnabled()
        val appOn = prefs.getBoolean(Prefs.KEY_ENABLED, true)

        when {
            !serviceOn -> {
                tvStatusBadge.setText(R.string.status_off)
                tvStatusBadge.setBackgroundResource(R.drawable.status_pill_off)
                tvStatusDetail.setText(R.string.status_permission_off)
            }

            !appOn -> {
                tvStatusBadge.setText(R.string.status_off)
                tvStatusBadge.setBackgroundResource(R.drawable.status_pill_off)
                tvStatusDetail.setText(R.string.status_app_off)
            }

            else -> {
                tvStatusBadge.setText(R.string.status_running)
                tvStatusBadge.setBackgroundResource(R.drawable.status_pill_on)
                tvStatusDetail.setText(R.string.status_running_detail)
            }
        }
    }

    private fun isServiceEnabled(): Boolean {
        val serviceClass = ShortsTimerAccessibilityService::class.java.name
        val manager = getSystemService(AccessibilityManager::class.java)
        if (manager != null) {
            val enabled = manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK
            )
            for (info in enabled) {
                val si = info?.resolveInfo?.serviceInfo ?: continue
                if (si.packageName == packageName &&
                    (si.name == serviceClass || si.name.endsWith("ShortsTimerAccessibilityService"))
                ) {
                    return true
                }
            }
        }
        return isServiceEnabledInSettings()
    }

    private fun isServiceEnabledInSettings(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val serviceClass = ShortsTimerAccessibilityService::class.java.name
        val full = "$packageName/$serviceClass"
        val short = "$packageName/.ShortsTimerAccessibilityService"
        return enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.toast_permission_needed, Toast.LENGTH_SHORT).show()
        }
    }
}
