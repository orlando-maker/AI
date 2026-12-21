package com.orlandonell.tailtrack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.orlandonell.tailtrack.ui.TailTrackRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TailTrackRoot() }
    }

    override fun onStart() {
        super.onStart()
        // Back on screen: if positions were missed (doze, process freeze), refill and replay them.
        container.tracker.appBecameActive()
        container.scope.launch { container.pro.refreshEntitlement() }
    }

    override fun onStop() {
        container.tracker.appDidEnterBackground()
        super.onStop()
    }
}
