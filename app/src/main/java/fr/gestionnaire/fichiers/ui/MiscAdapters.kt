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
import fr.gestionnaire.fichiers.core.FileTypes
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.core.TrashPolicy
import fr.gestionnaire.fichiers.model.FileCategory
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.TrashEntry
import fr.gestionnaire.fichiers.model.ZipEntryInfo

/** Liste des éléments de la corbeille. */
class TrashAdapter(private val ctx: Context) : BaseAdapter() {

    private class Row(
        val entry: TrashEntry,
        val color: Int,
        val iconRes: Int,
        val subtitle: String,
    )

    private var rows: List<Row> = emptyList()
    private val tileBg = HashMap<Int, Drawable>()

    fun submit(list: List<TrashEntry>) {
        val now = System.currentTimeMillis()
        rows = list.map { entry ->
            val color = if (entry.isDir) Ui.AMBER else Ui.categoryColor(FileCategory.OTHER)
            val iconRes = if (entry.isDir) R.drawable.ic_folder else Ui.categoryIcon(FileCategory.OTHER)
            val sizeText = when {
                !entry.isDir -> Formatters.formatSize(entry.size)
                entry.size > 0 -> "Dossier (${Formatters.formatSize(entry.size)})"
                else -> "Dossier"
            }
            val days = TrashPolicy.remainingDays(entry.deletedAt, now)
            val expiry = if (days <= 1) "expire dans moins de 24 h" else "expire dans $days jours"
            val subtitle = "$sizeText · Supprimé le ${Formatters.formatDate(entry.deletedAt)} · $expiry"
            Row(entry, color, iconRes, subtitle)
        }
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position].entry

    override fun getItemId(position: Int): Long = position.toLong()

    private class Holder(val tileHost: FrameLayout, val icon: ImageView, val title: TextView, val subtitle: TextView)

    private fun build(): View {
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
        }
        val subtitle = Ui.text(ctx, "", 12f, Ui.TEXT_SECONDARY).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(Ui.dpF(ctx, 1.5f), 1f)
        }
        column.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(subtitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 3f) })
        root.addView(column, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 12f) })
        root.tag = Holder(tileHost, icon, title, subtitle)
        return root
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView != null && convertView.tag is Holder) {
            view = convertView
            holder = convertView.tag as Holder
        } else {
            view = build()
            holder = view.tag as Holder
        }
        val row = rows[position]
        val entry = row.entry
        holder.icon.setImageResource(row.iconRes)
        holder.icon.setColorFilter(row.color)
        holder.tileHost.background = tileBg.getOrPut(row.color) {
            Ui.tileBackground(ctx, row.color, 12f)
        }
        holder.title.text = entry.name
        holder.subtitle.text = row.subtitle
        return view
    }
}

/** Ligne d'aperçu d'une archive ZIP. */
data class ZipRow(val info: ZipEntryInfo, val displayName: String, val depth: Int, val checked: Boolean)

/** Liste des entrées d'une archive ZIP avec cases à cocher. */
class ZipAdapter(private val ctx: Context) : BaseAdapter() {

    private var rows: List<ZipRow> = emptyList()
    private val tileBg = HashMap<Int, Drawable>()
    private val metaCache = HashMap<String, ZipMeta>()

    private class ZipMeta(val color: Int, val iconRes: Int, val subtitle: String)

    fun submit(list: List<ZipRow>) {
        rows = list
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = position.toLong()

    private class Holder(
        val root: LinearLayout,
        val check: ImageView,
        val tileHost: FrameLayout,
        val icon: ImageView,
        val title: TextView,
        val subtitle: TextView,
    )

    private fun build(): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
            layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
        }
        val check = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val checkSize = Ui.dp(ctx, 22f)
        root.addView(
            check,
            LinearLayout.LayoutParams(checkSize, checkSize).apply { marginEnd = Ui.dp(ctx, 10f) },
        )
        val tileSize = Ui.dp(ctx, 36f)
        val tileHost = FrameLayout(ctx)
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val iconSize = Ui.dp(ctx, 19f)
        tileHost.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        root.addView(tileHost, LinearLayout.LayoutParams(tileSize, tileSize))

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val title = Ui.text(ctx, "", 14f, Ui.TEXT_PRIMARY).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val subtitle = Ui.text(ctx, "", 11.5f, Ui.TEXT_SECONDARY).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        column.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(subtitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 2f) })
        root.addView(column, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 10f) })
        root.tag = Holder(root, check, tileHost, icon, title, subtitle)
        return root
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view: View
        val holder: Holder
        if (convertView != null && convertView.tag is Holder) {
            view = convertView
            holder = convertView.tag as Holder
        } else {
            view = build()
            holder = view.tag as Holder
        }
        val row = rows[position]
        val basePad = Ui.dp(ctx, 10f)
        holder.root.setPadding(
            basePad + Ui.dp(ctx, 13f) * row.depth.coerceAtMost(8),
            Ui.dp(ctx, 8f),
            basePad,
            Ui.dp(ctx, 8f),
        )
        holder.check.setImageResource(if (row.checked) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
        holder.check.setColorFilter(if (row.checked) Ui.ACCENT else Ui.TEXT_TERTIARY)
        val meta = metaCache.getOrPut(row.info.name) {
            val isDir = row.info.isDir
            val category = FileTypes.categoryFor(row.displayName, isDir)
            val color = if (isDir) Ui.AMBER else Ui.categoryColor(category)
            val iconRes = if (isDir) R.drawable.ic_folder_open else Ui.categoryIcon(category)
            val subtitle = if (isDir) "Dossier" else Formatters.formatSize(row.info.size)
            ZipMeta(color, iconRes, subtitle)
        }
        holder.icon.setImageResource(meta.iconRes)
        holder.icon.setColorFilter(meta.color)
        holder.tileHost.background = tileBg.getOrPut(meta.color) {
            Ui.tileBackground(ctx, meta.color, 10f)
        }
        holder.title.text = row.displayName
        holder.subtitle.text = meta.subtitle
        return view
    }
}

