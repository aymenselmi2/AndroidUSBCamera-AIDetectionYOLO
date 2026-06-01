package com.aymen.demo

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.aymen.ausbc.MultiCameraClient
import com.aymen.ausbc.callback.IDeviceConnectCallBack
import com.aymen.ausbc.utils.Logger
import com.aymen.usb.USBMonitor
import com.aymen.demo.databinding.FragmentSetupBinding

class SetupFragment : Fragment() {

    private var _binding: FragmentSetupBinding? = null
    private val binding get() = _binding

    private var selectedDevice: UsbDevice? = null
    private var selectedModel: String? = null
    
    private val multiCameraClient: MultiCameraClient by lazy {
        MultiCameraClient(requireContext(), object : IDeviceConnectCallBack {
            override fun onAttachDev(device: UsbDevice?) {
                activity?.runOnUiThread { updateDevicePill() }
            }

            override fun onDetachDec(device: UsbDevice?) {
                if (selectedDevice == device) {
                    selectedDevice = null
                }
                activity?.runOnUiThread { updateDevicePill() }
            }

            override fun onConnectDev(device: UsbDevice?, ctrlBlock: USBMonitor.UsbControlBlock?) {
                if (device == selectedDevice) {
                    activity?.runOnUiThread { updateDevicePill() }
                }
            }
            override fun onDisConnectDec(device: UsbDevice?, ctrlBlock: USBMonitor.UsbControlBlock?) {
                activity?.runOnUiThread { updateDevicePill() }
            }
            override fun onCancelDev(device: UsbDevice?) {
                if (selectedDevice == device) {
                    selectedDevice = null
                }
                activity?.runOnUiThread { updateDevicePill() }
            }
        })
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        _binding = FragmentSetupBinding.inflate(inflater, container, false)
        return binding?.root
    }

