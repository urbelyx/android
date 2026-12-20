package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Снимок, сделанный пока Android выгружал приложение, всё равно прикрепляется к заявке, и ровно один раз. */
class CameraCaptureJournalTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun photoTakenBeforeProcessDeathIsPickedUpOnce() {
        val dir = folder.newFolder("camera-capture")
        File(dir, "staff-photo-123.jpg").writeBytes(byteArrayOf(1, 2, 3))
        CameraCaptureJournal(dir).remember(42, "staff-photo-123.jpg")
        // Новый процесс: новый объект, та же папка.
        val restored = CameraCaptureJournal(dir)
        assertEquals("staff-photo-123.jpg", restored.take(42))
        assertNull("второй раз не прикрепляется", restored.take(42))
    }

    @Test fun cancelledCameraLeavesNothing() {
        val dir = folder.newFolder("camera-capture")
        val empty = File(dir, "staff-photo-9.jpg").apply { createNewFile() }
        val journal = CameraCaptureJournal(dir)
        journal.remember(7, empty.name)
        assertNull(journal.take(7))
        assertFalse("пустой файл удалён", empty.exists())
    }

    @Test fun otherApplicationIsNotTouched() {
        val dir = folder.newFolder("camera-capture")
        File(dir, "staff-photo-1.jpg").writeBytes(byteArrayOf(1))
        val journal = CameraCaptureJournal(dir)
        journal.remember(1, "staff-photo-1.jpg")
        assertNull(journal.take(2))
        assertEquals("staff-photo-1.jpg", journal.take(1))
    }

    @Test fun tamperedEntryIsIgnored() {
        val dir = folder.newFolder("camera-capture")
        File(dir, "pending-5").writeText("../secret.jpg")
        assertNull(CameraCaptureJournal(dir).take(5))
    }
}
