package com.deniz.xagentcv

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.deniz.xagentcv.ml.ModelManager
import com.deniz.xagentcv.ml.ModelState
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two screens of the app (two view models) share one [ModelManager]. These tests play both screens
 * with the real models and check that there is only ever one loaded copy.
 *
 * Skipped when the models are not on the device.
 */
@RunWith(AndroidJUnit4::class)
class ModelManagerTest {

    private lateinit var manager: ModelManager

    /** How many screens this test has started and not ended. Ended in [tearDown] when a test fails. */
    private var screens = 0

    @Before
    fun setUp() {
        manager = ModelManager(InstrumentationRegistry.getInstrumentation().targetContext)
        assumeTrue("models are not on the device", manager.scan().ready != null)
    }

    @After
    fun tearDown() {
        repeat(screens) { manager.release() }
        settle()
    }

    private fun screenStarts(load: Boolean = true) {
        manager.acquire()
        screens++
        if (load) runBlocking { manager.ensureLoaded(THREADS, THREADS) }
    }

    private fun screenEnds() {
        manager.release()
        screens--
    }

    /** Waits until the inference thread has done everything that was queued so far. */
    private fun settle() = runBlocking { withContext(manager.inference) { } }

    @Test
    fun secondScreenUsesTheModelsOfTheFirst() {
        screenStarts()
        assertTrue("${manager.state.value}", manager.state.value is ModelState.Ready)
        val first = manager.pipeline
        assertNotNull(first)

        // A second screen starts before the first one is gone.
        screenStarts()
        assertSame("the models were loaded again", first, manager.pipeline)

        // The first screen is gone. The second one still needs the models.
        screenEnds()
        settle()
        assertSame("the models were released under the second screen", first, manager.pipeline)
        assertTrue(manager.state.value is ModelState.Ready)

        // The last screen is gone.
        screenEnds()
        settle()
        assertNull("the models were not released", manager.pipeline)
        assertTrue("${manager.state.value}", manager.state.value is ModelState.Loading)

        // A screen that starts later loads them again.
        screenStarts()
        assertTrue("${manager.state.value}", manager.state.value is ModelState.Ready)
        assertNotNull(manager.pipeline)
        assertNotSame(first, manager.pipeline)
    }

    @Test
    fun screenThatStartsWhileTheOldOneEndsKeepsTheModels() {
        screenStarts()
        val first = manager.pipeline
        assertNotNull(first)

        // Keep the inference thread busy, as a load that is still running would.
        val gate = CountDownLatch(1)
        CoroutineScope(manager.inference).launch { gate.await() }

        // The old screen ends first. Its release waits behind the busy thread.
        screenEnds()
        // The new screen starts before that release has run.
        screenStarts(load = false)
        val load = CoroutineScope(Dispatchers.Default).async { manager.ensureLoaded(THREADS, THREADS) }
        gate.countDown()
        runBlocking { load.await() }
        settle()

        assertSame("the models were released and loaded again", first, manager.pipeline)
        assertTrue(manager.state.value is ModelState.Ready)
    }

    @Test
    fun newVlmThreadCountAndExplicitLoadLoadAgain() {
        screenStarts()
        val first = manager.pipeline
        assertNotNull(first)

        // The VLM thread count is fixed when the model is loaded, so another count needs a new load.
        runBlocking { manager.ensureLoaded(THREADS, THREADS - 1) }
        val second = manager.pipeline
        assertNotNull(second)
        assertNotSame(first, second)
        assertTrue(manager.state.value is ModelState.Ready)
        assertTrue((manager.state.value as ModelState.Ready).info.vlmThreads == THREADS - 1)

        // An explicit load always loads again.
        runBlocking { manager.load(THREADS, THREADS - 1) }
        assertNotNull(manager.pipeline)
        assertNotSame(second, manager.pipeline)
    }

    private companion object {
        const val THREADS = 4
    }
}
