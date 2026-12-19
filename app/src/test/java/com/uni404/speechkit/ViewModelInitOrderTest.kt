package com.uni404.speechkit

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards the build 56 crash: viewModelScope runs on Dispatchers.Main.immediate, so a
 * coroutine launched in an init block runs while the view model is still being built and
 * reads properties declared below it as null. The session-work wiring (snapshotFlow over
 * speakState, downloading, liveRunning…) must stay in the class's last init block, below
 * every state property. A source check, because the view model can't be built off a phone.
 */
class ViewModelInitOrderTest {
    private val src = File("src/main/java/com/uni404/speechkit/AppViewModel.kt").readText()

    @Test fun sessionWorkIsWiredBelowEveryStateProperty() {
        val wiring = src.indexOf("snapshotFlow { sessionWork() }")
        assertTrue("session wiring not found", wiring > 0)
        val lastState = Regex("""\n    (?:private )?(?:var|val) \w+ by mutableState""").findAll(src).maxOf { it.range.first }
        assertTrue("snapshotFlow { sessionWork() } must come after the last state property", wiring > lastState)
    }

    @Test fun noInitBlockLaunchesImmediatelyBeforeTheLastStateProperty() {
        val lastState = Regex("""\n    (?:private )?(?:var|val) \w+ by mutableState""").findAll(src).maxOf { it.range.first }
        Regex("""\n    init \{""").findAll(src).filter { it.range.first < lastState }.forEach { m ->
            val body = src.substring(m.range.first, src.indexOf("\n    }\n", m.range.first))
            assertTrue(
                "an early init block launches on viewModelScope's immediate dispatcher",
                !Regex("""viewModelScope\.launch \{|viewModelScope\.launch\(\)""").containsMatchIn(body),
            )
        }
    }
}
