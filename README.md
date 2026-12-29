# Invention Studio (KMP)

An ultra-lightweight Kotlin Multiplatform + Compose Multiplatform figure-drawing studio built around Michael Hampton's ***Figure Drawing: Design and Invention***, optimized for the **2021 Samsung Galaxy Tab S6 Lite (4 GB RAM, passive EMR S-Pen)** and Desktop JVM.

## Core Pipeline
1. **Character Blueprint (`.character`)**: Define reusable Head-Height proportions (`6.0–8.5` heads) and parametric Hampton mass modifiers (`Deltoid`, `Pectoral`, `Trapezius`, `Glute`, `Calf`, `Jaw Taper`).
2. **Stage 1 — 3D-Constrained Stretchable Wireframe (`:core:rig-3d`)**: Pure-Kotlin 25-joint rig with 2-bone analytical IK + FABRIK spine, anatomical ROM limits, **Joint Depth Ring** for Z-foreshortening, 360° Orbit Peek + 1-Tap Lock Drawing Camera, analytical Center-of-Gravity Plumb Line, and 17 subcutaneous landmarks.
3. **Stage 2 — Attached Parametric Base Forms**: Head Sphere/Jaw/Thirds, Ribcage Egg, Pelvis Box, Auto Pinch-Stretch abdominal tube, horizon-accurate Cross-Contour Wrapping Ellipses, and analytical Core Shadow Terminator.
4. **Stage 3 — Hand-Drawn Digital Layers + Selective AI Mentor**: Packed `FloatArray` vector strokes, 3-Surface Skia RAM pool (`<= 33.6 MB` VRAM), passive EMR S-Pen side-button controls (`1 tap = Eraser`, `2 fast taps = Undo`, `Long press = Toggle Overlay`), and BYOK Gemini multimodal pure-JSON coordinate fitting & vector redlines.

## Wireless Updates (No Android Studio Needed)
Every push to `main` automatically builds and signs a new APK via GitHub Actions and publishes it to [Releases](https://github.com/rinku404/invention-studio/releases/latest):
1. **First install:** Open the latest Release link in Chrome on your Tab S6 Lite and install the `.apk` once.
2. **All future updates:** Tap **`↑ Update`** right inside the app's top bar to download and install the newest build directly on your tablet (preserving all saved drawings, characters, and your encrypted Gemini API key).
