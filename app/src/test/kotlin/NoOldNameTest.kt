package com.healthify.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Play rejected 1.4.1 under the Impersonation policy for the old name. No
 * user-facing text may say "Healthify": not string resources, not string
 * literals in code. Only identifiers that can't change are allowed (the
 * package id and the GitHub Pages URL). Runs with the module as working dir.
 */
class NoOldNameTest {

    private val allowed = listOf("com.DeltaPKR.Healthify", "deltapkr.github.io/Healthify")
    private val literal = Regex("\"(?:[^\"\\\\]|\\\\.)*\"")

    @Test fun stringResourcesNeverSayHealthify() {
        val res = File("src/main/res")
        assertTrue("run from the app module", res.isDirectory)
        val offenders = res.walkTopDown()
            .filter { it.isFile && it.parentFile.name.startsWith("values") && it.name.startsWith("strings") }
            .flatMap { f -> f.readLines().withIndex().filter { "Healthify" in it.value }.map { "${f.path}:${it.index + 1}" } }
            .toList()
        assertTrue("Old name in string resources: $offenders", offenders.isEmpty())
    }

    @Test fun codeLiteralsNeverSayHealthify() {
        val src = File("src/main/kotlin")
        assertTrue("run from the app module", src.isDirectory)
        val offenders = src.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { f ->
                f.readLines().withIndex().flatMap { (i, line) ->
                    literal.findAll(line).map { it.value }
                        .filter { "Healthify" in it && allowed.none { ok -> ok in it } }
                        .map { "${f.name}:${i + 1} $it" }
                }
            }
            .toList()
        assertTrue("Old name in user-visible literals: $offenders", offenders.isEmpty())
    }
}
