package io.github.samolego.canta.ui.viewmodel

import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import io.github.samolego.canta.data.app.AppBadgeInfo
import io.github.samolego.canta.data.history.OperationLogStore
import io.github.samolego.canta.generated.resources.Res
import io.github.samolego.canta.generated.resources.canta_description
import io.github.samolego.canta.testing.FakeHandler
import io.github.samolego.canta.testing.FakePlatform
import io.github.samolego.canta.testing.MemoryStorage
import io.github.samolego.canta.testing.offlineBloatRepository
import io.github.samolego.canta.ui.AppsType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jetbrains.compose.resources.getString
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AppListViewModelTest {

    private val icon = ImageBitmap(1, 1)
    private val handler = FakeHandler()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    /**
     * 用例里创建的 ViewModel 都挂在这里：收尾时 `clear()` 一次性取消它们的 `viewModelScope`。
     *
     * 不这么做，`viewModelScope` 里的协程（`withContext(Dispatchers.Default)`、`badgesWarmUp` 之类）
     * 会在用例结束后才恢复，落到已经关掉的 `TestMainDispatcher` 上，抛
     * `UnsupportedOperationException at TestCoroutineDispatchers`——2026-12-03 连红多次，
     * 每次换一个用例（所以看起来像随机）。
     */
    private val viewModels = ViewModelStore()
    private var keptViewModels = 0

    private fun <T : ViewModel> keep(viewModel: T): T {
        viewModels.put("vm${keptViewModels++}", viewModel)
        return viewModel
    }

    /** Caches the string loading uses, so [AppListViewModel.loadApps] runs without leaving the test dispatcher. */
    /** 当前用例的测试调度器：VM 的 IO 也跑在它上面，收尾才不会落在已关闭的调度器上。 */
    private var testSchedulerRef: TestCoroutineScheduler? = null

    private fun testIo() = UnconfinedTestDispatcher(testSchedulerRef ?: TestCoroutineScheduler())

    private fun runVmTest(body: suspend TestScope.() -> Unit): TestResult = runTest {
        testSchedulerRef = testScheduler
        getString(Res.string.canta_description)
        try {
            body()
        } finally {
            // 即使断言失败也要收：否则一个红用例会把后面几十个用例一起带红。
            viewModels.clear()
            // 取消是异步的：不把这批任务推完，@AfterTest 的 resetMain() 一执行，
            // 它们就落到已经关掉的测试调度器上（UnsupportedOperationException）。
            testScheduler.advanceUntilIdle()
            testSchedulerRef = null
        }
    }

    private suspend fun viewModel() = keep(AppListViewModel(handler, offlineBloatRepository(), ioDispatcher = testIo()))

    private fun AppListViewModel.hasIcon() = apps.associate { it.packageName to (it.icon != null) }

    @Test
    fun uninstallUpdatesOnlyTheAppsThatSucceeded() = runVmTest {
        handler.failing += "com.b"
        val viewModel = viewModel()
        viewModel.loadApps().join()
        viewModel.selectedApps.addAll(listOf("com.a", "com.b"))

        assertEquals(1, viewModel.applyToSelected(AppsType.INSTALLED))

        assertEquals(setOf("com.b"), viewModel.selectedApps.toSet(), "failed apps stay selected")
        assertEquals(
            mapOf("com.a" to true, "com.b" to false, "com.c" to false),
            viewModel.apps.associate { it.packageName to it.isUninstalled },
        )
    }

    @Test
    fun anUninstallKeepsASnapshotOfWhatWasThere() = runVmTest {
        val store = OperationLogStore(MemoryStorage(), FakePlatform())
        val viewModel = keep(AppListViewModel(handler, offlineBloatRepository(), history = store, ioDispatcher = testIo()))
        viewModel.loadApps().join()
        viewModel.selectedApps.add("com.a")

        viewModel.applyToSelected(AppsType.INSTALLED)

        val record = assertNotNull(store.records.value.firstOrNull { it.packageName == "com.a" })
        val snapshot = assertNotNull(record.snapshot, "an uninstall keeps what the package was")
        assertEquals("com.a", snapshot.packageName)
    }

    @Test
    fun aRestoreDoesNotPretendToSnapshotTheUninstall() = runVmTest {
        val store = OperationLogStore(MemoryStorage(), FakePlatform())
        val viewModel = keep(AppListViewModel(handler, offlineBloatRepository(), history = store, ioDispatcher = testIo()))
        viewModel.loadApps().join()

        viewModel.reinstallPackages(listOf("com.a"))

        val record = assertNotNull(store.records.value.firstOrNull { it.packageName == "com.a" })
        assertNull(record.snapshot, "putting an app back is not the moment to describe it")
    }

    @Test
    fun badgesFromTheBloatListEndUpOnTheirApps() = runVmTest {
        val bloatList = """{"com.a": {"description": "Ads", "removal": "Recommended"}}"""
        val viewModel = keep(AppListViewModel(handler, offlineBloatRepository(bloatList), ioDispatcher = testIo()))

        viewModel.loadApps().join()

        assertEquals(
            mapOf("com.a" to AppBadgeInfo.RECOMMENDED, "com.b" to null, "com.c" to null),
            viewModel.apps.associate { it.packageName to it.badgeInfo },
        )
        assertEquals("Ads", viewModel.apps.first { it.packageName == "com.a" }.description)
    }

    /** 搜索要认介绍里那几个字：用户记得住"干什么用"，记不住包名。 */
    @Test
    fun searchingFindsAnAppByItsDescription() = runVmTest {
        val bloatList = """{"com.a": {"description": "显示广告，可以删掉", "removal": "Recommended"}}"""
        val viewModel = keep(AppListViewModel(handler, offlineBloatRepository(bloatList), ioDispatcher = testIo()))
        viewModel.loadApps().join()

        viewModel.searchQuery = "广告"

        assertEquals(listOf("com.a"), viewModel.appList.map { it.packageName })
    }

    /** 搜索是找一个具体的东西，不该被「只看系统应用」静默挡住。 */
    @Test
    fun searchingIsNotHiddenByTheSystemOnlySwitch() = runVmTest {
        val viewModel = viewModel()
        viewModel.loadApps().join()
        assertTrue(viewModel.appList.isEmpty(), "默认只看系统应用，而 fake 里的包都是用户应用")

        viewModel.searchQuery = "com.a"

        assertEquals(listOf("com.a"), viewModel.appList.map { it.packageName })
    }

    @Test
    fun reloadingReusesIconsWithoutStreamingThemAgain() = runVmTest {
        handler.icons = flowOf("com.a" to icon, "com.b" to icon, "com.c" to icon)
        val viewModel = viewModel()
        viewModel.loadApps().join()

        viewModel.loadApps().join()

        assertEquals(1, handler.iconLoads)
        assertEquals(mapOf("com.a" to true, "com.b" to true, "com.c" to true), viewModel.hasIcon())
    }

    @Test
    fun iconsStreamedAfterTheListIsFilledAreApplied() = runVmTest {
        val icons = Channel<Pair<String, ImageBitmap>>(Channel.UNLIMITED)
        handler.icons = icons.consumeAsFlow()
        val viewModel = viewModel()

        val load = viewModel.loadApps()
        assertEquals(mapOf("com.a" to false, "com.b" to false, "com.c" to false), viewModel.hasIcon(), "list is shown before icons")

        icons.send("com.b" to icon)
        icons.close()
        load.join()

        assertEquals(mapOf("com.a" to false, "com.b" to true, "com.c" to false), viewModel.hasIcon())
    }
}
