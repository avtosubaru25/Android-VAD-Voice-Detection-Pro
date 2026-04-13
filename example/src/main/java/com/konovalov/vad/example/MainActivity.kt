package com.konovalov.vad.example

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.navigation.findNavController
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Инициализируем FileLogger для записи логов в CrazyBunny
        try {
            FileLogger.init(this)
            FileLogger.i("MainActivity", "✅ Application started successfully")
            FileLogger.i("MainActivity", "✅ FileLogger initialized successfully")
            
            // Проверяем разрешения
            val hasRecordPermission = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == 
                android.content.pm.PackageManager.PERMISSION_GRANTED
            FileLogger.i("MainActivity", "🎙️ RECORD_AUDIO permission: $hasRecordPermission")
            
            val hasStoragePermission = checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == 
                android.content.pm.PackageManager.PERMISSION_GRANTED
            FileLogger.i("MainActivity", "💾 WRITE_EXTERNAL_STORAGE permission: $hasStoragePermission")
            
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "❌ FileLogger init failed", e)
        }

        val navView: BottomNavigationView = findViewById(R.id.nav_view)
        val navController = findNavController(R.id.fragment_activity_main)

        navView.setupWithNavController(navController)
    }

    override fun onDestroy() {
        super.onDestroy()
        FileLogger.i("MainActivity", "Application destroyed")
        FileLogger.close()
    }
}