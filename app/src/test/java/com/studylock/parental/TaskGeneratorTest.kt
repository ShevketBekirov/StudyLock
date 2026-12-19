package com.studylock.parental

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskGeneratorTest {

    @Test
    fun swedishGradeLabelsCoverAllAges() {
        assertEquals("Åk 1", TaskGenerator.swedishGradeLabel(7))
        assertEquals("Åk 8", TaskGenerator.swedishGradeLabel(14))
        assertEquals("Åk 9", TaskGenerator.swedishGradeLabel(15))
        assertEquals("Gymnasiet", TaskGenerator.swedishGradeLabel(17))
    }

    @Test
    fun generatedTasksHaveValidAnswersForAllAges() {
        val method = TaskGenerator::class.java.getDeclaredMethod(
            "generateTask",
            TaskType::class.java,
            Int::class.javaPrimitiveType
        )
        method.isAccessible = true

        for (age in 6..18) {
            for (type in TaskType.entries) {
                repeat(20) {
                    val task = method.invoke(TaskGenerator, type, age) as StudyTask
                    assertTrue(task.question.isNotBlank())
                    assertTrue(task.correctAnswer.isNotBlank())
                    if (type == TaskType.SWEDISH) {
                        val opts = task.options
                        assertNotNull(opts)
                        assertEquals(4, opts!!.size)
                        assertEquals(4, opts.distinct().size)
                        assertTrue(opts.contains(task.correctAnswer))
                    } else {
                        assertNotNull(task.correctAnswer.toIntOrNull())
                    }
                }
            }
        }
    }

    @Test
    fun whitelistProtectsSettingsEvenDuringSelfUpdate() {
        WhitelistHelper.selfUpdateBypassUntil = 0L
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.android.settings"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.miui.securitycenter"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.android.vending"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.xiaomi.mipicks"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.google.android.packageinstaller"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.miui.global.packageinstaller"))

        // During GitHub self-update, ONLY packageinstaller is allowed; Settings, Stores & MIUI Security stay blocked!
        WhitelistHelper.grantSelfUpdateBypass(60_000L)
        assertFalse(WhitelistHelper.isProtectedAdminPackage("com.google.android.packageinstaller"))
        assertFalse(WhitelistHelper.isProtectedAdminPackage("com.miui.global.packageinstaller"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.android.settings"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.miui.securitycenter"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.android.vending"))
        assertTrue(WhitelistHelper.isProtectedAdminPackage("com.xiaomi.mipicks"))
        WhitelistHelper.selfUpdateBypassUntil = 0L
    }
}
