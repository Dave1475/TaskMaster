package com.trivialabs.taskmaster

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.trivialabs.taskmaster.ui.TaskManagerApp
import com.trivialabs.taskmaster.ui.TaskMasterTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TaskMasterTheme { TaskManagerApp() } }
    }
}
