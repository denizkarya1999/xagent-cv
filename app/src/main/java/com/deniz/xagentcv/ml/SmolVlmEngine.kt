package com.deniz.xagentcv.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.deniz.xagentcv.core.BpeTokenizer
import com.deniz.xagentcv.core.PromptBudget
import java.io.File
import java.nio.FloatBuffer
import org.pytorch.executorch.EValue
import org.pytorch.executorch.Module
import org.pytorch.executorch.Tensor

/**
 * SmolVLM2-256M running from the prebuilt ExecuTorch file
 * `smolvlm2_256m_video_instruct_xnnpack_8da8w.pte` (saved by the notebook as `smolvlm.pte`).
 *
 * WHY THIS DOES NOT USE `LlmModule`:
 * ExecuTorch's `LlmModule` multimodal runner needs a program with the methods `vision_encoder`,
 * `token_embedding` and `text_decoder` plus metadata methods such as `get_max_seq_len`. This file
 * has `vision_encoder`, `token_embeddings` and `text_model` and no metadata methods, so `LlmModule`
 * cannot run it (checked on Android, see TESTING.md). The same library's generic [Module] API can,
 * so the three methods are called directly here:
 *
 *  1. `vision_encoder(float32 [1,3,512,512])` -> 64 image rows `[1,64,576]`
 *  2. `token_embeddings(int64 [1,L])` -> `[1,L,576]`; the 64 rows at the `<image>` positions are
 *     replaced with the image rows
 *  3. `text_model(embeddings [1,L,576], positions int64 [1,L])` -> logits `[1,L,49280]`; the key/value
 *     cache lives inside the program, so after the prompt each new token is one call with L = 1
 *
 * Decoding is greedy (temperature 0). This driving sequence was compared token for token with the
 * original Hugging Face model in the export notebook's reference run.
 *
 * Prompt layout (the SmolVLM chat template for one image followed by text):
 * `<|im_start|>User:<fake_token_around_image><global-img><image>x64<fake_token_around_image>TEXT<end_of_utterance>\nAssistant:`
 *
 * Image: squashed to 512 x 512 (no letterbox), RGB, scaled to -1..1 (`(x / 255 - 0.5) / 0.5`).
 *
 * Not thread safe: call it from the single inference thread only.
 */
class SmolVlmEngine(modelFile: File, private val tokenizer: BpeTokenizer, threads: Int) : VlmEngine {

    override val name: String = "SmolVLM2-256M (ExecuTorch Module)"

    private val module: Module

    private val idImStart = special("<|im_start|>")
    private val idImage = special("<image>")
    private val idGlobalImage = special("<global-img>")
    private val idAroundImage = special("<fake_token_around_image>")
    private val idEndOfUtterance = special("<end_of_utterance>")
    private val stopIds: Set<Int> = buildSet {
        add(idEndOfUtterance)
        tokenizer.tokenId("<|im_end|>")?.let(::add)
        tokenizer.tokenId("<|endoftext|>")?.let(::add)
    }
    private val userPrefix: IntArray = tokenizer.encode("User:")
    private val assistantSuffix: IntArray = tokenizer.encode("\nAssistant:")

    private val imageBitmap: Bitmap = createBitmap(IMAGE_SIZE, IMAGE_SIZE)
    private val imageCanvas = Canvas(imageBitmap)
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val imageRect = Rect(0, 0, IMAGE_SIZE, IMAGE_SIZE)
    private val imagePixels = IntArray(IMAGE_SIZE * IMAGE_SIZE)
    private val imagePlanes = FloatArray(3 * IMAGE_SIZE * IMAGE_SIZE)
    private val imageBuffer: FloatBuffer = Tensor.allocateFloatBuffer(3 * IMAGE_SIZE * IMAGE_SIZE)
    private val imageTensor: Tensor =
        Tensor.fromBlob(imageBuffer, longArrayOf(1, 3, IMAGE_SIZE.toLong(), IMAGE_SIZE.toLong()))

