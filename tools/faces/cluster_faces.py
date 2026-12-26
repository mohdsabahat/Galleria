"""Face grouping v2 (what the Kotlin app should do). usage: cluster_faces.py <out_dir> <emb_name>
1. Embedding = normalize(emb(crop) + emb(mirrored crop)).
2. Core faces only: detector score >= CORE_SCORE and width >= MIN_PX (drops false detections).
3. Average-linkage clustering of core faces at CORE_DIST (cosine distance).
4. Merge clusters whose centroids have cosine similarity >= MERGE_SIM (fixes one person split by pose/light).
5. Other faces (score >= 0.5) join the nearest cluster of >= 3 faces only if sim >= ASSIGN_SIM and it beats the runner-up by ASSIGN_MARGIN; else stay unassigned.
"""
import sys, json, numpy as np
from scipy.cluster.hierarchy import linkage, fcluster

CORE_SCORE, MIN_PX, CORE_DIST, MERGE_SIM = 0.85, 60, 0.60, 0.50
ASSIGN_SIM, ASSIGN_MARGIN, MIN_CLUSTER = 0.55, 0.05, 3

def norm(e): return e / np.linalg.norm(e, axis=1, keepdims=True)

def group(E, Ef, score, px):
    """Returns labels (>=1 per person, 0 = unassigned)."""
    E = norm(norm(E) + norm(Ef))
    core = np.where((score >= CORE_SCORE) & (px >= MIN_PX))[0]
    labels = np.zeros(len(E), int)
    if len(core) < 2: return labels
    cl = fcluster(linkage(E[core], "average", metric="cosine"), CORE_DIST, "distance")
    while True:
        ids = np.unique(cl)
        if len(ids) < 2: break
        C = norm(np.stack([E[core][cl == c].mean(0) for c in ids]))
        S = C @ C.T; np.fill_diagonal(S, -1); i, j = np.unravel_index(S.argmax(), S.shape)
        if S[i, j] < MERGE_SIM: break
        cl[cl == ids[j]] = ids[i]
    labels[core] = cl
    ids = [c for c in np.unique(cl) if (cl == c).sum() >= MIN_CLUSTER]
    if ids:
        C = norm(np.stack([E[core][cl == c].mean(0) for c in ids]))
        for f in np.where((labels == 0) & (score >= 0.5))[0]:
            s = C @ E[f]; o = np.argsort(-s)
            second = s[o[1]] if len(o) > 1 else -1
            if s[o[0]] >= ASSIGN_SIM and s[o[0]] - second >= ASSIGN_MARGIN: labels[f] = ids[o[0]]
    return labels

if __name__ == "__main__":
    out, name = sys.argv[1:3]
    d = np.load(f"{out}/emb_{name}.npz"); F = json.load(open(f"{out}/faces.json"))
    lab = group(d["E"], d["Ef"], np.array([f["score"] for f in F]), np.array([f["face_px"] for f in F]))
    sizes = np.bincount(lab)[1:]; sizes = sizes[sizes > 0]
    print(f"faces={len(lab)} assigned={(lab>0).sum()} unassigned={(lab==0).sum()} clusters={len(sizes)} sizes>=3: {sorted(sizes[sizes>=3])[::-1]}")
    json.dump(lab.tolist(), open(f"{out}/labels.json", "w"))
