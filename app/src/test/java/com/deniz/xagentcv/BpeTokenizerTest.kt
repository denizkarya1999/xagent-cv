package com.deniz.xagentcv

import com.deniz.xagentcv.core.BpeTokenizer
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Compares the Kotlin tokenizer with the reference Hugging Face tokenizer.
 *
 * `tokenizer_vectors.json` (in test resources) was produced with the Python `tokenizers` library
 * from the real SmolVLM2 `tokenizer.json`. That 3.5 MB file is a model file and is not in git, so
 * these tests are skipped when it has not been exported yet (run the notebook first).
 */
class BpeTokenizerTest {
    companion object {
        private var tokenizer: BpeTokenizer? = null
        private lateinit var vectors: JSONObject

        @BeforeClass
        @JvmStatic
        fun load() {
            vectors = JSONObject(BpeTokenizerTest::class.java.getResource("/tokenizer_vectors.json")!!.readText())
            val candidates = listOf(
                "../android_assets/tokenizer.json",
                "../Machine Learning/Exports/tokenizer.json",
                "android_assets/tokenizer.json",
            )
            val file = candidates.map(::File).firstOrNull { it.isFile }
            tokenizer = file?.let { BpeTokenizer.fromJson(it.readText()) }
        }
    }

    private fun tok(): BpeTokenizer {
        assumeTrue("tokenizer.json not exported yet: run the notebook", tokenizer != null)
        return tokenizer!!
    }

    private fun ids(index: Int): IntArray {
        val array = vectors.getJSONArray("vectors").getJSONObject(index).getJSONArray("ids")
        return IntArray(array.length()) { array.getInt(it) }
    }

    @Test
    fun encodeMatchesTheReferenceForEveryVector() {
        val t = tok()
        val list = vectors.getJSONArray("vectors")
        assertTrue(list.length() >= 15)
        for (i in 0 until list.length()) {
            val text = list.getJSONObject(i).getString("text")
            assertArrayEquals("vector $i: \"$text\"", ids(i), t.encode(text))
        }
    }

    @Test
    fun decodeMatchesTheReferenceForEveryVector() {
        val t = tok()
        val list = vectors.getJSONArray("vectors")
        for (i in 0 until list.length()) {
            assertEquals("vector $i", list.getJSONObject(i).getString("decoded"), t.decode(ids(i)))
        }
    }

    @Test
    fun streamingDecodeGivesTheSameTextAsDecodingAtOnce() {
        val t = tok()
        val list = vectors.getJSONArray("vectors")
        for (i in 0 until list.length()) {
            val decoder = t.StreamDecoder()
            val text = StringBuilder()
            for (id in ids(i)) text.append(decoder.push(id))
            text.append(decoder.finish())
            assertEquals("vector $i", list.getJSONObject(i).getString("decoded"), text.toString())
        }
    }

    @Test
    fun streamingNeverEmitsHalfACharacter() {
        val t = tok()
        val decoder = t.StreamDecoder()
        for (id in t.encode("café 日本語 🚗 ok")) {
            val piece = decoder.push(id)
            assertTrue("piece \"$piece\" has a broken character", !piece.contains('�'))
        }
    }

    @Test
    fun specialTokensHaveTheExpectedIds() {
        val t = tok()
        val special = vectors.getJSONObject("special")
        for (name in special.keys()) {
            assertEquals(name, special.getInt(name), t.tokenId(name))
            assertTrue(name, t.isSpecial(special.getInt(name)))
        }
        assertEquals(49280, t.vocabSize)
    }

    @Test
    fun chatTemplatePiecesMatchTheVerifiedPrompt() {
        val t = tok()
        // The ids the export notebook verified against the Hugging Face model.
        assertArrayEquals(intArrayOf(11126, 42), t.encode("User:"))
        assertArrayEquals(intArrayOf(198, 9519, 9531, 42), t.encode("\nAssistant:"))
        assertArrayEquals(intArrayOf(1780, 314, 281, 451, 2443, 47), t.encode("What is in this image?"))
    }

    @Test
    fun countTokensEqualsEncodeLength() {
        val t = tok()
        val text = "You control a small robot. Look at the image and the detector text."
        assertEquals(15, t.countTokens(text))
    }

    // ---- These need no model file ----

    @Test
    fun completeUtf8LengthHoldsBackPartialCharacters() {
        val euro = "€".toByteArray() // 3 bytes
        assertEquals(3, BpeTokenizer.completeUtf8Length(euro))
        assertEquals(0, BpeTokenizer.completeUtf8Length(euro.copyOf(1)))
        assertEquals(0, BpeTokenizer.completeUtf8Length(euro.copyOf(2)))
        val mixed = "ab".toByteArray() + euro.copyOf(2)
        assertEquals(2, BpeTokenizer.completeUtf8Length(mixed))
        assertEquals(5, BpeTokenizer.completeUtf8Length("ab".toByteArray() + euro))
        assertEquals(0, BpeTokenizer.completeUtf8Length(ByteArray(0)))
        val car = "🚗".toByteArray() // 4 bytes
        assertEquals(0, BpeTokenizer.completeUtf8Length(car.copyOf(3)))
        assertEquals(4, BpeTokenizer.completeUtf8Length(car))
    }

    @Test
    fun rejectsFilesItDoesNotSupport() {
        fun fails(json: String): Boolean = runCatching { BpeTokenizer.fromJson(json) }.exceptionOrNull() is IllegalArgumentException
        assertTrue(fails("not json"))
        assertTrue(fails("{}"))
        assertTrue(fails("""{"model":{"type":"WordPiece","vocab":{},"merges":[]}}"""))
        assertTrue(fails("""{"normalizer":{"type":"NFC"},"pre_tokenizer":{"type":"ByteLevel","add_prefix_space":false},"model":{"type":"BPE","vocab":{"a":0},"merges":[]}}"""))
        assertTrue(fails("""{"pre_tokenizer":{"type":"Whitespace"},"model":{"type":"BPE","vocab":{"a":0},"merges":[]}}"""))
    }

    @Test
    fun tinyHandMadeTokenizerMergesByRank() {
        val json = """
            {"added_tokens":[{"id":10,"content":"<x>","special":true}],
             "normalizer":null,
             "pre_tokenizer":{"type":"ByteLevel","add_prefix_space":false,"use_regex":true},
             "model":{"type":"BPE","vocab":{"a":0,"b":1,"c":2,"ab":3,"abc":4,"Ġ":5,"Ġa":6},
                      "merges":[["a","b"],["ab","c"],["Ġ","a"]]}}
        """.trimIndent()
        val t = BpeTokenizer.fromJson(json)
        assertArrayEquals(intArrayOf(4), t.encode("abc"))
        assertArrayEquals(intArrayOf(3, 3), t.encode("abab"))
        // In " ab" the pair (a, b) has a better rank than (Ġ, a), so it merges first: Ġ + ab.
        assertArrayEquals(intArrayOf(4, 5, 3), t.encode("abc ab"))
        // In " a" only (Ġ, a) applies.
        assertArrayEquals(intArrayOf(0, 6), t.encode("a a"))
        assertArrayEquals(intArrayOf(0, 10, 1), t.encode("a<x>b"))
        assertEquals("abc ab", t.decode(intArrayOf(4, 5, 3)))
        assertEquals("ab", t.decode(intArrayOf(0, 10, 1)))
        assertEquals("a<x>b", t.decode(intArrayOf(0, 10, 1), skipSpecial = false))
    }
}
