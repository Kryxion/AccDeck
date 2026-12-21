package io.github.kryxion.accdeck

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import io.github.kryxion.accdeck.data.AccRepository
import io.github.kryxion.accdeck.data.local.PreferencesRepository
import io.github.kryxion.accdeck.data.root.RootShellExecutor
import io.github.kryxion.accdeck.ui.AccDeckAppRoot
import io.github.kryxion.accdeck.ui.AccDeckAppViewModel
import java.io.File

class MainActivity : AppCompatActivity() {

    private val appViewModel: AccDeckAppViewModel by viewModels {
        val backupDir = File(applicationContext.filesDir, "config_backups")
        val repository = AccRepository(
            shell = RootShellExecutor(),
            primaryBackupDir = backupDir,
        )
        val preferencesRepository = PreferencesRepository.create(applicationContext)
        AccDeckAppViewModel.Factory(
            repository = repository,
            preferencesRepository = preferencesRepository,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // v0.1 浅色治愈画布，明确声明浅色系统栏以保证 API 36 Edge-to-Edge 图标清晰可读
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        setContent {
            AccDeckAppRoot(viewModel = appViewModel)
        }
    }
}