/** Lignes de l'écran « Doublons » : en-tête de groupe ou fichier en double. */
sealed class DupRow {
    data class Header(val title: String, val subtitle: String) : DupRow()
    data class Item(val entry: FileEntry, val subtitle: String, val checked: Boolean) : DupRow()
}

class DupAdapter(private val ctx: Context) : BaseAdapter() {

    private var rows: List<DupRow> = emptyList()
    private val tileBg = HashMap<Int, Drawable>()

    fun submit(list: List<DupRow>) {
        rows = list
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): Any = rows[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getViewTypeCount(): Int = 2

    override fun getItemViewType(position: Int): Int = if (rows[position] is DupRow.Header) 0 else 1

    private class HeaderHolder(val title: TextView, val subtitle: TextView)

    private class ItemHolder(
        val check: ImageView,
        val tileHost: FrameLayout,
        val icon: ImageView,
        val title: TextView,
        val subtitle: TextView,
        val size: TextView,
    )

    private fun buildHeader(): View {
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 16f), Ui.dp(ctx, 10f), Ui.dp(ctx, 6f))
            layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
        }
        val title = Ui.text(ctx, "", 13.5f, Ui.TEXT_PRIMARY, bold = true)
        val subtitle = Ui.text(ctx, "", 12f, Ui.AMBER)
        column.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(subtitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 3f) })
        column.tag = HeaderHolder(title, subtitle)
        return column
    }

    private fun buildItem(): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
            layoutParams = AbsListView.LayoutParams(MATCH, WRAP)
        }
        val check = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val checkSize = Ui.dp(ctx, 22f)
        root.addView(
            check,
            LinearLayout.LayoutParams(checkSize, checkSize).apply { marginEnd = Ui.dp(ctx, 10f) },
        )
        val tileSize = Ui.dp(ctx, 38f)
        val tileHost = FrameLayout(ctx)
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val iconSize = Ui.dp(ctx, 20f)
        tileHost.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        root.addView(tileHost, LinearLayout.LayoutParams(tileSize, tileSize))

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val title = Ui.text(ctx, "", 14.5f, Ui.TEXT_PRIMARY).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val subtitle = Ui.text(ctx, "", 12f, Ui.TEXT_SECONDARY).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        column.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        column.addView(subtitle, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 2f) })
        root.addView(column, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = Ui.dp(ctx, 10f) })

        val size = Ui.text(ctx, "", 12.5f, Ui.TEXT_SECONDARY).apply { maxLines = 1 }
        root.addView(size, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = Ui.dp(ctx, 8f) })
        root.tag = ItemHolder(check, tileHost, icon, title, subtitle, size)
        return root
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        return when (val row = rows[position]) {
            is DupRow.Header -> {
                val view = if (convertView != null && convertView.tag is HeaderHolder) convertView else buildHeader()
                val holder = view.tag as HeaderHolder
                holder.title.text = row.title
                holder.subtitle.text = row.subtitle
                view
            }
            is DupRow.Item -> {
                val view = if (convertView != null && convertView.tag is ItemHolder) convertView else buildItem()
                val holder = view.tag as ItemHolder
                val entry = row.entry
                val color = Ui.styleColor(entry)
                holder.icon.setImageResource(Ui.styleIcon(entry))
                holder.icon.setColorFilter(color)
                holder.tileHost.background = tileBg.getOrPut(color) {
                    Ui.tileBackground(ctx, color, 10f)
                }
                holder.title.text = entry.name
                holder.subtitle.text = row.subtitle
                holder.size.text = Formatters.formatSize(entry.size)
                holder.check.setImageResource(if (row.checked) R.drawable.ic_check_circle else R.drawable.ic_circle_outline)
                holder.check.setColorFilter(if (row.checked) Ui.ACCENT else Ui.TEXT_TERTIARY)
                view
            }
        }
    }
}
