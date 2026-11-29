package com.nextgentool.nudgy.ui.screens

import androidx.room.Room
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.data.local.NudgyDatabase
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.SearchViewModel
import org.junit.After
import org.junit.Rule
import org.junit.Test

/**
 * Paparazzi পাইলট — Search ল্যান্ডিং-এর আসল পিক্সেল স্ক্রিনশট।
 *
 * প্রমাণিত মিসম্যাচ (ডিজাইন অডিট): প্রোটোটাইপের ল্যান্ডিং-এ
 * গ্রুপ করা নমুনা রেজাল্ট থাকে, কিন্তু অ্যাপের ল্যান্ডিং-এ খালি
 * query-তে চারটা সেকশনেই একই জেনেরিক লাইন — "Type to search"।
 * এই গোল্ডেন সেই খালি অবস্থাটাই ধরে।
 *
 * Robolectric নয় — Paparazzi নিজের layoutlib রানটাইমে রেন্ডার
 * করে। ViewModel-টা আসল SearchViewModel, in-memory Room DB-সহ
 * (SearchScreenTest-এর প্যাটার্ন)। খালি query-তে প্রতিটা result
 * flow `emptyList()` দেয় — DB-তে কোনো query যায় না, তাই
 * layoutlib-র SQLite না চললেও ল্যান্ডিং রেন্ডার হবে।
 */
class SearchLandingSnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    private var db: NudgyDatabase? = null

    @After
    fun tearDown() {
        db?.close()
        db = null
    }

    @Test
    fun searchLanding_emptyQuery() {
        db = Room.inMemoryDatabaseBuilder(
            paparazzi.context,
            NudgyDatabase::class.java
        ).allowMainThreadQueries().build()
        val viewModel = SearchViewModel(TaskRepository(paparazzi.context, db!!))
        paparazzi.snapshot {
            NudgyTheme {
                SearchScreen(viewModel = viewModel, onBackClick = {})
            }
        }
    }
}
