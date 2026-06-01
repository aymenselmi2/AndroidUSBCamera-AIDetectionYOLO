# Version History

### [1.0.0]
#### Core Features
- **Dual-Engine AI Support**: Integrated **ExecuTorch (PyTorch)** and **TensorFlow Lite** backends for real-time inference.
- **YOLOv8/v11/v26 Pipeline**: High-performance detection suite with support for the latest YOLO architectures.
- **Enhanced Camera Driver**: Optimized UVC driver support for high-resolution USB cameras.

#### Benchmarking & Telemetry
- **Dual-Mode FPS Tracking**: High-precision monitoring of **Inference Throughput (D-FPS)** vs. **Raw Camera Flux (FPS)**.
- **Hardware Telemetry**: Real-time logging of **Battery Temperature**, **PSS Memory**, **Thermal Throttling**, and **Battery Current (PowerMA)** (1s averages).
- **Multi-Stage Latency Profiling**: Granular tracking of **Decode**, **Resize**, **CLAHE**, and **Buffer Copy** stages to pinpoint pipeline bottlenecks.
- **Optimized Instant Logging**: Per-frame CSV logging stripped of telemetry overhead to maintain peak performance during high-frequency benchmarks.

#### Performance & Compatibility
- **16KB Page Alignment**: Full compatibility with modern Android kernels (Android 15/16) and Samsung Galaxy Tab S11 hardware.
- **OpenCV 4.12.0 Integration**: Native acceleration for image preprocessing (YUV-to-RGB, Resize, CLAHE).
- **Dynamic Post-processing**: Adaptive handling of model output layouts and automated logit scaling (Sigmoid) for ExecuTorch.
