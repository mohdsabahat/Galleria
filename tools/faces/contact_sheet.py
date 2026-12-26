"""Write clusters_v3.html from labels.json. usage: contact_sheet.py <out_dir> <emb_name>"""
import sys, json, os, numpy as np; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cluster_faces as cf
out, name = sys.argv[1:3]
d = np.load(f"{out}/emb_{name}.npz"); r = json.load(open(f"{out}/labels.json")); lab = np.array(r["labels"])
E = cf.norm(cf.norm(d["E"]) + cf.norm(d["Ef"]))
def typical(c, n):
    idx = np.where(lab == c)[0]; cen = cf.norm(E[idx].mean(0, keepdims=True))[0]; return idx[np.argsort(-(E[idx] @ cen))][:n]
img = lambda i, w: f"<img src='crops/{i:04d}.png' width={w}>"
h = ["<body style='font-family:sans-serif'><h2>Grouping v3</h2><h3>Questions the app would ask: same person?</h3>"]
for a, b, s in r["questions"]:
    h.append(f"<p>person {a} ({(lab==a).sum()} faces) vs person {b} ({(lab==b).sum()} faces), similarity {s:.2f}<br>" + "".join(img(i, 72) for i in typical(a, 6)) + " &nbsp;&nbsp;|&nbsp;&nbsp; " + "".join(img(i, 72) for i in typical(b, 6)) + "</p>")
h.append("<h3>People (most typical faces first, up to 40)</h3>")
for c in sorted(set(lab[lab > 0]), key=lambda c: -(lab == c).sum()):
    if (lab == c).sum() >= 3: h.append(f"<h4>person {c} - {(lab==c).sum()} faces</h4>" + "".join(img(i, 64) for i in typical(c, 40)))
un = np.where(lab == 0)[0]; h.append(f"<h3>unassigned - {len(un)} faces (first 80)</h3>" + "".join(img(i, 52) for i in un[:80]))
open(f"{out}/clusters_v3.html", "w").write("".join(h)); print("wrote", f"{out}/clusters_v3.html")
