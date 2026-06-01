package com.aymen.demo

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.aymen.ausbc.utils.Logger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.support.common.FileUtil
import org.pytorch.executorch.Module
import org.pytorch.executorch.Tensor
import org.pytorch.executorch.EValue
import org.opencv.android.OpenCVLoader
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.dnn.Dnn
import com.aymen.utils.SystemMetricsUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.File
import kotlin.math.exp

class YoloDetector(context: Context, initialModel: String? = null) {

    companion object {
        private const val TAG = "YoloDetector"
    }

    private val context = context.applicationContext

    private var interpreter: Interpreter? = null
    private var gpuDelegate: GpuDelegate? = null
    private var etModule: Module? = null
    private var isExecuTorch = false
    private var inputImageWidth = 640
    private var inputImageHeight = 640
    private var inputDataType = org.tensorflow.lite.DataType.FLOAT32
    private var isModelBCHW = false
    private var isOutputFloat = true
    private var numResults = 8400
    private var numAttributes = 84 
    private var clahe: org.opencv.imgproc.CLAHE? = null
    private var matYuv: Mat? = null
    private var matRgba: Mat? = null
    private var matByte: Mat? = null
    private var matResized: Mat? = null
    private var matRGB: Mat? = null
    private var matLab: Mat? = null
    private var matY: Mat? = null
    private var matFloatChan: Mat? = null
    private var matFloat: Mat? = null
    private var channelFloatArray: FloatArray? = null
    private val blackScalar = Scalar(0.0, 0.0, 0.0)
    private var inputBuffer: ByteBuffer? = null
    private var outputBuffer: ByteBuffer? = null
    private var outputArray: FloatArray? = null
    private var inputFloatArray: FloatArray? = null
    private var isOutputTransposed = false
    private var candidateBoxesData: DoubleArray? = null
    private var candidateScoresData: FloatArray? = null
    private var candidateClassesData: IntArray? = null

    private var labels: List<String> = emptyList()
    private var isUsingFallbackLabels = false

    private var onDetectionListener: ((List<DetectionOverlayView.DetectionResult>) -> Unit)? = null
    private var onStatsListener: ((DetectorStats) -> Unit)? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val frameChannel = Channel<FrameData>(Channel.CONFLATED)
    private val inferenceLock = Mutex()

    @Volatile
    private var isClosing = false

