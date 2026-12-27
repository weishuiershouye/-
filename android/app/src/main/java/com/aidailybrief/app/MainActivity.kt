package com.aidailybrief.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.aidailybrief.app.ui.BriefAppRoot
import com.aidailybrief.app.ui.BriefViewModel
import com.aidailybrief.app.ui.theme.AiDailyBriefTheme

class MainActivity : ComponentActivity() {
    private val viewModel: BriefViewModel by viewModels {
        BriefViewModel.Factory(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AiDailyBriefTheme {
                BriefAppRoot(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置返回后重新检查通知/精确闹钟权限，并按最新授权重新注册闹钟。
        viewModel.onResume()
    }
}
