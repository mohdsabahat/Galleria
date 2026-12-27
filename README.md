# Face models

Data files the app downloads once. The app accepts them only when the SHA-256 matches.

| File | What it is | Licence |
| --- | --- | --- |
| `blaze_face_short_range.tflite` | BlazeFace short-range face detector from Google MediaPipe, unchanged | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| `edgeface_dynamic_int8.tflite` | [EdgeFace-XS-GAMMA](https://huggingface.co/Idiap/EdgeFace-XS-GAMMA) by Idiap Research Institute | [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/) |

Changes to EdgeFace-XS: GELU replaced by its tanh form, converted from PyTorch to TFLite, weights quantised to int8 (dynamic range). The converted file is shared under the same CC BY-NC-SA 4.0 licence: **no commercial use**.

SHA-256:

    b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f  blaze_face_short_range.tflite
    78c7240f71741ea67046a90cff9265a4d792b6968e0828a2e59e4684b8f436e2  edgeface_dynamic_int8.tflite
