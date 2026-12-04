# Third-Party Notices & Licenses

Copyright © 2026 arikacips

**AI Album Assistant** is licensed under the **GNU General Public License v3.0 (GPL-3.0-or-later)**. See [LICENSE](LICENSE) for the full license text.

This repository and its release artifacts incorporate or link against third-party open-source components, including prebuilt native libraries under `android/app/src/main/jniLibs/`. All third-party components remain the property of their respective copyright holders and are governed by their original licenses, which are compatible with GPL-3.0.

---

## 1. Prebuilt Native Libraries Included in This Repository

| Binary Path | Project | License | Upstream / Corresponding Source |
| --- | --- | --- | --- |
| `android/app/src/main/jniLibs/arm64-v8a/libMNN.so` | Alibaba MNN | Apache-2.0 | https://github.com/alibaba/MNN (built via `android/native-mnn/build_android_arm64.ps1`) |
| `android/app/src/main/jniLibs/arm64-v8a/libmnn_vlm_jni.so` | AI Album Assistant MNN JNI Wrapper | GPL-3.0-or-later | Source in `android/native-mnn/mnn_vlm_jni.cpp` & `CMakeLists.txt` |
| `android/app/src/main/jniLibs/arm64-v8a/libc++_shared.so` | LLVM libc++ (Android NDK) | Apache-2.0 WITH LLVM-exception | https://github.com/llvm/llvm-project |
| `android/app/src/main/jniLibs/*/librust_album_core.so` | AI Album Assistant Rust Core | GPL-3.0-or-later | Source in `android/rust-core/` (built via `android/rust-core/build_android_rust.ps1`) |

### Rust Crates Linked in `librust_album_core.so`

See `android/rust-core/Cargo.toml` and `android/rust-core/Cargo.lock` for exact versions:

- `jxl-oxide`, `jxl-bitstream`, `jxl-frame`, `jxl-vardct`, `jxl-color`, `jxl-oxide-common` — MIT OR Apache-2.0
- `image` — MIT OR Apache-2.0
- `fast_image_resize` — MIT OR Apache-2.0
- `memmap2` — MIT OR Apache-2.0
- `rayon` — MIT OR Apache-2.0
- `jni` — MIT OR Apache-2.0

---

## 2. Major Android Dependencies

See `android/app/build.gradle.kts` for exact versions:

- **AndroidX Core / Lifecycle / Activity / Navigation / Room / DataStore / Jetpack Compose / Material 3** — Apache-2.0
- **Kotlin Standard Library & Kotlinx Coroutines** — Apache-2.0
- **Dagger / Hilt** — Apache-2.0
- **Retrofit / OkHttp / Gson** — Apache-2.0
- **Coil (`coil-compose`, `coil-gif`)** — Apache-2.0
- **jxl-coder & libjxl (`io.github.awxkee:jxl-coder`)** — Apache-2.0 / BSD-3-Clause
- **avif-coder (`com.github.awxkee:avif-coder-coil`)** — Apache-2.0 / BSD-3-Clause
- **Microsoft ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android`)** — MIT

---

## 3. Desktop / Web Companion Dependencies

See `package.json` and `backend/requirements.txt` for exact versions:

- **React / Vite / TypeScript / Tailwind CSS / Radix UI / shadcn/ui / Lucide / TanStack Query / Recharts** — MIT / ISC
- **FastAPI / Uvicorn / Pydantic / HTTPX / aiofiles** — MIT / BSD-3-Clause
- **Pillow / pillow-avif-plugin / imagecodecs** — HPND / MIT / BSD-3-Clause

---

## 4. External On-Device AI Models (Not Bundled)

No third-party AI model weights are stored in this repository or packaged into release APKs. Users who choose to enable offline inference download models directly from public upstream repositories (such as Hugging Face or ModelScope), including:

- **Google SigLIP 2 / Gemma 4** (subject to Apache-2.0 / Gemma Terms of Use)
- **Alibaba Qwen / MNN-LLM (`MNN/*`, `taobao-mnn/*`)** (subject to Apache-2.0 / Qwen License)
- **Falconsai NSFW Image Detection (`onnx-community/nsfw_image_detection-ONNX`)** (Apache-2.0)
- **SmilingWolf WD14 Tagger v3** (Apache-2.0)
- **Camie Tagger v2 / MiniCPM-V / InternVL / Apple FastVLM / Liquid LFM2-VL / SmolVLM** (subject to their respective upstream model licenses)

Users are solely responsible for reviewing and complying with the license terms of any external model they download and use.

---

## 5. Privacy & Compliance Notice

- All local gallery indexing, Privacy Vault storage, NSFW content blur/screening, and on-device ONNX/MNN inference run locally on the user's device.
- Cloud AI requests and AList / OpenList sync communicate only with user-configured endpoints and credentials.
- This project does not host, bundle, collect, or transmit any user media or personal telemetry to the project author.
