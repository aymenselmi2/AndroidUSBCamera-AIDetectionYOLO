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

object CSVLogger {
    private var fileWriter: FileWriter? = null
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    private val logScope = CoroutineScope(Executors.newSingleThreadExecutor().asCoroutineDispatcher() + SupervisorJob())
    private var isInitialized = false
    private var logDir: File? = null
    private var currentLogFilePath: String? = null

    private var lastLogTime = 0L
    private var frameCount = 0
    private var sumDecode = 0.0
    private var sumResize = 0.0
    private var sumClahe = 0.0
    private var sumCopy = 0.0
    private var sumPre = 0.0
    private var sumInf = 0.0
    private var sumPost = 0.0
    private var sumTotal = 0.0
    private var sumDetections = 0
    private var sumAvgScore = 0f
    private var sumTemp = 0f
    private var sumMem = 0.0
    private var sumPower = 0

    fun init(context: Context) {
        if (isInitialized) return
        logScope.launch {
            try {
                val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val dir = File(downloadsDir, "YoloBenchmarks")
                if (!dir.exists()) dir.mkdirs()
                logDir = dir
                isInitialized = true
                lastLogTime = System.currentTimeMillis()
            } catch (e: Exception) {
                Logger.e("CSVLogger", "Failed to init: ${e.message}")
            }
        }
    }

    fun log(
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
        isE2E: Boolean,
        temp: Float,
        mem: Double,
        thermal: String,
        power: Int
    ) {
        if (!isInitialized) return
        logScope.launch {
            frameCount++
            sumDecode += decodeTime
            sumResize += resizeTime
            sumClahe += claheTime
            sumCopy += copyTime
            sumPre += preTime
            sumInf += infTime
            sumPost += postTime
            sumTotal += totalTime
            sumDetections += detections
            sumAvgScore += avgScore
            sumTemp += temp
            sumMem += mem
            sumPower += power
            
            val now = System.currentTimeMillis()
            if (now - lastLogTime >= 1000) {
                try {
                    val resParts = resolution.split("x")
                    val sanitizedRes = if (resParts.size == 2 && resParts[0] == resParts[1]) {
                        resParts[0]
                    } else {
                        resolution.replace("x", "_")
                    }

                    val fileName = listOf(version, modelSize, precision, sanitizedRes)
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
                            fileWriter?.append("Timestamp,Model,Version,Size,Backend,Resolution,DecodeMs,ResizeMs,ClaheMs,CopyMs,PreProcessMs,InferenceMs,PostProcessMs,TotalMs,DetectionFPS,FPS,Detections,AvgScore,Precision,OpenCV,IsE2E,TempC,MemoryMB,ThermalStatus,PowerMA\n")
                            fileWriter?.flush()
                        }
                        currentLogFilePath = logFile.absolutePath
                    }

                    val count = frameCount.coerceAtLeast(1)
                    val avgDec = sumDecode / count
                    val avgRes = sumResize / count
                    val avgCla = sumClahe / count
                    val avgCop = sumCopy / count
                    val avgPre = sumPre / count
                    val avgInf = sumInf / count
                    val avgPost = sumPost / count
                    val avgTotal = sumTotal / count
                    val avgDetCount = sumDetections.toFloat() / count
                    val avgScoreFinal = sumAvgScore / count
                    val avgTemp = sumTemp / count
                    val avgMem = sumMem / count
                    val avgPower = sumPower / count
                    
                    val timestamp = dateFormat.format(Date())
                    val row = String.format(Locale.US, "%s,%s,%s,%s,%s,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%d,%d,%.1f,%.3f,%s,%b,%b,%.1f,%.1f,%s,%d\n",
                        timestamp, modelName, version, modelSize, backend, resolution,
                        avgDec, avgRes, avgCla, avgCop, avgPre, avgInf, avgPost, avgTotal, detFps, fps, avgDetCount, avgScoreFinal,
                        precision, isOpenCV, isE2E, avgTemp, avgMem, thermal, avgPower.toInt())
                    
                    fileWriter?.append(row)
                    fileWriter?.flush()
                    
                    lastLogTime = now
                    frameCount = 0
                    sumDecode = 0.0; sumResize = 0.0; sumClahe = 0.0; sumCopy = 0.0
                    sumPre = 0.0; sumInf = 0.0; sumPost = 0.0; sumTotal = 0.0
                    sumDetections = 0; sumAvgScore = 0f
                    sumTemp = 0f; sumMem = 0.0; sumPower = 0
                } catch (e: IOException) {
                    Logger.e("CSVLogger", "Logging error: ${e.message}")
                }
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
