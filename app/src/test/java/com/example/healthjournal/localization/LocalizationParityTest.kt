package com.example.healthjournal.localization

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Enforces the Russian-localization requirement: every string key in the
 * default catalog must have a Russian translation, so no English text leaks
 * through on ru-RU devices. RED until values-ru/strings.xml is authored.
 */
class LocalizationParityTest {

    private fun resolveResDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/res from ${System.getProperty("user.dir")}")
    }

    private fun resourceKeys(stringsXml: File): Set<String> {
        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder().parse(stringsXml)
        val names = mutableSetOf<String>()
        doc.getElementsByTagName("string").let { nodes ->
            for (i in 0 until nodes.length) {
                names += nodes.item(i).attributes.getNamedItem("name").nodeValue
            }
        }
        doc.getElementsByTagName("plurals").let { nodes ->
            for (i in 0 until nodes.length) {
                names += nodes.item(i).attributes.getNamedItem("name").nodeValue
            }
        }
        return names
    }

    @Test
    fun russianCatalog_coversEveryDefaultKey() {
        val resDir = resolveResDir()
        val defaultKeys = resourceKeys(File(resDir, "values/strings.xml"))

        val russianXml = File(resDir, "values-ru/strings.xml")
        assertTrue(
            "values-ru/strings.xml does not exist yet - author the Russian catalog",
            russianXml.isFile
        )

        val missing = defaultKeys - resourceKeys(russianXml)
        assertTrue(
            "Russian catalog is missing ${missing.size} keys:\n" +
                missing.sorted().joinToString("\n"),
            missing.isEmpty()
        )
    }

    private fun stringValue(stringsXml: File, key: String): String? {
        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder().parse(stringsXml)
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val item = nodes.item(i)
            if (item.attributes.getNamedItem("name").nodeValue == key) {
                return item.textContent
            }
        }
        return null
    }

    @Test
    fun backToTopContentDescription_isLocalizedInEnglishAndRussian() {
        val resDir = resolveResDir()
        val en = stringValue(File(resDir, "values/strings.xml"), "history_cd_back_to_top")
        val ru = stringValue(File(resDir, "values-ru/strings.xml"), "history_cd_back_to_top")

        org.junit.Assert.assertEquals("Back to top", en)
        org.junit.Assert.assertEquals("Наверх", ru)
    }
}
