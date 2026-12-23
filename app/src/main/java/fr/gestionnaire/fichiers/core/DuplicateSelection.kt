package fr.gestionnaire.fichiers.core

import fr.gestionnaire.fichiers.model.DuplicateGroup
import fr.gestionnaire.fichiers.model.FileEntry

/**
 * Règles de sélection de l'écran « Doublons ».
 *
 * Garde-fou principal : une copie au moins est toujours conservée dans chaque groupe.
 * La suppression depuis cet écran ne peut donc jamais retirer la dernière copie d'un fichier.
 */
object DuplicateSelection {

    /**
     * Sélection initiale : toutes les copies sauf la première de chaque groupe
     * (la plus ancienne, choisie comme copie à conserver).
     */
    fun defaultChecked(groups: List<DuplicateGroup>): Set<String> {
        val out = HashSet<String>()
        for (g in groups) {
            for (i in 1 until g.files.size) out.add(g.files[i].path)
        }
        return out
    }

    /**
     * Vrai si cocher [path] laisse encore au moins une copie non cochée dans son groupe.
     * Renvoie vrai si [path] n'appartient à aucun groupe (aucune contrainte).
     */
    fun canCheck(groups: List<DuplicateGroup>, checked: Set<String>, path: String): Boolean {
        val group = groups.firstOrNull { g -> g.files.any { it.path == path } } ?: return true
        return group.files.any { it.path != path && it.path !in checked }
    }

    /** Groupes dont toutes les copies sont cochées (état interdit, bloqué aussi par sécurité). */
    fun fullyCheckedGroups(groups: List<DuplicateGroup>, checked: Set<String>): List<DuplicateGroup> =
        groups.filter { g -> g.files.isNotEmpty() && g.files.all { it.path in checked } }

    /**
     * Fichiers réellement proposés à la corbeille : uniquement les copies cochées
     * des groupes où au moins une copie reste en place.
     */
    fun filesToTrash(groups: List<DuplicateGroup>, checked: Set<String>): List<FileEntry> {
        val out = ArrayList<FileEntry>()
        for (g in groups) {
            if (g.files.isEmpty() || g.files.all { it.path in checked }) continue
            for (f in g.files) if (f.path in checked) out.add(f)
        }
        return out
    }
}
