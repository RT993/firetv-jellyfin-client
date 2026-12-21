package io.github.rt993.firetvjellyfin.ui.playback

import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import io.github.rt993.firetvjellyfin.R
import io.github.rt993.firetvjellyfin.data.JellyfinRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType

/**
 * Server metadata (series, season and episode names, summaries) is in the system font; the
 * panel's own labels use the app font.
 *
 * The player's Episodes panel: the series name, a row of season pills and a row of episode cards
 * (thumbnail, number and title, length, a two-line summary, how much has been watched), over the
 * bottom of the still-playing video. Focus starts on the episode that's playing.
 *
 * Built in code and added on top of [root] while open, removed again on [close]. Picking a card
 * calls [onPick]; the activity starts that episode.
 */
class EpisodesPanel(
    private val activity: FragmentActivity,
    private val root: FrameLayout,
    private val repository: JellyfinRepository,
    private val userId: UUID,
    private val current: BaseItemDto,
    private val onPick: (BaseItemDto) -> Unit,
    private val onClosed: () -> Unit,
) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private val panel = FrameLayout(activity)
    private val seasonRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
    private val episodeRow = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(4), dp(8), dp(4), dp(8))
        clipChildren = false
        clipToPadding = false
    }
    private val episodeScroll = HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled = false
        clipChildren = false
        clipToPadding = false
        addView(episodeRow)
    }
    private val status = TextView(activity).apply {
        setTextColor(activity.getColor(R.color.text_secondary))
        textSize = 15f
    }
    private var seasons: List<BaseItemDto> = emptyList()
    private var shownSeasonId: UUID? = null
    private var loadJob: Job? = null

    var isOpen = false
        private set

    fun open() {
        if (isOpen) return
        isOpen = true
        build()
        root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Holds focus until the cards arrive, so nothing behind the panel reacts to the remote.
        panel.isFocusable = true
        panel.requestFocus()
        panel.alpha = 0f
        panel.translationY = dp(48).toFloat()
        panel.animate().alpha(1f).translationY(0f).setDuration(220).start()
        loadSeasons()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        loadJob?.cancel()
        panel.animate().alpha(0f).translationY(dp(48).toFloat()).setDuration(160)
            .withEndAction { root.removeView(panel) }
            .start()
        onClosed()
    }

    private fun build() {
        panel.removeAllViews()
        panel.isClickable = true
        panel.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0xB3000000.toInt(), 0xF2000000.toInt()),
        )
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), 0, dp(56), dp(36))
            clipChildren = false
            clipToPadding = false
        }
        column.addView(TextView(activity).apply {
            text = current.seriesName ?: current.name
            setTextColor(activity.getColor(R.color.text_primary))
            textSize = 24f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        column.addView(
            HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(seasonRow)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) },
        )
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        column.addView(episodeScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        panel.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
    }

    private fun loadSeasons() {
        val seriesId = current.seriesId ?: return showStatus("No other episodes")
        showStatus("Loading…")
        loadJob = activity.lifecycleScope.launch {
            seasons = runCatching { repository.getSeasons(userId, seriesId) }.getOrDefault(emptyList())
                .sortedBy { it.indexNumber ?: Int.MAX_VALUE }
            seasonRow.removeAllViews()
            seasons.forEachIndexed { i, season ->
                seasonRow.addView(seasonPill(season), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) marginStart = dp(12)
                })
            }
            showSeason(current.seasonId ?: seasons.firstOrNull()?.id, focusCurrent = true)
        }
    }

    private fun seasonPill(season: BaseItemDto) = TextView(activity).apply {
        text = season.name ?: "Season ${season.indexNumber ?: ""}"
        tag = season.id
        textSize = 15f
        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        background = LiquidPillDrawable(activity)
        isFocusable = true
        isClickable = true
        setOnClickListener { showSeason(season.id, focusCurrent = false) }
        // Moving onto a season shows it straight away, like flicking through tabs.
        setOnFocusChangeListener { _, hasFocus -> if (hasFocus && season.id != shownSeasonId) showSeason(season.id, focusCurrent = false, keepFocus = true) }
    }

    private fun markSeasonPills() {
        for (i in 0 until seasonRow.childCount) {
            val pill = seasonRow.getChildAt(i) as TextView
            val selected = pill.tag == shownSeasonId
            pill.setTextColor(if (selected) Color.WHITE else 0xFF8C96A3.toInt())
        }
    }

    private fun showSeason(seasonId: UUID?, focusCurrent: Boolean, keepFocus: Boolean = false) {
        val seriesId = current.seriesId ?: return
        seasonId ?: return showStatus("No episodes")
        shownSeasonId = seasonId
        markSeasonPills()
        loadJob?.cancel()
        loadJob = activity.lifecycleScope.launch {
            val episodes = runCatching { repository.getEpisodes(userId, seriesId, seasonId) }.getOrDefault(emptyList())
                .sortedBy { it.indexNumber ?: Int.MAX_VALUE }
            if (shownSeasonId != seasonId) return@launch
            episodeRow.removeAllViews()
            if (episodes.isEmpty()) {
                showStatus("No episodes")
                return@launch
            }
            status.visibility = View.GONE
            var focusTarget: View? = null
            episodes.forEachIndexed { i, episode ->
                val card = episodeCard(episode)
                episodeRow.addView(card, LinearLayout.LayoutParams(dp(CARD_WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (i > 0) marginStart = dp(20)
                })
                if (episode.id == current.id) focusTarget = card
            }
            val target = focusTarget ?: episodeRow.getChildAt(0)
            if (focusCurrent || !keepFocus) {
                target.requestFocus()
                episodeScroll.post { episodeScroll.smoothScrollTo((target.left - dp(4)).coerceAtLeast(0), 0) }
            } else {
                episodeScroll.scrollTo(0, 0)
            }
        }
    }

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    private fun episodeCard(episode: BaseItemDto): View {
        val playing = episode.id == current.id
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isClickable = true
            stateListAnimator = android.animation.AnimatorInflater.loadStateListAnimator(activity, R.animator.scale_on_focus)
            setOnClickListener { if (episode.id == current.id) close() else onPick(episode) }
        }

        val imageHeight = dp(CARD_WIDTH_DP) * 9 / 16
        val frame = FrameLayout(activity).apply {
            isDuplicateParentStateEnabled = true
            background = GradientDrawable().apply {
                cornerRadius = 10f * d
                setColor(0xFF1B2430.toInt())
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 10f * d)
                }
            }
            clipToOutline = true
            foreground = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    cornerRadius = 10f * d
                    setStroke(dp(3), 0xFF8CC8F7.toInt())
                })
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
        }
        val image = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        Glide.with(activity).load(repository.buildImageUrl(episode.id, imageType = ImageType.PRIMARY, maxWidth = 520)).into(image)

        if (playing) {
            frame.addView(TextView(activity).apply {
                text = activity.getString(R.string.playback_now_playing)
                setTextColor(Color.WHITE)
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = 20f * d
                    setColor(0xE62A86D6.toInt())
                }
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                setMargins(dp(10), dp(10), 0, 0)
            })
        }

        val watched = episode.userData?.let { data ->
            when {
                data.played -> 100
                else -> (data.playedPercentage ?: 0.0).toInt()
            }
        } ?: 0
        if (watched > 0) {
            frame.addView(ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = watched
                progressDrawable = GradientDrawable().let { track ->
                    track.setColor(0x4DFFFFFF)
                    android.graphics.drawable.LayerDrawable(arrayOf(
                        track,
                        android.graphics.drawable.ClipDrawable(GradientDrawable().apply { setColor(0xFF3D9BE8.toInt()) }, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL),
                    )).apply {
                        setId(0, android.R.id.background)
                        setId(1, android.R.id.progress)
                    }
                }
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM))
        }
        card.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, imageHeight))

        val number = episode.indexNumber?.let { "$it. " }.orEmpty()
        card.addView(TextView(activity).apply {
            text = number + (episode.name ?: "")
            setTextColor(activity.getColor(R.color.text_primary))
            textSize = 15f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        val minutes = episode.runTimeTicks?.let { it / 600_000_000L }
        val detail = listOfNotNull(minutes?.takeIf { it > 0 }?.let { "${it}m" }, episode.overview?.trim()?.takeIf { it.isNotEmpty() })
            .joinToString("  ·  ")
        if (detail.isNotEmpty()) {
            card.addView(TextView(activity).apply {
                text = detail
                typeface = Typeface.DEFAULT
                setTextColor(activity.getColor(R.color.text_secondary))
                textSize = 12f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        }
        return card
    }

    private companion object {
        const val CARD_WIDTH_DP = 260
    }
}
