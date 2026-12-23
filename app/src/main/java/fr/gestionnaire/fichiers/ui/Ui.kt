package fr.gestionnaire.fichiers.ui

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import fr.gestionnaire.fichiers.R
import fr.gestionnaire.fichiers.model.CategoryKey
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import java.util.Locale

/** Constantes de mise en page (les valeurs -1 / -2 sont celles de ViewGroup.LayoutParams). */
const val MATCH = -1
const val WRAP = -2

/** Boîte à outils d'interface : palette, formes, composants et dialogues sombres. */
object Ui {

    // --- Palette « Graphite doux » -----------------------------------------
    // Source de référence de la palette ; colors.xml n'en reprend que les valeurs utiles
    // au thème et son alignement est vérifié par PaletteConsistencyTest.
    const val BG = 0xFF1A1C22.toInt()
    const val SURFACE = 0xFF262A33.toInt()
    const val SURFACE_HIGH = 0xFF30343F.toInt()
    const val STROKE = 0xFF424755.toInt()
    const val STROKE_SOFT = 0xFF343946.toInt()

    const val TEXT_PRIMARY = 0xFFF4F0E8.toInt()
    const val TEXT_SECONDARY = 0xFFB7B5AE.toInt()
    const val TEXT_TERTIARY = 0xFF8B8C92.toInt()

    const val ACCENT = 0xFFE0C08A.toInt()
    const val ACCENT_STRONG = 0xFFB8935C.toInt()
    const val ACCENT_SOFT = 0xFF3B3325.toInt()
    const val ON_ACCENT = 0xFF1E1B16.toInt()
    const val ICE = 0xFFBEC9DD.toInt()
    const val GREEN = 0xFF8FC9AA.toInt()
    const val AMBER = 0xFFDDB07A.toInt()
    const val RED = 0xFFE98D8D.toInt()
    const val PURPLE = 0xFFBCA9E8.toInt()
    const val CYAN = 0xFF8CC1DA.toInt()
    const val PINK = 0xFFE3A5BB.toInt()
    const val ORANGE = 0xFFE5A682.toInt()

    /** Couleur d'accent associée à une catégorie (tuiles, jauges, icônes). */
    fun categoryColor(category: FileCategory): Int = when (category) {
        FileCategory.IMAGES -> GREEN
        FileCategory.VIDEOS -> PURPLE
        FileCategory.AUDIO -> PINK
        FileCategory.DOCUMENTS -> ACCENT
        FileCategory.APK -> ORANGE
        FileCategory.ARCHIVES -> ICE
        FileCategory.OTHER -> TEXT_SECONDARY
    }

    fun categoryIcon(category: FileCategory): Int = when (category) {
        FileCategory.IMAGES -> R.drawable.ic_image
        FileCategory.VIDEOS -> R.drawable.ic_video
        FileCategory.AUDIO -> R.drawable.ic_audio
        FileCategory.DOCUMENTS -> R.drawable.ic_document
        FileCategory.APK -> R.drawable.ic_apk
        FileCategory.ARCHIVES -> R.drawable.ic_archive
        FileCategory.OTHER -> R.drawable.ic_file
    }

    fun categoryLabel(category: FileCategory): String = when (category) {
        FileCategory.IMAGES -> "Images"
        FileCategory.VIDEOS -> "Vidéos"
        FileCategory.AUDIO -> "Audio"
        FileCategory.DOCUMENTS -> "Documents"
        FileCategory.APK -> "Applications"
        FileCategory.ARCHIVES -> "Archives"
        FileCategory.OTHER -> "Autres"
    }

    fun keyLabel(key: CategoryKey): String = when (key) {
        CategoryKey.IMAGES -> "Images"
        CategoryKey.VIDEOS -> "Vidéos"
        CategoryKey.AUDIO -> "Audio"
        CategoryKey.DOCUMENTS -> "Documents"
        CategoryKey.DOWNLOADS -> "Téléchargements"
        CategoryKey.APK -> "APK"
        CategoryKey.ARCHIVES -> "Archives"
    }