    private val stepEmbedding: FloatBuffer = Tensor.allocateFloatBuffer(HIDDEN)
    private val stepEmbeddingTensor: Tensor = Tensor.fromBlob(stepEmbedding, longArrayOf(1, 1, HIDDEN.toLong()))
    private var logitsRow = FloatArray(0)

    @Volatile
    private var closed = false

    init {
        // Module.load only maps the file. Loading the three methods here makes errors show up now,
        // as error codes turned into Java exceptions, and keeps the first answer fast.
        module = Module.load(modelFile.absolutePath, Module.LOAD_MODE_MMAP, threads.coerceIn(1, 8))
        try {
            val methods = module.getMethods().toSet()
            val missing = REQUIRED_METHODS.filter { it !in methods }
            if (missing.isNotEmpty()) {
                throw VlmException(
                    "${modelFile.name} does not have the expected entry points (missing: ${missing.joinToString()}; " +
                        "found: ${methods.sorted().joinToString()}). Use the file from the export notebook.",
                )
            }
            for (method in REQUIRED_METHODS) module.loadMethod(method)
        } catch (t: Throwable) {
            closeModuleQuietly()
            throw t
        }
    }

    private fun special(content: String): Int =
        tokenizer.tokenId(content) ?: throw VlmException("tokenizer.json does not define $content. Use the SmolVLM2 tokenizer.")

    /** `<|im_start|>User:` + image block + text + `<end_of_utterance>\nAssistant:` as token ids. */
    private fun buildPromptIds(text: String): IntArray {
        val textIds = tokenizer.encode(text)
        val ids = IntArray(1 + userPrefix.size + 2 + IMAGE_TOKENS + 1 + textIds.size + 1 + assistantSuffix.size)
        var n = 0
        ids[n++] = idImStart
        for (id in userPrefix) ids[n++] = id
        ids[n++] = idAroundImage
        ids[n++] = idGlobalImage
        repeat(IMAGE_TOKENS) { ids[n++] = idImage }
        ids[n++] = idAroundImage
        for (id in textIds) ids[n++] = id
        ids[n++] = idEndOfUtterance
        for (id in assistantSuffix) ids[n++] = id
        return ids
    }

    override fun textTokens(text: String): Int = tokenizer.countTokens(text)

    override fun promptTokens(text: String): Int =
        1 + userPrefix.size + 2 + IMAGE_TOKENS + 1 + tokenizer.countTokens(text) + 1 + assistantSuffix.size

