package com.aymen.ausbc.callback

import com.aymen.ausbc.MultiCameraClient

/** camera operator state
 *
 */
interface ICameraStateCallBack {
    fun onCameraState(self: MultiCameraClient.ICamera, code: State, msg: String? = null)

    enum class State {
        OPENED, CLOSED, ERROR
    }
}