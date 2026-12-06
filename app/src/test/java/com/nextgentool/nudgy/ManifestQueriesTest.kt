package com.nextgentool.nudgy

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.w3c.dom.Element

/**
 * A5 — Android 11+ package visibility: the voice paths
 * ([SpeechRecognizer.isRecognitionAvailable] and the [TextToSpeech]
 * engine bind) only resolve their services when the manifest declares
 * them in a `<queries>` block. This is a regression pin — if the block
 * is ever deleted or widened, CI goes red.
 *
 * Honest ceiling: this test only proves the declaration exists in the
 * source manifest. Robolectric's PackageManager shadow does not
 * enforce package visibility, so whether the service actually resolves
 * on a real phone can only be proven by a device test.
 */
@RunWith(JUnit4::class)
class ManifestQueriesTest {

    private fun manifestFile(): File {
        // Unit tests run with the module dir (app/) as the working dir;
        // the repo-root layout is the fallback for other runners.
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("AndroidManifest.xml not found from ${System.getProperty("user.dir")}")
    }

    private fun manifestRoot(): Element {
        val factory = DocumentBuilderFactory.newInstance()
        val doc = factory.newDocumentBuilder().parse(manifestFile())
        return doc.documentElement
    }

    private fun directChildren(element: Element, tag: String): List<Element> {
        val out = mutableListOf<Element>()
        val nodes = element.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName == tag) out += node
        }
        return out
    }

    @Test
    fun `manifest declares exactly one queries block`() {
        val root = manifestRoot()
        assertEquals("manifest", root.tagName)
        assertEquals(1, directChildren(root, "queries").size)
    }

    @Test
    fun `queries block declares exactly the recognition and TTS services`() {
        val queries = directChildren(manifestRoot(), "queries").single()
        val intents = directChildren(queries, "intent")
        assertEquals(2, intents.size)
        val actions = intents.map { intent ->
            val actionNodes = directChildren(intent, "action")
            assertEquals(1, actionNodes.size)
            actionNodes.single().getAttribute("android:name")
        }.toSet()
        assertEquals(
            setOf(
                "android.speech.RecognitionService",
                "android.intent.action.TTS_SERVICE",
            ),
            actions,
        )
    }

    @Test
    fun `queries block declares no package and no broad visibility`() {
        val queries = directChildren(manifestRoot(), "queries").single()
        assertEquals(0, queries.getElementsByTagName("package").length)
        // QUERY_ALL_PACKAGES is a Play-policy red flag; the narrow
        // intent-signature form above is the correct declaration.
        assertFalse(manifestFile().readText().contains("QUERY_ALL_PACKAGES"))
    }

    @Test
    fun `queries block sits before the application element`() {
        val root = manifestRoot()
        val children = mutableListOf<String>()
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element) children += node.tagName
        }
        assertTrue(children.indexOf("queries") < children.indexOf("application"))
    }
}