    data class FrameData(val data: ByteArray, val width: Int, val height: Int) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false
            other as FrameData
            if (!data.contentEquals(other.data)) return false
            if (width != other.width) return false
            if (height != other.height) return false
            return true
        }
        override fun hashCode(): Int {
            var result = data.contentHashCode()
            result = 31 * result + width
            result = 31 * result + height
            return result
        }
    }

    private var isGpuEnabled = true
    private var isNnapiEnabled = false
    private var isModelEndToEnd = false
    private var modelVersion = "YOLOv8"
    private var modelSize = "Nano"
    private var modelPrecision = "FP16"
    @Volatile
    private var isOpenCVEnabled = false
    private var modelName = initialModel ?: "tflite/yolov8/yolov8n_float16_640_nms_off.tflite"
    private var isLayoutReversed = false

    data class DetectorStats(
        val totalTime: Double,
        val decodeTime: Double,
        val resizeTime: Double,
        val claheTime: Double,
        val copyTime: Double,
        val infTime: Double,
        val postTime: Double,
        val modelName: String,
        val modelSize: String,
        val inputSize: String,
        val isGpu: Boolean,
        val isNnapi: Boolean,
        val isExecuTorch: Boolean,
        val isOpenCV: Boolean,
        val version: String,
        val precision: String,
        val detCount: Int,
        val avgScore: Float,
        val detFps: Int = 0,
        val fps: Int = 0,
        val isEndToEnd: Boolean = false,
        val isNmsOff: Boolean = true,
        val temp: Float = 0f,
        val mem: Double = 0.0,
        val thermal: String = "NONE",
        val power: Int = 0
    )

    private var lastDetTime = 0L
    private var detFrames = 0
    private var currentDetFps = 0
    private var totalFramesProcessed = 0L

    init {
        if (OpenCVLoader.initLocal()) {
            isOpenCVEnabled = true
            clahe = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))
        }
        setupInterpreter()
        startProcessingLoop()
    }

    private val byteArrayPool = mutableListOf<ByteArray>()
    private val poolMutex = Mutex()

    private suspend fun getByteArray(size: Int): ByteArray = poolMutex.withLock {
        if (byteArrayPool.isNotEmpty() && byteArrayPool[0].size == size) {
            byteArrayPool.removeAt(0)
        } else {
            ByteArray(size)
        }
    }

    private fun releaseByteArray(arr: ByteArray) {
        scope.launch {
            poolMutex.withLock {
                if (byteArrayPool.size < 3) byteArrayPool.add(arr)
            }
        }
    }

    private fun startProcessingLoop() {
        scope.launch {
            for (frame in frameChannel) {
                if (isClosing || !isActive) {
                    releaseByteArray(frame.data)
                    break
                }
                inferenceLock.withLock {
                    if (!isClosing && isActive) {
                        runInference(frame.data, frame.width, frame.height)
                    }
                }
                releaseByteArray(frame.data)
            }
        }
    }

    fun setOnDetectionListener(listener: (List<DetectionOverlayView.DetectionResult>) -> Unit) {
        this.onDetectionListener = listener
    }

    fun setOnStatsListener(listener: (DetectorStats) -> Unit) {
        this.onStatsListener = listener
    }

    private var isEtLogits = false

    private fun setupInterpreter() {
        scope.launch(Dispatchers.IO) {
            inferenceLock.withLock {
                if (isClosing) return@withLock
                try {
                    isExecuTorch = modelName.endsWith(".pte") || modelName.endsWith(".et")
                    
                    inputImageWidth = 640
                    inputImageHeight = 640
                    numAttributes = 84
                    numResults = 8400
                    isModelEndToEnd = false
                    isOutputTransposed = true
                    isLayoutReversed = false
                    isEtLogits = false
                    layoutDecidedCount = 0
                    layoutReverseVotes = 0

                    loadMetadata()
                    if (isClosing) return@withLock
                    
                    interpreter?.close()
                    interpreter = null
                    gpuDelegate?.close()
                    gpuDelegate = null
                    etModule = null 
                    
                    if (isExecuTorch) {
                        setupExecuTorch()
                    } else {
                        setupTFLite()
                    }
                } catch (e: Exception) {
                    if (e !is CancellationException) {
                        Logger.e(TAG, "Initialization failed: ${e.message}")
                    }
                }
            }
        }
    }

    private fun loadMetadata() {
        val baseName = modelName.substringBeforeLast(".")
        val yamlPath = "$baseName.yaml"
        
        var metaNms = false 
        var metaPrecision = if (isExecuTorch) "FP32" else "FP16"
        var metaVersion = when {
            modelName.contains("yolo11", true) || modelName.contains("y11", true) -> "YOLO11"
            modelName.contains("yolo26", true) || modelName.contains("y26", true) -> "YOLO26"
            modelName.contains("yolov8", true) || modelName.contains("yolo8", true) || modelName.contains("y8", true) -> "YOLOv8"
            else -> "YOLO"
        }
        var metaSize = ""

        val fn = modelName.lowercase()
        metaSize = when {
            fn.contains("nano") || fn.contains("n_") || fn.contains("_n_") || fn.contains("yolo11n") || fn.contains("yolov8n") || fn.contains("yolo26n") -> "Nano"
            fn.contains("small") || fn.contains("s_") || fn.contains("_s_") || fn.contains("yolo11s") || fn.contains("yolov8s") || fn.contains("yolo26s") -> "Small"
            fn.contains("medium") || fn.contains("m_") || fn.contains("_m_") || fn.contains("yolo11m") || fn.contains("yolov8m") || fn.contains("yolo26m") -> "Medium"
            fn.contains("large") || fn.contains("l_") || fn.contains("_l_") || fn.contains("yolo11l") || fn.contains("yolov8l") || fn.contains("yolo26l") -> "Large"
            fn.contains("xlarge") || fn.contains("x_") || fn.contains("_x_") || fn.contains("yolo11x") || fn.contains("yolov8x") || fn.contains("yolo26x") -> "X-Large"
            else -> ""
        }

        if (metaSize.isEmpty()) {
            val stem = fn.substringBeforeLast(".")
            metaSize = when {
                stem.endsWith("n") -> "Nano"
                stem.endsWith("s") -> "Small"
                stem.endsWith("m") -> "Medium"
                stem.endsWith("l") -> "Large"
                stem.endsWith("x") -> "X-Large"
                else -> ""
            }
        }
        val metaLabels = mutableMapOf<Int, String>()
        var metaImgSize = 640

        var metaModelFullName = ""

        try {
            context.assets.open(yamlPath).bufferedReader().use { reader ->
                var inNamesSection = false
                var inArgsSection = false
                var inImgszSection = false
                
                reader.forEachLine { rawLine ->
                    val line = rawLine.trim()
                    if (line.isEmpty() || line.startsWith("#")) return@forEachLine
                    
                    if (!rawLine.startsWith(" ") && !rawLine.startsWith("-")) {
                        inNamesSection = line.startsWith("names:")
                        inArgsSection = line.startsWith("args:")
                        inImgszSection = line.startsWith("imgsz:") || line.startsWith("img_size:")
                    }

                    val parts = line.split(":", limit = 2)
                    if (parts.size == 2) {
                        val key = parts[0].trim().lowercase()
                        val value = parts[1].trim().substringBefore("#").trim()
                        
                        val keyInt = key.toIntOrNull()
                        if (inNamesSection && keyInt != null) {
                            metaLabels[keyInt] = value.removeSurrounding("'").removeSurrounding("\"")
                        } else {
                            when (key) {
                                "description" -> {
                                    val desc = value.lowercase()
                                    if (desc.contains("yolo")) {
                                        val match = Regex("yolo(?:v)?(\\d+)([nslmx])", RegexOption.IGNORE_CASE).find(value)
                                        if (match != null) {
                                            val ver = match.groupValues[1]
                                            val sizeCode = match.groupValues[2].lowercase()
                                            metaVersion = if (ver == "8") "YOLOv8" else "YOLO$ver"
                                            metaSize = when(sizeCode) {
                                                "n" -> "Nano"
                                                "s" -> "Small"
                                                "m" -> "Medium"
                                                "l" -> "Large"
                                                "x" -> "X-Large"
                                                else -> ""
                                            }
                                        } else {
                                            if (desc.contains("yolo11") || desc.contains("y11")) metaVersion = "YOLO11"
                                            else if (desc.contains("yolo26") || desc.contains("y26")) metaVersion = "YOLO26"
                                            else if (desc.contains("yolov8") || desc.contains("yolo8") || desc.contains("y8")) metaVersion = "YOLOv8"
                                            
                                            if (metaSize.isEmpty()) {
                                                metaSize = when {
                                                    desc.contains("nano") -> "Nano"
                                                    desc.contains("small") -> "Small"
                                                    desc.contains("medium") -> "Medium"
                                                    desc.contains("large") -> "Large"
                                                    desc.contains("xlarge") -> "X-Large"
                                                    else -> ""
                                                }
                                            }
                                        }
                                    }
                                }
                                "nms", "end2end", "end-to-end" -> {
                                    metaNms = value.lowercase() == "true" || value.lowercase() == "yes"
                                }
                                "precision" -> metaPrecision = value.uppercase()
                                "size" -> if (metaSize.isEmpty()) metaSize = value.replaceFirstChar { it.uppercase() }
                                "imgsz", "img_size" -> {
                                    if (value.startsWith("[")) {
                                        val inner = value.removePrefix("[").removeSuffix("]").trim()
                                        if (inner.isNotEmpty()) {
                                            metaImgSize = inner.split(",")[0].trim().toIntOrNull() ?: 640
                                        }
                                    } else if (value.isNotEmpty() && value.toIntOrNull() != null) {
                                        metaImgSize = value.toIntOrNull() ?: 640
                                    }
                                }
                                "names" -> {
                                    if (value.startsWith("{")) {
                                        val content = value.removePrefix("{").removeSuffix("}")
                                        content.split(",").forEach { pair ->
                                            val p = pair.split(":")
                                            if (p.size == 2) {
                                                val id = p[0].trim().toIntOrNull()
                                                val label = p[1].trim().removeSurrounding("'").removeSurrounding("\"")
                                                if (id != null) metaLabels[id] = label
                                            }
                                        }
                                    }
                                }
                            }
                            if (inArgsSection) {
                                if (key == "nms") metaNms = value.lowercase() == "true" || value.lowercase() == "yes"
                            }
                        }
                    } else if (line.startsWith("-")) {
                        val valStr = line.removePrefix("-").trim().removeSurrounding("'").removeSurrounding("\"")
                        if (inImgszSection) {
                            val v = valStr.toIntOrNull()
                            if (v != null && metaImgSize == 640) metaImgSize = v
                        } else if (inNamesSection) {
                            val nextIdx = (metaLabels.keys.maxOrNull() ?: -1) + 1
                            metaLabels[nextIdx] = valStr
                        }
                    }
                }
            }
        } catch (e: Exception) {
            applyFallbackMetadata()
            return
        }

        if (metaModelFullName.isNotEmpty()) {
            modelVersion = metaModelFullName.substringBefore(" ")
            modelSize = metaModelFullName.substringAfter(" ")
        } else {
            modelVersion = metaVersion
            modelSize = metaSize
        }
        isModelEndToEnd = metaNms
        modelPrecision = metaPrecision
        inputImageWidth = metaImgSize
        inputImageHeight = metaImgSize
        
        if (metaLabels.isNotEmpty()) {
            val maxIdx = metaLabels.keys.maxOrNull() ?: 0
            val list = MutableList(maxIdx + 1) { "Obj $it" }
            metaLabels.forEach { (id, label) -> if (id < list.size) list[id] = label }
            labels = list
            isUsingFallbackLabels = false
        } else {
            applyFallbackLabels()
            isUsingFallbackLabels = true
        }
    }

    private fun applyFallbackLabels() {
        if (numAttributes >= 84 || isModelEndToEnd || numAttributes == 6 || numAttributes == 0) {
            labels = listOf("person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat", "traffic light", "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball", "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket", "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair", "couch", "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse", "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator", "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush")
        } else {
            val count = if (numAttributes > 4) numAttributes - 4 else 80
            labels = (0 until count).map { "Obj $it" }
        }
    }

    private fun applyFallbackMetadata() {
        val name = modelName.lowercase()
        isModelEndToEnd = name.contains("nms_on") || name.contains("end2end")
        modelPrecision = if (isExecuTorch) "FP32" else "FP16"
        modelVersion = when {
            name.contains("yolo11") -> "YOLOv11"
            name.contains("yolo26") -> "YOLOv26"
            name.contains("yolo8") || name.contains("yolov8") -> "YOLOv8"
            else -> "YOLO"
        }
        applyFallbackLabels()
    }

    private fun setupTFLite() {
        val options = Interpreter.Options().apply {
            setNumThreads(8)
            setUseXNNPACK(true)
        }
        if (isGpuEnabled) {
            try {
                gpuDelegate = GpuDelegate(GpuDelegate.Options().apply {
                    setInferencePreference(GpuDelegate.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED)
                    setPrecisionLossAllowed(true)
                })
                options.addDelegate(gpuDelegate)
            } catch (e: Exception) { isGpuEnabled = false }
        }
        
        val modelBuffer = FileUtil.loadMappedFile(context, modelName)
        
        val startTime = System.currentTimeMillis()
        interpreter = Interpreter(modelBuffer, options)
        val compileTime = System.currentTimeMillis() - startTime
        
        val inTensor = interpreter!!.getInputTensor(0)
        inputDataType = inTensor.dataType()
        val inShape = inTensor.shape() 
        if (inShape[1] == 3) {
            isModelBCHW = true
            inputImageHeight = inShape[2]; inputImageWidth = inShape[3]
        } else {
            isModelBCHW = false
            inputImageHeight = inShape[1]; inputImageWidth = inShape[2]
        }
        val outTensor = interpreter!!.getOutputTensor(0)
        val outShape = outTensor.shape()
        isOutputFloat = outTensor.dataType() == org.tensorflow.lite.DataType.FLOAT32
        
        if (outShape.size == 3) {
            val d1 = outShape[1]
            val d2 = outShape[2]
            if (d1 < d2) {
                numAttributes = d1; numResults = d2; isOutputTransposed = true
            } else {
                numAttributes = d2; numResults = d1; isOutputTransposed = false
            }
        } else if (outShape.size == 2) {
            numResults = outShape[1] / 6
            numAttributes = 6
            isOutputTransposed = false
            isModelEndToEnd = true
        }
        if (!isModelEndToEnd && numAttributes == 6 && numResults < 1000) {
            isModelEndToEnd = true
        }
        if (isUsingFallbackLabels) applyFallbackLabels()
        allocateBuffers()
    }

    private fun setupExecuTorch() {
        val originalName = modelName.substringAfterLast("/")
        val stem = originalName.substringBeforeLast(".")
        val ext = originalName.substringAfterLast(".")
        val uniqueName = "${stem}_${System.currentTimeMillis() % 10000}.$ext"
        val modelFile = File(context.filesDir, uniqueName)
        
        try {
            context.filesDir.listFiles { _, name -> name.endsWith(".pte") || name.endsWith(".et") }?.forEach {
                if (it.name != uniqueName) it.delete()
            }

            context.assets.open(modelName).use { input ->
                modelFile.parentFile?.mkdirs()
                modelFile.outputStream().use { output -> input.copyTo(output) }
            }
            
            etModule = Module.load(modelFile.absolutePath)
            
            isModelBCHW = true
            isOutputFloat = true
            
            allocateBuffers()
        } catch (e: Exception) {
            throw e
        }
    }

    private fun allocateBuffers() {
        inputBuffer = ByteBuffer.allocateDirect(3 * inputImageHeight * inputImageWidth * 4).apply { order(ByteOrder.nativeOrder()) }
        inputFloatArray = FloatArray(3 * inputImageHeight * inputImageWidth)
        channelFloatArray = FloatArray(inputImageHeight * inputImageWidth)
        outputArray = FloatArray(numResults * numAttributes)
        candidateBoxesData = DoubleArray(numResults * 4)
        candidateScoresData = FloatArray(numResults)
        candidateClassesData = IntArray(numResults)
        outputBuffer = ByteBuffer.allocateDirect(numResults * numAttributes * 4).apply { order(ByteOrder.nativeOrder()) }
    }

    fun detect(data: ByteArray, width: Int, height: Int) {
        if (isClosing || interpreter == null && etModule == null) return
        scope.launch {
            val pooled = getByteArray(data.size)
            System.arraycopy(data, 0, pooled, 0, data.size)
            if (!frameChannel.trySend(FrameData(pooled, width, height)).isSuccess) {
                releaseByteArray(pooled)
            }
        }
    }

    private fun runInference(data: ByteArray, width: Int, height: Int) {
        if (isClosing) return
        try {
            val startTimeTotal = System.nanoTime()
            val decodeStart = System.nanoTime()
            val rgba = decodeToRgba(data, width, height) ?: return
            val decodeTime = (System.nanoTime() - decodeStart) / 1000000.0
            
            val prepStart = System.nanoTime()
            val (resized, claheTimeMs) = preprocessImageWithTiming(rgba)
            val prepTime = (System.nanoTime() - prepStart) / 1000000.0
            
            if (isClosing || (interpreter == null && etModule == null)) return
            
            prepareInputBuffer(resized)
            val copyTime = (System.nanoTime() - (prepStart + (prepTime * 1000000).toLong())) / 1000000.0
            
            val inferenceStart = System.nanoTime()
            if (isExecuTorch) runExecuTorch() else runTFLite()
            val inferenceTime = (System.nanoTime() - inferenceStart) / 1000000.0
            
            val postStart = System.nanoTime()
            val detections = processOutput()
            totalFramesProcessed++
            val postTime = (System.nanoTime() - postStart) / 1000000.0
            val totalTime = (System.nanoTime() - startTimeTotal) / 1000000.0
            
            val avgScore = if (detections.isNotEmpty()) detections.map { it.score }.average().toFloat() else 0f
            updateStats(totalTime, decodeTime, prepTime - claheTimeMs, claheTimeMs, copyTime, inferenceTime, postTime, detections.size, avgScore)
            mainHandler.post { onDetectionListener?.invoke(detections) }
        } catch (e: Exception) { 
            Logger.e(TAG, "Inference loop error: ${e.message}", e)
        }
    }

    private fun decodeToRgba(data: ByteArray, width: Int, height: Int): Mat? {
        val isYUYV = data.size == width * height * 2
        val isNV21 = data.size == (width * height * 1.5).toInt()
        if (isYUYV || isNV21) {
            val rows = if (isYUYV) height else height + height / 2
            var mInput = matYuv
            if (mInput == null || mInput.rows() != rows || mInput.cols() != width) {
                mInput?.release(); mInput = Mat(rows, width, if (isYUYV) CvType.CV_8UC2 else CvType.CV_8UC1); matYuv = mInput
            }
            mInput.put(0, 0, data)
            var mRgba = matRgba
            if (mRgba == null || mRgba.rows() != height || mRgba.cols() != width) {
                mRgba?.release(); mRgba = Mat(height, width, CvType.CV_8UC3); matRgba = mRgba
            }
            Imgproc.cvtColor(mInput, mRgba, if (isYUYV) Imgproc.COLOR_YUV2RGB_YUYV else Imgproc.COLOR_YUV2RGB_NV21)
            return mRgba
        } else {
            val mByte = matByte ?: Mat(1, data.size, CvType.CV_8UC1).also { matByte = it }
            mByte.put(0, 0, data)
            val decoded = Imgcodecs.imdecode(mByte, Imgcodecs.IMREAD_COLOR) ?: return null
            val mRgba = matRgba ?: Mat().also { matRgba = it }
            Imgproc.cvtColor(decoded, mRgba, Imgproc.COLOR_BGR2RGB); decoded.release()
            return mRgba
        }
    }

    private fun preprocessImageWithTiming(rgba: Mat): Pair<Mat, Double> {
        val scale = minOf(inputImageWidth.toDouble() / rgba.cols(), inputImageHeight.toDouble() / rgba.rows())
        val nw = (rgba.cols() * scale).toInt(); val nh = (rgba.rows() * scale).toInt()
        
        var mResized = matResized
        if (mResized == null || mResized.cols() != nw || mResized.rows() != nh) {
            mResized?.release(); mResized = Mat(nh, nw, CvType.CV_8UC3); matResized = mResized
        }
        Imgproc.resize(rgba, mResized, Size(nw.toDouble(), nh.toDouble()))
        
        var mRgb = matRGB
        if (mRgb == null || mRgb.cols() != inputImageWidth || mRgb.rows() != inputImageHeight) {
            mRgb?.release(); mRgb = Mat(inputImageHeight, inputImageWidth, CvType.CV_8UC3, blackScalar); matRGB = mRgb
        }
        mRgb.setTo(blackScalar)
        
        val top = (inputImageHeight - nh) / 2
        val left = (inputImageWidth - nw) / 2
        val mRoi = mRgb.submat(top, top + nh, left, left + nw)
        mResized.copyTo(mRoi)
        mRoi.release()
        
        var claheTime = 0.0
        if (isOpenCVEnabled && clahe != null) {
            val startClahe = System.nanoTime()
            var mLab = matLab
            if (mLab == null || mLab.cols() != inputImageWidth || mLab.rows() != inputImageHeight) {
                mLab?.release(); mLab = Mat(); matLab = mLab
            }
            Imgproc.cvtColor(mRgb, mLab, Imgproc.COLOR_RGB2YCrCb)
            var mY = matY
            if (mY == null || mY.cols() != inputImageWidth || mY.rows() != inputImageHeight) {
                mY?.release(); mY = Mat(); matY = mY
            }
            Core.extractChannel(mLab, mY, 0)
            clahe?.apply(mY, mY)
            Core.insertChannel(mY, mLab, 0)
            Imgproc.cvtColor(mLab, mRgb, Imgproc.COLOR_YCrCb2RGB)
            claheTime = (System.nanoTime() - startClahe) / 1000000.0
        }
        return Pair(mRgb, claheTime)
    }

    private fun prepareInputBuffer(rgb: Mat) {
        val inBuf = inputBuffer ?: return
        inBuf.rewind()
        
        if (isExecuTorch || isModelBCHW) {
            val blob = Dnn.blobFromImage(rgb, 1.0/255.0, Size(inputImageWidth.toDouble(), inputImageHeight.toDouble()), Scalar(0.0, 0.0, 0.0), false, false)
            val blobData = FloatArray(3 * inputImageWidth * inputImageHeight)

            val flattened = blob.reshape(1, 1)
            flattened.get(0, 0, blobData)
            flattened.release()

            inBuf.asFloatBuffer().put(blobData)
            blob.release()
        } else {
            val arr = inputFloatArray ?: return
            var mFloat = matFloat
            if (mFloat == null || mFloat.cols() != inputImageWidth || mFloat.rows() != inputImageHeight) {
                mFloat?.release(); mFloat = Mat(inputImageHeight, inputImageWidth, CvType.CV_32FC3); matFloat = mFloat
            }
            rgb.convertTo(mFloat, CvType.CV_32FC3, 1.0/255.0)
            mFloat.get(0, 0, arr)
            inBuf.asFloatBuffer().put(arr)
        }
    }

    private fun runTFLite() {
        val interpreter = interpreter ?: return
        val outBuf = outputBuffer ?: return
        outBuf.rewind()
        interpreter.run(inputBuffer!!, outBuf)
        outBuf.rewind()
        outBuf.asFloatBuffer().get(outputArray)
    }

    private fun runExecuTorch() {
        val module = etModule ?: return
        val inBuf = inputBuffer?.asFloatBuffer() ?: return
        
        inBuf.rewind()
        
        val inTensor = Tensor.fromBlob(inBuf, longArrayOf(1, 3, inputImageHeight.toLong(), inputImageWidth.toLong()))
        
        try {
            val outputs = module.forward(EValue.from(inTensor))
            if (outputs != null && outputs.isNotEmpty()) {
                val outTensor = outputs[0].toTensor()
                updateOutputConfig(outTensor)
                
                val data = outTensor.dataAsFloatArray
                if (data.isNotEmpty()) {
                    val length = minOf(data.size, outputArray?.size ?: 0)
                    System.arraycopy(data, 0, outputArray!!, 0, length)
                }
            } else {
                Logger.e(TAG, "ExecuTorch Forward returned null or empty outputs")
            }
        } catch (e: Exception) {
            Logger.e(TAG, "ExecuTorch Forward Error: ${e.message}", e)
        }
    }

    private fun updateOutputConfig(outTensor: Tensor) {
        val shape = outTensor.shape()
        val dims = shape.size
        var newAttr = numAttributes
        var newRes = numResults
        var newTransposed = isOutputTransposed
        var changed = false

        if (dims >= 3) {
            val d1 = shape[dims - 2].toInt()
            val d2 = shape[dims - 1].toInt()
            if (d1 < d2) {
                newAttr = d1; newRes = d2; newTransposed = true
            } else {
                newAttr = d2; newRes = d1; newTransposed = false
            }
            if (newAttr != numAttributes || newRes != numResults || newTransposed != isOutputTransposed) changed = true
        } else if (dims == 2) {
            val d1 = shape[0].toInt()
            val d2 = shape[1].toInt()
            if (d1 < 100 && d2 > 100) {
                newAttr = d1; newRes = d2; newTransposed = true; changed = true
            } else if (d1 > 100 && d2 < 100) {
                newAttr = d2; newRes = d1; newTransposed = false; changed = true
            } else if (d2 == 6) {
                newRes = d1; newAttr = d2; newTransposed = false; isModelEndToEnd = true; changed = true
            }
        }

        if (changed) {
            numAttributes = newAttr
            numResults = newRes
            isOutputTransposed = newTransposed
            
            layoutDecidedCount = 0
            layoutReverseVotes = 0
            
            if (numAttributes == 6 && numResults < 1000) isModelEndToEnd = true
            if (isUsingFallbackLabels) applyFallbackLabels()
            allocateBuffers()
        }
    }

    private fun sigmoid(x: Float): Float = 1.0f / (1.0f + exp(-x))

    private var layoutDecidedCount = 0
    private var layoutReverseVotes = 0

    private fun processOutput(): List<DetectionOverlayView.DetectionResult> {
        val out = outputArray ?: return emptyList()
        if (out.isEmpty()) return emptyList()

        val res = numResults
        val attrs = numAttributes
        val transposed = isOutputTransposed
        
        if (attrs > 4 && !isModelEndToEnd && layoutDecidedCount < 50) {
            var boxNegativePoints = 0
            var scoreNegativePoints = 0
            val samples = 20
            
            for (k in 0 until samples) {
                val idx = (k * res / samples)
                for (a in 0 until 4) {
                    val v = if (transposed) out[a * res + idx] else out[idx * attrs + a]
                    if (v < -0.1f) boxNegativePoints++
                }
                for (a in 0 until 4) {
                    val v = if (transposed) out[(attrs - 1 - a) * res + idx] else out[idx * attrs + (attrs - 1 - a)]
                    if (v < -0.1f) scoreNegativePoints++
                }
            }
            
            if (boxNegativePoints > scoreNegativePoints) layoutReverseVotes++
            else if (scoreNegativePoints > boxNegativePoints) layoutReverseVotes--
            
            layoutDecidedCount++
            if (layoutDecidedCount >= 10) {
                isLayoutReversed = layoutReverseVotes > 0
                var scoreOutOfRangePoints = 0
                val sIdx = if (isLayoutReversed) 0 else 4
                for (k in 0 until samples) {
                    val idx = (k * res / samples)
                    val sVal = if (transposed) out[sIdx * res + idx] else out[idx * attrs + sIdx]
                    if (sVal > 1.05f || sVal < -0.05f) scoreOutOfRangePoints++
                }
                isEtLogits = scoreOutOfRangePoints > 2
            } else {
                isLayoutReversed = layoutReverseVotes > 0
            }
        }

        if (layoutDecidedCount < 3 && !isModelEndToEnd) return emptyList()

        val detections = mutableListOf<DetectionOverlayView.DetectionResult>()
        val sh = (matResized?.rows() ?: inputImageHeight).toFloat()
        val sw = (matResized?.cols() ?: inputImageWidth).toFloat()
        val top = (inputImageHeight - sh) / 2f
        val left = (inputImageWidth - sw) / 2f
        
        val confThreshold = 0.25f
        val logitThreshold = if (layoutDecidedCount < 10) -1.0f else (if (isEtLogits) -1.1f else confThreshold)
        val scoreOffset = if (isLayoutReversed) 0 else 4
        val boxOffset = if (isLayoutReversed) (attrs - 4) else 0
        val numClasses = attrs - 4

        if (isModelEndToEnd || (attrs == 6 && res < 1000)) {
            for (i in 0 until res) {
                var score = if (transposed) out[4 * res + i] else out[i * attrs + 4]
                if (isEtLogits) {
                    score = if (score > 15.0f) 1.0f else if (score < -15.0f) 0.0f else sigmoid(score)
                }
                if (score > confThreshold) {
                    val x1 = if (transposed) out[i] else out[i * attrs + 0]
                    val y1 = if (transposed) out[1 * res + i] else out[i * attrs + 1]
                    val x2 = if (transposed) out[2 * res + i] else out[i * attrs + 2]
                    val y2 = if (transposed) out[3 * res + i] else out[i * attrs + 3]
                    val cid = (if (transposed) out[5 * res + i] else out[i * attrs + 5]).toInt()
                    detections.add(createResult(x1, y1, x2, y2, score, cid, left, top, sw, sh))
                }
            }
        } else {
            var count = 0
            for (i in 0 until res) {
                var maxScore: Float
                var classId = 0
                if (transposed) {
                    var currentAttrIdx = scoreOffset * res + i
                    maxScore = out[currentAttrIdx]
                    for (j in 1 until numClasses) {
                        currentAttrIdx += res
                        val s = out[currentAttrIdx]
                        if (s > maxScore) { maxScore = s; classId = j }
                    }
                } else {
                    val row = i * attrs + scoreOffset
                    maxScore = out[row]
                    for (j in 1 until numClasses) {
                        val s = out[row + j]
                        if (s > maxScore) { maxScore = s; classId = j }
                    }
                }

                if (maxScore < logitThreshold) continue

                val finalScore = if (isEtLogits) {
                    if (maxScore > 15.0f) 1.0f else if (maxScore < -15.0f) 0.0f else sigmoid(maxScore)
                } else maxScore
                
                if (finalScore <= confThreshold) continue

                val v0: Float; val v1: Float; val v2: Float; val v3: Float
                if (transposed) {
                    v0 = out[boxOffset * res + i]
                    v1 = out[(boxOffset + 1) * res + i]
                    v2 = out[(boxOffset + 2) * res + i]
                    v3 = out[(boxOffset + 3) * res + i]
                } else {
                    val row = i * attrs + boxOffset
                    v0 = out[row]; v1 = out[row + 1]; v2 = out[row + 2]; v3 = out[row + 3]
                }
                
                candidateBoxesData!![count*4+0] = (v0 - v2 / 2).toDouble()
                candidateBoxesData!![count*4+1] = (v1 - v3 / 2).toDouble()
                candidateBoxesData!![count*4+2] = v2.toDouble()
                candidateBoxesData!![count*4+3] = v3.toDouble()
                candidateScoresData!![count] = finalScore
                candidateClassesData!![count] = classId
                count++
                if (count >= res) break
            }

            if (count > 0) {
                val boxes = MatOfRect2d(); boxes.create(count, 1, CvType.CV_64FC4)
                for (i in 0 until count) boxes.put(i, 0, candidateBoxesData!![i*4], candidateBoxesData!![i*4+1], candidateBoxesData!![i*4+2], candidateBoxesData!![i*4+3])
                val scores = MatOfFloat(); scores.fromArray(*candidateScoresData!!.copyOfRange(0, count))
                val indices = MatOfInt(); Dnn.NMSBoxes(boxes, scores, confThreshold, 0.45f, indices)
                if (!indices.empty()) {
                    for (idx in indices.toArray()) {
                        val cid = candidateClassesData!![idx]; val s = candidateScoresData!![idx]
                        val x = candidateBoxesData!![idx*4].toFloat(); val y = candidateBoxesData!![idx*4+1].toFloat()
                        detections.add(createResult(x, y, x + candidateBoxesData!![idx*4+2].toFloat(), y + candidateBoxesData!![idx*4+3].toFloat(), s, cid, left, top, sw, sh))
                    }
                }
                boxes.release(); scores.release(); indices.release()
            }
        }
        return detections
    }

    private fun createResult(x1r: Float, y1r: Float, x2r: Float, y2r: Float, s: Float, cid: Int, l: Float, t: Float, sw: Float, sh: Float): DetectionOverlayView.DetectionResult {
        val isNormalized = (x1r <= 1.05f && x2r <= 1.05f && y1r <= 1.05f && y2r <= 1.05f)
        val absX1 = if (isNormalized) x1r * inputImageWidth else x1r
        val absY1 = if (isNormalized) y1r * inputImageHeight else y1r
        val absX2 = if (isNormalized) x2r * inputImageWidth else x2r
        val absY2 = if (isNormalized) y2r * inputImageHeight else y2r
        val fx1 = (absX1 - l) / sw
        val fy1 = (absY1 - t) / sh
        val fx2 = (absX2 - l) / sw
        val fy2 = (absY2 - t) / sh
        return DetectionOverlayView.DetectionResult(RectF(fx1, fy1, fx2, fy2), labels.getOrNull(cid) ?: "Obj $cid", s, getColorForClass(cid))
    }

    private var lastFpsTime: Long = 0
    private var fpsFrames: Int = 0
    private var currentFps: Int = 0

    private var lastMetricsTime: Long = 0
    private var currentTemp: Float = 0f
    private var currentMem: Double = 0.0
    private var currentThermal: String = "NONE"
    private var currentPower: Int = 0

    fun updateCameraFps() {
        fpsFrames++
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastFpsTime
        if (elapsed >= 1000) {
            currentFps = ((fpsFrames * 1000.0) / elapsed).toInt()
            fpsFrames = 0
            lastFpsTime = now
        }
    }

    private fun updateStats(total: Double, decode: Double, resize: Double, clahe: Double, copy: Double, inf: Double, post: Double, count: Int, avgScore: Float) {
        detFrames++
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastDetTime
        if (elapsed >= 1000) {
            currentDetFps = ((detFrames * 1000.0) / elapsed).toInt()
            detFrames = 0
            lastDetTime = now
            
            currentTemp = SystemMetricsUtil.getBatteryTemperature(context)
            currentMem = SystemMetricsUtil.getMemoryUsageMB(context)
            currentThermal = SystemMetricsUtil.getThermalStatus(context)
            currentPower = SystemMetricsUtil.getBatteryCurrentMA(context)
        }
        val activeGpu = if (isExecuTorch) false else isGpuEnabled
        val activeNnapi = if (isExecuTorch) false else isNnapiEnabled
        val stats = DetectorStats(total, decode, resize, clahe, copy, inf, post, modelName, modelSize, "${inputImageWidth}x${inputImageHeight}", activeGpu, activeNnapi, isExecuTorch, isOpenCVEnabled, modelVersion, modelPrecision, count, avgScore, currentDetFps, currentFps, isModelEndToEnd, !isModelEndToEnd, currentTemp, currentMem, currentThermal, currentPower)
        mainHandler.post { onStatsListener?.invoke(stats) }
    }

    private fun getColorForClass(id: Int): Int {
        val hue = (id * 137.508f) % 360f
        return Color.HSVToColor(floatArrayOf(hue, 0.7f, 0.9f))
    }

    fun close() {
        isClosing = true
        onDetectionListener = null
        onStatsListener = null
        scope.cancel()
        frameChannel.close()
        
        CoroutineScope(Dispatchers.IO).launch {
            try {
                inferenceLock.withLock {
                    interpreter?.close()
                    interpreter = null
                    gpuDelegate?.close()
                    gpuDelegate = null
                    etModule = null
                    System.gc()

                    matYuv?.release(); matYuv = null
                    matRgba?.release(); matRgba = null
                    matByte?.release(); matByte = null
                    matResized?.release(); matResized = null
                    matRGB?.release(); matRGB = null
                    matLab?.release(); matLab = null
                    matY?.release(); matY = null
                    matFloatChan?.release(); matFloatChan = null
                    matFloat?.release(); matFloat = null
                    clahe = null
                }
            } catch (e: Exception) {
            }
        }
    }

    var isOpenCV: Boolean
        get() = isOpenCVEnabled
        set(value) {
            isOpenCVEnabled = value
        }
}
