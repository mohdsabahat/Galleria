"""BlazeFace (short range) detection + 4-point alignment to 112x112 crops.
usage: detect_align.py <photos_dir> <out_dir> <blaze.tflite> [--tiles]
Writes <out_dir>/crops/NNNN.png and <out_dir>/faces.json. Photos stay local."""
import sys, os, json, glob, time
import numpy as np, cv2
from PIL import Image, ImageOps
Image.MAX_IMAGE_PIXELS = None  # own photos; the phone shoots 200 MP
from ai_edge_litert.interpreter import Interpreter

photos_dir, out_dir, model = sys.argv[1:4]
use_tiles = "--tiles" in sys.argv
MAX_SIDE = 2000          # downscale big photos first
MIN_FACE_PX = 40         # faces narrower than this (in the downscaled photo) are ignored
SCORE_MIN, IOU_NMS = 0.5, 0.3

# --- anchors for BlazeFace short range (128x128): 16x16x2 + 8x8x6 = 896
anchors = []
for g, n in ((16, 2), (8, 6)):
    for y in range(g):
        for x in range(g):
            anchors += [((x + 0.5) / g, (y + 0.5) / g)] * n
anchors = np.array(anchors, dtype=np.float32)
assert len(anchors) == 896

interp = Interpreter(model); interp.allocate_tensors()
inp = interp.get_input_details()[0]
outs = {d["name"]: d["index"] for d in interp.get_output_details()}

def detect_square(img_rgb):
    """img_rgb: HxWx3 uint8. Letterbox to 128, return list of (score, box[x0,y0,x1,y1], kps[6,2]) in img pixels."""
    h, w = img_rgb.shape[:2]
    s = 128 / max(h, w)
    nw, nh = round(w * s), round(h * s)
    canvas = np.zeros((128, 128, 3), np.uint8)
    ox, oy = (128 - nw) // 2, (128 - nh) // 2
    canvas[oy:oy + nh, ox:ox + nw] = cv2.resize(img_rgb, (nw, nh), interpolation=cv2.INTER_AREA)
    interp.set_tensor(inp["index"], ((canvas.astype(np.float32) - 127.5) / 127.5)[None])
    interp.invoke()
    reg = interp.get_tensor(outs["regressors"])[0]
    cls = interp.get_tensor(outs["classificators"])[0, :, 0]
    score = 1 / (1 + np.exp(-np.clip(cls, -100, 100)))
    keep = np.where(score > SCORE_MIN)[0]
    res = []
    for i in keep:
        cx = reg[i, 0] / 128 + anchors[i, 0]; cy = reg[i, 1] / 128 + anchors[i, 1]
        bw, bh = reg[i, 2] / 128, reg[i, 3] / 128
        kp = np.stack([reg[i, 4::2] / 128 + anchors[i, 0], reg[i, 5::2] / 128 + anchors[i, 1]], 1)  # 6x2 in [0,1] canvas
        def back(px, py): return ((px * 128 - ox) / s, (py * 128 - oy) / s)
        x0, y0 = back(cx - bw / 2, cy - bh / 2); x1, y1 = back(cx + bw / 2, cy + bh / 2)
        res.append((float(score[i]), np.array([x0, y0, x1, y1]), np.array([back(a, b) for a, b in kp])))
    return res

def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    return inter / ((a[2]-a[0])*(a[3]-a[1]) + (b[2]-b[0])*(b[3]-b[1]) - inter + 1e-9)

def nms(dets):
    dets = sorted(dets, key=lambda d: -d[0]); kept = []
    for d in dets:
        if all(iou(d[1], k[1]) < IOU_NMS for k in kept): kept.append(d)
    return kept

def detect(img):
    h, w = img.shape[:2]
    dets = detect_square(img)
    if use_tiles:  # 2x2 overlapping tiles to catch smaller faces
        tw, th = int(w * 0.6), int(h * 0.6)
        for x0 in (0, w - tw):
            for y0 in (0, h - th):
                for sc, box, kp in detect_square(img[y0:y0 + th, x0:x0 + tw]):
                    dets.append((sc, box + [x0, y0, x0, y0], kp + [x0, y0]))
    return nms(dets)

TEMPLATE = np.array([[38.29, 51.70], [73.53, 51.50], [56.03, 71.74], [56.00, 92.37]], np.float32)

os.makedirs(os.path.join(out_dir, "crops"), exist_ok=True)
files = sorted(glob.glob(os.path.join(photos_dir, "*.jpg")))
faces, t0, per_photo = [], time.time(), []
for pi, f in enumerate(files):
    im = Image.open(f); im.draft("RGB", (MAX_SIDE, MAX_SIDE)); im = ImageOps.exif_transpose(im).convert("RGB")
    if max(im.size) > MAX_SIDE: im.thumbnail((MAX_SIDE, MAX_SIDE))
    img = np.array(im)
    n = 0
    for sc, box, kp in detect(img):
        fw = box[2] - box[0]
        if fw < MIN_FACE_PX: continue
        src = kp[[0, 1, 2, 3]].astype(np.float32)
        M, _ = cv2.estimateAffinePartial2D(src, TEMPLATE, method=cv2.LMEDS)
        if M is None: continue
        crop = cv2.warpAffine(img, M, (112, 112), flags=cv2.INTER_LINEAR)
        idx = len(faces)
        cv2.imwrite(os.path.join(out_dir, "crops", f"{idx:04d}.png"), cv2.cvtColor(crop, cv2.COLOR_RGB2BGR))
        faces.append({"idx": idx, "photo": os.path.basename(f), "score": round(sc, 3), "face_px": round(float(fw)),
                      "photo_w": img.shape[1], "box_frac": round(float(fw) / img.shape[1], 3)})
        n += 1
    per_photo.append(n)
dt = time.time() - t0
json.dump(faces, open(os.path.join(out_dir, "faces.json"), "w"))
pp = np.array(per_photo)
print(f"photos={len(files)} faces={len(faces)} photos_with_faces={(pp>0).sum()} max_per_photo={pp.max()} time={dt:.0f}s tiles={use_tiles}")
