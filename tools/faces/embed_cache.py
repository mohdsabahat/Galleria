"""Embed all crops with a TFLite model, plus mirrored crops, and cache to npz. usage: embed_cache.py <out_dir> <model.tflite> <name>"""
import sys, os, glob, numpy as np, cv2
from ai_edge_litert.interpreter import Interpreter
out, model, name = sys.argv[1:4]
files = sorted(glob.glob(os.path.join(out, "crops", "*.png")))
X = np.stack([((cv2.cvtColor(cv2.imread(f), cv2.COLOR_BGR2RGB).astype(np.float32) / 255 - 0.5) / 0.5) for f in files])
it = Interpreter(model, num_threads=4); it.allocate_tensors()
i, o = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
def emb(a):
    r = []
    for k in range(len(a)):
        it.set_tensor(i, a[k:k+1].copy()); it.invoke(); r.append(it.get_tensor(o)[0].copy())
    return np.stack(r)
E, Ef = emb(X), emb(np.ascontiguousarray(X[:, :, ::-1]))
lap = np.array([cv2.Laplacian(cv2.cvtColor(cv2.imread(f), cv2.COLOR_BGR2GRAY), cv2.CV_64F).var() for f in files])
np.savez(os.path.join(out, f"emb_{name}.npz"), E=E, Ef=Ef, lap=lap)
print(name, E.shape)
