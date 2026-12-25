package com.szdict.recognition

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.w3c.dom.Element

class QualcommChipsTest {
    /** The Play Store must deliver the NPU add-on of exactly the generation the app then looks for. */
    @Test
    fun thePlayStoreDeliversToTheChipsTheAppKnows() {
        val config = File(System.getProperty("recognition.modelDir"), "../../../../../composeApp/device_targeting_config.xml").canonicalFile
        val groups = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(config).getElementsByTagName("config:device-group")
        val delivered = HashMap<String, Int>()
        for (i in 0 until groups.length) {
            val group = groups.item(i) as Element
            val hexagon = group.getAttribute("name").removePrefix("qualcomm_v").toIntOrNull() ?: continue
            val chips = group.getElementsByTagName("config:system-on-chip")
            for (j in 0 until chips.length) delivered[(chips.item(j) as Element).getAttribute("model")] = hexagon
        }
        assertEquals(QualcommChips.HEXAGON, delivered.toMap())
    }

    /** Every generation has the detector compiled for it (V73) or gets the compiler, never both. */
    @Test
    fun theCompilerGoesToTheGenerationsWithoutACompiledDetector() {
        val manifest = File(System.getProperty("recognition.modelDir"), "../../../../../qualcomm/compiler/src/main/AndroidManifest.xml").canonicalFile
        val groups = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest).getElementsByTagName("dist:device-group")
        val delivered = List(groups.length) { (groups.item(it) as Element).getAttribute("dist:name").removePrefix("qualcomm_v").toInt() }
        assertEquals(QualcommChips.HEXAGON.values.toSet() - 73, delivered.toSet())
    }

    @Test
    fun variantsOfAChipCountAsTheChip() {
        assertEquals(73, QualcommChips.hexagon("SM8635"))
        assertEquals(79, QualcommChips.hexagon("SM8750-AC"))
        assertNull(QualcommChips.hexagon("MT6991"))
        assertNull(QualcommChips.hexagon(""))
    }
}
