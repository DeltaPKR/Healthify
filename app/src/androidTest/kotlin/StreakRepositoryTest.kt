package com.healthify.app.streak

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.CheckInEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.fern.Appearance
import com.healthify.app.time.DayClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

/**
 * The streak is derived from check_ins and the users columns only cache it.
 * On the real Room stack: the cache write settles (no update loop), and a
 * 1.4.2 counter carries over into v6.
 */
@RunWith(AndroidJUnit4::class)
class StreakRepositoryTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    // A cancelled scope: Firestore pushes are launched but never run.
    private val noSync = CoroutineScope(Job().apply { cancel() })
    private val today = DayClock.today()

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private fun checkIn(daysAgo: Long) = CheckInEntity(
        date = DayClock.iso(today.minusDays(daysAgo)), moodScore = 3, waterGlasses = 0,
        foodQuality = "well", sleepHours = 7f, dayRating = 4, steps = 0,
    )

    /**
     * 1.0.x re-saved the streak on every user emission and looped forever.
     * refreshCache writes only on change, so an observer that calls it on
     * each emission settles once the seed and the streak are written.
     */
    @Test fun refreshFromAUserObserverSettles() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            db.userDao().upsert(UserEntity(onboardingComplete = true))
            (0L..2L).forEach { db.checkInDao().upsert(checkIn(it)) }
            val repo = StreakRepository(context, db, noSync)

            val emissions = AtomicInteger()
            val observer = launch(Dispatchers.Default) {
                db.userDao().getUser().collect { emissions.incrementAndGet(); repo.refreshCache() }
            }
            delay(1_500)
            observer.cancel()

            assertTrue("refreshCache kept rewriting: ${emissions.get()} emissions", emissions.get() <= 4)
            val user = db.userDao().getUserOnce()!!
            assertEquals(3, user.currentStreak)
            assertEquals(3, user.longestStreak)
            assertEquals(DayClock.iso(today), user.lastStreakDate)
            // The fern's seed is made once and kept.
            val seed = Appearance.parse(user.appearance).seed
            assertNotEquals(0L, seed)
            repo.refreshCache()
            assertEquals(seed, Appearance.parse(db.userDao().getUserOnce()!!.appearance).seed)
        } finally {
            db.close()
        }
    }

    /**
     * A 1.4.2 counter of 40 whose rows cover only the last three days (the
     * rest lost to a reinstall, say): it survives as the seed, holds its two
     * freezes, and the next check-in makes it 41.
     */
    @Test fun counterFrom142SurvivesV6() = runBlocking {
        val name = "streak-test.db"
        val yesterday = DayClock.iso(today.minusDays(1))
        helper.createDatabase(name, 5).use { db ->
            db.execSQL(
                """INSERT INTO users (id, name, age, gender, heightCm, weightKg, conditions, goals,
                   stepGoal, waterGoalGlasses, sleepGoalHours, onboardingComplete, currentStreak,
                   longestStreak, lastStreakDate)
                   VALUES (0, 'Sam', 34, '', 177.8, 69.85, '', '', 8000, 8, 8, 1, 40, 40, '$yesterday')"""
            )
            (1L..3L).forEach {
                db.execSQL(
                    """INSERT INTO check_ins (date, moodScore, waterGlasses, foodQuality, sleepHours,
                       dayRating, steps, wellnessScore, timestamp)
                       VALUES ('${DayClock.iso(today.minusDays(it))}', 3, 0, 'well', 7.5, 4, 0, 70, 0)"""
                )
            }
        }

        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()
        try {
            val repo = StreakRepository(context, db, noSync)
            val before = repo.refreshCache().streak
            assertEquals(40, before.current)
            assertEquals(StreakStatus.PENDING, before.status)
            assertEquals(2, before.freezes)
            val user = db.userDao().getUserOnce()!!
            assertEquals(40, user.currentStreak)
            assertEquals(yesterday, user.lastStreakDate)

            db.checkInDao().upsert(checkIn(0))
            val after = repo.refreshCache().streak
            assertEquals(41, after.current)
            assertEquals(41, after.longest)
            assertEquals(StreakStatus.DONE_TODAY, after.status)
            assertEquals(41, db.userDao().getUserOnce()!!.currentStreak)
        } finally {
            db.close()
        }
    }
}
