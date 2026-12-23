package fr.gestionnaire.fichiers.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import fr.gestionnaire.fichiers.R
import fr.gestionnaire.fichiers.core.EntryTexts
import fr.gestionnaire.fichiers.core.Formatters
import fr.gestionnaire.fichiers.model.FileEntry
import fr.gestionnaire.fichiers.model.SortMode

/**
 * Dialogues construits à partir de données pures (détails d'un élément, choix du tri).
 * Les effets (persistance des préférences, rafraîchissement) restent dans l'activité.
 */
object Dialogs {

    fun details(
        ctx: Context,
        entry: FileEntry,
        size: Long,
        count: Int,
        folder: Boolean,
        typeLabel: String,
        location: String,
    ) {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Widgets.detailRow(ctx, "Type", typeLabel))
        box.addView(Widgets.detailRow(ctx, "Emplacement", location))
        box.addView(Widgets.detailRow(ctx, "Taille", Formatters.formatSize(size)))
        if (folder) {
            box.addView(
                Widgets.detailRow(
                    ctx,
                    "Contient",
                    if (count == 1) "1 élément" else "${EntryTexts.formatCount(count)} éléments",
                ),
            )
        }
        box.addView(Widgets.detailRow(ctx, "Modifié le", Formatters.formatDateTime(entry.lastModified)))
        box.addView(Widgets.detailRow(ctx, "Chemin complet", entry.path))
        Ui.dialog(ctx, title = entry.name, content = box, positive = "Fermer", negative = null).show()
    }

    /**
     * Choix du mode de tri (nom, date, taille, type) et du sens (croissant / décroissant).
     * [onPick] reçoit le mode et le sens choisis ; le dialogue est déjà fermé.
     */
    fun sort(
        ctx: Context,
        mode: SortMode,
        asc: Boolean,
        onPick: (SortMode, Boolean) -> Unit,
    ) {
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dlg: Dialog

        fun addChoice(label: String, iconRes: Int, selected: Boolean, picked: SortMode) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 12f), Ui.dp(ctx, 10f), Ui.dp(ctx, 12f))
                background = Ui.ripple(Ui.rounded(ctx, Color.TRANSPARENT, 12f), 0x26FFFFFF)
                isClickable = true
                setOnClickListener {
                    dlg.dismiss()
                    onPick(picked, asc)
                }
            }
            row.addView(
                Ui.icon(ctx, iconRes, if (selected) Ui.ACCENT else Ui.TEXT_SECONDARY, 20).apply {
                    layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 20f), Ui.dp(ctx, 20f)).apply {
                        marginEnd = Ui.dp(ctx, 12f)
                    }
                },
            )
            row.addView(Ui.text(ctx, label, 15f, Ui.TEXT_PRIMARY), LinearLayout.LayoutParams(0, WRAP, 1f))
            row.addView(
                Ui.icon(
                    ctx,
                    if (selected) R.drawable.ic_check_circle else R.drawable.ic_circle_outline,
                    if (selected) Ui.ACCENT else Ui.TEXT_TERTIARY,
                    22,
                ),
            )
            box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 2f) })
        }

        addChoice("Nom", R.drawable.ic_sort, mode == SortMode.NAME, SortMode.NAME)
        addChoice("Date de modification", R.drawable.ic_refresh, mode == SortMode.DATE, SortMode.DATE)
        addChoice("Taille", R.drawable.ic_large, mode == SortMode.SIZE, SortMode.SIZE)
        addChoice("Type", R.drawable.ic_file, mode == SortMode.TYPE, SortMode.TYPE)
        box.addView(
            Widgets.divider(ctx),
            LinearLayout.LayoutParams(MATCH, Ui.dp(ctx, 1f)).apply { topMargin = Ui.dp(ctx, 6f) },
        )

        val order = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 12f), Ui.dp(ctx, 10f), Ui.dp(ctx, 12f))
            background = Ui.ripple(Ui.rounded(ctx, Color.TRANSPARENT, 12f), 0x26FFFFFF)
            isClickable = true
            setOnClickListener {
                dlg.dismiss()
                onPick(mode, !asc)
            }
        }
        val orderIcon = if (asc) R.drawable.ic_list else R.drawable.ic_grid
        order.addView(
            Ui.icon(ctx, orderIcon, Ui.ACCENT, 20).apply {
                layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 20f), Ui.dp(ctx, 20f)).apply {
                    marginEnd = Ui.dp(ctx, 12f)
                }
            },
        )
        order.addView(
            Ui.text(ctx, "Ordre : ${if (asc) "croissant" else "décroissant"} (appuyer pour inverser)", 15f, Ui.TEXT_PRIMARY),
            LinearLayout.LayoutParams(0, WRAP, 1f),
        )
        box.addView(order, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = Ui.dp(ctx, 2f) })

        dlg = Ui.dialog(ctx, title = "Trier par", content = box, negative = "Fermer", positive = null)
        dlg.show()
    }
}