    fun keyIcon(key: CategoryKey): Int = when (key) {
        CategoryKey.DOWNLOADS -> R.drawable.ic_download
        else -> categoryIcon(key.fileCategory ?: FileCategory.OTHER)
    }

    fun keyColor(key: CategoryKey): Int = when (key) {
        CategoryKey.DOWNLOADS -> CYAN
        else -> categoryColor(key.fileCategory ?: FileCategory.OTHER)
    }

    /** Couleur + icône de tuile pour un élément (dossier ou fichier). */
    fun styleColor(entry: FileEntry): Int = if (entry.isDir) AMBER else categoryColor(entry.category)

    fun styleIcon(entry: FileEntry): Int = if (entry.isDir) R.drawable.ic_folder else categoryIcon(entry.category)

    fun typeLabel(entry: FileEntry): String {
        if (entry.isDir) return "Dossier"
        val ext = entry.extension.uppercase(Locale.ROOT)
        val label = if (entry.category == FileCategory.OTHER) "Fichier" else categoryLabel(entry.category)
        return if (ext.isEmpty()) label else "$label ($ext)"
    }

    // --- Unités et couleurs ------------------------------------------------

    fun dp(ctx: Context, value: Float): Int = (value * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun dpF(ctx: Context, value: Float): Float = value * ctx.resources.displayMetrics.density

    fun withAlpha(color: Int, alpha: Float): Int = Color.argb(
        (alpha * 255f).toInt().coerceIn(0, 255),
        Color.red(color),
        Color.green(color),
        Color.blue(color),
    )

    fun rounded(
        ctx: Context,
        color: Int,
        radiusDp: Float,
        strokeColor: Int = 0,
        strokeDp: Float = 0f,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpF(ctx, radiusDp)
        setColor(color)
        if (strokeDp > 0f && strokeColor != 0) setStroke(dp(ctx, strokeDp), strokeColor)
    }

    fun ripple(content: Drawable, color: Int = 0x33FFFFFF): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(color), content, null)

    // --- Textes ------------------------------------------------------------

    fun text(ctx: Context, value: CharSequence, sp: Float, color: Int = TEXT_PRIMARY, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            includeFontPadding = false
        }

    fun sectionHeader(ctx: Context, label: String): TextView =
        text(ctx, label, 13f, TEXT_SECONDARY, bold = true).apply {
            letterSpacing = 0.06f
            setPadding(dp(ctx, 4f), dp(ctx, 18f), dp(ctx, 4f), dp(ctx, 8f))
        }

    // --- Icônes et boutons -------------------------------------------------

