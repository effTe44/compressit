package fr.floriant4.compressit

import android.app.Application
import fr.floriant4.compressit.engine.CompressionManager

class CompressItApp : Application() {
    val compression: CompressionManager by lazy { CompressionManager(this) }
}
