package com.healthify.app.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundsTest {

    @Test fun pitchClimbsTheScaleWithoutLeavingSoundPoolsRange() {
        assertEquals(1f, Pitch.step(0), 0.0001f)
        assertEquals(2f, Pitch.step(5), 0.0001f)
        var last = 0f
        for (i in 0..5) {
            assertTrue(Pitch.step(i) > last)
            last = Pitch.step(i)
        }
        for (i in -3..40) assertTrue(Pitch.step(i) in 0.5f..2f)
    }

    @Test fun dropsRiseTowardsTheGoal() {
        assertTrue(Pitch.water(1, 8) < Pitch.water(7, 8))
        assertEquals(Pitch.water(8, 8), Pitch.water(20, 8), 0.0001f)
        assertTrue(Pitch.water(3, 0) in 0.5f..2f)
    }

    /** Every sound the enum names is in res/raw, small, and an Ogg file. */
    @Test fun everySoundShips() {
        val raw = File("src/main/res/raw")
        assertTrue("run from the app module", raw.isDirectory)
        val files = raw.listFiles { f -> f.name.startsWith("sfx_") }!!
        assertEquals(Sfx.entries.size, files.size)
        files.forEach { f ->
            assertTrue("${f.name} is ${f.length()} bytes", f.length() in 1_000..60_000)
            assertEquals("OggS", String(f.inputStream().use { it.readNBytes(4) }, Charsets.US_ASCII))
        }
    }
}
