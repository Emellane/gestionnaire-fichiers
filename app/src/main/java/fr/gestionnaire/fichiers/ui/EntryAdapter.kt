package fr.gestionnaire.fichiers.ui

import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import fr.gestionnaire.fichiers.R
import fr.gestionnaire.fichiers.core.EntryTexts
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.StorageRoot

/** Ligne affichée par [EntryAdapter] : un élément + son sous-titre (liste et grille), calculés à la demande. */
class EntryRow private constructor(
    val entry: FileEntry,
    private val mode: Mode,
    private val roots: List<StorageRoot>,
    private val fixedSubtitle: String,
    private val fixedCompactSubtitle: String,
) {
    private enum class Mode { BROWSER, LOCATED, FIXED }

    private var cachedSubtitle: String? = null
    private var cachedCompactSubtitle: String? = null

    val subtitle: String
        get() {
            cachedSubtitle?.let { return it }
            val value = when (mode) {
                Mode.BROWSER -> EntryTexts.browserRow(entry)
                Mode.LOCATED -> EntryTexts.locatedSubtitle(entry, roots)
                Mode.FIXED -> fixedSubtitle
            }
            cachedSubtitle = value
            return value
        }

    val compactSubtitle: String
        get() {
            cachedCompactSubtitle?.let { return it }
            val value = when (mode) {
                Mode.FIXED -> fixedCompactSubtitle
                else -> EntryTexts.compactSubtitle(entry)
            }
            cachedCompactSubtitle = value
            return value
        }

    val path: String get() = entry.path

    companion object {
        fun browser(entry: FileEntry): EntryRow = EntryRow(entry, Mode.BROWSER, emptyList(), "", "")

        fun located(entry: FileEntry, roots: List<StorageRoot>): EntryRow =
            EntryRow(entry, Mode.LOCATED, roots, "", "")

        fun fixed(entry: FileEntry, subtitle: String, compactSubtitle: String = subtitle): EntryRow =
            EntryRow(entry, Mode.FIXED, emptyList(), subtitle, compactSubtitle)
    }
}

/**
 * Adaptateur liste / grille pour les fichiers et dossiers.
 * En mode sélection, un cercle apparaît sur chaque ligne et les éléments cochés sont surlignés.
 */
class EntryAdapter(private val ctx: Context) : BaseAdapter() {

    var rows: List<EntryRow> = emptyList()
        private set
    var grid: Boolean = false
    var selectionMode: Boolean = false
    val selected: MutableSet<String> = HashSet()
    var favorites: Set<String> = emptySet()

    private val selectedListBg: Drawable =
        Ui.rounded(ctx, Ui.withAlpha(Ui.ACCENT, 0.14f), 14f, Ui.withAlpha(Ui.ACCENT, 0.35f), 1f)
    private val selectedGridBg: Drawable =
        Ui.rounded(ctx, Ui.withAlpha(Ui.ACCENT, 0.16f), 16f, Ui.withAlpha(Ui.ACCENT, 0.45f), 1f)
    private val tileBgList = HashMap<Int, Drawable>()
    private val tileBgGrid = HashMap<Int, Drawable>()

    fun submit(items: List<EntryRow>, keepSelection: Boolean = false) {
        rows = items
        if (keepSelection) {
            val valid = items.map { it.path }.toSet()
            selected.retainAll(valid)
        } else {
            selected.clear()
            selectionMode = false
        }
        if (selected.isEmpty()) selectionMode = false
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val row = rows[position]
        return if (grid) bindGrid(convertView, row) else bindList(convertView, row)
    }

    // --- Vue liste ---------------------------------------------------------

    private class ListHolder(
        val tileHost: FrameLayout,
        val icon: ImageView,
        val title: TextView,
        val subtitle: TextView,
        val star: ImageView,
        val check: ImageView,
    )

