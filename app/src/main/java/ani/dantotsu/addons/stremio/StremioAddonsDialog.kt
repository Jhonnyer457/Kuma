package ani.dantotsu.addons.stremio

import android.app.Activity
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import ani.dantotsu.R
import ani.dantotsu.copyToClipboard
import ani.dantotsu.snackString
import ani.dantotsu.util.customAlertDialog
import kotlinx.coroutines.launch

/**
 * Gestor de addons de Stremio / Nuvio: pegar enlace (manifest.json o stremio://),
 * activar/desactivar y eliminar. Pulsación larga sobre un addon = copiar su enlace.
 */
fun showStremioAddonsDialog(activity: Activity, onChanged: () -> Unit) {
    val dp = activity.resources.displayMetrics.density
    fun px(v: Int) = (v * dp).toInt()

    val root = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(20), px(8), px(20), px(8))
    }
    val listContainer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    val input = EditText(activity).apply {
        hint = activity.getString(R.string.stremio_addon_hint)
        setSingleLine(true)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
    }
    val addButton = TextView(activity).apply {
        text = activity.getString(R.string.stremio_addon_add)
        textSize = 15f
        setPadding(px(8), px(14), px(8), px(14))
        gravity = Gravity.END
        setTextColor(
            com.google.android.material.color.MaterialColors.getColor(
                this, androidx.appcompat.R.attr.colorPrimary
            )
        )
    }

    lateinit var render: () -> Unit
    render = {
        listContainer.removeAllViews()
        val addons = StremioAddonManager.getAll()
        if (addons.isEmpty()) {
            listContainer.addView(TextView(activity).apply {
                text = activity.getString(R.string.stremio_addons_empty)
                alpha = 0.66f
                setPadding(0, px(8), 0, px(8))
            })
        }
        addons.forEach { addon ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(6), 0, px(6))
            }
            val texts = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val title = buildString {
                append(addon.name)
                if (addon.version.isNotBlank()) append("  v").append(addon.version)
            }
            texts.addView(TextView(activity).apply {
                text = title
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            texts.addView(TextView(activity).apply {
                text = addon.url.removePrefix("https://").removePrefix("http://")
                textSize = 11f
                alpha = 0.6f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            if (addon.resources.isNotEmpty()) {
                texts.addView(TextView(activity).apply {
                    text = addon.resources.joinToString(" · ")
                    textSize = 11f
                    alpha = 0.6f
                })
            }
            texts.setOnLongClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                copyToClipboard(addon.url, true)
                true
            }
            val toggle = SwitchCompat(activity).apply {
                isChecked = addon.enabled
                setOnCheckedChangeListener { _, checked ->
                    StremioAddonManager.setEnabled(addon.url, checked)
                    onChanged()
                }
            }
            val delete = ImageView(activity).apply {
                setImageResource(R.drawable.ic_round_delete_24)
                contentDescription = activity.getString(R.string.remove)
                setPadding(px(12), px(12), px(4), px(12))
                setOnClickListener {
                    StremioAddonManager.remove(addon.url)
                    onChanged()
                    render()
                }
            }
            row.addView(texts)
            row.addView(toggle)
            row.addView(delete)
            listContainer.addView(row)
        }
    }

    addButton.setOnClickListener {
        val text = input.text.toString()
        val scope = (activity as? LifecycleOwner)?.lifecycleScope ?: return@setOnClickListener
        addButton.isEnabled = false
        scope.launch {
            when (val r = StremioAddonManager.add(text)) {
                is AddonAddResult.Added -> {
                    input.setText("")
                    snackString(activity.getString(R.string.stremio_addon_added, r.addon.name), activity)
                    onChanged()
                    render()
                }
                AddonAddResult.InvalidUrl -> snackString(R.string.stremio_addon_invalid_url, activity)
                AddonAddResult.Duplicate -> snackString(R.string.stremio_addon_duplicate, activity)
                AddonAddResult.InvalidManifest -> snackString(R.string.stremio_addon_invalid_manifest, activity)
                is AddonAddResult.Unreachable -> snackString(
                    activity.getString(R.string.stremio_addon_unreachable, r.reason), activity
                )
            }
            addButton.isEnabled = true
        }
    }

    root.addView(listContainer)
    root.addView(View(activity).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(12))
    })
    root.addView(input)
    root.addView(addButton)
    render()

    val scroll = android.widget.ScrollView(activity).apply { addView(root) }
    activity.customAlertDialog().apply {
        setTitle(R.string.stremio_addons)
        setCustomView(scroll)
        setNegButton(R.string.close)
        show()
    }
}
