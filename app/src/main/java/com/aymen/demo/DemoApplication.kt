package com.aymen.demo

import com.aymen.ausbc.base.BaseApplication
import com.aymen.utils.CSVLogger

class DemoApplication: BaseApplication() {

    override fun onCreate() {
        super.onCreate()
        CSVLogger.init(this)
    }
}