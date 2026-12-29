package com.github.ljarka.picfort.ui.school

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUUID

/** The timetable away from home, on an iPhone. */
@OptIn(ExperimentalForeignApi::class)
class SchoolStorageTest {
    private val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString)

    private fun copy(server: String = "http://nas:5000", user: String = "me") =
        FileSchoolOfflineCopy(server, user, file)

    @AfterTest
    fun tearDown() {
        NSFileManager.defaultManager.removeItemAtURL(file, error = null)
    }

    @Test
    fun `the last copy is there after a restart`() {
        assertNull(copy().load())
        copy().save("""{"children":[]}""")
        copy().save("""{"children":[{"name":"Łucja"}]}""")
        assertEquals("""{"children":[{"name":"Łucja"}]}""", assertNotNull(copy().load()).second)
    }

    @Test
    fun `another user or server never sees it and it is deleted`() {
        copy().save("mine")
        assertNull(copy(user = "someone else").load())
        assertNull(copy().load())
        copy().save("mine")
        assertNull(copy(server = "http://other:5000").load())
        assertNull(copy().load())
    }

    @Test
    fun `signing out deletes the offline copy`() {
        val saved = copy()
        saved.save("""{"children":[]}""")
        assertNotNull(saved.load())
        saved.delete()
        assertNull(saved.load())
    }
}
