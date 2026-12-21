package io.github.rt993.firetvjellyfin.ui.library

import android.content.Intent
import org.jellyfin.sdk.model.api.BaseItemKind
import io.github.rt993.firetvjellyfin.ui.theme.deleteFailureMessage
import io.github.rt993.firetvjellyfin.data.DeletedItems
import io.github.rt993.firetvjellyfin.R
import android.widget.Toast
import android.app.AlertDialog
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
    private var selectedItem: BaseItemDto? = null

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
                selectedItem = item as? BaseItemDto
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

    override fun onResume() {
        super.onResume()
        // Drop anything deleted from its Details page while this grid was underneath.
        if (!::gridAdapter.isInitialized) return
        for (i in gridAdapter.size() - 1 downTo 0) {
            val item = gridAdapter.get(i) as? BaseItemDto ?: continue
            if (DeletedItems.contains(item.id)) removeFromGrid(item)
        }
    }

    /** The remote's Menu (≡) button: offer to delete the selected film or show from the server. */
    fun onMenuPressed() {
        val item = selectedItem ?: return
        if (!::repository.isInitialized) return
        val context = requireContext()
        val messageRes = when (item.type) {
            BaseItemKind.SERIES -> R.string.delete_message_series
            BaseItemKind.MOVIE -> R.string.delete_message_movie
            BaseItemKind.EPISODE -> R.string.delete_message_episode
            else -> R.string.delete_message_other
        }
        val dialog = AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(getString(R.string.delete_title))
            .setMessage("${item.name.orEmpty()}\n\n${getString(messageRes)}")
            .setNegativeButton(R.string.delete_cancel, null)
            .setPositiveButton(R.string.delete_confirm) { _, _ -> delete(item) }
            .create()
        // Start on Cancel, so a stray press of the centre button never deletes anything.
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.requestFocus() }
        dialog.show()
    }

    private fun delete(item: BaseItemDto) {
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            runCatching { repository.deleteItem(item.id) }
                .onSuccess {
                    Toast.makeText(context, context.getString(R.string.delete_done, item.name.orEmpty()), Toast.LENGTH_SHORT).show()
                    if (isAdded) removeFromGrid(item)
                }
                .onFailure {
                    Log.e(TAG, "deleteItem failed for ${item.id}", it)
                    Toast.makeText(context, deleteFailureMessage(context, it), Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun removeFromGrid(item: BaseItemDto) {
        if (gridAdapter.remove(item)) {
            loadedCount = (loadedCount - 1).coerceAtLeast(0)
            totalCount = (totalCount - 1).coerceAtLeast(0)
            if (selectedItem == item) selectedItem = null
        }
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