    override fun generate(
        image: Bitmap,
        text: String,
        maxNewTokens: Int,
        onText: (String) -> Unit,
        shouldStop: () -> Boolean,
    ): VlmOutput {
        check(!closed) { "The VLM was released." }
        val start = SystemClock.elapsedRealtimeNanos()

        val ids = buildPromptIds(text)
        val promptLength = ids.size
        // Never hand ExecuTorch more than the 512 positions the program was exported with:
        // it would abort the process instead of returning an error.
        val room = PromptBudget.roomForAnswer(promptLength, maxNewTokens)
        if (room < 1) {
            throw VlmException(
                "The prompt is too long: $promptLength tokens, and the model holds ${PromptBudget.CONTEXT_TOKENS} " +
                    "for the prompt and the answer together. Shorten it on the Prompt and Actions screen.",
            )
        }

        // 1. Image -> 64 rows of 576 values.
        fillImageTensor(image)
        val vision = module.execute(METHOD_VISION, EValue.from(imageTensor))[0].toTensor()
        val visionShape = vision.shape()
        if (visionShape.size != 3 || visionShape[1] != IMAGE_TOKENS.toLong() || visionShape[2] != HIDDEN.toLong()) {
            throw VlmException("The vision encoder returned an unexpected shape ${visionShape.contentToString()}.")
        }
        val imageRows = vision.dataAsFloatArray
        val visionDone = SystemClock.elapsedRealtimeNanos()
        if (shouldStop()) return cancelled(promptLength, start, visionDone)

        // 2. Token embeddings, with the image rows put in at the <image> positions.
        val idTensor = Tensor.fromBlob(LongArray(promptLength) { ids[it].toLong() }, longArrayOf(1, promptLength.toLong()))
        val embedded = module.execute(METHOD_EMBED, EValue.from(idTensor))[0].toTensor()
        val embeddings = Tensor.allocateFloatBuffer(promptLength * HIDDEN)
        embedded.copyDataInto(embeddings)
        var imageRow = 0
        for (position in 0 until promptLength) {
            if (ids[position] == idImage) {
                embeddings.position(position * HIDDEN)
                embeddings.put(imageRows, imageRow * HIDDEN, HIDDEN)
                imageRow++
            }
        }
        embeddings.rewind()

        // 3. Prompt pass: positions 0..L-1. The answer's first token comes from the last row.
        val positions = Tensor.fromBlob(LongArray(promptLength) { it.toLong() }, longArrayOf(1, promptLength.toLong()))
        val promptLogits = module.execute(
            METHOD_TEXT,
            EValue.from(Tensor.fromBlob(embeddings, longArrayOf(1, promptLength.toLong(), HIDDEN.toLong()))),
            EValue.from(positions),
        )[0].toTensor()
        var next = argmaxLastRow(promptLogits)
        val firstToken = SystemClock.elapsedRealtimeNanos()

        // 4. Greedy decoding, one token per call.
        val decoder = tokenizer.StreamDecoder(skipSpecial = true)
        val answer = StringBuilder()
        var produced = 0
        var position = promptLength
        var stop: VlmStop
        while (true) {
            if (next in stopIds) {
                stop = VlmStop.END_OF_ANSWER
                break
            }
            val piece = decoder.push(next)
            produced++
            if (piece.isNotEmpty()) {
                answer.append(piece)
                onText(piece)
            }
            if (produced >= room) {
                stop = if (produced >= maxNewTokens) VlmStop.TOKEN_LIMIT else VlmStop.CONTEXT_FULL
                break
            }
            if (position >= PromptBudget.CONTEXT_TOKENS) {
                stop = VlmStop.CONTEXT_FULL
                break
            }
            if (shouldStop()) {
                stop = VlmStop.CANCELLED
                break
            }
            val tokenTensor = Tensor.fromBlob(longArrayOf(next.toLong()), longArrayOf(1, 1))
            val tokenEmbedding = module.execute(METHOD_EMBED, EValue.from(tokenTensor))[0].toTensor()
            stepEmbedding.rewind()
            tokenEmbedding.copyDataInto(stepEmbedding)
            val stepLogits = module.execute(
                METHOD_TEXT,
                EValue.from(stepEmbeddingTensor),
                EValue.from(Tensor.fromBlob(longArrayOf(position.toLong()), longArrayOf(1, 1))),
            )[0].toTensor()
            next = argmaxLastRow(stepLogits)
            position++
        }
        val tail = decoder.finish()
        if (tail.isNotEmpty()) {
            answer.append(tail)
            onText(tail)
        }
        val end = SystemClock.elapsedRealtimeNanos()
        return VlmOutput(
            text = answer.toString(),
            promptTokens = promptLength,
            newTokens = produced,
            visionMs = (visionDone - start) / NS_PER_MS,
            firstTokenMs = (firstToken - start) / NS_PER_MS,
            totalMs = (end - start) / NS_PER_MS,
            stop = stop,
        )
    }

    private fun cancelled(promptLength: Int, start: Long, now: Long) = VlmOutput(
        text = "",
        promptTokens = promptLength,
        newTokens = 0,
        visionMs = (now - start) / NS_PER_MS,
        firstTokenMs = 0,
        totalMs = (now - start) / NS_PER_MS,
        stop = VlmStop.CANCELLED,
    )

