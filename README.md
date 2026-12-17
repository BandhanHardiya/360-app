# SphereForge 360 — Native Android Kotlin + Jetpack Compose

Modular 360-degree guided capture, equirectangular stitching, GPano XMP export, and OpenGL ES spherical viewer using only the rear camera and IMU motion sensors.

## Package Architecture

- `planner/` — `SphereTargetPlanner`, `SphereTarget`, `CaptureSessionState`:
  Generates elevation rings (Horizon 0°, Upper +35°, Lower -35°, Zenith/Nadir) computed from camera HFOV/VFOV with ~25% overlap, tracks captured vs. remaining viewpoints, and manages session lifecycle (Start / Pause / Reset).
- `sensors/` — `OrientationTracker`, `OrientationSample`:
  Uses `SensorManager` preferring `TYPE_GAME_ROTATION_VECTOR` (gyro + accel without magnetometer drift jumps) with automatic fallback to `TYPE_ROTATION_VECTOR`. Remaps coordinates for `Surface.ROTATION_*`, extracts Euler yaw/pitch/roll, applies exponential/spherical smoothing for the UI reticle, and computes rolling angular velocity (`deg/s`) to gate auto-capture on steadiness.
- `capture/` — `CameraCaptureManager`, `SessionStorage`, `CapturedFrameMetadata`:
  Uses CameraX (`Preview`, `ImageCapture`) with `Camera2Interop` to lock AE (`CONTROL_AE_LOCK`) and AWB (`CONTROL_AWB_LOCK`) across a session, handles runtime `CAMERA` permission, normalizes EXIF orientation, caps intermediate processing resolution to 2000px long edge for mobile RAM safety, and stores frames + pose JSON per session folder.
- `stitching/` — `EquirectangularStitcher`, `StitchingWorker`, `OpenCvStitcherAdapter`:
  Runs off the main thread using Kotlin Coroutines (`Dispatchers.Default`) and `WorkManager` with progress reporting and cancellation support. Inverse-projects each equirectangular output pixel `(u, v)` onto the unit sphere, transforms into each frame's camera pose, and blends overlaps via raised-cosine seam feathering and exposure gain compensation.
- `metadata/` — `GpanoXmpWriter`:
  Injects standard Google Photo Sphere (`GPano`) XMP RDF packet (`ProjectionType="equirectangular"`, `UsePanoramaViewer="True"`, full/cropped dimensions, initial pose heading) into the JPEG `APP1` marker without recompressing pixel data.
- `viewer/` — `SphereViewerGlSurfaceView`, `SphereRenderer`, `SphereMesh`:
  OpenGL ES 2.0 inward-facing UV sphere shader (`GLES20`) supporting touch drag with inertia, pinch-to-zoom FOV (`35°–100°`), and live gyroscope look-around toggle.
- `ui/` — `PanoViewModel`, `CaptureScreen`, `StitchExportScreen`, `SphereViewerScreen`, `Theme`.

## Native & OpenCV Dependencies Explained

1. **Zero-Native-Setup Default Engine**:
   Out of the box, `EquirectangularStitcher` uses pure Kotlin + Android `Bitmap` + `Matrix` spherical reprojection guided by IMU rotation matrices. This compiles with standard Gradle/Maven Central dependencies (CameraX, Coroutines, WorkManager, ExifInterface) and requires no NDK or external `.so` binaries.
2. **Optional OpenCV Android SDK (`org.opencv:opencv:4.10.0`)**:
   IMU-only stitching assumes small parallax (rotating around the camera's optical center) and low sensor yaw drift. For handheld parallax compensation and multi-band Laplacian pyramid blending:
   - Uncomment `implementation("org.opencv:opencv:4.10.0")` in `app/build.gradle.kts` (or import the OpenCV Android SDK module).
   - Call `OpenCVLoader.initLocal()` in `Application.onCreate()`.
   - Switch `StitchingEngine` to `OpenCvStitcherAdapter`, which uses `Stitcher.create(Stitcher.PANORAMA)` or `ORB` feature matching + `BundleAdjusterRay` + `MultiBandBlender` constrained by the IMU pose priors.
   - Note: Adding OpenCV native `.so` libraries increases APK size by ~18–35 MB per ABI; configure `abiFilters("arm64-v8a")` in `defaultConfig.ndk` for release builds.
