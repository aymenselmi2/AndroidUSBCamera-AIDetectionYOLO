package com.aymen.ausbc.callback

/** Capture a media callback
 *
 */
interface ICaptureCallBack {
    fun onBegin()
    fun onError(error: String?)
    fun onComplete(path: String?)
}