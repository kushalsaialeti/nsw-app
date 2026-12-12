"""Region-by-region comparison of an NSW design with a reference stitch-out (e.g. a Wilcom
worksheet image of the same photo). Each region is aligned on its own through the photo
(global SIFT fit refined by coarse-to-fine ECC) and compared at ~1 mm and ~0.5 mm.
Paths at the top are for the test photo; edit them for other references.
usage: compare_with_reference.py outDir label [saveImage]"""
import sys, cv2, numpy as np
d, label = sys.argv[1], sys.argv[2]
save = sys.argv[3] if len(sys.argv) > 3 else None
W = cv2.imread('/home/claude/iter/wilcom_design.png')
Ph = cv2.imread('/home/claude/test/img_2.png')
T = cv2.imread(f'{d}/img_2_target.png'); P = cv2.imread(f'{d}/img_2_preview.png')
P = P[8:8 + T.shape[0], 8:8 + T.shape[1]]
Hwp = np.load('/home/claude/iter/H_wilcom_to_photo.npy')          # Wilcom -> photo (global)
# photo -> target (both photographic: reliable SIFT)
sift = cv2.SIFT_create(6000)
g1 = cv2.cvtColor(Ph, cv2.COLOR_BGR2GRAY); g2 = cv2.cvtColor(cv2.resize(T, None, fx=0.5, fy=0.5), cv2.COLOR_BGR2GRAY)
k1, d1 = sift.detectAndCompute(g1, None); k2, d2 = sift.detectAndCompute(g2, None)
m = cv2.BFMatcher().knnMatch(d1, d2, k=2); good = [a for a, b in m if a.distance < 0.7 * b.distance]
src = np.float32([k1[a.queryIdx].pt for a in good]); dst = np.float32([k2[a.trainIdx].pt for a in good]) * 2
Apt, inl = cv2.estimateAffinePartial2D(src, dst, method=cv2.RANSAC, ransacReprojThreshold=3)
Hpt = np.vstack([Apt, [0, 0, 1]])
regions = {   # Wilcom design pixels (x0, y0, x1, y1), read off a grid
    'groom face': (520, 170, 840, 520), 'bride face': (1080, 330, 1400, 620),
    'groom garland L': (430, 470, 560, 1080), 'groom garland R': (785, 470, 910, 1080),
    'bride garland L': (1040, 640, 1170, 1080), 'bride garland R': (1380, 650, 1500, 980),
    'groom jacket': (100, 560, 430, 1080), 'kurta': (570, 560, 770, 1080), 'sari': (1500, 760, 1660, 980),
}
gW = cv2.cvtColor(W, cv2.COLOR_BGR2GRAY).astype(np.float32)
Pw_photo = cv2.warpPerspective(Ph, np.linalg.inv(Hwp), (W.shape[1], W.shape[0]))
gPw = cv2.cvtColor(Pw_photo, cv2.COLOR_BGR2GRAY).astype(np.float32)
def ssim(x, y, s):
    x = x.astype(np.float64); y = y.astype(np.float64); C1, C2 = 6.5, 58.5
    mx, my = cv2.GaussianBlur(x, (0, 0), s), cv2.GaussianBlur(y, (0, 0), s)
    sx = cv2.GaussianBlur(x * x, (0, 0), s) - mx * mx; sy = cv2.GaussianBlur(y * y, (0, 0), s) - my * my
    sxy = cv2.GaussianBlur(x * y, (0, 0), s) - mx * my
    return (((2 * mx * my + C1) * (2 * sxy + C2)) / ((mx * mx + my * my + C1) * (sx + sy + C2))).mean()
