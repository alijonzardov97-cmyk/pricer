package com.zardov.pricer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.zardov.pricer.ui.AppRoot
import com.zardov.pricer.ui.PricerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { PricerTheme { AppRoot() } }
    }
}
