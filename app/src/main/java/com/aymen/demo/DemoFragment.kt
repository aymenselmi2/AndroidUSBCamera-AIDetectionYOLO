package com.aymen.demo

import android.hardware.usb.UsbDevice
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aymen.ausbc.MultiCameraClient
import com.aymen.ausbc.base.CameraFragment
import com.aymen.ausbc.callback.ICameraStateCallBack
import com.aymen.ausbc.callback.IPreviewDataCallBack
import com.aymen.ausbc.camera.CameraUVC
import com.aymen.demo.databinding.FragmentDemoBinding
import com.aymen.ausbc.camera.bean.CameraRequest
import com.aymen.ausbc.render.env.RotateType
import com.aymen.ausbc.utils.Logger
import com.aymen.ausbc.utils.bus.BusKey
import com.aymen.ausbc.utils.bus.EventBus
import com.aymen.ausbc.widget.AspectRatioTextureView
import com.aymen.ausbc.widget.IAspectRatio
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DemoFragment : CameraFragment() {

    private var _binding: FragmentDemoBinding? = null
    private val binding get() = _binding
    
    private var mYoloDetector: YoloDetector? = null
    private var mFrameCount = 0
    private var mDetectionThrottle = 1
    private var mLoadingJob: Job? = null

    override fun initView() {
        super.initView()
        val b = binding ?: return
        b.uvcLogoIv.visibility = View.GONE
        b.cameraViewContainer.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.black))
        b.latencyDetailTv.setOnClickListener {
            val isFull = it.tag as? Boolean ?: false
            it.tag = !isFull
        }
        b.modelInfoTv.setOnClickListener {
            val isExpanded = it.tag as? Boolean ?: false
            it.tag = !isExpanded
        }
        b.changeModelBtn.setOnClickListener {
            parentFragmentManager.popBackStack()
        }
        b.cvStatusBtn.setOnClickListener {
            val isEnabled = mYoloDetector?.isOpenCV ?: false
            mYoloDetector?.isOpenCV = !isEnabled
            updateCvButtonState(!isEnabled)
        }
        b.cvStatusBtn.isClickable = false
    }

    private fun updateCvButtonState(isEnabled: Boolean) {
        binding?.cvStatusBtn?.apply {
            isClickable = true
            text = if (isEnabled) "CV: ON" else "CV: OFF"
            setTextColor(if (isEnabled) 0xFF00FF00.toInt() else 0xFFFF0000.toInt())
        }
    }

    override fun getDefaultCamera(): UsbDevice? {
        return arguments?.getParcelable<UsbDevice>("usb_device") ?: super.getDefaultCamera()
    }

    private fun startLoadingAnimation() {
        mLoadingJob?.cancel()
        mLoadingJob = viewLifecycleOwner.lifecycleScope.launch {
            var dotCount = 0
            while (isActive) {
                binding?.loadingMsgTv?.text = "Loading" + ".".repeat(dotCount % 4)
                dotCount++
                delay(500)
            }
        }
    }

    private fun stopLoadingAnimation() {
        mLoadingJob?.cancel()
        mLoadingJob = null
    }

    override fun initData() {
        super.initData()
        val modelPath = arguments?.getString("model_path")
        
        startLoadingAnimation()
        
        com.aymen.utils.InstantCSVLogger.init(requireContext())
        mYoloDetector = YoloDetector(requireContext(), modelPath)
        mYoloDetector?.setOnDetectionListener { results ->
            binding?.detectionOverlayView?.setResults(results)
        }
        mYoloDetector?.setOnStatsListener { stats ->
            val b = binding ?: return@setOnStatsListener
            if (b.loadingOverlay.visibility == View.VISIBLE) {
                stopLoadingAnimation()
                b.loadingOverlay.visibility = View.GONE
            }

            b.modelNameTv.visibility = View.VISIBLE
            b.inferenceTv.visibility = View.VISIBLE
            b.accelStatusTv.visibility = View.VISIBLE
            b.cvStatusBtn.visibility = View.VISIBLE
            
            val fileName = stats.modelName.substringBeforeLast(".")
            val runtimeType = if (stats.modelName.endsWith(".tflite")) "TFLite" else "ExecuTorch"
            
            val modelFamily = stats.version
            val modelSize = stats.modelSize
            val precision = stats.precision
            val imgSize = stats.inputSize.substringBefore("x")
            
            b.modelNameTv.text = runtimeType
            val isExpanded = b.modelInfoTv.tag as? Boolean ?: false

            val displayTitle = if (modelSize.isNotEmpty()) "$modelFamily $modelSize" else modelFamily
            
            if (isExpanded) {
                b.modelInfoTv.text = "$displayTitle $precision $imgSize"
            } else {
                b.modelInfoTv.text = displayTitle
            }
            b.modelInfoTv.visibility = View.VISIBLE
            b.precisionTv.visibility = View.GONE
            
            val isFullLatency = b.latencyDetailTv.tag as? Boolean ?: false
            val detailedLatency = String.format(Locale.US,
                "Decoding:%.2fms Resizing:%.2fms CLAHE:%.2fms Copying:%.2fms Inference:%dms Post-Processing:%.2fms Total:%dms",
                stats.decodeTime, stats.resizeTime, stats.claheTime, stats.copyTime, stats.infTime.toInt(), stats.postTime, stats.totalTime.toInt())
            
            if (isFullLatency) {
                b.latencyDetailTv.text = detailedLatency
            } else {
                b.latencyDetailTv.text = "Latency: ${stats.totalTime.toInt()}ms"
            }
            
            Logger.d(TAG, "Inference Stats: $detailedLatency | D-FPS: ${stats.detFps} | FPS: ${stats.fps} | Model: ${stats.modelName}")
            b.inferenceTv.text = "${stats.detFps} D-FPS"
            b.frameRateTv.text = "${stats.fps} FPS"
            b.detectionsTv.text = "Detections: ${stats.detCount}"
            b.detectionsTv.visibility = View.VISIBLE
            
            val accel = when {
                stats.isExecuTorch -> "XNNPACK"
                stats.isGpu -> "GPU"
                stats.isNnapi -> "NPU"
                else -> "CPU"
            }
            b.accelStatusTv.text = accel
            updateCvButtonState(stats.isOpenCV)

            com.aymen.utils.CSVLogger.log(
                modelName = fileName,
                version = stats.version,
                modelSize = modelSize,
                backend = accel,
                resolution = stats.inputSize,
                decodeTime = stats.decodeTime,
                resizeTime = stats.resizeTime,
                claheTime = stats.claheTime,
                copyTime = stats.copyTime,
                preTime = stats.decodeTime + stats.resizeTime + stats.claheTime + stats.copyTime,
                infTime = stats.infTime,
                postTime = stats.postTime,
                totalTime = stats.totalTime,
                detFps = stats.detFps,
                fps = stats.fps,
                detections = stats.detCount,
                avgScore = stats.avgScore,
                precision = precision,
                isOpenCV = stats.isOpenCV,
                isE2E = stats.isEndToEnd,
                temp = stats.temp,
                mem = stats.mem,
                thermal = stats.thermal,
                power = stats.power
            )

            com.aymen.utils.InstantCSVLogger.log(
                context = requireContext(),
                modelName = fileName,
                version = stats.version,
                modelSize = modelSize,
                backend = accel,
                resolution = stats.inputSize,
                decodeTime = stats.decodeTime,
                resizeTime = stats.resizeTime,
                claheTime = stats.claheTime,
                copyTime = stats.copyTime,
                preTime = stats.decodeTime + stats.resizeTime + stats.claheTime + stats.copyTime,
                infTime = stats.infTime,
                postTime = stats.postTime,
                totalTime = stats.totalTime,
                detFps = stats.detFps,
                fps = stats.fps,
                detections = stats.detCount,
                avgScore = stats.avgScore,
                precision = precision,
                isOpenCV = stats.isOpenCV,
                isE2E = stats.isEndToEnd
            )
        }
    }

    override fun onCameraState(self: MultiCameraClient.ICamera, code: ICameraStateCallBack.State, msg: String?) {
        when (code) {
            ICameraStateCallBack.State.OPENED -> handleCameraOpened()
            ICameraStateCallBack.State.CLOSED -> handleCameraClosed()
            ICameraStateCallBack.State.ERROR -> handleCameraError(msg)
        }
    }

    private fun handleCameraError(msg: String?) {
        val b = binding ?: return
        b.uvcLogoIv.visibility = View.VISIBLE
        b.topBar.visibility = View.GONE
        b.bottomBar.visibility = View.GONE
        b.detectionOverlayView.setResults(emptyList())
        if (msg?.contains("permission", ignoreCase = true) == true) {
            b.root.postDelayed({
                if (isAdded) refreshCamera()
            }, 2000)
        }
    }

    private fun handleCameraClosed() {
        val b = binding ?: return
        b.uvcLogoIv.visibility = View.VISIBLE
        b.topBar.visibility = View.GONE
        b.bottomBar.visibility = View.GONE
        b.frameRateTv.text = "FPS: 0"
        b.detectionOverlayView.setResults(emptyList())
        if (isAdded && !isRemoving) {
            parentFragmentManager.popBackStack()
        }
    }

    private fun handleCameraOpened() {
        val b = binding ?: return
        b.uvcLogoIv.visibility = View.GONE
        b.topBar.visibility = View.VISIBLE
        b.bottomBar.visibility = View.VISIBLE
        
        val request = getCameraRequest()
        b.resolutionTv.text = "${request.previewWidth}x${request.previewHeight}"
        
        val camera = getCurrentCamera()
        if (camera is CameraUVC) {
            camera.setExposurePriority(0)
            val device = camera.getUsbDevice()
            val webcamName = device?.productName ?: "USB Camera"
            val vid = device?.vendorId ?: 0
            val pid = device?.productId ?: 0
            b.cameraNameTv.text = "Webcam: $webcamName ($vid:$pid)"
        }
        b.detectionOverlayView.setVideoResolution(request.previewWidth, request.previewHeight)
        
        camera?.addPreviewDataCallBack(object : IPreviewDataCallBack {
            override fun onPreviewData(data: ByteArray?, width: Int, height: Int, format: IPreviewDataCallBack.DataFormat) {
                if (data == null) return
                mYoloDetector?.updateCameraFps()
                mFrameCount++
                if (mFrameCount % mDetectionThrottle == 0) {
                    mYoloDetector?.detect(data, width, height)
                }
            }
        })
    }

    private fun refreshCamera() {
        unRegisterMultiCamera()
        val b = binding ?: return
        b.cameraViewContainer.removeAllViews()
        b.uvcLogoIv.visibility = View.VISIBLE
        b.root.postDelayed({
            if (isAdded) initView()
        }, 500)
    }

    override fun getCameraView(): IAspectRatio {
        return AspectRatioTextureView(requireContext())
    }

    override fun getCameraViewContainer(): ViewGroup? {
        return binding?.cameraViewContainer
    }

    override fun getRootView(inflater: LayoutInflater, container: ViewGroup?): View {
        _binding = FragmentDemoBinding.inflate(inflater, container, false)
        return binding!!.root
    }

    override fun getGravity(): Int = Gravity.CENTER

    override fun getCameraRequest(): CameraRequest {
        return CameraRequest.Builder()
            .setPreviewWidth(1920)
            .setPreviewHeight(1080)
            .setRenderMode(CameraRequest.RenderMode.OPENGL)
            .setDefaultRotateType(RotateType.ANGLE_0)
            .setAudioSource(CameraRequest.AudioSource.SOURCE_SYS_MIC)
            .setPreviewFormat(CameraRequest.PreviewFormat.FORMAT_MJPEG)
            .setAspectRatioShow(true)
            .setCaptureRawImage(false)
            .setRawPreviewData(true)
            .create()
    }

    override fun onPause() {
        super.onPause()
        binding?.detectionOverlayView?.setResults(emptyList())
        binding?.cameraViewContainer?.visibility = View.INVISIBLE
        binding?.topBar?.visibility = View.GONE
        binding?.bottomBar?.visibility = View.GONE
        com.aymen.utils.InstantCSVLogger.close()
        mYoloDetector?.close()
        mYoloDetector = null
        if (isAdded && !isRemoving) {
            parentFragmentManager.popBackStack()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        mYoloDetector?.close()
        mYoloDetector = null
        _binding = null
    }

    companion object {
        private const val TAG = "DemoFragment"
    }
}
