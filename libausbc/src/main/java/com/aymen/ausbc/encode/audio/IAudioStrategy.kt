package com.aymen.ausbc.encode.audio

import com.aymen.ausbc.encode.bean.RawData

/** Audio(pcm) collection context
 *
 */
interface IAudioStrategy {
    fun initAudioRecord()
    fun startRecording()
    fun stopRecording()
    fun releaseAudioRecord()
    fun read(): RawData?
    fun isRecording(): Boolean
    fun getSampleRate(): Int
    fun getAudioFormat(): Int
    fun getChannelCount(): Int
    fun getChannelConfig(): Int
}