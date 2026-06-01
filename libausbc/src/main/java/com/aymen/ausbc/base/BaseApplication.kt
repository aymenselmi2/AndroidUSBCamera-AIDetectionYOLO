package com.aymen.ausbc.base

import android.app.Application
import com.aymen.ausbc.utils.CrashUtils
import com.aymen.ausbc.utils.Logger
import com.aymen.ausbc.utils.ToastUtils

/** Base Application
 *
 */
open class BaseApplication: Application() {

    override fun onCreate() {
        super.onCreate()
        CrashUtils.init(this)
        Logger.init(this)
        ToastUtils.init(this)
    }
}