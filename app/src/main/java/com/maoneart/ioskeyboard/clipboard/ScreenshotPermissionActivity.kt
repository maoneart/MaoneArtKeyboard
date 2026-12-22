package com.maoneart.ioskeyboard.clipboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class ScreenshotPermissionActivity : Activity() {

    companion object {
        const val ACTION_PERMISSION_GRANTED = "com.maoneart.ioskeyboard.ACTION_MEDIA_PERMISSION_GRANTED"
        private const val PERMISSION_REQUEST_CODE = 4022

        fun requiredPermission(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val perm = requiredPermission()

        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
            broadcastPermissionGranted()
            finish()
            return
        }

        ActivityCompat.requestPermissions(this, arrayOf(perm), PERMISSION_REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                broadcastPermissionGranted()
                Toast.makeText(this, "Akses screenshot aktif! 📸", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Izinkan akses foto agar screenshot otomatis masuk ke papan klip", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }

    private fun broadcastPermissionGranted() {
        val intent = Intent(ACTION_PERMISSION_GRANTED).apply {
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }
}