    /** Squash to 512 x 512 and write RGB planes scaled to -1..1 into the reused input tensor. */
    private fun fillImageTensor(image: Bitmap) {
        val source = shrinkByHalves(image)
        imageCanvas.drawBitmap(source, null, imageRect, imagePaint)
        if (source !== image) source.recycle()
        imageBitmap.getPixels(imagePixels, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE)
        val area = IMAGE_SIZE * IMAGE_SIZE
        for (i in 0 until area) {
            val p = imagePixels[i]
            imagePlanes[i] = ((p shr 16) and 0xFF) * SCALE - 1f
            imagePlanes[area + i] = ((p shr 8) and 0xFF) * SCALE - 1f
            imagePlanes[2 * area + i] = (p and 0xFF) * SCALE - 1f
        }
        imageBuffer.rewind()
        imageBuffer.put(imagePlanes)
    }

    /**
     * Bilinear filtering reads only 2 x 2 source pixels for each output pixel, so a picture more than twice
     * the target size would alias. Halving first keeps it clean: each halving is an exact 2 x 2 average.
     * Camera frames (640 x 480) are small enough to skip this; it only runs for large files.
     */
    private fun shrinkByHalves(image: Bitmap): Bitmap {
        var current = image
        while (current.width >= 2 * IMAGE_SIZE || current.height >= 2 * IMAGE_SIZE) {
            val width = if (current.width >= 2 * IMAGE_SIZE) current.width / 2 else current.width
            val height = if (current.height >= 2 * IMAGE_SIZE) current.height / 2 else current.height
            val smaller = current.scale(width, height)
            if (current !== image) current.recycle()
            current = smaller
        }
        return current
    }

    /**
     * The vision encoder's input for [image]: 3 planes (R, G, B) of 512 x 512 values in -1..1.
     * For tests, which compare it with the Python reference. Call it on the inference thread only.
     */
    internal fun imagePlanesFor(image: Bitmap): FloatArray {
        fillImageTensor(image)
        return imagePlanes.copyOf()
    }

    /**
     * Index of the largest value in the LAST row of a `[1, rows, vocabulary]` logits tensor.
     * Only that row is copied out of native memory (the full tensor can be 100 MB for a long prompt).
     */
    private fun argmaxLastRow(logits: Tensor): Int {
        val shape = logits.shape()
        if (shape.size != 3 || shape[1] < 1 || shape[2] < 1) {
            throw VlmException("The text model returned an unexpected shape ${shape.contentToString()}.")
        }
        val rows = shape[1].toInt()
        val vocabulary = shape[2].toInt()
        if (logitsRow.size != vocabulary) logitsRow = FloatArray(vocabulary)
        val raw = logits.getRawDataBuffer()
        if (raw is FloatBuffer && raw.capacity() >= rows * vocabulary) {
            val view = raw.duplicate()
            view.position((rows - 1) * vocabulary)
            view.get(logitsRow, 0, vocabulary)
        } else {
            val all = logits.dataAsFloatArray
            System.arraycopy(all, (rows - 1) * vocabulary, logitsRow, 0, vocabulary)
        }
        var best = 0
        var bestValue = logitsRow[0]
        for (i in 1 until vocabulary) {
            val v = logitsRow[i]
            if (v > bestValue) {
                bestValue = v
                best = i
            }
        }
        return best
    }

    override fun close() {
        if (closed) return
        closed = true
        closeModuleQuietly()
        imageBitmap.recycle()
    }

    /** Releasing native memory must never take the app down: a failure here is only logged. */
    private fun closeModuleQuietly() {
        try {
            module.close()
        } catch (t: Throwable) {
            Log.w(TAG, "Closing the VLM module failed", t)
        }
    }

    companion object {
        private const val TAG = "XAgentVlm"
        const val IMAGE_SIZE = 512
        const val IMAGE_TOKENS = PromptBudget.IMAGE_TOKENS
        const val HIDDEN = 576
        private const val METHOD_VISION = "vision_encoder"
        private const val METHOD_EMBED = "token_embeddings"
        private const val METHOD_TEXT = "text_model"
        val REQUIRED_METHODS = listOf(METHOD_VISION, METHOD_EMBED, METHOD_TEXT)
        private const val SCALE = 2f / 255f
        private const val NS_PER_MS = 1_000_000L
    }
}
