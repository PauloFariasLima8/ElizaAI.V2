package com.example.system

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.util.Log

private const val TAG = "DeviceHardwareController"

object DeviceHardwareController {

    fun setFlashlight(context: Context, enable: Boolean): String {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return "Controlador de câmera não disponível neste dispositivo."

            val torchCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (torchCameraId == null) {
                return "Nenhuma lanterna encontrada neste aparelho."
            }

            cameraManager.setTorchMode(torchCameraId, enable)
            if (enable) "Lanterna ligada." else "Lanterna desligada."
        } catch (e: Exception) {
            Log.e(TAG, "Unable to toggle flashlight", e)
            "Não foi possível controlar a lanterna: ${e.localizedMessage ?: "hardware indisponível"}."
        }
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String = "Alarme Eliza"): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            String.format("Definindo alarme para %02d:%02d.", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        } catch (e: Exception) {
            Log.e(TAG, "Unable to set alarm", e)
            "Nenhum aplicativo de relógio encontrado para definir o alarme."
        }
    }

    fun startTimer(context: Context, seconds: Int, label: String = "Timer Eliza"): String {
        return try {
            val safeSeconds = seconds.coerceAtLeast(1)
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            val mins = safeSeconds / 60
            val remSecs = safeSeconds % 60
            if (mins > 0 && remSecs == 0) {
                "Iniciando timer de $mins minuto(s)."
            } else if (mins > 0) {
                "Iniciando timer de $mins min e $remSecs s."
            } else {
                "Iniciando timer de $remSecs segundos."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start timer", e)
            "Nenhum aplicativo de timer encontrado neste dispositivo."
        }
    }

    fun openDialer(context: Context, phoneNumber: String?): String {
        return try {
            val digits = phoneNumber.orEmpty().filter { it.isDigit() || it == '+' }
            val uri = if (digits.isNotEmpty()) Uri.parse("tel:$digits") else Uri.parse("tel:")
            val intent = Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            if (digits.isNotEmpty()) {
                "Abrindo discador para $digits."
            } else {
                "Abrindo o aplicativo de telefone."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Unable to open dialer", e)
            "Não foi possível abrir o discador do telefone."
        }
    }
}
