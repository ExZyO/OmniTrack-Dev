package com.omnitrack.app.crash

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import com.omnitrack.app.BuildConfig
import kotlin.system.exitProcess

object CrashHandler : Thread.UncaughtExceptionHandler {

    private var appContext: Context? = null
    private var defaultHandler: Thread.UncaughtExceptionHandler? = null
    @Volatile
    private var handlingCrash = false

    fun install(context: Context) {
        appContext = context.applicationContext
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current !== this) {
            defaultHandler = current
            Thread.setDefaultUncaughtExceptionHandler(this)
        }
    }

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        if (handlingCrash) {
            defaultHandler?.uncaughtException(thread, throwable)
            return
        }
        handlingCrash = true
        val ctx = appContext
        if (ctx == null) {
            defaultHandler?.uncaughtException(thread, throwable)
            return
        }
        runCatching {
            val baseReport = CrashRedactor.buildReport(
                appVersion = BuildConfig.VERSION_NAME,
                androidSdk = Build.VERSION.SDK_INT,
                threadName = thread.name,
                throwable = throwable
            )
            val breadcrumbs = com.omnitrack.app.util.DebugBreadcrumbLog.formatBreadcrumbs()
            val report = if (breadcrumbs.isNotBlank()) {
                "$baseReport\n\n$breadcrumbs"
            } else {
                baseReport
            }
            val intent = Intent(ctx, CrashRecoveryActivity::class.java).apply {
                putExtra(CrashRecoveryActivity.EXTRA_CRASH_REPORT, report)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            ctx.startActivity(intent)
        }
        Process.killProcess(Process.myPid())
        exitProcess(10)
    }
}
