/*
 * Copyright 2024 aymen
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.aymen.ausbc.render.effect

import android.content.Context
import com.aymen.ausbc.R
import com.aymen.ausbc.render.effect.bean.CameraEffect

/** Brightness and Contrast effect
 *
 * This effect uses a GLES shader to adjust the brightness and contrast
 * of the camera preview stream in real-time.
 */
class EffectBrightnessContrast(ctx: Context) : AbstractEffect(ctx) {

    override fun getId(): Int = ID

    override fun getClassifyId(): Int = CameraEffect.CLASSIFY_ID_FILTER

    override fun getVertexSourceId(): Int = R.raw.base_vertex

    override fun getFragmentSourceId(): Int = R.raw.effect_brightness_contrast_fragment

    companion object {
        const val ID = 101 // Unique ID for this effect
    }
}