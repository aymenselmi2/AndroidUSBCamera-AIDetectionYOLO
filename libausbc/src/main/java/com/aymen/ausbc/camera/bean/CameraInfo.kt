package com.aymen.ausbc.camera.bean

/** Camera device information
 *
 */
@kotlin.Deprecated("Deprecated since version 3.3.0")
open class CameraInfo(open val cameraId: String) {
    var cameraPreviewSizes: MutableList<PreviewSize>? = null
    var cameraVid: Int = 0
    var cameraPid: Int = 0
}
