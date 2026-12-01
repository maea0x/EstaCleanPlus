package com.esta.clean

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoreTest {
    @Test fun fmtFormats() {
        assertEquals("0.0 B", fmt(0))
        assertEquals("1.0 KB", fmt(1024))
        assertEquals("1.5 MB", fmt(1_572_864))
    }

    @Test fun permanentRules() {
        assertTrue(isPermanent(Item(File("/sdcard/x/cache/a"), 1, Category.CACHE)))
        assertTrue(isPermanent(Item(File("/storage/emulated/0/Android/data/com.x"), 1, Category.ORPHANS)))
        assertFalse(isPermanent(Item(File("/sdcard/DCIM/a.apk"), 1, Category.APK)))
        assertFalse(isPermanent(Item(File("/sdcard/DCIM/a.jpg"), 1, Category.DUPLICATES)))
    }

    @Test fun summaryCountsBothKinds() {
        val s = summarize(listOf(
            Item(File("/sdcard/a.tmp"), 100, Category.TEMP),
            Item(File("/sdcard/b.apk"), 200, Category.APK)
        ))
        assertEquals(1, s.permCount); assertEquals(100L, s.permSize)
        assertEquals(1, s.trashCount); assertEquals(200L, s.trashSize)
        assertEquals(2, s.byCategory.size)
    }

    @Test fun treemapCoversArea() {
        val nodes = listOf(Node(File("a"), 60), Node(File("b"), 30), Node(File("c"), 10))
        val cells = layoutTreemap(nodes, 100f, 50f)
        assertEquals(3, cells.size)
        assertEquals(5000.0, cells.sumOf { (it.w * it.h).toDouble() }, 5.0)
        cells.forEach {
            assertTrue(it.x >= -0.01f && it.y >= -0.01f)
            assertTrue(it.x + it.w <= 100.01f && it.y + it.h <= 50.01f)
        }
        val a = cells.first { it.node.file.name == "a" }
        assertEquals(3000.0, (a.w * a.h).toDouble(), 30.0)
    }

    @Test fun treemapIgnoresEmpty() {
        assertTrue(layoutTreemap(emptyList(), 100f, 100f).isEmpty())
        assertTrue(layoutTreemap(listOf(Node(File("z"), 0)), 100f, 100f).isEmpty())
    }
}
