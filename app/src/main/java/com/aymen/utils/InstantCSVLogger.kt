package com.aymen.utils

import android.content.Context
import android.os.Environment
import com.aymen.ausbc.utils.Logger
import kotlinx.coroutines.*
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

object InstantCSVLogger {
    private var fileWriter: FileWriter? = null
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val logScope = CoroutineScope(Executors.newSingleThreadExecutor().asCoroutineDispatcher() + SupervisorJob())
    private var isInitialized = false
    private var logDir: File? = null
    private var currentLogFilePath: String? = null

    fun init(context: Context) {
        if (isInitialized) return
        logScope.launch {
            try {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val dir = File(downloadsDir, "YoloBenchmarksInstant")
                if (!dir.exists()) dir.mkdirs()
                logDir = dir
                isInitialized = true
            } catch (e: Exception) {
                Logger.e("InstantCSVLogger", "Failed to init: ${e.message}")
            }
        }
    }

    fun log(
        context: Context,
        modelName: String,
        version: String,
        modelSize: String,
        backend: String,
        resolution: String,
        decodeTime: Double,
        resizeTime: Double,
        claheTime: Double,
        copyTime: Double,
        preTime: Double,
        infTime: Double,
        postTime: Double,
        totalTime: Double,
        detFps: Int,
        fps: Int,
        detections: Int,
        avgScore: Float,
        precision: String,
        isOpenCV: Boolean,
        isE2E: Boolean
    ) {
        if (!isInitialized) {
            init(context.applicationContext)
        }
        logScope.launch {
            try {
                val resParts = resolution.split("x")
                val sanitizedRes = if (resParts.size == 2 && resParts[0] == resParts[1]) {
                    resParts[0]
                } else {
                    resolution.replace("x", "_")
                }

                val fileName = listOf(version, modelSize, precision, sanitizedRes, "INSTANT")
                    .filter { it.isNotBlank() }
                    .joinToString("_")
                    .replace(" ", "_")
                    .replace(Regex("[^a-zA-Z0-9_]"), "") + ".csv"
                
                val logFile = File(logDir, fileName)
                
                if (currentLogFilePath != logFile.absolutePath) {
                    fileWriter?.close()
                    val isNew = !logFile.exists() || logFile.length() == 0L
                    fileWriter = FileWriter(logFile, true)
                    if (isNew) {
                        fileWriter?.append("Timestamp,Model,Version,Size,Backend,Resolution,DecodeMs,ResizeMs,ClaheMs,CopyMs,PreProcessMs,InferenceMs,PostProcessMs,TotalMs,DetectionFPS,FPS,Detections,AvgScore,Precision,OpenCV,IsE2E\n")
                        fileWriter?.flush()
                    }
                    currentLogFilePath = logFile.absolutePath
                }

                val timestamp = dateFormat.format(Date())
                val row = String.format(Locale.US, "%s,%s,%s,%s,%s,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%d,%d,%d,%.3f,%s,%b,%b\n",
                    timestamp, modelName, version, modelSize, backend, resolution,
                    decodeTime, resizeTime, claheTime, copyTime, preTime, infTime, postTime, totalTime, detFps, fps, detections, avgScore,
                    precision, isOpenCV, isE2E)
                
                fileWriter?.append(row)
                fileWriter?.flush()
            } catch (e: IOException) {
                Logger.e("InstantCSVLogger", "Logging error: ${e.message}")
            }
        }
    }

    fun close() {
        logScope.launch {
            try {
                fileWriter?.close()
                fileWriter = null
                isInitialized = false
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
    }
}
