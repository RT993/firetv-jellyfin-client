package io.github.rt993.firetvjellyfin.ui.library

import android.os.Bundle
import android.view.KeyEvent
import androidx.fragment.app.FragmentActivity
import io.github.rt993.firetvjellyfin.R

/** Hosts [LibraryGridFragment] - a full-screen poster grid for one library (Movies, TV Shows, ...). */
class LibraryGridActivity : FragmentActivity(R.layout.activity_library_grid) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.library_grid_fragment, LibraryGridFragment())
                .commit()
        }
    }

    // The remote's Menu (≡) button offers to delete the selected item - see LibraryGridFragment.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (keyCode == KeyEvent.KEYCODE_MENU) true else super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_MENU) return super.onKeyUp(keyCode, event)
        (supportFragmentManager.findFragmentById(R.id.library_grid_fragment) as? LibraryGridFragment)?.onMenuPressed()
        return true
    }

    companion object {
        const val EXTRA_LIBRARY_ID = "extra_library_id"
        const val EXTRA_TITLE = "extra_title"
    }
}
