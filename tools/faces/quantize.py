"""Make dynamic-range int8 and full-int8 TFLite variants from the onnx2tf SavedModel.
usage: quantize.py <saved_model_dir> <crops_dir> <out_dir>"""
import sys, glob, os, random
import numpy as np, cv2
import tensorflow as tf

saved, crops, out = sys.argv[1:4]
os.makedirs(out, exist_ok=True)
files = sorted(glob.glob(os.path.join(crops, "*.png")))
random.Random(0).shuffle(files)

def load(f):
    x = cv2.cvtColor(cv2.imread(f), cv2.COLOR_BGR2RGB).astype(np.float32)
    return ((x / 255.0 - 0.5) / 0.5)[None]

def rep():
    for f in files[:200]:
        yield [load(f)]

c = tf.lite.TFLiteConverter.from_saved_model(saved)
c.optimizations = [tf.lite.Optimize.DEFAULT]
open(os.path.join(out, "edgeface_dynamic_int8.tflite"), "wb").write(c.convert())

c = tf.lite.TFLiteConverter.from_saved_model(saved)
c.optimizations = [tf.lite.Optimize.DEFAULT]
c.representative_dataset = rep
open(os.path.join(out, "edgeface_full_int8.tflite"), "wb").write(c.convert())
for n in os.listdir(out):
    print(n, os.path.getsize(os.path.join(out, n)))
