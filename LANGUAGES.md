# Project Languages & Technology Stack

This project is a multi-layered Android application combining high-level Kotlin UI with low-level C/C++ native drivers and AI inference.

## Language Breakdown

| Language | Percentage | Primary Usage | Key Locations |
| :--- | :--- | :--- | :--- |
| **C++** | 34.3% | Native drivers, AI processing, and OpenCV hooks | `:libuvc`, `:libnative`, `:opencv` |
| **C** | 26.8% | Low-level USB communication (libusb/UVC) | `:libuvc` |
| **Java** | 19.1% | OpenCV SDK core and legacy camera API wrappers | `:opencv`, `:libausbc` |
| **Assembly** | 6.5% | Hardware-specific (ARM NEON) optimizations | `:opencv`, `:libuvc` |
| **HTML** | 3.5% | Integrated SDK documentation and Javadocs | `:opencv/java/javadoc` |
| **Kotlin** | 2.5% | App logic, UI, and YOLO detection orchestration | `:app`, `:libausbc` |
| **Other** | 7.3% | Build scripts, configurations, and metadata | Root, `:app`, `:libuvc` |

---

## Detailed Usage by Module

### 1. Kotlin & Java (Higher Level)
*   **`:app`**: Contains the main application logic. Uses **Kotlin** for UI (Activities/Fragments) and the `YoloDetector` orchestration.
*   **`:libausbc`**: A library providing a high-level API for USB camera management, written in **Kotlin** and **Java**.
*   **`:opencv`**: The official OpenCV Android SDK, which uses **Java** for the public API that interacts with the native image processing engine.

### 2. C, C++ & Assembly (Native Level)
*   **`:libuvc`**: The core USB Video Class driver. Written in **C** for direct hardware communication via `libusb`. It includes **Assembly** optimizations for faster data throughput on mobile processors.
*   **`:libnative`**: Performance-critical C++ helpers that bridge the gap between Java/Kotlin and the raw camera frames.
*   **`:opencv`**: The native core of OpenCV is written in **C++**, providing the high-speed computer vision functions used for NMS and image enhancement.

### 3. "Other" Technologies (7.3%)
*   **XML**: Defines Android layouts, vector drawables, and app manifests across all modules.
*   **CMake**: The build system for all native C/C++ code in `:libuvc`, `:libnative`, and `:opencv`.
*   **Gradle (Groovy/Kotlin DSL)**: Dependency management and build automation (`build.gradle` files).
*   **YAML**: Configuration files for YOLO model metadata (classes, anchors, etc.).
*   **Markdown**: Project documentation (`README.md`, `LANGUAGES.md`, `FAQ.md`).
*   **ProGuard**: Optimization and obfuscation rules for the production build.
