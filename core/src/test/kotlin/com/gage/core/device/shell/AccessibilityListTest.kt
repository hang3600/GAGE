package com.gage.core.device.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityListTest {
    private val gage = PermissionCommands.accessibilityService("com.gage.assistant")
    private val gageLong = "com.gage.assistant/com.gage.assistant.a11y.GageAccessibilityService"
    private val other = "com.example.reader/.ReaderService"
    private val other2 = "org.sample.keys/org.sample.keys.KeyService"

    @Test
    fun emptyOrUnsetValues() {
        listOf(null, "", "   ", "null", "null\n", ":", " : ").forEach { raw ->
            assertEquals("raw=$raw", emptyList<String>(), AccessibilityList.entries(raw))
            assertFalse(AccessibilityList.contains(raw, gage))
            assertEquals(gage, AccessibilityList.with(raw, gage))
            assertEquals("", AccessibilityList.without(raw, gage))
        }
    }

    @Test
    fun appendKeepsOtherServicesInOrder() {
        assertEquals("$other:$gage", AccessibilityList.with(other, gage))
        assertEquals("$other:$other2:$gage", AccessibilityList.with("$other:$other2\n", gage))
    }

    @Test
    fun alreadyPresentIsNotDuplicated() {
        assertEquals("$other:$gage", AccessibilityList.with("$other:$gage", gage))
        // 系统里存的是完整类名写法,也算已经有了
        assertEquals("$gageLong:$other", AccessibilityList.with("$gageLong:$other", gage))
        assertTrue(AccessibilityList.contains(gageLong, gage))
    }

    @Test
    fun removeKeepsOthersAndHandlesBothSpellings() {
        assertEquals("$other:$other2", AccessibilityList.without("$other:$gage:$other2", gage))
        assertEquals(other, AccessibilityList.without("$gageLong:$other", gage))
        assertEquals(other, AccessibilityList.without(other, gage))
        assertEquals("", AccessibilityList.without(gage, gage))
    }

    @Test
    fun strayColonsAndSpacesAreCleanedUp() {
        assertEquals("$other:$other2:$gage", AccessibilityList.with(":$other:: $other2 :", gage))
        assertEquals("$other:$other2", AccessibilityList.without("$other::$gage:$other2:", gage))
    }

    @Test
    fun differentServiceOfSamePackageIsNotConfused() {
        val sibling = "com.gage.assistant/.a11y.OtherService"
        assertFalse(AccessibilityList.contains(sibling, gage))
        assertEquals(sibling, AccessibilityList.without("$sibling:$gage", gage))
    }
}