    private fun buildList(): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
            layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
        }
        val tileSize = Ui.dp(ctx, 42f)
        val tileHost = FrameLayout(ctx)
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val iconSize = Ui.dp(ctx, 22f)
        tileHost.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        root.addView(tileHost, LinearLayout.LayoutParams(tileSize, tileSize))

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val title = Ui.text(ctx, "", 15f, Ui.TEXT_PRIMARY).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(Ui.dpF(ctx, 1.5f), 1f)
        }
        val subtitle = Ui.text(ctx, "", 12.5f, Ui.TEXT_SECONDARY).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(Ui.dpF(ctx, 1f), 1f)
        }
        column.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(
            subtitle,
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 3f) },
        )
        root.addView(
            column,
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 12f) },
        )

        val star = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_star)
            setColorFilter(Ui.AMBER)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(
            star,
            LinearLayout.LayoutParams(Ui.dp(ctx, 15f), Ui.dp(ctx, 15f)).apply { marginStart = Ui.dp(ctx, 8f) },
        )

        val checkSize = Ui.dp(ctx, 22f)
        val check = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(
            check,
            LinearLayout.LayoutParams(checkSize, checkSize).apply { marginStart = Ui.dp(ctx, 8f) },
        )

        root.tag = ListHolder(tileHost, icon, title, subtitle, star, check)
        return root
    }

    private fun bindList(convertView: View?, row: EntryRow): View {
        val view: View
        val holder: ListHolder
        if (convertView != null && convertView.tag is ListHolder) {
            view = convertView
            holder = convertView.tag as ListHolder
        } else {
            view = buildList()
            holder = view.tag as ListHolder
        }
        val entry = row.entry
        val color = Ui.styleColor(entry)
        holder.icon.setImageResource(Ui.styleIcon(entry))
        holder.icon.setColorFilter(color)
        holder.tileHost.background = tileBgList.getOrPut(color) {
            Ui.tileBackground(ctx, color, 12f)
        }
        holder.title.text = entry.name
        holder.subtitle.text = row.subtitle
        holder.star.visibility = if (entry.path in favorites) View.VISIBLE else View.GONE
        val isSelected = selectionMode && entry.path in selected
        if (selectionMode) {
            holder.check.visibility = View.VISIBLE
            holder.check.setImageResource(if (isSelected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
            holder.check.setColorFilter(if (isSelected) Ui.ACCENT else Ui.TEXT_TERTIARY)
        } else {
            holder.check.visibility = View.GONE
        }
        view.background = if (isSelected) selectedListBg else null
        return view
    }

    // --- Vue grille --------------------------------------------------------

    private class GridHolder(
        val tileHost: FrameLayout,
        val icon: ImageView,
        val badge: ImageView,
        val title: TextView,
        val subtitle: TextView,
    )

    private fun buildGrid(): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(Ui.dp(ctx, 4f), Ui.dp(ctx, 10f), Ui.dp(ctx, 4f), Ui.dp(ctx, 8f))
            layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
        }
        val tileSize = Ui.dp(ctx, 56f)
        val tileHost = FrameLayout(ctx)
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val iconSize = Ui.dp(ctx, 28f)
        tileHost.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))

        val badge = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = Ui.rounded(ctx, Ui.BG, 10f)
        }
        val badgeSize = Ui.dp(ctx, 20f)
        tileHost.addView(
            badge,
            FrameLayout.LayoutParams(badgeSize, badgeSize, Gravity.TOP or Gravity.END).apply {
                topMargin = Ui.dp(ctx, -4f)
                marginEnd = Ui.dp(ctx, -4f)
            },
        )
        root.addView(tileHost, LinearLayout.LayoutParams(tileSize, tileSize))

        val title = Ui.text(ctx, "", 12.5f, Ui.TEXT_PRIMARY).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(Ui.dpF(ctx, 1f), 1f)
        }
        root.addView(
            title,
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 8f) },
        )
        val subtitle = Ui.text(ctx, "", 11f, Ui.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        root.addView(
            subtitle,
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 2f) },
        )
        root.tag = GridHolder(tileHost, icon, badge, title, subtitle)
        return root
    }

    private fun bindGrid(convertView: View?, row: EntryRow): View {
        val view: View
        val holder: GridHolder
        if (convertView != null && convertView.tag is GridHolder) {
            view = convertView
            holder = convertView.tag as GridHolder
        } else {
            view = buildGrid()
            holder = view.tag as GridHolder
        }
        val entry = row.entry
        val color = Ui.styleColor(entry)
        holder.icon.setImageResource(Ui.styleIcon(entry))
        holder.icon.setColorFilter(color)
        holder.tileHost.background = tileBgGrid.getOrPut(color) {
            Ui.tileBackground(ctx, color, 16f)
        }
        holder.title.text = entry.name
        holder.subtitle.text = row.compactSubtitle
        val isSelected = selectionMode && entry.path in selected
        if (selectionMode) {
            holder.badge.visibility = View.VISIBLE
            holder.badge.setImageResource(if (isSelected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
            holder.badge.setColorFilter(if (isSelected) Ui.ACCENT else Ui.TEXT_TERTIARY)
        } else {
            holder.badge.visibility = View.GONE
        }
        view.background = if (isSelected) selectedGridBg else null
        return view
    }
}
