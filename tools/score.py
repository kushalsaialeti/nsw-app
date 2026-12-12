"""Score an NSW design against the picture it reproduces (written by the desktop tool as <base>_target.png).
usage: score.py outDir base [label]"""
import sys, cv2, numpy as np
d, base = sys.argv[1], sys.argv[2]
tgt = cv2.imread(f'{d}/{base}_target.png'); pv = cv2.imread(f'{d}/{base}_preview.png')
pad = 8  # 2 mm at 4 px/mm
pv = pv[pad:-pad, pad:-pad]
W = 400; H = int(tgt.shape[0] * W / tgt.shape[1])
def prep(im):
    im = cv2.resize(im, (W, H), interpolation=cv2.INTER_AREA)
    return cv2.GaussianBlur(im, (0, 0), 1.0)
a, b = prep(tgt), prep(pv)
la = cv2.cvtColor(a.astype(np.float32) / 255, cv2.COLOR_BGR2LAB); lb = cv2.cvtColor(b.astype(np.float32) / 255, cv2.COLOR_BGR2LAB)
de = np.sqrt(((la - lb) ** 2).sum(-1))
def ssim(x, y):
    x = x.astype(np.float64); y = y.astype(np.float64)
    C1, C2 = 6.5, 58.5
    mx, my = cv2.GaussianBlur(x, (0, 0), 1.5), cv2.GaussianBlur(y, (0, 0), 1.5)
    sx = cv2.GaussianBlur(x * x, (0, 0), 1.5) - mx * mx; sy = cv2.GaussianBlur(y * y, (0, 0), 1.5) - my * my
    sxy = cv2.GaussianBlur(x * y, (0, 0), 1.5) - mx * my
    return ((2 * mx * my + C1) * (2 * sxy + C2)) / ((mx * mx + my * my + C1) * (sx + sy + C2))
# detail measured at 800 px wide, on lightness
W2 = 800; H2 = int(tgt.shape[0] * W2 / tgt.shape[1])
g1 = cv2.cvtColor(cv2.resize(tgt, (W2, H2), interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2GRAY)
g2 = cv2.cvtColor(cv2.resize(pv, (W2, H2), interpolation=cv2.INTER_AREA), cv2.COLOR_BGR2GRAY)
ss = ssim(cv2.GaussianBlur(g1, (0, 0), 1.2), cv2.GaussianBlur(g2, (0, 0), 1.2))
# faces: found as skin blobs in the target (largest two)
lab8 = cv2.cvtColor(a, cv2.COLOR_BGR2LAB).astype(int)
skin = ((lab8[..., 1] - 128 > 8) & (lab8[..., 2] - 128 > 12) & (lab8[..., 0] > 60)).astype(np.uint8)
skin = cv2.morphologyEx(skin, cv2.MORPH_OPEN, np.ones((5, 5), np.uint8))
n, cc, st, _ = cv2.connectedComponentsWithStats(skin)
idx = np.argsort(-st[1:, cv2.CC_STAT_AREA])[:2] + 1
fm = np.isin(cc, idx)
fm2 = cv2.resize(fm.astype(np.uint8), (W2, H2), interpolation=cv2.INTER_NEAREST).astype(bool)
label = sys.argv[3] if len(sys.argv) > 3 else d
print(f"{label:28s} dE_all {de.mean():5.2f}  dE_face {de[fm].mean():5.2f}  detail_all {ss.mean():.3f}  detail_face {ss[fm2].mean():.3f}")
