"""ONNX -> TFLite via onnx2tf, offline (onnx2tf normally downloads sample images; we patch that out).
usage: convert_to_tflite.py <in.onnx> <out_dir>"""
import sys
import numpy as np
import onnx2tf.onnx2tf as o2t

o2t.download_test_image_data = lambda: np.random.RandomState(0).rand(20, 112, 112, 3).astype("float32")
sys.argv = ["onnx2tf", "-i", sys.argv[1], "-o", sys.argv[2]]
o2t.main()
