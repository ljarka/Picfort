package com.github.ljarka.picfort.crash

import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashRecorderTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `recorder writes report without exception messages and chains to previous handler`() {
        val dir = Files.createTempDirectory("crashes-test").toFile()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val chained = AtomicBoolean(false)
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, _ -> chained.set(true) }
            val recorder = CrashRecorder(
                crashesDir = dir,
                appVersion = "v1.4.0",
                versionCode = 140,
                androidVersion = "15 (35)",
                device = "Google Pixel 9",
                clock = { Instant.parse("2026-11-29T12:00:00Z") },
            )
            recorder.install()

            val secret = "SUPER_SECRET_USER_TEXT_12345"
            val root = IllegalArgumentException("root $secret")
            val top = IllegalStateException("top $secret", root)

            Thread.getDefaultUncaughtExceptionHandler()?.uncaughtException(Thread.currentThread(), top)

            assertTrue("Must chain to previous handler", chained.get())
            val files = recorder.pendingFiles()
            assertEquals(1, files.size)
            val raw = files.first().readText()
            assertFalse("Report JSON must never contain exception message", raw.contains(secret))

            val parsed = json.decodeFromString<CrashReport>(raw)
            assertEquals("crash", parsed.kind)
            assertEquals("v1.4.0", parsed.appVersion)
            assertEquals(140, parsed.versionCode)
            assertEquals("java.lang.IllegalStateException", parsed.exception)
            assertTrue(parsed.frames.isNotEmpty())
            assertEquals(1, parsed.causes.size)
            assertEquals("java.lang.IllegalArgumentException", parsed.causes.first().exception)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
            dir.deleteRecursively()
        }
    }

    @Test
    fun `recorder caps stored crash files at 20 dropping oldest`() {
        val dir = Files.createTempDirectory("crashes-cap").toFile()
        try {
            var epoch = 1_700_000_000_000L
            val recorder = CrashRecorder(
                crashesDir = dir,
                appVersion = "v1.4.0",
                versionCode = 140,
                androidVersion = "15 (35)",
                device = "Pixel 9",
                clock = { Instant.ofEpochMilli(epoch).also { epoch += 1000 } },
            )
            val created = mutableListOf<File>()
            repeat(25) { idx ->
                val f = recorder.record("main", RuntimeException("boom $idx"))
                assertNotNull(f)
                created.add(f!!)
            }
            val remaining = recorder.pendingFiles()
            assertEquals(20, remaining.size)
            assertFalse(created.first().exists())
            assertTrue(created.last().exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `buildCrashReport caps frames at 60 and keeps cause chain`() {
        val deepFrames = Array(95) { i ->
            StackTraceElement("com.github.ljarka.picfort.Foo", "step$i", "Foo.kt", i + 1)
        }
        val cause = IllegalArgumentException("secret cause msg").apply { stackTrace = deepFrames }
        val top = IllegalStateException("secret top msg", cause).apply { stackTrace = deepFrames }

        val report = buildCrashReport(
            threadName = "main",
            throwable = top,
            appVersion = "v1.4.0",
            versionCode = 140,
            android = "15 (35)",
            device = "Pixel 9",
            timeIso = "2026-11-29T12:00:00Z",
        )

        assertEquals(60, report.frames.size)
        assertEquals("com.github.ljarka.picfort.Foo.step0(Foo.kt:1)", report.frames.first())
        assertEquals(1, report.causes.size)
        assertEquals(60, report.causes.first().frames.size)
    }

    @Test
    fun `oversized report is trimmed below the server limit and keeps its top frames`() {
        val frame = "com.github.ljarka.picfort.feature.SomeVeryLongClassNameForTesting\$lambda\$1.invoke(File.kt:123)" +
            "x".repeat(150)
        val frames = List(60) { "$it $frame" }
        val report = CrashReport(
            time = "2026-11-29T12:00:00Z",
            appVersion = "v1",
            versionCode = 1,
            android = "15 (35)",
            device = "Pixel",
            kind = "crash",
            exception = "java.lang.IllegalStateException",
            frames = frames,
            causes = List(10) { CrashCause("java.lang.RuntimeException", frames) },
        )
        val size = { r: CrashReport -> json.encodeToString(CrashReport.serializer(), r).toByteArray().size }
        assertTrue(size(report) > 64 * 1024)

        val fitted = report.fittedTo(MAX_REPORT_BYTES, size)

        assertTrue(size(fitted) <= MAX_REPORT_BYTES)
        assertEquals(frames.first(), fitted.frames.first())
        assertEquals("java.lang.IllegalStateException", fitted.exception)
    }

    @Test
    fun `parseAnrMainThreadFrames keeps only main thread frames`() {
        val trace = """
            "Binder:1234_1" prio=5 tid=12 Native
              at android.os.BinderProxy.transactNative(Native Method)
              at com.github.ljarka.picfort.Other.run(Other.kt:10)

            "main" prio=5 tid=1 Blocked
              | group="main" sCount=1
              at android.os.MessageQueue.nativePollOnce(Native Method)
              at com.github.ljarka.picfort.MainActivity.onCreate(MainActivity.kt:55)
              - waiting to lock <0x1234>

            "AsyncTask #1" prio=5 tid=15 Waiting
              at java.lang.Object.wait(Native Method)
              at com.github.ljarka.picfort.Background.work(Background.kt:99)
        """.trimIndent()

        val frames = parseAnrMainThreadFrames(trace)
        assertEquals(
            listOf(
                "android.os.MessageQueue.nativePollOnce(Native Method)",
                "com.github.ljarka.picfort.MainActivity.onCreate(MainActivity.kt:55)",
            ),
            frames,
        )
    }

    @Test
    fun `parseNativeCrashTrace extracts signal and pc frames`() {
        val trace = """
            *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***
            Build fingerprint: 'google/tokay/tokay:15'
            signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0000000000000000
            backtrace:
              #00 pc 0000000000012340  /system/lib64/libc.so (abort+164)
              #01 pc 0000000000056780  /data/app/picfort/lib/arm64/libfoo.so (decode+42)
        """.trimIndent()

        val (signal, frames) = parseNativeCrashTrace(trace)
        assertEquals("SIGSEGV (SEGV_MAPERR)", signal)
        assertEquals(
            listOf(
                "#00 pc 0000000000012340  /system/lib64/libc.so (abort+164)",
                "#01 pc 0000000000056780  /data/app/picfort/lib/arm64/libfoo.so (decode+42)",
            ),
            frames,
        )
    }
}
