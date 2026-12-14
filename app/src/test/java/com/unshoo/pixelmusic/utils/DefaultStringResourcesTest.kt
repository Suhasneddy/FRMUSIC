package com.unshoo.pixelmusic.utils

import java.nio.file.Files
import java.nio.file.Paths
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class DefaultStringResourcesTest {

    @Test
    fun `fallback strings contain no mojibake or double escaped entities`() {
        val resourceFile = listOf(
            Paths.get("src/main/res/values/strings_missing_defaults.xml"),
            Paths.get("app/src/main/res/values/strings_missing_defaults.xml")
        ).firstOrNull { Files.isRegularFile(it) }
        checkNotNull(resourceFile) { "Could not locate strings_missing_defaults.xml" }

        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
            isXIncludeAware = false
        }
        val document = factory.newDocumentBuilder().parse(resourceFile.toFile())
        val strings = document.getElementsByTagName("string")

        for (index in 0 until strings.length) {
            val element = strings.item(index)
            val value = element.textContent
            val name = element.attributes.getNamedItem("name").nodeValue

            assertFalse(value.contains(Regex("[ØÙÃÂâÄÅ�]")), "$name contains mojibake: $value")
            assertFalse(value.contains("&gt;"), "$name contains a double-escaped > entity")
            assertFalse(value.contains("&lt;"), "$name contains a double-escaped < entity")
        }
    }
}
