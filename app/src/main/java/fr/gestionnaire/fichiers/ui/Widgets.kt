package fr.gestionnaire.fichiers.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import fr.gestionnaire.fichiers.R
import fr.gestionnaire.fichiers.core.EntryTexts
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.core.Names
import fr.gestionnaire.fichiers.core.StorageRoots
import fr.gestionnaire.fichiers.core.StorageScanner
import fr.gestionnaire.fichiers.model.CategoryKey
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.StorageRoot
import kotlin.math.roundToInt

/**
 * Fabriques de composants d'écran (cartes, tuiles, lignes, fil d'Ariane).
 * Sans état : chaque élément reçoit ses données et ses callbacks, ce qui allège MainActivity.
 */
object Widgets {

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(Ui.STROKE_SOFT)
        layoutParams = LinearLayout.LayoutParams(MATCH, Ui.dp(ctx, 1f))
    }

    fun textAction(ctx: Context, label: String, color: Int = Ui.ACCENT, onClick: () -> Unit): TextView =
        Ui.text(ctx, label, 13.5f, color, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = Ui.dp(ctx, 48f)
            setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 8f), Ui.dp(ctx, 12f), Ui.dp(ctx, 8f))
            background = Ui.ripple(Ui.rounded(ctx, Color.TRANSPARENT, 12f), 0x33FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
        }

    fun sectionHeaderRow(ctx: Context, label: String, action: String?, onAction: () -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = Ui.dp(ctx, 56f)
            setPadding(Ui.dp(ctx, 4f), Ui.dp(ctx, 8f), Ui.dp(ctx, 4f), 0)
        }
        row.addView(
            Ui.text(ctx, label, 13f, Ui.TEXT_SECONDARY, bold = true).apply { letterSpacing = 0.06f },
            LinearLayout.LayoutParams(0, WRAP, 1f),
        )
        if (action != null) {
            row.addView(textAction(ctx, action) { onAction() })
        }
        return row
    }

    fun note(ctx: Context, text: String): TextView = Ui.text(ctx, text, 12.5f, Ui.TEXT_TERTIARY).apply {
        setLineSpacing(Ui.dpF(ctx, 2.5f), 1f)
        setPadding(Ui.dp(ctx, 6f), Ui.dp(ctx, 10f), Ui.dp(ctx, 6f), Ui.dp(ctx, 4f))
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
    }

    fun noteCard(ctx: Context, text: String): TextView = Ui.text(ctx, text, 13f, Ui.TEXT_SECONDARY).apply {
        setLineSpacing(Ui.dpF(ctx, 2.5f), 1f)
        setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 14f), Ui.dp(ctx, 14f), Ui.dp(ctx, 14f))
        background = Ui.rounded(ctx, Ui.SURFACE, 14f, Ui.STROKE_SOFT, 1f)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
    }

    fun cardBox(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 12f), Ui.dp(ctx, 14f), Ui.dp(ctx, 12f))
        background = Ui.rounded(ctx, Ui.SURFACE, 16f, Ui.STROKE_SOFT, 1f)
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
    }

    fun infoRow(
        ctx: Context,
        iconRes: Int,
        title: String,
        subtitle: String?,
        color: Int = Ui.ACCENT,
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 11f), Ui.dp(ctx, 12f), Ui.dp(ctx, 11f))
            background = Ui.ripple(Ui.rounded(ctx, Ui.SURFACE, 14f, Ui.STROKE_SOFT, 1f), 0x22FFFFFF)
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = Ui.dp(ctx, 8f) }
            if (onClick != null) {
                isClickable = true
                setOnClickListener { onClick() }
            }
        }
        row.addView(Ui.tile(ctx, iconRes, color, 38f, 20f, 11f))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            Ui.text(ctx, title, 15f, Ui.TEXT_PRIMARY).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        if (!subtitle.isNullOrEmpty()) {
            col.addView(
                Ui.text(ctx, subtitle, 12.5f, Ui.TEXT_SECONDARY).apply {
                    setPadding(0, Ui.dp(ctx, 2f), 0, 0)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 12f) })
        if (onClick != null) row.addView(Ui.icon(ctx, R.drawable.ic_chevron_right, Ui.TEXT_TERTIARY, 18))
        return row
    }

    fun switchRow(ctx: Context, title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 12f), Ui.dp(ctx, 10f), Ui.dp(ctx, 12f))
            background = Ui.ripple(Ui.rounded(ctx, Ui.SURFACE, 14f, Ui.STROKE_SOFT, 1f), 0x22FFFFFF)
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = Ui.dp(ctx, 8f) }
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(ctx, title, 15f, Ui.TEXT_PRIMARY))
        col.addView(
            Ui.text(ctx, subtitle, 12.5f, Ui.TEXT_SECONDARY).apply { setPadding(0, Ui.dp(ctx, 3f), 0, 0) },
        )
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = Switch(ctx).apply {
            isChecked = checked
            isClickable = false
            isFocusable = false
            thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Ui.TEXT_SECONDARY))
            trackTintList = ColorStateList(states, intArrayOf(Ui.ACCENT_STRONG, Ui.SURFACE_HIGH))
            setOnCheckedChangeListener { _, value -> onChanged(value) }
        }
        row.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = Ui.dp(ctx, 10f) })
        row.setOnClickListener { sw.isChecked = !sw.isChecked }
        return row
    }

    fun volumeCard(ctx: Context, root: StorageRoot, onClick: () -> Unit): LinearLayout {
        val vol = StorageScanner.volume(root.path)
        val color = if (root.removable) Ui.CYAN else Ui.ACCENT
        val iconRes = if (root.removable) R.drawable.ic_sdcard else R.drawable.ic_phone
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 14f), Ui.dp(ctx, 14f), Ui.dp(ctx, 14f), Ui.dp(ctx, 14f))
            background = Ui.ripple(Ui.rounded(ctx, Ui.SURFACE, 16f, Ui.STROKE_SOFT, 1f), 0x22FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = Ui.dp(ctx, 10f) }
        }
        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(Ui.tile(ctx, iconRes, color, 42f, 22f, 12f))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            Ui.text(ctx, root.label, 15f, Ui.TEXT_PRIMARY, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        val sub = if (vol != null) {
            "${Formatters.formatSize(vol.used)} utilisés sur ${Formatters.formatSize(vol.total)}"
        } else {
            "Espace indisponible"
        }
        col.addView(Ui.text(ctx, sub, 12.5f, Ui.TEXT_SECONDARY).apply { setPadding(0, Ui.dp(ctx, 3f), 0, 0) })
        head.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 12f) })
        head.addView(Ui.icon(ctx, R.drawable.ic_chevron_right, Ui.TEXT_TERTIARY, 18))
        card.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        if (vol != null && vol.total > 0) {
            val fraction = (vol.used.toDouble() / vol.total.toDouble()).toFloat().coerceIn(0f, 1f)
            card.addView(
                Ui.gauge(ctx, fraction, color, 8f),
                LinearLayout.LayoutParams(MATCH, Ui.dp(ctx, 8f)).apply { topMargin = Ui.dp(ctx, 12f) },
            )
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, Ui.dp(ctx, 6f), 0, 0)
            }
            row.addView(
                Ui.text(ctx, "${percent(vol.used, vol.total)} % utilisés", 12f, Ui.TEXT_SECONDARY),
                LinearLayout.LayoutParams(0, WRAP, 1f),
            )
            row.addView(Ui.text(ctx, "${Formatters.formatSize(vol.free)} libres", 12f, Ui.TEXT_SECONDARY))
            card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        return card
    }

    fun recentCard(ctx: Context, entry: FileEntry, onClick: () -> Unit): LinearLayout {
        val color = Ui.styleColor(entry)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 12f), Ui.dp(ctx, 12f), Ui.dp(ctx, 12f))
            background = Ui.ripple(Ui.rounded(ctx, Ui.SURFACE, 16f, Ui.STROKE_SOFT, 1f), 0x22FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 136f), WRAP).apply { marginEnd = Ui.dp(ctx, 10f) }
        }
        card.addView(Ui.tile(ctx, Ui.styleIcon(entry), color, 40f, 21f, 12f))
        card.addView(
            Ui.text(ctx, entry.name, 13f, Ui.TEXT_PRIMARY).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setLineSpacing(Ui.dpF(ctx, 1.5f), 1f)
                setPadding(0, Ui.dp(ctx, 10f), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        card.addView(
            Ui.text(ctx, Formatters.formatSize(entry.size), 11.5f, Ui.TEXT_SECONDARY).apply {
                setPadding(0, Ui.dp(ctx, 4f), 0, 0)
                maxLines = 1
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        return card
    }

    fun categoryTile(ctx: Context, key: CategoryKey, count: Int?, onClick: () -> Unit): LinearLayout {
        val color = Ui.keyColor(key)
        val tile = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(ctx, 6f), Ui.dp(ctx, 12f), Ui.dp(ctx, 6f), Ui.dp(ctx, 10f))
            background = Ui.ripple(Ui.rounded(ctx, Ui.SURFACE, 16f, Ui.STROKE_SOFT, 1f), 0x22FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 104f), WRAP).apply { marginEnd = Ui.dp(ctx, 10f) }
        }
        val box = FrameLayout(ctx).apply {
            background = Ui.tileBackground(ctx, color, 14f)
        }
        box.addView(
            ImageView(ctx).apply {
                setImageResource(Ui.keyIcon(key))
                setColorFilter(color)
                scaleType = ImageView.ScaleType.FIT_CENTER
            },
            FrameLayout.LayoutParams(Ui.dp(ctx, 24f), Ui.dp(ctx, 24f), Gravity.CENTER),
        )
        tile.addView(box, LinearLayout.LayoutParams(Ui.dp(ctx, 46f), Ui.dp(ctx, 46f)))
        tile.addView(
            Ui.text(ctx, Ui.keyLabel(key), 11.5f, Ui.TEXT_PRIMARY).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, Ui.dp(ctx, 8f), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        val (countText, countColor) = when {
            count == null -> "…" to Ui.TEXT_TERTIARY
            count == 0 -> "Aucun" to Ui.TEXT_TERTIARY
            else -> EntryTexts.formatCount(count) to color
        }
        tile.addView(
            Ui.text(ctx, countText, 11f, countColor).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, Ui.dp(ctx, 3f), 0, 0)
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        return tile
    }

    fun largestRow(ctx: Context, rank: Int, entry: FileEntry, location: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(ctx, 9f), 0, Ui.dp(ctx, 9f))
            background = Ui.ripple(Ui.rounded(ctx, Color.TRANSPARENT, 10f), 0x22FFFFFF)
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        }
        row.addView(
            Ui.text(ctx, rank.toString(), 13f, Ui.TEXT_TERTIARY, bold = true).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(Ui.dp(ctx, 22f), WRAP),
        )
        val color = Ui.styleColor(entry)
        row.addView(Ui.tile(ctx, Ui.styleIcon(entry), color, 34f, 18f, 10f))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(
            Ui.text(ctx, entry.name, 14f, Ui.TEXT_PRIMARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        col.addView(
            Ui.text(ctx, "${Formatters.formatSize(entry.size)} · $location", 12f, Ui.TEXT_SECONDARY).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, Ui.dp(ctx, 2f), 0, 0)
            },
        )
        row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 10f) })
        return row
    }

    fun detailRow(ctx: Context, label: String, value: String): LinearLayout {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Ui.dp(ctx, 10f), 0, 0)
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        }
        col.addView(Ui.text(ctx, label, 12f, Ui.TEXT_TERTIARY))
        col.addView(
            Ui.text(ctx, value, 14.5f, Ui.TEXT_PRIMARY).apply {
                setPadding(0, Ui.dp(ctx, 3f), 0, 0)
                setLineSpacing(Ui.dpF(ctx, 2f), 1f)
            },
        )
        return col
    }

    fun crumbs(ctx: Context, roots: List<StorageRoot>, dirPath: String, onNavigate: (String) -> Unit): HorizontalScrollView {
        val scroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(Ui.dp(ctx, 12f), Ui.dp(ctx, 2f), Ui.dp(ctx, 12f), Ui.dp(ctx, 2f))
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chain = ArrayList<Pair<String, String>>()
        val root = StorageRoots.rootFor(roots, dirPath)
        if (root != null) {
            chain.add(root.path to root.label)
            val rel = if (dirPath == root.path) "" else Names.relativePath(root.path, dirPath)
            if (rel.isNotEmpty()) {
                var acc = root.path.trimEnd('/')
                for (seg in rel.split('/').filter { it.isNotEmpty() }) {
                    acc = "$acc/$seg"
                    chain.add(acc to seg)
                }
            }
        } else {
            var acc = ""
            for (seg in dirPath.split('/').filter { it.isNotEmpty() }) {
                acc = "$acc/$seg"
                chain.add(acc to seg)
            }
            if (chain.isEmpty()) chain.add("/" to "/")
        }
        for ((i, item) in chain.withIndex()) {
            if (i > 0) {
                row.addView(
                    Ui.icon(ctx, R.drawable.ic_chevron_right, Ui.TEXT_TERTIARY, 14),
                    LinearLayout.LayoutParams(Ui.dp(ctx, 14f), Ui.dp(ctx, 14f)).apply {
                        marginStart = Ui.dp(ctx, 2f)
                        marginEnd = Ui.dp(ctx, 2f)
                    },
                )
            }
            val isLast = i == chain.lastIndex
            val chip = Ui.text(ctx, item.second, 13f, if (isLast) Ui.ACCENT else Ui.TEXT_SECONDARY, bold = isLast).apply {
                gravity = Gravity.CENTER
                minHeight = Ui.dp(ctx, 48f)
                setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 6f), Ui.dp(ctx, 10f), Ui.dp(ctx, 6f))
                background = Ui.rounded(
                    ctx,
                    if (isLast) Ui.ACCENT_SOFT else Ui.SURFACE,
                    10f,
                    if (isLast) Ui.withAlpha(Ui.ACCENT, 0.3f) else Ui.STROKE_SOFT,
                    1f,
                )
                maxLines = 1
                if (!isLast) {
                    isClickable = true
                    setOnClickListener { onNavigate(item.first) }
                }
            }
            row.addView(chip)
        }
        scroll.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
        return scroll
    }

    /** Écran d'autorisation d'accès au stockage (affiché tant que la permission manque). */
    fun permissionScreen(ctx: Context, onRequest: () -> Unit): LinearLayout {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(ctx, 28f), Ui.dp(ctx, 28f), Ui.dp(ctx, 28f), Ui.dp(ctx, 28f))
        }
        val box = FrameLayout(ctx)
        box.addView(
            Ui.tile(ctx, R.drawable.ic_shield, Ui.ACCENT, 72f, 34f, 22f),
            FrameLayout.LayoutParams(Ui.dp(ctx, 72f), Ui.dp(ctx, 72f), Gravity.CENTER),
        )
        col.addView(box, LinearLayout.LayoutParams(Ui.dp(ctx, 72f), Ui.dp(ctx, 72f)))
        col.addView(
            Ui.text(ctx, "Accès au stockage requis", 21f, Ui.TEXT_PRIMARY, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(ctx, 20f), 0, 0)
            },
        )
        col.addView(
            Ui.text(
                ctx,
                "Le Gestionnaire a besoin de lire et modifier les fichiers de votre appareil pour parcourir le stockage interne et la carte SD, créer, renommer, copier ou supprimer des fichiers.\n\nAucune donnée n'est envoyée sur Internet : l'application ne dispose d'aucun accès réseau.",
                14f,
                Ui.TEXT_SECONDARY,
            ).apply {
                gravity = Gravity.CENTER
                setLineSpacing(Ui.dpF(ctx, 3f), 1f)
                setPadding(Ui.dp(ctx, 6f), Ui.dp(ctx, 14f), Ui.dp(ctx, 6f), 0)
            },
        )
        val button = Ui.pillButton(ctx, "Autoriser l'accès", primary = true) { onRequest() }
        col.addView(
            button,
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 26f) },
        )
        col.addView(
            Ui.text(
                ctx,
                "Sur Android 11 et plus, activez « Autoriser la gestion de tous les fichiers » sur l'écran suivant.",
                12f,
                Ui.TEXT_TERTIARY,
            ).apply {
                gravity = Gravity.CENTER
                setLineSpacing(Ui.dpF(ctx, 2f), 1f)
                setPadding(0, Ui.dp(ctx, 14f), 0, 0)
            },
        )
        return col
    }

    private fun percent(part: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((part.toDouble() * 100.0 / total.toDouble()).roundToInt()).coerceIn(0, 100)
    }
}
