# Models and place names

Data files the app downloads once. The app accepts them only when the SHA-256 matches.

| File | What it is | Licence |
| --- | --- | --- |
| `yunet_640.tflite` | [YuNet](https://github.com/opencv/opencv_zoo/tree/main/models/face_detection_yunet) face detector (2023mar) by Shiqi Yu, from the OpenCV Zoo; used since 0.8.0 | [MIT](LICENSE-YuNet.txt) |
| `blaze_face_short_range.tflite` | BlazeFace short-range face detector from Google MediaPipe, unchanged; used up to 0.7.0 | [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0) |
| `edgeface_dynamic_int8.tflite` | [EdgeFace-XS-GAMMA](https://huggingface.co/Idiap/EdgeFace-XS-GAMMA) by Idiap Research Institute | [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/) |
| `places-1.gz` | Names and positions of 238,000 towns from [GeoNames](https://www.geonames.org/) (cities500, 2026-12-27); used since 0.9.0 | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |

Changes to GeoNames: abandoned places left out, positions rounded to about 100 m, population rounded, packed into one binary file by `tools/places/make_places.py`.

Changes to YuNet: rebuilt from ONNX for TFLite with a fixed 640 x 640 input and all results in one table; the weights are the same.

Changes to EdgeFace-XS: GELU replaced by its tanh form, converted from PyTorch to TFLite, weights quantised to int8 (dynamic range). The converted file is shared under the same CC BY-NC-SA 4.0 licence: **no commercial use**.

SHA-256:

    c69725c32f5ef9f612c26f2f40186bbeca460c61b34d0496d72ae006982f0d70  places-1.gz
    18b192ab52cb40540678142ece3cc4ee8fb047ab53fc4401954601c0d11ad672  yunet_640.tflite
    b4578f35940bf5a1a655214a1cce5cab13eba73c1297cd78e1a04c2380b0152f  blaze_face_short_range.tflite
    78c7240f71741ea67046a90cff9265a4d792b6968e0828a2e59e4684b8f436e2  edgeface_dynamic_int8.tflite
