package com.aymen.ausbc.render.effect

import android.content.Context
import com.aymen.ausbc.render.internal.AbstractFboRender

/** abstract effect class, extended from AbstractFboRender
 *
 */
abstract class AbstractEffect(ctx: Context) : AbstractFboRender(ctx) {

    /**
     * Get effect id
     *
     * @return effect id
     */
    abstract fun getId(): Int

    /**
     * Get classify id
     *
     * @return effect classify id
     */
    abstract fun getClassifyId(): Int
}