    fun icon(ctx: Context, res: Int, color: Int, sizeDp: Int = 24, paddingDp: Int = 0): ImageView =
        ImageView(ctx).apply {
            setImageResource(res)
            setColorFilter(color)
            scaleType = ImageView.ScaleType.FIT_CENTER
            if (paddingDp > 0) {
                val p = dp(ctx, paddingDp.toFloat())
                setPadding(p, p, p, p)
            }
            layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp.toFloat()), dp(ctx, sizeDp.toFloat()))
        }

    fun iconButton(
        ctx: Context,
        res: Int,
        tint: Int = TEXT_PRIMARY,
        sizeDp: Int = 44,
        description: String,
        onClick: () -> Unit,
    ): ImageView {
        val p = dp(ctx, 10f)
        val size = dp(ctx, sizeDp.toFloat())
        return ImageView(ctx).apply {
            setImageResource(res)
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(p, p, p, p)
            background = ripple(rounded(ctx, Color.TRANSPARENT, sizeDp / 2f), 0x40FFFFFF)
            layoutParams = LinearLayout.LayoutParams(size, size)
            contentDescription = description
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    /** Fond arrondi teinté d'une tuile (icône, pastille) pour la couleur donnée. */
    fun tileBackground(ctx: Context, color: Int, radiusDp: Float = 12f): GradientDrawable =
        rounded(ctx, withAlpha(color, 0.16f), radiusDp, withAlpha(color, 0.22f), 1f)

    /** Tuile arrondie teintée contenant une icône (dossier, catégorie…). */
    fun tile(
        ctx: Context,
        res: Int,
        color: Int,
        sizeDp: Float = 42f,
        iconDp: Float = 22f,
        radiusDp: Float = 12f,
        selected: Boolean = false,
    ): FrameLayout {
        val size = dp(ctx, sizeDp)
        return FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = if (selected) {
                rounded(ctx, withAlpha(ACCENT, 0.18f), radiusDp, ACCENT, 1.2f)
            } else {
                tileBackground(ctx, color, radiusDp)
            }
            addView(
                ImageView(ctx).apply {
                    setImageResource(res)
                    setColorFilter(color)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                },
                FrameLayout.LayoutParams(dp(ctx, iconDp), dp(ctx, iconDp), Gravity.CENTER),
            )
        }
    }

    /** Jauge horizontale (remplissage [fraction] entre 0 et 1). */
    fun gauge(ctx: Context, fraction: Float, color: Int = ACCENT, heightDp: Float = 8f): LinearLayout {
        val f = fraction.coerceIn(0f, 1f)
        val track = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(ctx, withAlpha(color, 0.16f), heightDp / 2f)
        }
        track.addView(
            View(ctx).apply {
                background = rounded(ctx, color, heightDp / 2f)
            },
            LinearLayout.LayoutParams(0, LINEAR_MATCH, f.coerceAtLeast(0.0001f)),
        )
        if (f < 1f) {
            track.addView(View(ctx), LinearLayout.LayoutParams(0, LINEAR_MATCH, (1f - f).coerceAtLeast(0.0001f)))
        }
        track.layoutParams = LinearLayout.LayoutParams(MATCH, dp(ctx, heightDp))
        return track
    }

    private val LINEAR_MATCH = LinearLayout.LayoutParams.MATCH_PARENT

    /** Grand bouton arrondi (action principale). */
    fun pillButton(
        ctx: Context,
        label: String,
        primary: Boolean = true,
        danger: Boolean = false,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ): TextView {
        val bgColor = when {
            danger -> withAlpha(RED, 0.18f)
            primary -> ACCENT
            else -> SURFACE_HIGH
        }
        val fg = when {
            danger -> RED
            primary -> ON_ACCENT
            else -> TEXT_PRIMARY
        }
        val stroke = when {
            danger -> withAlpha(RED, 0.45f)
            primary -> 0
            else -> STROKE
        }
        return text(ctx, label, 14.5f, if (enabled) fg else TEXT_TERTIARY, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 18f), dp(ctx, 12f), dp(ctx, 18f), dp(ctx, 12f))
            background = ripple(rounded(ctx, if (enabled) bgColor else SURFACE_HIGH, 14f, stroke, 1f), 0x33FFFFFF)
            isClickable = true
            setOnClickListener { if (enabled) onClick() }
        }
    }

    /** Bouton texte plat utilisé dans les dialogues. */
    fun dialogButton(ctx: Context, label: String, color: Int = ACCENT, onClick: () -> Unit): TextView =
        text(ctx, label, 14.5f, color, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(ctx, 48f)
            setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 14f), dp(ctx, 10f))
            background = ripple(rounded(ctx, Color.TRANSPARENT, 12f), 0x33FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
        }

    // --- États vides / chargement -----------------------------------------

    fun emptyState(ctx: Context, iconRes: Int, title: String, message: String): LinearLayout {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 32f), dp(ctx, 32f), dp(ctx, 32f), dp(ctx, 32f))
            layoutParams = FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER)
        }
        col.addView(tile(ctx, iconRes, TEXT_SECONDARY, 60f, 28f, 18f))
        col.addView(
            text(ctx, title, 17f, TEXT_PRIMARY, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(ctx, 16f), 0, 0)
            },
        )
        col.addView(
            text(ctx, message, 13.5f, TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setLineSpacing(dpF(ctx, 3f), 1f)
                setPadding(dp(ctx, 8f), dp(ctx, 8f), dp(ctx, 8f), 0)
            },
        )
        return col
    }

    fun loadingState(ctx: Context, message: String): LinearLayout {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 32f), dp(ctx, 40f), dp(ctx, 32f), dp(ctx, 40f))
            layoutParams = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER)
        }
        col.addView(
            ProgressBar(ctx).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(ACCENT)
            },
            LinearLayout.LayoutParams(dp(ctx, 32f), dp(ctx, 32f)),
        )
        col.addView(
            text(ctx, message, 13.5f, TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(ctx, 12f), 0, 0)
            },
        )
        return col
    }

    fun toast(ctx: Context, message: String) {
        Toast.makeText(ctx.applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    // --- Dialogues ---------------------------------------------------------

    /** ScrollView bornée en hauteur pour le contenu des dialogues. */
    private class MaxHeightScrollView(ctx: Context, private val maxHeight: Int) : ScrollView(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val limited = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, limited)
        }
    }

    /**
     * Dialogue sombre personnalisé (fond arrondi, boutons texte).
     * Le clic sur le bouton positif ferme le dialogue sauf si [autoDismiss] est faux.
     */
    fun dialog(
        ctx: Context,
        title: String? = null,
        message: String? = null,
        content: View? = null,
        positive: String? = null,
        negative: String? = "Annuler",
        neutral: String? = null,
        danger: Boolean = false,
        cancelable: Boolean = true,
        autoDismiss: Boolean = true,
        onNeutral: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        onPositive: (() -> Unit)? = null,
    ): Dialog {
        val pad = dp(ctx, 22f)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, dp(ctx, 14f))
            background = rounded(ctx, SURFACE_HIGH, 24f, STROKE, 1f)
            elevation = dpF(ctx, 12f)
            clipToOutline = true
        }
        if (title != null) {
            root.addView(
                text(ctx, title, 18f, TEXT_PRIMARY, bold = true).apply {
                    setLineSpacing(dpF(ctx, 2f), 1f)
                },
            )
        }
        if (message != null) {
            root.addView(
                text(ctx, message, 14f, TEXT_SECONDARY).apply {
                    setLineSpacing(dpF(ctx, 3f), 1f)
                    setPadding(0, if (title != null) dp(ctx, 10f) else 0, 0, 0)
                },
            )
        }
        if (content != null) {
            val scroll = MaxHeightScrollView(ctx, (ctx.resources.displayMetrics.heightPixels * 0.56f).toInt()).apply {
                isFillViewport = false
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                clipToPadding = false
            }
            content.layoutParams = FrameLayout.LayoutParams(MATCH, WRAP)
            scroll.addView(content)
            root.addView(
                scroll,
                LinearLayout.LayoutParams(MATCH, WRAP).apply {
                    topMargin = if (title != null || message != null) dp(ctx, 16f) else 0
                },
            )
        }

        val buttonRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        root.addView(
            buttonRow,
            LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = if (title != null || message != null || content != null) dp(ctx, 16f) else 0
            },
        )

        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(root)
        dlg.setCancelable(cancelable)
        dlg.setCanceledOnTouchOutside(cancelable)

        if (negative != null) {
            buttonRow.addView(dialogButton(ctx, negative, TEXT_SECONDARY) { dlg.dismiss() })
        }
        if (neutral != null) {
            buttonRow.addView(dialogButton(ctx, neutral, ACCENT) { onNeutral?.invoke() })
        }
        if (positive != null) {
            buttonRow.addView(
                dialogButton(ctx, positive, if (danger) RED else ACCENT) {
                    if (autoDismiss) dlg.dismiss()
                    onPositive?.invoke()
                },
            )
        }
        if (onCancel != null) {
            dlg.setOnCancelListener { onCancel.invoke() }
        }

        dlg.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setDimAmount(0.62f)
        }
        dlg.setOnShowListener {
            dlg.window?.let { w ->
                w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val metrics = ctx.resources.displayMetrics
                val width = (metrics.widthPixels * 0.92f).toInt().coerceAtMost(dp(ctx, 540f))
                w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        return dlg
    }

    /** Dialogue de saisie avec validation ; [validate] renvoie un message d'erreur ou null. */
    fun inputDialog(
        ctx: Context,
        title: String,
        hint: String,
        initial: String,
        positive: String,
        validate: (String) -> String?,
        onOk: (String) -> Unit,
    ) {
        val input = EditText(ctx).apply {
            setText(initial)
            setSelection(text.length)
            this.hint = hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(TEXT_PRIMARY)
            setHintTextColor(TEXT_TERTIARY)
            isSingleLine = true
            inputType = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
            setPadding(dp(ctx, 14f), dp(ctx, 14f), dp(ctx, 14f), dp(ctx, 14f))
            background = rounded(ctx, SURFACE, 14f, STROKE, 1f)
        }
        lateinit var dlg: Dialog
        dlg = dialog(
            ctx = ctx,
            title = title,
            content = input,
            positive = positive,
            negative = "Annuler",
            autoDismiss = false,
            onPositive = {
                val value = input.text.toString().trim()
                val error = validate(value)
                if (error != null) {
                    input.error = error
                } else {
                    dlg.dismiss()
                    onOk(value)
                }
            },
        )
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dlg.show()
        input.requestFocus()
    }

    data class Action(
        val label: String,
        val iconRes: Int? = null,
        val danger: Boolean = false,
        val onClick: () -> Unit,
    )

    /** Menu d'actions présenté sous forme de liste dans un dialogue sombre. */
    fun actionsDialog(ctx: Context, title: String?, actions: List<Action>, message: String? = null) {
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dlg: Dialog
        for (action in actions) {
            val fg = if (action.danger) RED else TEXT_PRIMARY
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 10f), dp(ctx, 13f), dp(ctx, 10f), dp(ctx, 13f))
                background = ripple(rounded(ctx, Color.TRANSPARENT, 12f), 0x26FFFFFF)
                isClickable = true
            }
            if (action.iconRes != null) {
                row.addView(
                    icon(ctx, action.iconRes, if (action.danger) RED else ACCENT, 22).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 22f), dp(ctx, 22f)).apply {
                            marginEnd = dp(ctx, 14f)
                        }
                    },
                )
            }
            row.addView(text(ctx, action.label, 15f, fg))
            row.setOnClickListener {
                dlg.dismiss()
                action.onClick()
            }
            list.addView(
                row,
                LinearLayout.LayoutParams(MATCH, WRAP).apply {
                    topMargin = dp(ctx, 2f)
                },
            )
        }
        dlg = dialog(ctx, title = title, message = message, content = list, negative = null, positive = null)
        dlg.show()
    }

    /** Dialogue de progression indéterminée ; [ProgressHandle.setMessage] est sûr depuis tout thread. */
    class ProgressHandle internal constructor(
        private val dlg: Dialog,
        private val messageView: TextView,
    ) {
        private val main = Handler(Looper.getMainLooper())

        fun setMessage(message: String) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                messageView.text = message
            } else {
                main.post { messageView.text = message }
            }
        }

        fun dismissNow() {
            runCatching { if (dlg.isShowing) dlg.dismiss() }
        }

        fun dismiss() {
            main.post { dismissNow() }
        }
    }

    fun progressDialog(ctx: Context, title: String, message: String): ProgressHandle {
        val messageView = text(ctx, message, 14f, TEXT_SECONDARY).apply {
            setLineSpacing(dpF(ctx, 3f), 1f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(messageView, LinearLayout.LayoutParams(MATCH, WRAP))
        val bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            progressTintList = ColorStateList.valueOf(ACCENT)
        }
        box.addView(
            bar,
            LinearLayout.LayoutParams(MATCH, dp(ctx, 6f)).apply { topMargin = dp(ctx, 16f) },
        )
        val dlg = dialog(ctx, title = title, content = box, negative = null, positive = null, cancelable = false)
        dlg.show()
        return ProgressHandle(dlg, messageView)
    }
}
