package com.healthify.app.habits

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.healthify.app.data.db.AppDatabase
import com.healthify.app.data.db.HabitEntity
import com.healthify.app.data.db.ReminderKind
import com.healthify.app.time.DayClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HabitRepositoryTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: HabitRepository
    private var changes = 0
    private val today = DayClock.today()
    private val iso = DayClock.iso(today)

    @Before fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repo = HabitRepository(context, db) { changes++ }
    }

    @After fun tearDown() {
        // Reminders saved here armed real alarms; take them back.
        runBlocking { repo.allFlow().first().forEach { repo.delete(it) } }
        db.close()
    }

    private suspend fun add(name: String, target: Int = 1, reminder: Int? = null): HabitEntity = repo.save(
        HabitEntity(name = name, emoji = "📖", color = "sky", target = target, createdOn = DayClock.iso(today.minusDays(10))), reminder
    )

    @Test fun ticksCountUpAndStartOver() = runBlocking {
        val h = add("Vitamins", target = 2)
        assertEquals(1, repo.tap(h, iso))
        assertFalse(repo.dayFlow(iso).first().single().done)
        assertTrue(repo.isOpen(h, today))
        assertEquals(2, repo.tap(h, iso))
        assertTrue(repo.dayFlow(iso).first().single().done)
        assertFalse(repo.isOpen(h, today))
        assertEquals(0, repo.tap(h, iso))
        assertTrue("no row is kept for nothing", repo.countsFlow(h.id).first().isEmpty())
    }

    @Test fun aNotificationNeverCountsPastDone() = runBlocking {
        val h = add("Vitamins", target = 2)
        assertEquals(listOf(1, 2, 2), (1..3).map { repo.addOne(h, iso) })
    }

    @Test fun theReminderLivesAndDiesWithTheHabit() = runBlocking {
        val h = add("Read", reminder = 21 * 60 + 30)
        val r = db.reminderDao().findByKind(ReminderKind.habit(h.syncId))
        assertNotNull(r)
        assertEquals(21 to 30, r!!.hourOfDay to r.minute)
        assertEquals("Read", r.label)
        assertEquals(21 * 60 + 30, repo.reminderMinutes(h))

        // Renaming follows; there is never a second row.
        repo.save(h.copy(name = "Read a book", days = "1,2,3"), 20 * 60)
        val renamed = db.reminderDao().getAllReminders().first().single()
        assertEquals(r.id, renamed.id)
        assertEquals("Read a book", renamed.label)
        assertEquals("1,2,3", renamed.repeatDays)

        repo.save(h, null)
        assertNull(repo.reminderMinutes(h))
        assertTrue(db.reminderDao().getAllReminders().first().isEmpty())
    }

    @Test fun deletingTakesEverythingAndUndoBringsItBack() = runBlocking {
        val h = add("Read", reminder = 600)
        repo.tap(h, iso)
        repo.tap(h, DayClock.iso(today.minusDays(1)))
        val gone = repo.delete(h)
        assertTrue(repo.allFlow().first().isEmpty())
        assertTrue(db.habitDao().logsFor(h.id).isEmpty())
        assertTrue(db.reminderDao().getAllReminders().first().isEmpty())

        repo.restore(gone)
        val back = repo.activeFlow().first().single()
        assertEquals(h.id, back.id)
        assertEquals(h.syncId, back.syncId)
        assertEquals(2, repo.countsFlow(h.id).first().size)
        assertEquals(600, repo.reminderMinutes(back))
    }

    @Test fun archivedHabitsStayOnTheDaysTheyWereDue() = runBlocking {
        val h = add("Read", reminder = 600)
        repo.archive(h)
        assertTrue(repo.activeFlow().first().isEmpty())
        assertTrue("not asked for today", repo.dayFlow(iso).first().isEmpty())
        assertEquals("but yesterday still has it", 1, repo.dayFlow(DayClock.iso(today.minusDays(1))).first().size)
        assertTrue(db.reminderDao().getAllReminders().first().isEmpty())

        repo.unarchive(repo.allFlow().first().single())
        assertEquals(1, repo.dayFlow(iso).first().size)
        assertTrue("days away aren't misses", repo.dayFlow(DayClock.iso(today.minusDays(1))).first().isEmpty())
    }

    @Test fun movingKeepsPositionsTidy() = runBlocking {
        val a = add("A"); add("B"); val c = add("C")
        repo.move(c, -1)
        assertEquals(listOf("A", "C", "B"), repo.activeFlow().first().map { it.name })
        repo.move(a, -1)
        assertEquals("already first", listOf("A", "C", "B"), repo.activeFlow().first().map { it.name })
        repo.move(repo.activeFlow().first().first(), 1)
        assertEquals(listOf("C", "A", "B"), repo.activeFlow().first().map { it.name })
        assertEquals(listOf(0, 1, 2), repo.activeFlow().first().map { it.position })
        assertTrue("the widget heard about it", changes > 0)
    }
}
