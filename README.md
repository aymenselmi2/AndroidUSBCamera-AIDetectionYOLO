# Android USB Camera + AI Detection (YOLO)
![Android](https://img.shields.io/badge/Platform-Android-brightgreen)
![YOLO](https://img.shields.io/badge/AI-YOLOv8%2Fv11%2Fv26-orange)
![License](https://img.shields.io/badge/License-Apache%202.0-blue)
[![Languages](https://img.shields.io/badge/Languages-Details-blueviolet)](./LANGUAGES.md)

A high-performance Android engine for **USB Cameras (UVC)** integrated with real-time **Object Detection** using **YOLO v8, v11, and v26**. This project supports both **TensorFlow Lite** and **ExecuTorch** (PyTorch) inference backends, optimized for modern Android hardware including 16KB page size support.


## Development Environment
- **Android Studio**: Panda | 2025.3.3
- **Gradle Version**: 8.13
- **Compile SDK**: 36
- **Target SDK**: 35
- **Min SDK**: 24
- **NDK Version**: 27.0.12077973
- **Java Version**: JDK 11
- **Core Dependencies**:
  - TensorFlow Lite 2.14.0
  - ExecuTorch 1.2.0
  - OpenCV 4.12.0

## Development Hardware
- **Device**: Samsung Galaxy Tab S11
- **Camera**: Logitech Brio 300

## Key Features
- **USB Camera Support**: Plug-and-play for UVC-compliant cameras without system-level permissions (via OTG).
- **Dual AI Backends**: 
  - **TFLite**: Supports GPU, NNAPI, and XNNPACK delegates.
  - **ExecuTorch**: Support for the latest PyTorch mobile runtime (PTE models).
- **YOLO Pipeline**: Optimized for YOLO v8, v11, and the experimental YOLO v26.
- **Dynamic Post-processing**: 
  - Automatic logit-to-sigmoid scaling for ExecuTorch models.
  - Efficient Non-Maximum Suppression (NMS) using OpenCV.
  - Real-time coordinate mapping from model-space to view-space.
- **Image Enhancement**: Optional **CLAHE** (Contrast Limited Adaptive Histogram Equalization) via OpenCV for better detection in low-light.
- **Benchmarking**: Dual-FPS tracking system:
  - **Standard CSV Logger**: Records 1-second statistical averages for long-term performance tracking, including hardware telemetry.
  - **Instant CSV Logger**: Records per-frame data to capture high-frequency timing metrics without telemetry overhead.
  - **Metric Distinction**: Separates **D-FPS** (Detection throughput) from **FPS** (Raw camera flux).
- **16KB Page Support**: Fully patched for Android 15/16 and Samsung Galaxy Tab S11 kernels.

## Project Structure
- `:app`: Main UI and Detection logic (`YoloDetector`).
- `:libausbc`: High-level UVC camera client and lifecycle management.
- `:libuvc`: Native C++ driver for USB communication.
- `:opencv`: Integrated OpenCV SDK for high-speed image manipulation.
- `:libnative`: Performance-critical native helpers.

## Getting Started
1. **Models**: Place your `.tflite` or `.pte` models in `app/src/main/assets/`.
2. **Metadata**: Ensure a corresponding `.yaml` file exists for each model.
3. **Run**: Connect a USB camera via OTG and select your model from the setup screen.
- **Note**: The model file and the `.yaml` file **must have the exact same name** (e.g., `yolov8n.tflite` and `yolov8n.yaml`).

## Benchmarking & Logs
The app saves detailed results in the public `Downloads` folder under two directories:
- `YoloBenchmarks`: Summary logs with 1-second statistical averages.
- `YoloBenchmarksInstant`: High-resolution logs capturing every single inference frame.

Logs include:
- `Timestamp`: Precise completion time.
- `DecodeMs`: YUV-to-RGB conversion latency (Pre-processing Stage 1).
- `ResizeMs`: Image scaling latency (Pre-processing Stage 2).
- `ClaheMs`: CLAHE enhancement latency (Optional Stage 3).
- `CopyMs`: Normalization and buffer copy latency (Stage 4).
- `PreProcessMs`: Total pre-processing latency (Sum of Decode + Resize + Clahe + Copy).
- `InferenceMs`: Pure model execution latency.
- `PostProcessMs`: NMS and box decoding time.
- `TotalMs`: End-to-end latency (Sum of Decode + PreProcess + Inference + PostProcess).
- `DetectionFPS`: High-precision throughput of the AI pipeline (D-FPS).
- `FPS`: High-precision raw camera flux (FPS).
- `Backend`: Hardware accelerator used (CPU, GPU, NPU, or XNNPACK).
- `AvgScore`: Mean confidence score of all detections in the frame.
- `Precision`: Model quantization level (FP32, FP16, or INT8).
- `TempC`: Battery temperature in Celsius; monitors AI thermal load (1s Avg).
- `MemoryMB`: App memory usage in MB (1s Avg).
- `ThermalStatus`: System thermal throttling state (NONE, LIGHT, MODERATE, SEVERE, CRITICAL, EMERGENCY, SHUTDOWN).
- `PowerMA`: Battery current in mA; negative values mean the battery is draining (1s Avg).

## License
Copyright 2026 Aymen Selmi (@aymenselmi2). Licensed under the Apache License, Version 2.0.
