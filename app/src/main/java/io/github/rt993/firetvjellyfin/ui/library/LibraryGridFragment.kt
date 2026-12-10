package io.github.rt993.firetvjellyfin.ui.library

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.leanback.app.VerticalGridSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.FocusHighlight
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import androidx.leanback.widget.RowPresenter
import androidx.leanback.widget.VerticalGridPresenter
import androidx.lifecycle.lifecycleScope
import io.github.rt993.firetvjellyfin.data.JellyfinClientHolder
import io.github.rt993.firetvjellyfin.data.JellyfinRepository
import io.github.rt993.firetvjellyfin.ui.details.ItemDetailsActivity
import io.github.rt993.firetvjellyfin.ui.home.CardPresenter
import io.github.rt993.firetvjellyfin.ui.theme.fadeToNextScreen
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

/**
 * A full poster grid for one library - the Apple-TV-style "Movies"/"TV Shows" tab destination,
 * replacing the single horizontal shelf that nav tap used to just scroll to on the Home screen.
 * Reuses [CardPresenter] as-is: its own focus animation (scale, elevation, 3D tilt, and a border -
 * the same treatment the Compose poster cards elsewhere in the app use, just built with plain View
 * properties instead of Compose) is the only per-item highlight here, so the grid's own zoom is
 * explicitly turned off to avoid stacking both.
 *
 * Paged: the first [PAGE_SIZE] items load straight away, and the next page loads when focus gets
 * within [PREFETCH_DISTANCE] items of the end of what's loaded, so a large library doesn't wait on
 * one big request and isn't cut off at a fixed count.
 */
class LibraryGridFragment : VerticalGridSupportFragment() {

    private lateinit var repository: JellyfinRepository
    private lateinit var userId: UUID
    private lateinit var libraryId: UUID
    private lateinit var gridAdapter: ArrayObjectAdapter

    // Items loaded so far, and the library's total from the server. loadingPage guards against
    // starting a second page request while one is still in flight.
    private var loadedCount = 0
    private var totalCount = 0
    private var loadingPage = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val gridPresenter = VerticalGridPresenter(FocusHighlight.ZOOM_FACTOR_NONE, false)
        gridPresenter.numberOfColumns = GRID_COLUMNS
        // VerticalGridPresenter wraps every child in its own ShadowOverlayContainer and casts a
        // drop shadow for it by default (shadowEnabled = true out of the box) - a plain rectangular
        // shadow, with no idea CardPresenter's cards are rounded. That square shadow sits behind
        // our own rounded, bordered card and was poking out past the rounded corners at all four
        // corners. CardPresenter already draws its own full elevation/shadow treatment (translationZ
        // + a rounded outlineProvider) on focus, so Leanback's automatic one is pure redundant
        // double-shadow - turned off rather than reconciled with enableChildRoundedCorners(true),
        // since we don't want a second shadow stacking under ours regardless of its shape.
        gridPresenter.shadowEnabled = false
        setGridPresenter(gridPresenter)
        onItemViewClickedListener = ItemClickedListener()
        setOnItemViewSelectedListener(object : OnItemViewSelectedListener {
            override fun onItemSelected(
                itemViewHolder: Presenter.ViewHolder?,
                item: Any?,
                rowViewHolder: RowPresenter.ViewHolder?,
                row: Row?,
            ) {
                val position = item?.let { gridAdapter.indexOf(it) } ?: return
                if (position >= loadedCount - PREFETCH_DISTANCE) loadNextPageIfNeeded()
            }
        })

        // Home's sidebar has no "currently selected library" indicator of its own (unlike the old
        // top nav bar this screen's title was once considered redundant with - see git history),
        // so without this title there was nothing on screen at all saying which library you're
        // looking at.
        title = requireActivity().intent.getStringExtra(LibraryGridActivity.EXTRA_TITLE)

        val repo = JellyfinClientHolder.repository
        val libraryIdString = requireActivity().intent.getStringExtra(LibraryGridActivity.EXTRA_LIBRARY_ID)
        val userIdString = JellyfinClientHolder.currentUserId()
        val parsedLibraryId = libraryIdString?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val parsedUserId = userIdString?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (repo == null || parsedLibraryId == null || parsedUserId == null) {
            Log.e(TAG, "onCreate: missing session/library (repository=$repo, libraryId=$libraryIdString, userId=$userIdString)")
            return
        }
        repository = repo
        libraryId = parsedLibraryId
        userId = parsedUserId

        gridAdapter = ArrayObjectAdapter(CardPresenter(repo))
        adapter = gridAdapter

        progressBarManager.show()
        lifecycleScope.launch {
            loadPage()
            progressBarManager.hide()
        }
    }

    private fun loadNextPageIfNeeded() {
        if (loadingPage || loadedCount >= totalCount) return
        lifecycleScope.launch { loadPage() }
    }

    private suspend fun loadPage() {
        loadingPage = true
        val (page, total) = runCatching { repository.getItemsPage(userId, libraryId, loadedCount, PAGE_SIZE) }
            .onFailure { Log.e(TAG, "page at $loadedCount failed for library $libraryId", it) }
            .getOrDefault(emptyList<BaseItemDto>() to totalCount)
        loadingPage = false
        if (!isAdded) return

        // An empty page with items still left would otherwise re-request the same spot forever as
        // focus moves, so treat it as the end of the library.
        totalCount = if (page.isEmpty()) loadedCount else total
        loadedCount += page.size
        gridAdapter.addAll(gridAdapter.size(), page)
        Log.i(TAG, "library $libraryId: loaded $loadedCount of $totalCount")
    }

    private fun openDetails(item: BaseItemDto) {
        startActivity(
            Intent(requireContext(), ItemDetailsActivity::class.java)
                .putExtra(ItemDetailsActivity.EXTRA_ITEM_ID, item.id.toString()),
        )
        requireActivity().fadeToNextScreen()
    }

    private inner class ItemClickedListener : OnItemViewClickedListener {
        // VerticalGridPresenter always calls this with rowViewHolder/row as null - a plain grid
        // has no row concept the way a ListRow does - unlike every other OnItemViewClickedListener
        // in this app (all attached to actual ListRows, where both are always non-null). Kotlin's
        // null-check intrinsics for non-null-declared params don't know that and crashed on every
        // single click here (visible in logcat as a NullPointerException on "parameter
        // rowViewHolder"), which killed the app process and dropped back to whatever Activity
        // Android happened to resume next - not an actual "send to home" navigation at all.
        override fun onItemClicked(
            itemViewHolder: Presenter.ViewHolder,
            item: Any,
            rowViewHolder: RowPresenter.ViewHolder?,
            row: Row?,
        ) {
            (item as? BaseItemDto)?.let(::openDetails)
        }
    }

    private companion object {
        const val TAG = "LibraryGridFragment"
        const val GRID_COLUMNS = 6
        // How many items each request fetches, and how close to the end of the loaded items focus
        // has to get before the next page is requested.
        const val PAGE_SIZE = 60
        const val PREFETCH_DISTANCE = 12
    }
}
