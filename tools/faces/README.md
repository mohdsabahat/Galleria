# Face model tooling (M0.2)
Needs Python 3.10 venv with: torch, timm, onnx, onnxruntime, onnxsim, onnx2tf, tensorflow, tf_keras, ai-edge-litert, opencv-python, scikit-learn.
1. `export_edgeface.py` — weights (HF `Idiap/EdgeFace-XS-GAMMA`) + code (GitHub `otroshi/edgeface`) → ONNX. Swaps GELU to tanh (exact GELU needs TF select ops).
2. `onnxsim edgeface.onnx edgeface_sim.onnx`, then `convert_to_tflite.py` → float32/float16 TFLite.
3. `quantize.py` → dynamic int8 (2.3 MB). Full int8 fails at runtime (DIV zero-point), don't use.
4. `embed_cache.py` (embeddings + mirrored), `cluster_faces.py` (grouping v3, see D-19), `contact_sheet.py` (HTML to eyeball).
5. `convert_yunet.py` — the face finder in use since 0.8.0 (D-89); steps 6 on still use BlazeFace.
6. `pull_sample.sh`, `detect_align.py` (BlazeFace short range, `--tiles` finds ~2x faces), `evaluate.py` → fidelity numbers + `clusters.html` for eyeballing.
The app's copies of the two models are in `models/` (ignored by git); it accepts them by SHA-256 only (`ml/FaceModels.kt`).
Photos and crops are personal: keep them out of the repo.
