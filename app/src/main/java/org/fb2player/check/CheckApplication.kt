package org.fb2player.check

import android.app.Application
import org.fb2player.library.BookLibrary
import java.io.File

class CheckApplication : Application() {
    val library by lazy { BookLibrary(File(filesDir, "library")) }
}
