package com.github.ljarka.picfort.ui.shopping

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

/** The lists in a shop, on an iPhone. */
@OptIn(ExperimentalForeignApi::class)
class FileShoppingOfflineCopyTest {
    private val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString)

    private fun copy(server: String = "http://nas:5000", user: String = "me") =
        FileShoppingOfflineCopy(server, user, file)

    @AfterTest
    fun tearDown() {
        NSFileManager.defaultManager.removeItemAtURL(file, error = null)
    }

    @Test
    fun `the last copy is there after a restart`() {
        assertNull(copy().load())
        copy().save("""[]""")
        copy().save("""[{"title":"Żabka"}]""")
        assertEquals("""[{"title":"Żabka"}]""", assertNotNull(copy().load()).second)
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
    fun `signing out deletes it`() {
        copy().save("mine")
        copy().delete()
        assertNull(copy().load())
    }
}
