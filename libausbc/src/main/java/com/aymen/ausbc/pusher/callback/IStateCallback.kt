package com.aymen.ausbc.pusher.callback

/** Push stream status callback interface
*
 */
interface IStateCallback {
    fun onPushState(code: Int, msg: String?)
}