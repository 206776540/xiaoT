package com.xiaot.jizhang

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.xiaot.jizhang.data.SettingsKeys
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.nav.AppNav
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.ui.theme.ThemeState
import com.xiaot.jizhang.ui.theme.XiaoTTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 把上次选的主题读回来（设置页里改主题会立刻生效，见 ThemeState）
        ioScope.launch {
            val saved = runCatching {
                Graph.repository.getSetting(SettingsKeys.THEME_MODE)
            }.getOrNull()
            ThemeState.set(ThemeState.fromString(saved))
        }

        setContent {
            XiaoTTheme(mode = ThemeState.mode) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(NbTheme.colors.bg)
                ) {
                    AppNav()
                }
            }
        }
    }
}
