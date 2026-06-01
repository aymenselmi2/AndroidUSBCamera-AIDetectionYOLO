# FAQ & Troubleshooting

### 1. Camera preview is black?
- **Permissions**: Ensure `CAMERA` and `RECORD_AUDIO` permissions are granted.
- **Target SDK**: If `targetSdk >= 28`, system-level camera access rules apply.
- **OTG**: Verify your device supports USB Host (OTG) and the cable is functional.

### 2. Detections are not appearing?
- **Thresholds**: Check the `confThreshold` in `YoloDetector.kt`. The default is `0.25`.
- **Logits vs Probs**: If using an ExecuTorch model, ensure the detector has "decided" the layout. It usually takes ~10 frames of inference to automatically detect if the model outputs raw logits (requiring Sigmoid) or normalized probabilities.
- **Metadata**: Ensure a `.yaml` file exists in `assets/` with the exact same name as your model file.

### 3. How to add a new YOLO model?
1. Convert your model to `.tflite` (TFLite) or `.pte` (ExecuTorch).
2. Export the class names to a `.yaml` file (e.g., `my_model.yaml`).
3. Place both files in `app/src/main/assets/`.
4. The app will automatically discover them on the setup screen.

### 4. Why is ExecuTorch slower than TFLite?
- ExecuTorch is currently running on **XNNPACK (CPU)**. While highly optimized, TFLite may still be faster if it's utilizing the **GPU** or **NPU** (NNAPI). We are working on adding delegates for ExecuTorch.

### 5. What is "16KB Page Support"?
- Newer Android devices use a 16KB memory page size instead of 4KB. This project’s native libraries (`libuvc`, `libnative`) are compiled with alignment flags to ensure they don't crash on these modern kernels.

### 6. Where are the benchmark logs?
- Look in `/sdcard/Download/YoloBenchmarks/`. You will find `.csv` files containing detailed timing for every frame processed.
