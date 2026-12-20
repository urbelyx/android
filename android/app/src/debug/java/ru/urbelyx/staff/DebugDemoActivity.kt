package ru.urbelyx.staff

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ru.urbelyx.staff.demo.PrototypeApp

class DebugDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PrototypeApp(onExit = ::finish) }
    }
}
