package com.aymen.ausbc.widget

import android.view.Surface

/** aspect ratio setting func interface
 *
 */
interface IAspectRatio {
    fun setAspectRatio(width: Int, height: Int)
    fun getSurfaceWidth(): Int
    fun getSurfaceHeight(): Int
    fun getSurface(): Surface?
    fun postUITask(task: ()->Unit)
}