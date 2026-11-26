package dev.lowcore.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import dev.lowcore.android.ui.LowCoreRootScreen
import dev.lowcore.android.ui.LowCoreViewModel

class MainActivity : ComponentActivity() {
    private lateinit var vm: LowCoreViewModel

    private val runtimePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importJavaRuntime(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm = ViewModelProvider(
            this,
            ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        )[LowCoreViewModel::class.java]

        setContent {
            LowCoreRootScreen(
                vm = vm,
                onPickRuntimeArchive = {
                    runtimePicker.launch(arrayOf("*/*"))
                }
            )
        }
    }
}
