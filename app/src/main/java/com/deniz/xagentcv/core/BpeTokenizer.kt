package com.deniz.xagentcv.core

import java.io.ByteArrayOutputStream
import java.util.regex.Pattern
import org.json.JSONObject

/**
 * A small byte-level BPE tokenizer that reads the Hugging Face `tokenizer.json` of SmolVLM2
 * (the GPT-2 style tokenizer of SmolLM2).
 *
 * It supports exactly what that file uses:
 *  - added (special) tokens such as `<|im_start|>` or `<image>`, matched in the raw text first
 *  - no normalizer
 *  - pre-tokenizers `Digits(individual_digits)` then `ByteLevel(add_prefix_space = false, use_regex = true)`
 *  - a BPE model with ranked merges, no unknown token
 *  - the `ByteLevel` decoder
 *
 * Anything else is rejected in [fromJson] with a clear message instead of producing wrong tokens.
 * The unit tests compare it with the reference Hugging Face tokenizer.
 */
class BpeTokenizer private constructor(
    private val vocab: HashMap<String, Int>,
    private val idToToken: HashMap<Int, String>,
    private val mergeRanks: HashMap<String, Int>,
    private val addedTokens: HashMap<String, Int>,
    private val specialIds: HashSet<Int>,
    private val individualDigits: Boolean,
) {
    private val addedPattern: Pattern? =
        if (addedTokens.isEmpty()) {
            null
        } else {
            // Longest first, so the longest token wins when two start at the same place.
            Pattern.compile(addedTokens.keys.sortedByDescending { it.length }.joinToString("|") { Pattern.quote(it) })
        }

    private val cache = object : LinkedHashMap<String, IntArray>(1024, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, IntArray>?): Boolean = size > CACHE_SIZE
    }

    val vocabSize: Int get() = idToToken.size

    /** Id of an added token such as `<image>`, or null when the tokenizer does not define it. */
    fun tokenId(content: String): Int? = addedTokens[content] ?: vocab[content]

    fun isSpecial(id: Int): Boolean = id in specialIds

    fun countTokens(text: String): Int = encode(text).size

    /** Text to token ids. Special tokens written in the text (for example `<image>`) become their ids. */
    fun encode(text: String): IntArray {
        val out = IntList()
        val pattern = addedPattern
        if (pattern == null) {
            encodePlain(text, out)
        } else {
            val matcher = pattern.matcher(text)
            var position = 0
            while (matcher.find()) {
                if (matcher.start() > position) encodePlain(text.substring(position, matcher.start()), out)
                out.add(addedTokens.getValue(matcher.group()))
                position = matcher.end()
            }
            if (position < text.length) encodePlain(text.substring(position), out)
        }
        return out.toArray()
    }

    private fun encodePlain(text: String, out: IntList) {
        if (text.isEmpty()) return
        if (!individualDigits) {
            encodeByteLevel(text, out)
            return
        }
        // Digits(individual_digits = true): every numeric character becomes a piece of its own.
        var runStart = 0
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            val length = Character.charCount(codePoint)
            if (isNumeric(codePoint)) {
                if (i > runStart) encodeByteLevel(text.substring(runStart, i), out)
                encodeByteLevel(text.substring(i, i + length), out)
                runStart = i + length
            }
            i += length
        }
        if (runStart < text.length) encodeByteLevel(text.substring(runStart), out)
    }

    private fun encodeByteLevel(piece: String, out: IntList) {
        val matcher = BYTE_LEVEL_SPLIT.matcher(piece)
        while (matcher.find()) {
            val word = matcher.group()
            if (word.isNotEmpty()) out.addAll(bpe(word))
        }
    }

    private fun bpe(word: String): IntArray {
        synchronized(cache) { cache[word] }?.let { return it }

        var symbols: MutableList<String> = ArrayList()
        for (b in word.toByteArray(Charsets.UTF_8)) symbols.add(BYTE_TO_STRING[b.toInt() and 0xFF])

        while (symbols.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestIndex = -1
            for (i in 0 until symbols.size - 1) {
                val rank = mergeRanks[symbols[i] + " " + symbols[i + 1]] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestIndex = i
                }
            }
            if (bestIndex < 0) break
            val first = symbols[bestIndex]
            val second = symbols[bestIndex + 1]
            val merged = ArrayList<String>(symbols.size)
            var i = 0
            while (i < symbols.size) {
                if (i < symbols.size - 1 && symbols[i] == first && symbols[i + 1] == second) {
                    merged.add(first + second)
                    i += 2
                } else {
                    merged.add(symbols[i])
                    i++
                }
            }
            symbols = merged
        }

        // The model has no unknown token: symbols that are not in the vocabulary are dropped,
        // exactly like the reference tokenizer does.
        val ids = IntList()
        for (symbol in symbols) vocab[symbol]?.let(ids::add)
        val result = ids.toArray()
        synchronized(cache) { cache[word] = result }
        return result
    }

    /** Token ids to text. */
    fun decode(ids: IntArray, skipSpecial: Boolean = true): String {
        val decoder = StreamDecoder(skipSpecial)
        val text = StringBuilder()
        for (id in ids) text.append(decoder.push(id))
        text.append(decoder.finish())
        return text.toString()
    }

    /**
     * Decodes one token at a time for streaming. A character that is split over several tokens
     * (for example an emoji) is held back until it is complete.
     */
    inner class StreamDecoder(private val skipSpecial: Boolean = true) {
        private val pending = ByteArrayOutputStream()

        fun push(id: Int): String {
            if (skipSpecial && id in specialIds) return ""
            val token = idToToken[id] ?: return ""
            if (id in specialIds || token in addedTokens) {
                // Added tokens are plain text, not byte-level symbols.
                val before = finish()
                return before + token
            }
            for (c in token) {
                val b = if (c.code < CHAR_TO_BYTE.size) CHAR_TO_BYTE[c.code] else -1
                if (b >= 0) pending.write(b) else pending.write(c.toString().toByteArray(Charsets.UTF_8))
            }
            val bytes = pending.toByteArray()
            val complete = completeUtf8Length(bytes)
            if (complete == 0) return ""
            pending.reset()
            pending.write(bytes, complete, bytes.size - complete)
            return String(bytes, 0, complete, Charsets.UTF_8)
        }

        /** Returns whatever is still held back (an incomplete character becomes the replacement character). */
        fun finish(): String {
            if (pending.size() == 0) return ""
            val text = String(pending.toByteArray(), Charsets.UTF_8)
            pending.reset()
            return text
        }
    }

    private class IntList {
        private var data = IntArray(32)
        private var size = 0

        fun add(value: Int) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }

        fun addAll(values: IntArray) {
            for (v in values) add(v)
        }

        fun toArray(): IntArray = data.copyOf(size)
    }

    companion object {
        private const val CACHE_SIZE = 4096

        /**
         * Unicode White_Space, written out. `\s` cannot be used: it is ASCII-only on the JVM unless
         * `UNICODE_CHARACTER_CLASS` is set, and Android's regex engine rejects that flag (and its own `\s`
         * leaves out U+000B and U+0085). The reference tokenizer (Rust `regex`) uses White_Space.
         */
        private const val WS = "\\t\\n\\u000B\\f\\r \\u0085\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"

        /**
         * The GPT-2 split used by the ByteLevel pre-tokenizer:
         * `'s|'t|'re|'ve|'m|'ll|'d| ?\p{L}+| ?\p{N}+| ?[^\s\p{L}\p{N}]+|\s+(?!\S)|\s+`
         * with `\s` spelled out as [WS]. `\p{L}` and `\p{N}` are Unicode categories on the JVM and on Android.
         */
        private val BYTE_LEVEL_SPLIT: Pattern = Pattern.compile(
            "'s|'t|'re|'ve|'m|'ll|'d| ?\\p{L}+| ?\\p{N}+| ?[^$WS\\p{L}\\p{N}]+|[$WS]+(?![^$WS])|[$WS]+",
        )

        /** byte value -> the one-character string that stands for it (GPT-2 `bytes_to_unicode`). */
        private val BYTE_TO_STRING: Array<String>

        /** char code -> byte value, or -1. */
        private val CHAR_TO_BYTE: IntArray

        init {
            val byteToChar = IntArray(256)
            var extra = 0
            for (b in 0..255) {
                val printable = b in 33..126 || b in 161..172 || b in 174..255
                byteToChar[b] = if (printable) b else 256 + extra++
            }
            BYTE_TO_STRING = Array(256) { byteToChar[it].toChar().toString() }
            CHAR_TO_BYTE = IntArray(256 + extra) { -1 }
            for (b in 0..255) CHAR_TO_BYTE[byteToChar[b]] = b
        }

        /** Same as Rust's `char::is_numeric`: Unicode categories Nd, Nl and No. */
        private fun isNumeric(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
            Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
            else -> false
        }

        /** Length of the longest prefix of [bytes] that does not end in the middle of a UTF-8 character. */
        internal fun completeUtf8Length(bytes: ByteArray): Int {
            var i = bytes.size - 1
            var back = 0
            while (i >= 0 && back < 4) {
                val b = bytes[i].toInt() and 0xFF
                if (b and 0xC0 == 0x80) {
                    i--
                    back++
                    continue
                }
                val needed = when {
                    b < 0x80 -> 1
                    b and 0xE0 == 0xC0 -> 2
                    b and 0xF0 == 0xE0 -> 3
                    b and 0xF8 == 0xF0 -> 4
                    else -> 1
                }
                return if (bytes.size - i >= needed) bytes.size else i
            }
            return bytes.size
        }

        /**
         * Parses the text of a `tokenizer.json`.
         * @throws IllegalArgumentException when the file is not the kind of tokenizer this class supports.
         */
        fun fromJson(json: String): BpeTokenizer {
            val root = try {
                JSONObject(json)
            } catch (e: Exception) {
                throw IllegalArgumentException("tokenizer.json is not valid JSON: ${e.message}")
            }
            val model = root.optJSONObject("model")
                ?: throw IllegalArgumentException("tokenizer.json has no \"model\" section.")
            require(model.optString("type") == "BPE") {
                "tokenizer.json uses a ${model.optString("type", "unknown")} model. Only byte-level BPE is supported."
            }
            require(root.isNull("normalizer")) { "tokenizer.json uses a normalizer, which is not supported." }
            for (key in listOf("continuing_subword_prefix", "end_of_word_suffix")) {
                require(model.isNull(key) || model.optString(key).isEmpty()) { "tokenizer.json uses $key, which is not supported." }
            }
            require(!model.optBoolean("ignore_merges", false)) { "tokenizer.json uses ignore_merges, which is not supported." }

            var individualDigits = false
            var byteLevel = false
            val pre = root.optJSONObject("pre_tokenizer")
            val preList = ArrayList<JSONObject>()
            if (pre != null) {
                if (pre.optString("type") == "Sequence") {
                    val items = pre.getJSONArray("pretokenizers")
                    for (i in 0 until items.length()) preList += items.getJSONObject(i)
                } else {
                    preList += pre
                }
            }
            for (item in preList) {
                when (item.optString("type")) {
                    "Digits" -> individualDigits = item.optBoolean("individual_digits", false).also {
                        require(it) { "tokenizer.json uses Digits without individual_digits, which is not supported." }
                    }
                    "ByteLevel" -> {
                        byteLevel = true
                        require(!item.optBoolean("add_prefix_space", true)) { "tokenizer.json uses add_prefix_space, which is not supported." }
                        require(item.optBoolean("use_regex", true)) { "tokenizer.json turns off use_regex, which is not supported." }
                    }
                    else -> throw IllegalArgumentException("tokenizer.json uses the ${item.optString("type")} pre-tokenizer, which is not supported.")
                }
            }
            require(byteLevel) { "tokenizer.json is not a byte-level BPE tokenizer." }

            val vocabJson = model.getJSONObject("vocab")
            val vocab = HashMap<String, Int>(vocabJson.length() * 2)
            val idToToken = HashMap<Int, String>(vocabJson.length() * 2)
            val keys = vocabJson.keys()
            while (keys.hasNext()) {
                val token = keys.next()
                val id = vocabJson.getInt(token)
                vocab[token] = id
                idToToken[id] = token
            }
            require(vocab.isNotEmpty()) { "tokenizer.json has an empty vocabulary." }

            val mergesJson = model.getJSONArray("merges")
            val ranks = HashMap<String, Int>(mergesJson.length() * 2)
            for (rank in 0 until mergesJson.length()) {
                // Newer files store pairs ["a", "b"], older files store "a b".
                val pair = mergesJson.optJSONArray(rank)
                val key = if (pair != null) pair.getString(0) + " " + pair.getString(1) else mergesJson.getString(rank)
                ranks[key] = rank
            }

            val added = HashMap<String, Int>()
            val special = HashSet<Int>()
            val addedJson = root.optJSONArray("added_tokens")
            if (addedJson != null) {
                for (i in 0 until addedJson.length()) {
                    val item = addedJson.getJSONObject(i)
                    val content = item.getString("content")
                    val id = item.getInt("id")
                    if (content.isEmpty()) continue
                    added[content] = id
                    idToToken[id] = content
                    if (item.optBoolean("special", false)) special += id
                }
            }
            return BpeTokenizer(vocab, idToToken, ranks, added, special, individualDigits)
        }
    }
}
