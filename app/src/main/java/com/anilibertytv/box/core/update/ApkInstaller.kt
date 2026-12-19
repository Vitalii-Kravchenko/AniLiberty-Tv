package com.anilibertytv.box.core.update

import androidx.core.net.toUri
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.EntryPointAccessors
import java.io.File

/** Установщик обновления; в тестах подменяется. */
interface UpdateInstaller {
    /** Разрешена ли нам установка приложений (Android 8+: «Установка неизвестных приложений»). */
    fun canInstall(): Boolean

    /** Экран системных настроек с переключателем именно для нашего приложения. */
    fun permissionIntent(): Intent

    fun install(apk: File)
}

/** Установка через PackageInstaller (PLAN §6.9): система показывает своё окно «Обновить приложение?». */
class ApkInstaller(private val context: Context) : UpdateInstaller {

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) {
                // если прошлое обновление ставили мы, Android 12+ может не спрашивать повторно
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // профиль (.dm, формат Android 12+) рядом с APK: система сразу компилирует приложение по нему,
            // иначе — только в простое (обычно ночью), и первый день листание дёргается
            val dm = File(apk.path.removeSuffix(".apk") + ".dm")
            if (Build.VERSION.SDK_INT >= 31 && dm.length() > 0) {
                session.openWrite("base.dm", 0, dm.length()).use { out ->
                    dm.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName), flags,
            )
            session.commit(pi.intentSender)
        }
    }
}

/** Ответ системы об установке: просьба подтвердить, успех или ошибка. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = EntryPointAccessors.fromApplication(context.applicationContext, UpdateEntryPoint::class.java).updates()
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
            }
            // успех: процесс завершится, новую версию откроет MY_PACKAGE_REPLACED или пользователь
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> manager.onInstallFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}

/**
 * После обновления пробуем сразу открыть новую версию. На Android 10+ система может
 * запретить запуск из фона — тогда приложение просто откроется обновлённым в следующий раз.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val launch = context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
        runCatching { launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity) }
    }
}