rows = []; tiles = []
for name, (x0, y0, x1, y1) in regions.items():
    pad = 120
    X0, Y0, X1, Y1 = max(0, x0 - pad), max(0, y0 - pad), min(W.shape[1], x1 + pad), min(W.shape[0], y1 + pad)
    a_ = cv2.GaussianBlur(gW[Y0:Y1, X0:X1], (0, 0), 5); b_ = cv2.GaussianBlur(gPw[Y0:Y1, X0:X1], (0, 0), 5)
    # coarse-to-fine ECC (quarter, half, full resolution)
    R = np.eye(2, 3, dtype=np.float32); ok = True
    for sc in (0.25, 0.5, 1.0):
        A1 = cv2.resize(a_, None, fx=sc, fy=sc); B1 = cv2.resize(b_, None, fx=sc, fy=sc)
        Rs = R.copy(); Rs[:, 2] *= sc
        try:
            _, Rs = cv2.findTransformECC(A1, B1, Rs, cv2.MOTION_AFFINE, (cv2.TERM_CRITERIA_EPS | cv2.TERM_CRITERIA_COUNT, 300, 1e-6), None, 5)
            R = Rs.copy(); R[:, 2] /= sc
        except cv2.error:
            ok = False
    # R maps region-local Wilcom coords -> region-local warped-photo coords
    Rl = np.vstack([R, [0, 0, 1]]); S = np.array([[1, 0, X0], [0, 1, Y0], [0, 0, 1]], float); Si = np.linalg.inv(S)
    Wil_to_photo = Hwp @ S @ Rl @ Si          # Wilcom px -> photo px (refined for this region)
    Wil_to_tgt = Hpt @ Wil_to_photo
    Pw = cv2.warpPerspective(P, np.linalg.inv(Wil_to_tgt), (W.shape[1], W.shape[0]), flags=cv2.INTER_AREA)
    a = W[y0:y1, x0:x1]; b = Pw[y0:y1, x0:x1]
    valid = (b.sum(-1) > 0)
    la = cv2.cvtColor(cv2.GaussianBlur(a, (0, 0), 6).astype(np.float32) / 255, cv2.COLOR_BGR2LAB)
    lb = cv2.cvtColor(cv2.GaussianBlur(b, (0, 0), 6).astype(np.float32) / 255, cv2.COLOR_BGR2LAB)
    de = np.sqrt(((la - lb) ** 2).sum(-1))[valid].mean()
    ga = cv2.cvtColor(a, cv2.COLOR_BGR2GRAY); gb = cv2.cvtColor(b, cv2.COLOR_BGR2GRAY)
    s1 = ssim(cv2.GaussianBlur(ga, (0, 0), 4), cv2.GaussianBlur(gb, (0, 0), 4), 6)
    s2 = ssim(cv2.GaussianBlur(ga, (0, 0), 2), cv2.GaussianBlur(gb, (0, 0), 2), 4)
    rows.append((name, de, s1, s2))
    if save:
        h = 240; f = lambda im: cv2.resize(im, (int(im.shape[1] * h / im.shape[0]), h))
        tiles.append((name, np.hstack([f(a), np.full((h, 4, 3), 255, np.uint8), f(b)])))
print(f"== {label}")
for name, de, s1, s2 in rows:
    print(f"  {name:16s} colour diff dE {de:5.1f} | shape similarity 1mm {s1:.3f}  0.5mm {s2:.3f}")
al=[r for r in rows if r[0] not in ('bride garland R','sari')]
print(f"  {'AVERAGE (7 aligned)':16s} colour diff dE {np.mean([r[1] for r in al]):5.1f} | shape similarity 1mm {np.mean([r[2] for r in al]):.3f}  0.5mm {np.mean([r[3] for r in al]):.3f}")
if save:
    wmax = max(t.shape[1] for _, t in tiles); out = []
    for name, t in tiles:
        t = cv2.copyMakeBorder(t, 30, 6, 0, wmax - t.shape[1], cv2.BORDER_CONSTANT, value=(255, 255, 255))
        cv2.putText(t, name + '   Wilcom | NSW', (6, 22), cv2.FONT_HERSHEY_SIMPLEX, 0.6, (0, 0, 0), 2); out.append(t)
    # 3 columns
    cols = 3; rs = [np.hstack([out[i + j] if i + j < len(out) else np.full_like(out[0], 255) for j in range(cols)]) for i in range(0, len(out), cols)]
    hm = max(r.shape[0] for r in rs)
    cv2.imwrite(save, np.vstack(rs))
