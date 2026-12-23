package fr.gestionnaire.fichiers.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import fr.gestionnaire.fichiers.R

/**
 * Conteneur « tirer pour actualiser » natif, sans dépendance AndroidX.
 *
 * L'enfant unique (liste ou ScrollView) est tiré vers le bas lorsque son contenu
 * est déjà tout en haut. Au-delà du seuil, [onRefresh] est appelé et un indicateur
 * circulaire reste affiché jusqu'à [finishRefresh].
 */
class PullRefreshLayout(context: Context, content: View) : FrameLayout(context) {

    var onRefresh: (() -> Unit)? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val refreshThreshold = Ui.dpF(context, 60f)
    private val maxPull = Ui.dpF(context, 112f)
    private val holdOffset = Ui.dpF(context, 58f)
    private val badgeTop = Ui.dp(context, 12f)
    private val fadeOutOffset = Ui.dpF(context, -12f)
    private val settleDuration = 180L

    private val contentView: View = content
    private val arrow: ImageView
    private val progress: ProgressBar
    private val badge: FrameLayout

    private var refreshing = false
    private var dragging = false
    private var pullCandidate = false
    private var activePointerId = -1
    private var startY = 0f
    private var lastY = 0f
    private var dragDistance = 0f

    init {
        arrow = ImageView(context).apply {
            setImageResource(R.drawable.ic_refresh)
            setColorFilter(Ui.ACCENT)
            contentDescription = "Actualiser"
        }
        progress = ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(Ui.ACCENT)
            visibility = View.GONE
        }
        badge = FrameLayout(context).apply {
            background = Ui.rounded(context, Ui.SURFACE_HIGH, 20f, Ui.STROKE, 1f)
            visibility = View.GONE
            addView(arrow, LayoutParams(Ui.dp(context, 20f), Ui.dp(context, 20f), Gravity.CENTER))
            addView(progress, LayoutParams(Ui.dp(context, 22f), Ui.dp(context, 22f), Gravity.CENTER))
        }

