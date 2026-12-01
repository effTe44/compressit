package fr.floriant4.compressit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import fr.floriant4.compressit.ui.MainScreen
import fr.floriant4.compressit.ui.theme.CompressItTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompressItTheme {
                MainScreen()
            }
        }
    }
}
