package com.ly.wvp

import android.os.Bundle
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.core.view.WindowCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import com.ly.wvp.auth.TokenSession
import com.ly.wvp.data.api.SessionEvents
import com.ly.wvp.data.storage.DataStorage
import com.ly.wvp.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 应用唯一 Activity，承载 Navigation 宿主与侧滑抽屉（Navigation Drawer）。
 *
 * 职责：
 *  1. 管理全局 [DrawerLayout] 与侧滑菜单 [navView] 的手势与解锁/锁定。
 *  2. 订阅 [SessionEvents.expired]，在 token 失效时把用户送回登录页。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController

    private val topLevelDestinations = setOf(
        R.id.deviceListFragmentV2,
        R.id.allChannelListFragment,
        R.id.settingsFragment
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-Edge：内容延伸到系统栏下方，由各页面通过 Insets 自行避让
        WindowCompat.setDecorFitsSystemWindows(window, false)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupNavigation()
        observeSessionExpiry()
        setupBackPressHandler()
    }

    private fun setupNavigation() {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.fragmentContainerView) as NavHostFragment
        navController = navHostFragment.navController

        // 侧边栏菜单点击：按「顶层页面」语义导航
        // 不能用 NavigationUI.setupWithNavController(navView, navController)，
        // 它内部直接 navigate()，会把每次点击都压入返回栈，
        // 导致反复切换后需要多次返回才能退出 App。
        binding.navView.setNavigationItemSelectedListener { item ->
            if (item.itemId !in topLevelDestinations) return@setNavigationItemSelectedListener false

            if (navController.currentDestination?.id == item.itemId) {
                // 已在目标页：只需收起抽屉，不重建 Fragment、不压栈
                binding.drawerLayout.closeDrawers()
                return@setNavigationItemSelectedListener true
            }

            // 顶层切换：清空返回栈，把当前顶层页替换为新页，
            // 保证返回键在任何顶层页都只需按一次即可退出 App。
            val options = NavOptions.Builder()
                .setPopUpTo(navController.graph.id, true)
                .setLaunchSingleTop(true)
                .build()
            runCatching {
                navController.navigate(item.itemId, null, options)
            }
            binding.drawerLayout.closeDrawers()
            true
        }

        // 监听 Destination 切换，仅在顶层入口解锁 Drawer 手势
        navController.addOnDestinationChangedListener { _, destination, _ ->
            if (destination.id in topLevelDestinations) {
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
            } else {
                binding.drawerLayout.closeDrawers()
                binding.drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            }
            // 同步抽屉菜单的高亮选中项。
            // 修复：程序化 navigate 不会自动更新 checkedItem，
            // 导致冷启动恢复、登录后进入、弹栈返回等场景下高亮项与当前页不一致。
            syncDrawerCheckedItem(destination.id)
        }
    }

    /** 让抽屉菜单的选中项与当前顶层页面保持一致 */
    private fun syncDrawerCheckedItem(destinationId: Int) {
        val menu = binding.navView.menu
        if (destinationId in topLevelDestinations) {
            menu.findItem(destinationId)?.isChecked = true
        } else {
            // 子页面（下钻）：清除高亮，避免误导用户以为仍在某个顶层页
            for (i in 0 until menu.size()) {
                menu.getItem(i).isChecked = false
            }
        }
    }

    /** 打开侧滑抽屉（供顶层 Fragment 点击左上角汉堡图标时调用） */
    fun openDrawer() {
        if (binding.drawerLayout.getDrawerLockMode(GravityCompat.START) == DrawerLayout.LOCK_MODE_UNLOCKED) {
            binding.drawerLayout.openDrawer(GravityCompat.START)
        }
    }

    /** 关闭侧滑抽屉 */
    fun closeDrawer() {
        if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        }
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                    return
                }

                // 顶层入口的返回键 = 退出 App（由系统处理）
                // 只有处于子页面（通道列表下钻 / 播放 / 录像 / 服务器设置等）才走 NavController 返回。
                val currentDest = navController.currentDestination?.id
                val isTopLevel = currentDest != null && currentDest in topLevelDestinations
                if (!isTopLevel) {
                    navController.navigateUp()
                    return
                }

                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        })
    }

    private fun observeSessionExpiry() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SessionEvents.expired.collect {
                    handleSessionExpired()
                }
            }
        }
    }

    /**
     * 处理会话失效：清空本地凭证并跳转登录页。
     *
     * 防重：当前已在登录页时什么都不做，避免用户正在输入密码被反复打断。
     */
    private fun handleSessionExpired() {
        val currentDest = navController.currentDestination?.id
        Log.w(TAG, "handleSessionExpired: currentDest=$currentDest")
        if (currentDest == R.id.loginFragmentV2 || currentDest == R.id.launcherFragment) {
            // 已经在登录相关页面，只需确保 token 已清空
            TokenSession.setToken(TokenSession.EMPTY_TOKEN)
            return
        }

        // 清理内存与持久化凭证
        TokenSession.setToken(TokenSession.EMPTY_TOKEN)
        lifecycleScope.launch(Dispatchers.IO) {
            DataStorage.peek()?.updateToken(TokenSession.EMPTY_TOKEN)
        }

        // 清空返回栈回到登录页
        Log.w(TAG, "handleSessionExpired: navigate to login, popUpTo graph")
        val options = NavOptions.Builder()
            .setPopUpTo(navController.graph.id, true)
            .build()
        navController.navigate(R.id.loginFragmentV2, null, options)
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
