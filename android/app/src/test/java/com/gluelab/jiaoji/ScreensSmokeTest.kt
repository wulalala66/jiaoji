package com.gluelab.jiaoji

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 每个界面都渲染一遍，防止改代码时崩在组合阶段。
 * Robolectric 跑真实的 Compose 组合，不需要设备。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xhdpi")
class ScreensSmokeTest {

    @get:Rule
    val rule = createComposeRule()

    @Before
    fun seed() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        Repo.I.init(ctx)
        Repo.I.stopTimer()
        Repo.I.clearDensityLog()
        Repo.I.importJson(Codec.encode(AppState(products = Defaults.products())))
        AppConfig.debounceMs = 0
    }

    private fun smoke(content: @Composable (AppState) -> Unit) {
        rule.setContent {
            val s by Repo.I.state.collectAsState()
            JiaoJiTheme { content(s) }
        }
        rule.waitForIdle()
    }

    @Test(timeout = 120_000)
    fun densityEmpty() {
        smoke { DensityScreen() }
    }

    @Test(timeout = 120_000)
    fun densityWithHistory() {
        Repo.I.addDensityRecord(2.9, 1.82, 4.42, 2.26, 4.38, 2.26)
        smoke { DensityScreen() }
    }

    @Test(timeout = 120_000)
    fun products() {
        smoke { s -> ProductsScreen(s) }
    }

    @Test(timeout = 120_000)
    fun productsWithRunningTimer() {
        Repo.I.startTimer("安徽万安", 170, 20)
        smoke { s -> ProductsScreen(s) }
    }

    @Test(timeout = 120_000)
    fun tools() {
        smoke { ToolsScreen() }
    }

    @Test(timeout = 120_000)
    fun reminderSchedule() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        TempReminder.reset(ctx)
        TempReminder.start(ctx, 1_000_000L)
        assertEquals(20, TempReminder.OFFSETS.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60), TempReminder.OFFSETS)

        TempReminder.tick(ctx, 1_000_000L + 61_000L)
        assertEquals(1, TempReminder.state.value.index)

        TempReminder.tick(ctx, 1_000_000L + 10 * 60_000L + 500L)
        assertEquals(10, TempReminder.state.value.index)

        TempReminder.tick(ctx, 1_000_000L + 60 * 60_000L)
        assertEquals(20, TempReminder.state.value.index)
        org.junit.Assert.assertTrue(TempReminder.state.value.finished)
        org.junit.Assert.assertFalse(TempReminder.state.value.running)
        TempReminder.reset(ctx)
    }

    @Test(timeout = 120_000)
    fun settings() {
        smoke { s -> SettingsScreen(s) }
    }

    @Test(timeout = 120_000)
    fun root() {
        smoke { Root() }
    }
}
