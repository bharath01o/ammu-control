package com.bharath.ammu

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }

        val title = TextView(this).apply {
            text = "ammu Quick Controls"
            textSize = 22f
            setPadding(0, 0, 0, 32)
        }

        val btnEnable = Button(this).apply {
            text = "1. Enable ammu in Accessibility"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnHome = Button(this).apply {
            text = "Home"
            setOnClickListener { runControl { it.goHome() } }
        }

        val btnBack = Button(this).apply {
            text = "Back"
            setOnClickListener { runControl { it.goBack() } }
        }

        val btnRecents = Button(this).apply {
            text = "Recents"
            setOnClickListener { runControl { it.openRecents() } }
        }

        val btnNotif = Button(this).apply {
            text = "Open Notifications"
            setOnClickListener { runControl { it.openNotifications() } }
        }

        val btnSwipeUp = Button(this).apply {
            text = "Swipe Up (Scroll)"
            setOnClickListener { runControl { it.swipeUp() } }
        }

        val btnSwipeDown = Button(this).apply {
            text = "Swipe Down"
            setOnClickListener { runControl { it.swipeDown() } }
        }

        layout.addView(title)
        layout.addView(btnEnable)
        layout.addView(btnHome)
        layout.addView(btnBack)
        layout.addView(btnRecents)
        layout.addView(btnNotif)
        layout.addView(btnSwipeUp)
        layout.addView(btnSwipeDown)
        setContentView(layout)
    }

    private fun runControl(action: (QuickControlService) -> Unit) {
        val service = QuickControlService.instance
        if (service != null) {
            action(service)
        } else {
            Toast.makeText(this, "Enable ammu in Accessibility Settings first", Toast.LENGTH_SHORT).show()
        }
    }
}
