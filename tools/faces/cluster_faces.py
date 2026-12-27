"""Face grouping v3 (what the Kotlin app should do). usage: cluster_faces.py <out_dir> <emb_name>
1. Embedding = normalize(emb(crop) + emb(mirrored crop)).
2. Core faces only: detector score >= CORE_SCORE and width >= MIN_PX (drops false detections).
3. Average-linkage clustering of core faces at CORE_DIST (cosine distance).
4. Clusters whose centroids are >= MERGE_SIM similar are merged automatically.
   Pairs in [ASK_SIM, MERGE_SIM) are returned as yes/no QUESTIONS for the user. Answers are remembered
   as must_link / cannot_link face pairs and applied on the next run (a "no" is never asked again).
5. Other faces (score >= ASSIGN_SCORE) join the nearest cluster of >= MIN_CLUSTER faces only if sim >= ASSIGN_SIM
   and they beat the runner-up by ASSIGN_MARGIN; else they stay unassigned (label 0).
Why questions, not a tighter threshold: on real photos the similarity of "same person, different pose" and
"two similar-looking people" overlap (~0.45-0.55), so no threshold separates them (see DECISIONS D-18/D-19).
"""
import sys, json, numpy as np
from scipy.cluster.hierarchy import linkage, fcluster

CORE_SCORE, MIN_PX, CORE_DIST = 0.85, 60, 0.60
MERGE_SIM, ASK_SIM = 0.60, 0.45
ASSIGN_SIM, ASSIGN_MARGIN, MIN_CLUSTER = 0.55, 0.05, 3
ASSIGN_SCORE = 0.6  # below this the detector is often wrong (D-74)

def norm(e): return e / np.linalg.norm(e, axis=1, keepdims=True)

def group(E, Ef, score, px, must_link=(), cannot_link=()):
    """Returns (labels, questions). labels: cluster id per face, 0 = unassigned.
    questions: list of (cluster_a, cluster_b, similarity) to ask the user."""
    E = norm(norm(E) + norm(Ef))
    core = np.where((score >= CORE_SCORE) & (px >= MIN_PX))[0]
    labels = np.zeros(len(E), int)
    if len(core) < 2: return labels, []
    cl = fcluster(linkage(E[core], "average", metric="cosine"), CORE_DIST, "distance")
    pos = {f: i for i, f in enumerate(core)}
    def merge(a, b): cl[cl == b] = a
    for i, j in must_link:                                   # answered "same person"
        if i in pos and j in pos and cl[pos[i]] != cl[pos[j]]: merge(cl[pos[i]], cl[pos[j]])
    def blocked(a, b):                                       # answered "different people"
        return any({cl[pos[i]], cl[pos[j]]} == {a, b} for i, j in cannot_link if i in pos and j in pos)
    questions = []
    while True:
        ids = [c for c in np.unique(cl) if (cl == c).sum() >= MIN_CLUSTER]
        if len(ids) < 2: break
        C = norm(np.stack([E[core][cl == c].mean(0) for c in ids])); S = C @ C.T
        best = None
        for i in range(len(ids)):
            for j in range(i + 1, len(ids)):
                if S[i, j] >= MERGE_SIM and not blocked(ids[i], ids[j]) and (best is None or S[i, j] > best[0]): best = (S[i, j], ids[i], ids[j])
        if best is None:
            questions = [(int(ids[i]), int(ids[j]), float(S[i, j])) for i in range(len(ids)) for j in range(i + 1, len(ids))
                         if ASK_SIM <= S[i, j] < MERGE_SIM and not blocked(ids[i], ids[j])]
            break
        merge(best[1], best[2])
    labels[core] = cl
    ids = [c for c in np.unique(cl) if (cl == c).sum() >= MIN_CLUSTER]
    if ids:
        C = norm(np.stack([E[core][cl == c].mean(0) for c in ids]))
        for f in np.where((labels == 0) & (score >= ASSIGN_SCORE))[0]:
            s = C @ E[f]; o = np.argsort(-s)
            second = s[o[1]] if len(o) > 1 else -1
            if s[o[0]] >= ASSIGN_SIM and s[o[0]] - second >= ASSIGN_MARGIN: labels[f] = ids[o[0]]
    return labels, sorted(questions, key=lambda q: -q[2])

if __name__ == "__main__":
    out, name = sys.argv[1:3]
    d = np.load(f"{out}/emb_{name}.npz"); F = json.load(open(f"{out}/faces.json"))
    lab, qs = group(d["E"], d["Ef"], np.array([f["score"] for f in F]), np.array([f["face_px"] for f in F]))
    sizes = np.bincount(lab)[1:]; sizes = sizes[sizes > 0]
    print(f"faces={len(lab)} assigned={(lab>0).sum()} unassigned={(lab==0).sum()} clusters={len(sizes)} (>=3 faces: {(sizes>=3).sum()}) questions={len(qs)}")
    json.dump({"labels": lab.tolist(), "questions": qs}, open(f"{out}/labels.json", "w"))
