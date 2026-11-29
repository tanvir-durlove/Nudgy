package com.nextgentool.nudgy.ui.screens

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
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
import org.mockito.Mockito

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
 * (SearchScreenTest-এর প্যাটার্ন)। খালি query-তে result flow-গুলো
 * ল্যান্ডিং নমুনা চায় (design fix 3: LIKE "%%" — সব রো), কিন্তু
 * এই DB খালি, তাই নমুনা শূন্য আর ল্যান্ডিং আগের মতোই "Type to
 * search" দেখায় — গোল্ডেন বদলায় না।
 *
 * একটা তফাত: Paparazzi-র layoutlib context-এ
 * getSystemService(ALARM_SERVICE / NOTIFICATION_SERVICE) null দেয় —
 * TaskRepository-র ReminderManager সেটা `as AlarmManager` কাস্ট করে,
 * তাই আসল context-এ NPE ওঠে (রেকর্ড রান 46241011408)। Robolectric-এ
 * shadow সার্ভিস দেয় বলে SearchScreenTest-এ সমস্যা হয় না। তাই
 * TaskRepository-কে mock সার্ভিস দেওয়া ContextWrapper দিই — mock-গুলো
 * কখনো ডাকা হয় না (ল্যান্ডিং-এ কোনো reminder schedule হয় না),
 * শুধু non-null কাস্টটা পার হতে হয়।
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
        val viewModel = SearchViewModel(
            TaskRepository(systemServiceContext(paparazzi.context), db!!)
        )
        paparazzi.snapshot {
            NudgyTheme {
                SearchScreen(viewModel = viewModel, onBackClick = {})
            }
        }
    }

    private fun systemServiceContext(base: Context): Context =
        object : ContextWrapper(base) {
            private val alarmManager = Mockito.mock(AlarmManager::class.java)
            private val notificationManager =
                Mockito.mock(NotificationManager::class.java)

            override fun getSystemService(name: String): Any? = when (name) {
                Context.ALARM_SERVICE -> alarmManager
                Context.NOTIFICATION_SERVICE -> notificationManager
                else -> super.getSystemService(name)
            }
        }
}
