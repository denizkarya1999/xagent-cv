package com.deniz.xagentcv

import com.deniz.xagentcv.ml.MediaLoader
import com.deniz.xagentcv.ml.ModelFiles
import com.deniz.xagentcv.ml.ModelValidator
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun put(dir: File, vararg names: String) = names.forEach { File(dir, it).writeText("x") }

    @Test
    fun theFourRequiredFiles() {
        assertEquals(listOf("yolo.pt", "labels.txt", "smolvlm.pte", "tokenizer.json"), ModelFiles.REQUIRED)
    }

    @Test
    fun emptyFoldersReportEveryFileMissing() {
        val scan = ModelFiles.scan(listOf(temp.newFolder("external"), temp.newFolder("internal")))
        assertNull(scan.ready)
        assertEquals(ModelFiles.REQUIRED, scan.folders[0].missing)
        assertEquals(ModelFiles.REQUIRED, scan.folders[1].missing)
    }

    @Test
    fun firstCompleteFolderWinsExternalBeforeInternal() {
        val external = temp.newFolder("external")
        val internal = temp.newFolder("internal")
        put(internal, *ModelFiles.REQUIRED.toTypedArray())
        assertEquals(internal, ModelFiles.scan(listOf(external, internal)).ready?.dir)
        put(external, *ModelFiles.REQUIRED.toTypedArray())
        assertEquals(external, ModelFiles.scan(listOf(external, internal)).ready?.dir)
    }

    @Test
    fun partialFolderListsWhatIsMissing() {
        val external = temp.newFolder("external")
        put(external, "yolo.pt", "labels.txt")
        File(external, "tokenizer.json").writeText("") // an empty file does not count
        val folder = ModelFiles.scan(listOf(external)).folders.single()
        assertEquals(listOf("yolo.pt", "labels.txt"), folder.present)
        assertEquals(listOf("smolvlm.pte", "tokenizer.json"), folder.missing)
    }

    @Test
    fun importGoesToTheFolderThatAlreadyHasMostFiles() {
        val external = temp.newFolder("external")
        val internal = temp.newFolder("internal")
        assertEquals("nothing anywhere: internal", internal, ModelFiles.importTarget(ModelFiles.scan(listOf(external, internal))))
        put(external, "yolo.pt", "labels.txt", "tokenizer.json")
        assertEquals("completes the adb folder", external, ModelFiles.importTarget(ModelFiles.scan(listOf(external, internal))))
    }

    @Test
    fun pickedFileNamesAreMappedToModelFiles() {
        assertEquals("yolo.pt", ModelFiles.canonicalName("yolo.pt"))
        assertEquals("smolvlm.pte", ModelFiles.canonicalName("SmolVLM.pte"))
        assertEquals("smolvlm.pte", ModelFiles.canonicalName("smolvlm2_256m_video_instruct_xnnpack_8da8w.pte"))
        assertEquals("yolo.pt", ModelFiles.canonicalName("yolo_lite.pt"))
        assertEquals("tokenizer.json", ModelFiles.canonicalName("Download/tokenizer.json"))
        assertNull(ModelFiles.canonicalName("holiday.jpg"))
        assertNull(ModelFiles.canonicalName("yolo26n.torchscript"))
    }

    // ---- Checks that run before a file is handed to a native runtime ----

    private fun pte(programSize: Long, segmentBase: Long, segmentData: Long, actualSize: Int, magic: String = "ET12"): File {
        val file = temp.newFile()
        val header = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(0x3c)
        header.put(magic.toByteArray(Charsets.US_ASCII))
        header.put("eh00".toByteArray(Charsets.US_ASCII))
        header.putInt(32)
        header.putLong(programSize)
        header.putLong(segmentBase)
        header.putLong(segmentData)
        val bytes = ByteArray(actualSize)
        System.arraycopy(header.array(), 0, bytes, 0, 40)
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun completePteIsAccepted() {
        assertNull(ModelValidator.checkVlm(pte(programSize = 100, segmentBase = 128, segmentData = 1000, actualSize = 1128)))
    }

    @Test
    fun truncatedPteIsRejectedBeforeLoading() {
        val message = ModelValidator.checkVlm(pte(programSize = 100, segmentBase = 128, segmentData = 1000, actualSize = 600))
        assertNotNull(message)
        assertTrue(message!!.contains("incomplete"))
    }

    @Test
    fun wrongFileTypeIsRejected() {
        assertNotNull(ModelValidator.checkVlm(pte(100, 128, 1000, 1128, magic = "ABCD")))
        val text = temp.newFile().apply { writeText("this is not a model ".repeat(10)) }
        assertNotNull(ModelValidator.checkVlm(text))
        assertNotNull(ModelValidator.checkVlm(temp.newFile().apply { writeText("tiny") }))
        assertNotNull(ModelValidator.checkVlm(File(temp.root, "absent.pte")))
    }

    private fun zip(vararg entries: String): File {
        val file = temp.newFile()
        ZipOutputStream(file.outputStream()).use { out ->
            for (name in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(1)
                out.closeEntry()
            }
        }
        return file
    }

    @Test
    fun liteInterpreterYoloIsAccepted() {
        assertNull(ModelValidator.checkYolo(zip("yolo_lite/bytecode.pkl", "yolo_lite/data.pkl", "yolo_lite/constants/0.storage")))
    }

    @Test
    fun plainTorchScriptYoloIsRejectedWithAHint() {
        val message = ModelValidator.checkYolo(zip("yolo26n/data.pkl", "yolo26n/code/x.py"))
        assertNotNull(message)
        assertTrue(message!!.contains("lite interpreter"))
    }

    @Test
    fun brokenYoloFileIsRejected() {
        assertNotNull(ModelValidator.checkYolo(temp.newFile().apply { writeText("not a zip file at all") }))
        assertNotNull(ModelValidator.checkYolo(zip("readme.txt")))
        assertNotNull(ModelValidator.checkYolo(File(temp.root, "absent.pt")))
    }

    @Test
    fun labelsAreReadOnePerLine() {
        val file = temp.newFile().apply { writeText("person\n bicycle \n\ncar\n") }
        assertEquals(listOf("person", "bicycle", "car"), ModelValidator.readLabels(file))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyLabelsAreRejected() {
        ModelValidator.readLabels(temp.newFile().apply { writeText("\n \n") })
    }

    // ---- Large images are never decoded at full size ----

    @Test
    fun sampleSizeKeepsTheLongSideAtOrBelow2048() {
        assertEquals(1, MediaLoader.sampleSizeFor(640, 480))
        assertEquals(1, MediaLoader.sampleSizeFor(2048, 1536))
        assertEquals(2, MediaLoader.sampleSizeFor(4032, 3024))
        assertEquals(2, MediaLoader.sampleSizeFor(3000, 4000))
        // 64 MP (9248 x 6936) is decoded at 1/8: 1156 x 867, about 4 MB instead of 256 MB.
        assertEquals(8, MediaLoader.sampleSizeFor(9248, 6936))
        assertEquals(8, MediaLoader.sampleSizeFor(6936, 9248))
        for ((w, h) in listOf(9248 to 6936, 12000 to 9000, 2049 to 100, 100 to 20000)) {
            val sample = MediaLoader.sampleSizeFor(w, h)
            assertTrue(maxOf(w, h) / sample <= MediaLoader.MAX_SIDE)
            assertEquals("power of two", 1, Integer.bitCount(sample))
        }
    }
}
