"""Covers of the sample books (TXT-126), from public-domain pictures made by people. No AI-made or drawn-by-code art.

  落花生    Peanut plant, Köhler's Medizinal-Pflanzen (1887), plate 163
            https://commons.wikimedia.org/wiki/File:Arachis_hypogaea_-_Köhler–s_Medizinal-Pflanzen-163.jpg
  一件小事  Rickshaw shelter in Peking, photo by Sidney D. Gamble, 1917-1919 (Peking, a social survey, 1921)
            https://commons.wikimedia.org/wiki/File:Rickshaw_Shelter.jpg
  呼蘭河傳  Cover of the 寰星書店 edition (1940s), scan of the National Library of China
            https://commons.wikimedia.org/wiki/File:NLC511-023031404010747-32140_呼蘭河傳_長篇創作.pdf (page 1)

The pictures are only cut to size, never recoloured. On the first two the app puts a label with the title, in the
reader's script; the third carries its own title. Usage: make.py <folder with peanut.jpg rickshaw.jpg hulan.jpg> <output folder>
"""
import sys
import cv2
import numpy as np

W, H = 600, 800
src, out = sys.argv[1:3]


def read(name):
    return cv2.imread(f"{src}/{name}.jpg").astype(np.float32) / 255


def save(name, a):
    cv2.imwrite(f"{out}/{name}.webp", (a.clip(0, 1) * 255).round().astype(np.uint8), [cv2.IMWRITE_WEBP_QUALITY, 84])


# The whole plate as it was printed, on its own white paper.
a = read("peanut")
h, w = a.shape[:2]
a = cv2.resize(a, (round(w * H / h), H), interpolation=cv2.INTER_AREA)
page = np.ones((H, W, 3), np.float32)
x = (W - a.shape[1]) // 2
page[:, x:x + a.shape[1]] = a
save("luohuasheng", page)

# The photo as it is, cut to the rickshaws and their pullers.
a = read("rickshaw")
h, w = a.shape[:2]
x = int(w * .03)
save("yijianxiaoshi", cv2.resize(a[:, x:x + int(h * W / H)], (W, H), interpolation=cv2.INTER_CUBIC))

# The whole cover, a little less of the empty paper in its middle so that nothing is cut off at the edges.
a = read("hulan")
h, w = a.shape[:2]
a = a[:, int(w * .008):int(w * .982)]
w = a.shape[1]
extra = h - round(w * H / W)
cut = int(h * .70)
b = np.concatenate([a[:cut - extra // 2], a[cut - extra // 2 + extra:]])
join = cut - extra // 2
band = min(40, extra)
for k in range(band):
    t = (k + 1) / (band + 1)
    b[join - band + k] = a[join - band + k] * (1 - t) + a[join - band + k + extra] * t
save("hulanhezhuan", cv2.resize(b, (W, H), interpolation=cv2.INTER_AREA))
