"""Export EdgeFace-XS (gamma 0.6) PyTorch weights to ONNX. usage: export_edgeface.py <edgeface repo dir> <weights.pt> <out.onnx>"""
import sys, torch
repo, weights, out = sys.argv[1:4]
sys.path.insert(0, repo)
from backbones import get_model
m = get_model("edgeface_xs_gamma_06")
m.load_state_dict(torch.load(weights, map_location="cpu"))
m.eval()
# Exact GELU exports as Erf, which needs TensorFlow "select ops" on Android. Use the tanh form instead.
x = torch.randn(1, 3, 112, 112)
with torch.no_grad():
    ref = m(x)
n = 0
for mod in m.modules():
    if isinstance(mod, torch.nn.GELU):
        mod.approximate = "tanh"
        n += 1
with torch.no_grad():
    cos = torch.nn.functional.cosine_similarity(ref, m(x)).item()
print(f"replaced {n} GELU modules; cosine(exact, tanh)={cos:.5f}")
torch.onnx.export(m, x, out, input_names=["input"], output_names=["embedding"], opset_version=17, dynamo=False)
print("exported", out, "params(M)=", sum(p.numel() for p in m.parameters()) / 1e6)