        addView(contentView, LayoutParams(MATCH, MATCH))
        addView(
            badge,
            LayoutParams(Ui.dp(context, 40f), Ui.dp(context, 40f), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = badgeTop
            },
        )
    }

    /** Vrai tant que l'indicateur de rafraîchissement est affiché. */
    val isRefreshing: Boolean
        get() = refreshing

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                dragDistance = 0f
                activePointerId = ev.getPointerId(0)
                startY = ev.y
                lastY = startY
                pullCandidate = !refreshing && !contentView.canScrollVertically(-1)
            }

            MotionEvent.ACTION_MOVE -> {
                if (refreshing || dragging || !pullCandidate) return false
                val index = ev.findPointerIndex(activePointerId)
                if (index < 0) return false
                val y = ev.getY(index)
                val dy = y - startY
                if (dy > touchSlop && !contentView.canScrollVertically(-1)) {
                    dragging = true
                    lastY = y
                    dragDistance = ((dy - touchSlop) * RESISTANCE).coerceIn(0f, maxPull)
                    prepareIndicator()
                    applyDrag(dragDistance)
                    return true
                }
            }

            MotionEvent.ACTION_POINTER_UP -> handlePointerUp(ev)

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                pullCandidate = false
                activePointerId = -1
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (refreshing || contentView.canScrollVertically(-1)) return false
                activePointerId = ev.getPointerId(0)
                startY = ev.y
                lastY = startY
                dragDistance = 0f
                pullCandidate = true
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !pullCandidate) return false
                val index = ev.findPointerIndex(activePointerId)
                if (index < 0) return true
                val y = ev.getY(index)
                if (!dragging) {
                    val dy = y - startY
                    if (dy <= touchSlop) return true
                    val canPull = !refreshing && !contentView.canScrollVertically(-1)
                    if (!canPull) {
                        pullCandidate = false
                        return false
                    }
                    dragging = true
                    lastY = y
                    dragDistance = ((dy - touchSlop) * RESISTANCE).coerceIn(0f, maxPull)
                    prepareIndicator()
                    applyDrag(dragDistance)
                    return true
                }
                val dy = y - lastY
                lastY = y
                if (dy != 0f) {
                    // Résistance à la descente, remontée directe pour annuler le tirage.
                    val delta = if (dy > 0f) dy * RESISTANCE else dy
                    dragDistance = (dragDistance + delta).coerceIn(0f, maxPull)
                    applyDrag(dragDistance)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                handlePointerUp(ev)
                return dragging
            }

            MotionEvent.ACTION_UP -> {
                val wasDragging = dragging
                val shouldRefresh = dragDistance >= refreshThreshold
                pullCandidate = false
                activePointerId = -1
                if (wasDragging) {
                    dragging = false
                    if (shouldRefresh) startRefresh() else cancelDrag()
                }
                return wasDragging
            }

            MotionEvent.ACTION_CANCEL -> {
                val wasDragging = dragging
                dragging = false
                pullCandidate = false
                activePointerId = -1
                if (wasDragging) cancelDrag()
                return wasDragging
            }
        }
        return dragging
    }

    private fun handlePointerUp(ev: MotionEvent) {
        val pointerIndex = ev.actionIndex
        if (ev.getPointerId(pointerIndex) == activePointerId) {
            // Le doigt actif est levé : on annule simplement le tirage en cours.
            val wasDragging = dragging
            dragging = false
            pullCandidate = false
            activePointerId = -1
            if (wasDragging) cancelDrag()
        }
    }

    private fun prepareIndicator() {
        contentView.animate().cancel()
        badge.animate().cancel()
        badge.visibility = View.VISIBLE
        badge.bringToFront()
        badge.alpha = 0f
        badge.scaleX = 0.8f
        badge.scaleY = 0.8f
        badge.translationY = 0f
        arrow.visibility = View.VISIBLE
        arrow.rotation = 0f
        progress.visibility = View.GONE
    }

    private fun applyDrag(distance: Float) {
        if (distance <= 0f) {
            contentView.translationY = 0f
            badge.visibility = View.GONE
            return
        }
        val progressRatio = (distance / refreshThreshold).coerceIn(0f, 1f)
        contentView.translationY = distance
        if (badge.visibility != View.VISIBLE) {
            badge.visibility = View.VISIBLE
            badge.bringToFront()
        }
        badge.alpha = (progressRatio * 1.4f).coerceIn(0f, 1f)
        badge.scaleX = 0.8f + 0.2f * progressRatio
        badge.scaleY = 0.8f + 0.2f * progressRatio
        badge.translationY = (1f - progressRatio) * Ui.dpF(context, -12f)
        arrow.rotation = progressRatio * 180f
    }

    private fun cancelDrag() {
        contentView.animate()
            .translationY(0f)
            .setDuration(settleDuration)
            .setInterpolator(DecelerateInterpolator())
            .start()
        badge.animate()
            .alpha(0f)
            .translationY(fadeOutOffset)
            .setDuration(settleDuration / 2)
            .withEndAction {
                if (!refreshing && !dragging) badge.visibility = View.GONE
            }
            .start()
    }

    private fun startRefresh() {
        refreshing = true
        arrow.visibility = View.GONE
        progress.visibility = View.VISIBLE
        badge.visibility = View.VISIBLE
        badge.bringToFront()
        badge.alpha = 1f
        badge.scaleX = 1f
        badge.scaleY = 1f
        badge.translationY = 0f
        contentView.animate()
            .translationY(holdOffset)
            .setDuration(settleDuration)
            .setInterpolator(DecelerateInterpolator())
            .start()
        post {
            if (refreshing) onRefresh?.invoke()
        }
    }

    /** Termine le rafraîchissement et ramène le contenu à sa place. */
    fun finishRefresh() {
        if (!refreshing) return
        refreshing = false
        dragging = false
        progress.visibility = View.GONE
        arrow.visibility = View.VISIBLE
        arrow.rotation = 0f
        contentView.animate()
            .translationY(0f)
            .setDuration(settleDuration)
            .setInterpolator(DecelerateInterpolator())
            .start()
        badge.animate()
            .alpha(0f)
            .translationY(fadeOutOffset)
            .setDuration(settleDuration)
            .withEndAction {
                if (!refreshing && !dragging) badge.visibility = View.GONE
            }
            .start()
    }

    override fun onDetachedFromWindow() {
        contentView.animate().cancel()
        badge.animate().cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val RESISTANCE = 0.55f
    }
}
