package ani.dantotsu.connections.tmdb

import android.app.Activity
import android.text.InputType
import android.view.LayoutInflater
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import ani.dantotsu.R
import ani.dantotsu.databinding.DialogUserAgentBinding
import ani.dantotsu.snackString
import ani.dantotsu.util.customAlertDialog
import kotlinx.coroutines.launch

/** Diálogo para pegar, validar, cambiar o quitar la credencial de TMDB. */
fun showTmdbKeyDialog(activity: Activity, onChanged: () -> Unit) {
    val view = DialogUserAgentBinding.inflate(LayoutInflater.from(activity))
    val input = view.userAgentTextBox
    input.hint = activity.getString(R.string.tmdb_api_key)
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
    input.setText(Tmdb.apiKey)

    activity.customAlertDialog().apply {
        setTitle(R.string.tmdb_api_key)
        setMessage(R.string.tmdb_api_key_help)
        setCustomView(view.root)
        setPosButton(R.string.tmdb_save) {
            val key = input.text.toString().trim()
            if (key.isEmpty()) {
                snackString(R.string.tmdb_key_empty, activity)
                return@setPosButton
            }
            val scope = (activity as? LifecycleOwner)?.lifecycleScope ?: return@setPosButton
            scope.launch {
                snackString(R.string.tmdb_checking, activity)
                when (val r = Tmdb.check(key)) {
                    is Tmdb.CheckResult.Valid -> {
                        Tmdb.apiKey = key
                        snackString(R.string.tmdb_key_saved, activity)
                        onChanged()
                    }
                    is Tmdb.CheckResult.Rejected ->
                        snackString(R.string.tmdb_key_rejected, activity)
                    is Tmdb.CheckResult.Error -> {
                        // Sin red no se puede validar: se guarda igualmente y se avisa.
                        Tmdb.apiKey = key
                        snackString(
                            activity.getString(R.string.tmdb_key_saved_unverified, r.reason),
                            activity
                        )
                        onChanged()
                    }
                }
            }
        }
        setNegButton(R.string.cancel)
        if (Tmdb.isConfigured) {
            setNeutralButton(R.string.remove) {
                Tmdb.apiKey = ""
                snackString(R.string.tmdb_key_removed, activity)
                onChanged()
            }
        }
        show()
    }
}