    private var discoveredModels: List<String> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        multiCameraClient.register()
        setupListeners()
        updateAllPills()
        preScanModels()
    }

    private fun setupListeners() {
        val b = binding ?: return
        b.permissionPill.setOnClickListener {
            requestPermissions()
        }

        b.devicePill.setOnClickListener {
            showDeviceSelectionDialog()
        }

        b.modelPill.setOnClickListener {
            showModelSelectionDialog()
        }

        b.launchBtn.setOnClickListener {
            launchDemo()
        }
    }

    private fun requestPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        } else {
            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        requestPermissions(permissions, REQUEST_CODE_PERMISSIONS)
    }

    private fun showDeviceSelectionDialog() {
        val ctx = context ?: return
        val deviceList = multiCameraClient.getDeviceList() ?: emptyList<UsbDevice>()
        if (deviceList.isEmpty()) {
            AlertDialog.Builder(ctx)
                .setTitle("No Devices Found")
                .setMessage("Please connect a USB camera to continue.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val deviceNames = deviceList.map { it.productName ?: "USB Camera (${it.vendorId}:${it.productId})" }
        AlertDialog.Builder(ctx)
            .setTitle("Select USB Camera")
            .setItems(deviceNames.toTypedArray()) { _, which ->
                val device = deviceList[which]
                selectedDevice = device
                multiCameraClient.requestPermission(device)
                updateDevicePill()
            }
            .show()
    }

    private fun preScanModels() {
        val assetManager = context?.applicationContext?.assets ?: return
        
        Thread {
            try {
                val models = mutableListOf<String>()
                fun listFiles(path: String) {
                    val list = assetManager.list(path) ?: return
                    for (file in list) {
                        val fullPath = if (path.isEmpty()) file else "$path/$file"
                        if (file.endsWith(".tflite") || file.endsWith(".pte") || file.endsWith(".et")) {
                            models.add(fullPath)
                        } else if (!file.contains(".")) {
                            listFiles(fullPath)
                        }
                    }
                }
                listFiles("")
                discoveredModels = models.sorted()
                
                if (selectedModel == null && discoveredModels.isNotEmpty()) {
                    selectedModel = discoveredModels.find { it.contains("yolo26") } 
                        ?: discoveredModels.find { it.contains("nano") || it.contains("11n") } 
                        ?: discoveredModels.first()
                    activity?.runOnUiThread {
                        if (_binding != null) {
                            updateModelPill()
                        }
                    }
                }
            } catch (e: Exception) {
                Logger.e("SetupFragment", "Error pre-scanning models: ${e.message}")
            }
        }.start()
    }

    private fun showModelSelectionDialog() {
        val ctx = context ?: return
        if (discoveredModels.isEmpty()) {
            AlertDialog.Builder(ctx)
                .setTitle("No Models Found")
                .setMessage("No .tflite models found in assets folder. Scanning again...")
                .setPositiveButton("Retry") { _, _ -> preScanModels() }
                .show()
            return
        }

        AlertDialog.Builder(ctx)
            .setTitle("Select AI Model")
            .setItems(discoveredModels.toTypedArray()) { _, which ->
                selectedModel = discoveredModels[which]
                updateModelPill()
            }
            .show()
    }

    private fun updateAllPills() {
        updatePermissionPill()
        updateDevicePill()
        updateModelPill()
    }

    private fun updatePermissionPill() {
        val b = binding ?: return
        val ctx = context ?: return
        
        val hasCamera = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val hasAudio = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasStorage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) true 
                         else ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

        val allGranted = hasCamera && hasAudio && hasStorage
        b.permissionStatus.setColorFilter(
            ContextCompat.getColor(ctx, if (allGranted) R.color.status_green else R.color.status_red)
        )
        validateLaunch()
    }

    private fun updateDevicePill() {
        val b = binding ?: return
        val ctx = context ?: return
        
        val device = selectedDevice
        val hasPermission = device != null && multiCameraClient.hasPermission(device) == true
        
        if (device != null) {
            b.deviceNameTv.text = device.productName ?: "USB Camera"
            val color = if (hasPermission) R.color.status_green else R.color.status_yellow
            b.deviceStatus.setColorFilter(ContextCompat.getColor(ctx, color))
        } else {
            b.deviceNameTv.setText(R.string.select_usb_camera)
            b.deviceStatus.setColorFilter(ContextCompat.getColor(ctx, R.color.status_red))
        }
        validateLaunch()
    }

    private fun updateModelPill() {
        val b = binding ?: return
        val ctx = context ?: return
        
        if (selectedModel != null) {
            b.modelNameTv.text = selectedModel
            b.modelStatus.setColorFilter(ContextCompat.getColor(ctx, R.color.status_green))
        } else {
            b.modelNameTv.setText(R.string.select_ai_model)
            b.modelStatus.setColorFilter(ContextCompat.getColor(ctx, R.color.status_red))
        }
        validateLaunch()
    }

    private fun validateLaunch() {
        val b = binding ?: return
        val ctx = context ?: return
        
        val hasCamera = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val hasAudio = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasStorage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) true 
                         else ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        
        val permissionsOk = hasCamera && hasAudio && hasStorage
        val device = selectedDevice
        val deviceOk = device != null && multiCameraClient.hasPermission(device) == true
        b.launchBtn.isEnabled = permissionsOk && deviceOk && selectedModel != null
    }

    private fun launchDemo() {
        val b = binding ?: return
        b.loadingOverlay.visibility = View.VISIBLE
        val fragment = DemoFragment().apply {
            arguments = Bundle().apply {
                putParcelable("usb_device", selectedDevice)
                putString("model_path", selectedModel)
            }
        }
        parentFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .addToBackStack(null)
            .commit()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            updatePermissionPill()
        }
    }

    override fun onResume() {
        super.onResume()
        updateAllPills()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        multiCameraClient.unRegister()
        _binding = null
    }

    companion object {
        private const val REQUEST_CODE_PERMISSIONS = 1001
    }
}
