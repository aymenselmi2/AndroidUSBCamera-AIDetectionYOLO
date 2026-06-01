package com.aymen.ausbc.callback

/** Play media callback
 *
 */
interface IPlayCallBack {
    fun onBegin()
    fun onError(error: String)
    fun onComplete()
}