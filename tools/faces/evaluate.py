"""Compare EdgeFace variants on aligned crops, cluster faces, write a contact sheet for manual review.
usage: evaluate.py <out_dir_with_crops> <ref.onnx> <variant.tflite>... """
import sys, os, glob, json, time
import numpy as np, cv2, onnxruntime as ort
from ai_edge_litert.interpreter import Interpreter
from scipy.cluster.hierarchy import linkage, fcluster
from sklearn.metrics import adjusted_rand_score

out, ref_onnx, variants = sys.argv[1], sys.argv[2], sys.argv[3:]
files = sorted(glob.glob(os.path.join(out, "crops", "*.png")))
X = np.stack([((cv2.cvtColor(cv2.imread(f), cv2.COLOR_BGR2RGB).astype(np.float32) / 255 - 0.5) / 0.5) for f in files])  # N,112,112,3
Xf = X[:, :, ::-1]

def l2(e): return e / np.linalg.norm(e, axis=1, keepdims=True)

sess = ort.InferenceSession(ref_onnx)
def run_ref(a): return l2(np.concatenate([sess.run(None, {"input": a[i:i+1].transpose(0, 3, 1, 2).copy()})[0] for i in range(len(a))]))

def run_tflite(path, a):
    it = Interpreter(path, num_threads=4); it.allocate_tensors()
    i, o = it.get_input_details()[0]["index"], it.get_output_details()[0]["index"]
    res, t0 = [], time.time()
    for k in range(len(a)):
        it.set_tensor(i, a[k:k+1].copy()); it.invoke(); res.append(it.get_tensor(o)[0].copy())
    return l2(np.stack(res)), (time.time() - t0) / len(a) * 1000

ref = run_ref(X)
ref_flip = run_ref(np.ascontiguousarray(Xf))
print(f"faces={len(X)}  ref flip-consistency cos mean={np.sum(ref*ref_flip,1).mean():.3f}")

def cluster(E, t):
    return fcluster(linkage(E, "average", metric="cosine"), t, "distance")

THR = 0.55
base = cluster(ref, THR)
sizes = np.bincount(base)[1:]
print(f"ref clusters@{THR}: {len(sizes)} total, {(sizes>1).sum()} with 2+ faces, largest={sorted(sizes)[-5:]}")
embs = {"ref(onnx fp32)": ref}
for v in variants:
    E, ms = run_tflite(v, X)
    cos = np.sum(E * ref, 1)
    cl = cluster(E, THR)
    print(f"{os.path.basename(v):34s} size={os.path.getsize(v)/1e6:.2f}MB cos_to_ref mean={cos.mean():.4f} p1={np.percentile(cos,1):.4f} min={cos.min():.4f} "
          f"clusters={len(set(cl))} ARI_vs_ref={adjusted_rand_score(base, cl):.3f} pc_ms/face={ms:.1f}")
    embs[os.path.basename(v)] = E

# contact sheet for the cheapest variant if present, else ref
key = next((k for k in embs if "dynamic" in k), "ref(onnx fp32)")
cl = cluster(embs[key], THR)
order = sorted(set(cl), key=lambda c: -np.sum(cl == c))
rows = []
for c in order[:40]:
    idx = np.where(cl == c)[0]
    if len(idx) < 2: continue
    rows.append(f"<h3>cluster {c} — {len(idx)} faces</h3>" + "".join(f"<img src='crops/{files[i].split(os.sep)[-1]}' width=84>" for i in idx[:24]))
open(os.path.join(out, "clusters.html"), "w").write(f"<body style='font-family:sans-serif'><h2>{key} @ {THR}</h2>" + "".join(rows))
print("contact sheet:", os.path.join(out, "clusters.html"))
