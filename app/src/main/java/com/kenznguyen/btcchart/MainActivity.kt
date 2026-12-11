package com.kenznguyen.btcchart

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.kenznguyen.btcchart.data.binance.AppCandleStreams
import com.kenznguyen.btcchart.ui.ChartScreen
import com.kenznguyen.btcchart.ui.ChartViewModel
import java.io.File

class MainActivity : ComponentActivity() {
    // lifecycle-viewmodel-compose is not on the generated classpath, so the Compose viewModel()
    // is unavailable. ViewModelProvider scopes the ViewModel to this activity's ViewModelStore:
    // onCleared stays owned by the lifecycle owner and survives configuration changes.
    private val viewModel: ChartViewModel by lazy {
        ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    @Suppress("UNCHECKED_CAST")
                    return ChartViewModel(AppCandleStreams) as T
                }
            },
        )[ChartViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppCandleStreams.cacheDir = File(cacheDir, "klines").apply { mkdirs() }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
            ) {
                ChartScreen(viewModel = viewModel)
            }
        }
    }
}
