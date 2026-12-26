"""Write clusters_v2.html from labels.json. usage: contact_sheet.py <out_dir> <emb_name>"""
import sys, json, numpy as np; sys.path.insert(0, __file__.rsplit("/", 1)[0].rsplit("\\", 1)[0])
import cluster_faces as cf
out, name = sys.argv[1:3]
d = np.load(f"{out}/emb_{name}.npz"); lab = np.array(json.load(open(f"{out}/labels.json")))
E = cf.norm(cf.norm(d["E"]) + cf.norm(d["Ef"]))
h = ["<body style='font-family:sans-serif'><h2>Grouping v2 - most typical faces first (up to 40 per person)</h2>"]
for c in sorted(set(lab[lab > 0]), key=lambda c: -(lab == c).sum()):
    idx = np.where(lab == c)[0]
    if len(idx) < 3: continue
    cen = cf.norm(E[idx].mean(0, keepdims=True))[0]; idx = idx[np.argsort(-(E[idx] @ cen))]
    h.append(f"<h3>person {c} - {len(idx)} faces</h3>" + "".join(f"<img src='crops/{i:04d}.png' width=72>" for i in idx[:40]))
un = np.where(lab == 0)[0]
h.append(f"<h3>unassigned - {len(un)} faces (first 80)</h3>" + "".join(f"<img src='crops/{i:04d}.png' width=56>" for i in un[:80]))
open(f"{out}/clusters_v2.html", "w").write("".join(h)); print("wrote", f"{out}/clusters_v2.html")
