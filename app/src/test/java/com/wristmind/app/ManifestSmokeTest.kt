package com.wristmind.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestSmokeTest {

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    private fun parseXml(relativePath: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(resolveProjectFile(relativePath))

    private fun loadManifestDocument() = parseXml("src/main/AndroidManifest.xml")

    private fun Element.androidAttr(localName: String): String? =
        getAttributeNS(androidNs, localName).takeIf { it.isNotEmpty() }
            ?: getAttribute("android:$localName").takeIf { it.isNotEmpty() }

    private fun elementsByTag(doc: org.w3c.dom.Document, tagName: String): List<Element> {
        val nodeList = doc.getElementsByTagName(tagName)
        return (0 until nodeList.length).map { nodeList.item(it) as Element }
    }

    @Test
    fun manifest_declaresDualWatchCompatibilityFlags() {
        val doc = loadManifestDocument()

        val watchFeature = elementsByTag(doc, "uses-feature")
            .firstOrNull { it.androidAttr("name") == "android.hardware.type.watch" }
        assertNotNull("Expected uses-feature android.hardware.type.watch", watchFeature)
        assertEquals("false", watchFeature!!.androidAttr("required"))

        val wearableLibrary = elementsByTag(doc, "uses-library")
            .firstOrNull { it.androidAttr("name") == "com.google.android.wearable" }
        assertNotNull("Expected uses-library com.google.android.wearable", wearableLibrary)
        assertEquals("false", wearableLibrary!!.androidAttr("required"))

        val standaloneMeta = elementsByTag(doc, "meta-data")
            .firstOrNull { it.androidAttr("name") == "com.google.android.wearable.standalone" }
        assertNotNull("Expected meta-data com.google.android.wearable.standalone", standaloneMeta)
        assertEquals("true", standaloneMeta!!.androidAttr("value"))

        val application = elementsByTag(doc, "application").single()
        assertEquals("@xml/network_security_config", application.androidAttr("networkSecurityConfig"))
    }

    @Test
    fun manifest_declaresOnlyMinimalNetworkPermissionsAndNoBackgroundServices() {
        val doc = loadManifestDocument()
        val declaredPermissions = elementsByTag(doc, "uses-permission")
            .mapNotNull { it.androidAttr("name") }

        val expectedPermissions = setOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.ACCESS_WIFI_STATE"
        )
        assertEquals(expectedPermissions, declaredPermissions.toSet())
        assertTrue(
            "No FOREGROUND_SERVICE permission allowed",
            declaredPermissions.none { it.contains("FOREGROUND_SERVICE") }
        )
        assertFalse(
            "No WAKE_LOCK permission allowed",
            declaredPermissions.contains("android.permission.WAKE_LOCK")
        )
    }

    @Test
    fun networkSecurityConfig_permitsCleartextForLanAndCustomProxyEndpoints() {
        val doc = parseXml("src/main/res/xml/network_security_config.xml")
        val baseConfigs = elementsByTag(doc, "base-config")
        assertEquals("Expected single <base-config>", 1, baseConfigs.size)
        assertEquals(
            "base-config must permit cleartext traffic for arbitrary RFC1918 LAN IPs and custom proxies",
            "true",
            baseConfigs.single().getAttribute("cleartextTrafficPermitted")
        )
    }
}
