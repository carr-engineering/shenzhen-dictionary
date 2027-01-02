# Output of compare.py, fair.py and taplist.py

Written by the three scripts. `RESULTS.md` explains the numbers. C is model z1.


### a: hard readings (1263 sentences)

| System | Reading, per character | Reading errors | Rare readings | Common readings | Average per reading | Right entry | Cut P / R / F1 | Names P | Names R | Names not in the dictionary, R |
|---|---|---|---|---|---|---|---|---|---|---|
| today | 97.44% (26,147/26,834) | 687 | 36.75% (208/566) | 83.70% (1,654/1,976) | 65.6% of 314 | 68.84% (1,750/2,542) | 99.81% / 99.77% / 99.79% | 57.65% (211/366) | 30.76% (211/686) | 0.00% (0/449) |
| data fixes | 97.56% (26,178/26,834) | 656 | 36.04% (204/566) | 85.98% (1,699/1,976) | 65.0% of 314 | 69.79% (1,774/2,542) | 99.81% / 99.77% / 99.79% | 57.65% (211/366) | 30.76% (211/686) | 0.00% (0/449) |
| A | 98.60% (26,458/26,834) | 376 | 54.77% (310/566) | 94.74% (1,872/1,976) | 76.2% of 314 | 81.31% (2,067/2,542) | 99.81% / 99.77% / 99.79% | 55.29% (235/425) | 34.26% (235/686) | 5.35% (24/449) |
| B | 98.58% (26,453/26,834) | 381 | 51.59% (292/566) | 95.29% (1,883/1,976) | 75.8% of 314 | 81.43% (2,070/2,542) | 99.68% / 99.52% / 99.60% | 56.89% (351/617) | 51.17% (351/686) | 31.18% (140/449) |
| B without names | 98.69% (26,482/26,834) | 352 | 53.89% (305/566) | 96.10% (1,899/1,976) | 76.8% of 314 | 82.69% (2,102/2,542) | 99.64% / 99.48% / 99.56% | 57.65% (211/366) | 30.76% (211/686) | 0.00% (0/449) |
| C | 99.45% (26,686/26,834) | 148 | 84.63% (479/566) | 97.22% (1,921/1,976) | 90.4% of 314 | 90.87% (2,310/2,542) | 99.81% / 99.77% / 99.79% | 57.49% (211/367) | 30.76% (211/686) | 0.00% (0/449) |

B minus A, 95% interval in points: reading per character -0.13 to +0.10; average per reading -2.47 to +1.58; rare readings -6.46 to +1.17; common readings -0.50 to +1.58; right entry -1.12 to +1.53; cut F1 -0.30 to -0.08

B without names minus A, 95% interval in points: reading per character -0.01 to +0.21; average per reading -1.35 to +2.83; rare readings -4.32 to +3.35; common readings +0.36 to +2.48; right entry +0.12 to +2.90; cut F1 -0.33 to -0.12

B without names minus today, 95% interval in points: reading per character +1.06 to +1.44; average per reading +9.71 to +15.02; rare readings +12.54 to +22.52; common readings +10.44 to +14.45; right entry +11.86 to +15.95; cut F1 -0.33 to -0.12

C minus today, 95% interval in points: reading per character +1.81 to +2.21; average per reading +23.05 to +28.08; rare readings +43.25 to +52.83; common readings +11.44 to +15.47; right entry +20.06 to +24.10; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.71 to +1.01; average per reading +10.99 to +16.73; rare readings +25.31 to +34.38; common readings +1.33 to +3.50; right entry +8.07 to +11.02; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.63 to +0.88; average per reading +10.47 to +15.75; rare readings +26.49 to +35.22; common readings +0.00 to +2.03; right entry +6.69 to +9.56; cut F1 +0.12 to +0.33

### b: books, Traditional (400 sentences)

| System | Reading, per character | Reading errors | Rare readings | Common readings | Average per reading | Right entry | Cut P / R / F1 | Names P | Names R | Names not in the dictionary, R |
|---|---|---|---|---|---|---|---|---|---|---|
| today | 99.34% (8,706/8,764) | 58 | 20.83% (10/48) | 94.71% (358/378) | 72.0% of 119 | 83.33% (355/426) | 99.72% / 99.52% / 99.62% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| data fixes | 99.40% (8,711/8,764) | 53 | 20.83% (10/48) | 96.30% (364/378) | 73.6% of 119 | 85.68% (365/426) | 99.72% / 99.52% / 99.62% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| A | 99.51% (8,721/8,764) | 43 | 41.67% (20/48) | 96.83% (366/378) | 83.0% of 119 | 88.26% (376/426) | 99.72% / 99.52% / 99.62% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| B | 99.60% (8,729/8,764) | 35 | 43.75% (21/48) | 98.15% (371/378) | 84.6% of 119 | 89.67% (382/426) | 99.58% / 99.38% / 99.48% | 2.38% (1/42) | 2.94% (1/34) | 0.00% (0/32) |
| B without names | 99.55% (8,725/8,764) | 39 | 37.50% (18/48) | 97.88% (370/378) | 82.0% of 119 | 88.50% (377/426) | 99.58% / 99.38% / 99.48% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| C | 99.74% (8,741/8,764) | 23 | 75.00% (36/48) | 97.09% (367/378) | 89.1% of 119 | 93.43% (398/426) | 99.72% / 99.52% / 99.62% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |

B minus A, 95% interval in points: reading per character +0.01 to +0.18; average per reading -0.77 to +4.89; rare readings -7.32 to +11.67; common readings +0.00 to +2.93; right entry -0.68 to +3.59; cut F1 -0.26 to -0.05

B without names minus A, 95% interval in points: reading per character -0.03 to +0.14; average per reading -2.90 to +2.52; rare readings -14.89 to +6.06; common readings -0.27 to +2.66; right entry -1.76 to +2.40; cut F1 -0.26 to -0.05

B without names minus today, 95% interval in points: reading per character +0.08 to +0.37; average per reading +5.28 to +15.02; rare readings -2.56 to +35.14; common readings +1.34 to +5.54; right entry +2.15 to +8.53; cut F1 -0.26 to -0.05

C minus today, 95% interval in points: reading per character +0.25 to +0.59; average per reading +10.73 to +22.00; rare readings +36.11 to +71.79; common readings +0.00 to +5.57; right entry +7.00 to +13.93; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.11 to +0.38; average per reading +2.19 to +10.06; rare readings +20.93 to +50.00; common readings -1.57 to +2.57; right entry +2.76 to +8.33; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.08 to +0.33; average per reading +2.51 to +10.49; rare readings +25.00 to +52.54; common readings -2.44 to +1.23; right entry +2.31 to +8.05; cut F1 +0.05 to +0.26

### b: books, Simplified (400 sentences)

| System | Reading, per character | Reading errors | Rare readings | Common readings | Average per reading | Right entry | Cut P / R / F1 | Names P | Names R | Names not in the dictionary, R |
|---|---|---|---|---|---|---|---|---|---|---|
| today | 99.32% (8,704/8,764) | 60 | 20.83% (10/48) | 94.44% (357/378) | 71.1% of 119 | 82.16% (350/426) | 99.21% / 98.56% / 98.88% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| data fixes | 99.34% (8,706/8,764) | 58 | 20.83% (10/48) | 95.24% (360/378) | 72.0% of 119 | 82.86% (353/426) | 99.21% / 98.56% / 98.88% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| A | 99.43% (8,714/8,764) | 50 | 41.67% (20/48) | 95.77% (362/378) | 81.3% of 119 | 85.45% (364/426) | 99.21% / 98.56% / 98.88% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| B | 99.52% (8,722/8,764) | 42 | 41.67% (20/48) | 97.09% (367/378) | 81.3% of 119 | 86.62% (369/426) | 99.08% / 98.36% / 98.72% | 2.44% (1/41) | 2.94% (1/34) | 0.00% (0/32) |
| B without names | 99.59% (8,728/8,764) | 36 | 45.83% (22/48) | 98.15% (371/378) | 85.5% of 119 | 88.26% (376/426) | 99.13% / 98.45% / 98.79% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |
| C | 99.71% (8,739/8,764) | 25 | 75.00% (36/48) | 96.83% (366/378) | 88.8% of 119 | 91.08% (388/426) | 99.21% / 98.56% / 98.88% | 3.85% (1/26) | 2.94% (1/34) | 0.00% (0/32) |

B minus A, 95% interval in points: reading per character -0.01 to +0.20; average per reading -2.63 to +3.94; rare readings -11.11 to +10.00; common readings -0.53 to +3.43; right entry -0.95 to +3.74; cut F1 -0.28 to -0.05

B without names minus A, 95% interval in points: reading per character +0.07 to +0.27; average per reading +1.38 to +7.45; rare readings -5.36 to +15.38; common readings +0.78 to +4.27; right entry +0.94 to +5.10; cut F1 -0.18 to +0.00

B without names minus today, 95% interval in points: reading per character +0.16 to +0.41; average per reading +9.86 to +18.11; rare readings +8.20 to +40.54; common readings +1.89 to +5.97; right entry +3.42 to +9.07; cut F1 -0.18 to +0.00

C minus today, 95% interval in points: reading per character +0.25 to +0.59; average per reading +11.40 to +22.41; rare readings +36.11 to +71.79; common readings +0.00 to +5.30; right entry +5.90 to +12.65; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.15 to +0.44; average per reading +3.64 to +11.84; rare readings +20.93 to +50.00; common readings -0.83 to +3.20; right entry +3.19 to +8.61; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.01 to +0.26; average per reading -0.97 to +7.21; rare readings +13.33 to +46.67; common readings -2.99 to +0.52; right entry +0.26 to +5.81; cut F1 +0.00 to +0.18

### c: names (230 sentences)

| System | Reading, per character | Reading errors | Rare readings | Common readings | Average per reading | Right entry | Cut P / R / F1 | Names P | Names R | Names not in the dictionary, R |
|---|---|---|---|---|---|---|---|---|---|---|
| today | 99.11% (5,099/5,145) | 46 | 29.03% (9/31) | 88.24% (180/204) | 76.0% of 100 | 72.77% (171/235) | 99.81% / 99.62% / 99.71% | 58.77% (67/114) | 21.54% (67/311) | 0.00% (0/241) |
| data fixes | 99.07% (5,097/5,145) | 48 | 29.03% (9/31) | 88.73% (181/204) | 75.0% of 100 | 73.62% (173/235) | 99.81% / 99.62% / 99.71% | 58.77% (67/114) | 21.54% (67/311) | 0.00% (0/241) |
| A | 99.38% (5,113/5,145) | 32 | 61.29% (19/31) | 91.67% (187/204) | 82.2% of 100 | 80.85% (190/235) | 99.81% / 99.62% / 99.71% | 53.80% (85/158) | 27.33% (85/311) | 7.47% (18/241) |
| B | 99.30% (5,109/5,145) | 36 | 41.94% (13/31) | 94.12% (192/204) | 83.1% of 100 | 82.55% (194/235) | 99.52% / 99.46% / 99.49% | 59.39% (174/293) | 55.95% (174/311) | 44.81% (108/241) |
| B without names | 99.42% (5,115/5,145) | 30 | 51.61% (16/31) | 94.61% (193/204) | 82.4% of 100 | 85.53% (201/235) | 99.71% / 99.59% / 99.65% | 58.77% (67/114) | 21.54% (67/311) | 0.00% (0/241) |
| C | 99.77% (5,133/5,145) | 12 | 90.32% (28/31) | 95.59% (195/204) | 95.6% of 100 | 89.79% (211/235) | 99.81% / 99.62% / 99.71% | 58.26% (67/115) | 21.54% (67/311) | 0.00% (0/241) |

B minus A, 95% interval in points: reading per character -0.29 to +0.12; average per reading -3.33 to +4.58; rare readings -41.94 to +8.33; common readings +0.00 to +5.70; right entry -2.88 to +6.64; cut F1 -0.52 to +0.00

B without names minus A, 95% interval in points: reading per character -0.14 to +0.22; average per reading -3.90 to +4.69; rare readings -28.00 to +6.90; common readings +0.00 to +6.44; right entry +0.48 to +9.95; cut F1 -0.26 to +0.09

B without names minus today, 95% interval in points: reading per character +0.08 to +0.57; average per reading +2.18 to +12.95; rare readings -3.45 to +43.75; common readings +2.31 to +11.27; right entry +7.08 to +18.47; cut F1 -0.26 to +0.09

C minus today, 95% interval in points: reading per character +0.40 to +0.99; average per reading +14.71 to +23.98; rare readings +45.16 to +80.00; common readings +2.01 to +13.02; right entry +11.06 to +22.62; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.16 to +0.65; average per reading +8.22 to +16.89; rare readings +5.71 to +55.56; common readings -0.47 to +8.47; right entry +4.22 to +14.22; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.14 to +0.61; average per reading +7.69 to +16.37; rare readings +15.00 to +64.71; common readings -2.88 to +4.87; right entry -0.87 to +9.73; cut F1 -0.09 to +0.26

### d: pasted text, ordinary (480 sentences)

| System | Reading, per character | Reading errors | Rare readings | Common readings | Average per reading | Right entry | Cut P / R / F1 | Names P | Names R | Names not in the dictionary, R |
|---|---|---|---|---|---|---|---|---|---|---|
| today | 99.15% (13,621/13,738) | 117 | 44.83% (26/58) | 88.62% (662/747) | 76.3% of 139 | 81.12% (653/805) | 99.81% / 99.74% / 99.78% | 62.75% (219/349) | 63.48% (219/345) | 0.83% (1/120) |
| data fixes | 99.16% (13,623/13,738) | 115 | 43.10% (25/58) | 89.02% (665/747) | 75.2% of 139 | 81.99% (660/805) | 99.81% / 99.74% / 99.78% | 62.75% (219/349) | 63.48% (219/345) | 0.83% (1/120) |
| A | 99.72% (13,700/13,738) | 38 | 56.90% (33/58) | 98.26% (734/747) | 86.3% of 139 | 92.30% (743/805) | 99.81% / 99.74% / 99.78% | 62.43% (221/354) | 64.06% (221/345) | 2.50% (3/120) |
| B | 99.77% (13,706/13,738) | 32 | 60.34% (35/58) | 98.93% (739/747) | 87.8% of 139 | 93.17% (750/805) | 99.58% / 99.44% / 99.51% | 62.87% (254/404) | 73.62% (254/345) | 30.00% (36/120) |
| B without names | 99.77% (13,706/13,738) | 32 | 60.34% (35/58) | 98.80% (738/747) | 87.8% of 139 | 93.29% (751/805) | 99.56% / 99.45% / 99.51% | 62.93% (219/348) | 63.48% (219/345) | 0.83% (1/120) |
| C | 99.91% (13,725/13,738) | 13 | 87.93% (51/58) | 99.20% (741/747) | 94.0% of 139 | 96.40% (776/805) | 99.81% / 99.74% / 99.78% | 62.75% (219/349) | 63.48% (219/345) | 0.83% (1/120) |

B minus A, 95% interval in points: reading per character -0.04 to +0.13; average per reading -2.38 to +5.10; rare readings -8.57 to +15.62; common readings -0.40 to +1.94; right entry -1.02 to +2.65; cut F1 -0.47 to -0.10

B without names minus A, 95% interval in points: reading per character -0.02 to +0.12; average per reading -1.56 to +4.85; rare readings -7.02 to +15.87; common readings -0.40 to +1.65; right entry -0.75 to +2.56; cut F1 -0.49 to -0.10

B without names minus today, 95% interval in points: reading per character +0.47 to +0.79; average per reading +8.73 to +15.30; rare readings +0.00 to +31.48; common readings +7.77 to +12.77; right entry +9.20 to +15.21; cut F1 -0.49 to -0.10

C minus today, 95% interval in points: reading per character +0.61 to +0.91; average per reading +14.35 to +21.04; rare readings +29.23 to +57.14; common readings +8.21 to +13.17; right entry +12.62 to +18.34; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.10 to +0.28; average per reading +3.93 to +9.90; rare readings +20.31 to +45.24; common readings -0.13 to +2.21; right entry +2.52 to +6.02; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.06 to +0.21; average per reading +3.10 to +8.83; rare readings +14.58 to +39.34; common readings -0.53 to +1.35; right entry +1.23 to +5.07; cut F1 +0.10 to +0.49

### e: pasted text, hard (480 sentences)

| System | Reading, per character | Reading errors | Rare readings | Common readings | Average per reading | Right entry | Cut P / R / F1 | Names P | Names R | Names not in the dictionary, R |
|---|---|---|---|---|---|---|---|---|---|---|
| today | 97.53% (13,899/14,251) | 352 | 34.91% (118/338) | 83.48% (657/787) | 61.5% of 267 | 64.36% (724/1,125) | 99.55% / 99.38% / 99.47% | 58.00% (261/450) | 48.97% (261/533) | 0.00% (0/262) |
| data fixes | 97.57% (13,904/14,251) | 347 | 34.62% (117/338) | 84.63% (666/787) | 62.3% of 267 | 66.22% (745/1,125) | 99.55% / 99.38% / 99.47% | 58.00% (261/450) | 48.97% (261/533) | 0.00% (0/262) |
| A | 98.31% (14,010/14,251) | 241 | 44.97% (152/338) | 93.65% (737/787) | 71.9% of 267 | 75.73% (852/1,125) | 99.55% / 99.38% / 99.47% | 56.57% (267/472) | 50.09% (267/533) | 2.29% (6/262) |
| B | 98.28% (14,006/14,251) | 245 | 46.45% (157/338) | 92.50% (728/787) | 71.4% of 267 | 75.73% (852/1,125) | 99.42% / 99.22% / 99.32% | 59.49% (351/590) | 65.85% (351/533) | 34.35% (90/262) |
| B without names | 98.22% (13,998/14,251) | 253 | 45.86% (155/338) | 91.74% (722/787) | 69.4% of 267 | 75.29% (847/1,125) | 99.50% / 99.30% / 99.40% | 57.62% (261/453) | 48.97% (261/533) | 0.00% (0/262) |
| C | 99.40% (14,165/14,251) | 86 | 86.98% (294/338) | 94.66% (745/787) | 88.2% of 267 | 89.60% (1,008/1,125) | 99.55% / 99.38% / 99.47% | 57.74% (261/452) | 48.97% (261/533) | 0.00% (0/262) |

B minus A, 95% interval in points: reading per character -0.21 to +0.15; average per reading -3.65 to +2.23; rare readings -3.20 to +6.10; common readings -3.25 to +1.21; right entry -2.35 to +2.25; cut F1 -0.28 to -0.02

B without names minus A, 95% interval in points: reading per character -0.25 to +0.08; average per reading -4.89 to +0.23; rare readings -3.63 to +5.07; common readings -4.13 to +0.40; right entry -2.62 to +1.73; cut F1 -0.17 to +0.04

B without names minus today, 95% interval in points: reading per character +0.46 to +0.91; average per reading +4.97 to +10.72; rare readings +4.07 to +17.71; common readings +5.47 to +11.10; right entry +8.28 to +13.97; cut F1 -0.17 to +0.04

C minus today, 95% interval in points: reading per character +1.61 to +2.14; average per reading +24.10 to +29.99; rare readings +46.36 to +58.04; common readings +7.89 to +14.17; right entry +22.34 to +28.57; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.88 to +1.33; average per reading +13.68 to +19.92; rare readings +35.68 to +48.82; common readings -1.28 to +3.46; right entry +11.19 to +16.86; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.98 to +1.40; average per reading +15.43 to +22.26; rare readings +35.59 to +48.04; common readings +0.47 to +5.28; right entry +11.57 to +17.31; cut F1 -0.03 to +0.17

### lessons, Simplified (2423 sentences)

| System | Reading, per character | Reading errors | Rare readings | Cut P / R / F1 |
|---|---|---|---|---|
| today | 99.72% (32,035/32,124) | 89 | 18.42% (7/38) | 93.69% / 89.65% / 91.62% |
| data fixes | 99.79% (32,058/32,124) | 66 | 18.42% (7/38) | 93.69% / 89.65% / 91.62% |
| A | 99.75% (32,043/32,124) | 81 | 89.47% (34/38) | 93.69% / 89.65% / 91.62% |
| B | 99.83% (32,069/32,124) | 55 | 86.84% (33/38) | 93.66% / 89.57% / 91.57% |
| B without names | 99.83% (32,069/32,124) | 55 | 89.47% (34/38) | 93.69% / 89.63% / 91.61% |
| C | 99.86% (32,079/32,124) | 45 | 92.11% (35/38) | 93.69% / 89.65% / 91.62% |

B minus A, 95% interval in points: reading per character +0.04 to +0.12; rare readings -15.62 to +9.09; cut F1 -0.11 to +0.02

B without names minus A, 95% interval in points: reading per character +0.04 to +0.12; rare readings -11.11 to +10.34; cut F1 -0.08 to +0.07

B without names minus today, 95% interval in points: reading per character +0.06 to +0.17; rare readings +52.94 to +90.32; cut F1 -0.08 to +0.07

C minus today, 95% interval in points: reading per character +0.08 to +0.19; rare readings +55.56 to +90.62; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.07 to +0.16; rare readings -6.90 to +13.79; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character -0.01 to +0.07; rare readings -6.25 to +13.16; cut F1 -0.07 to +0.08

### lessons, Traditional (2423 sentences)

| System | Reading, per character | Reading errors | Rare readings | Cut P / R / F1 |
|---|---|---|---|---|
| today | 99.73% (32,036/32,124) | 88 | 23.68% (9/38) | 93.63% / 89.63% / 91.58% |
| data fixes | 99.79% (32,056/32,124) | 68 | 18.42% (7/38) | 93.63% / 89.63% / 91.58% |
| A | 99.77% (32,049/32,124) | 75 | 89.47% (34/38) | 93.63% / 89.63% / 91.58% |
| B | 99.83% (32,068/32,124) | 56 | 89.47% (34/38) | 93.63% / 89.61% / 91.58% |
| B without names | 99.82% (32,067/32,124) | 57 | 89.47% (34/38) | 93.63% / 89.63% / 91.58% |
| C | 99.86% (32,079/32,124) | 45 | 94.74% (36/38) | 93.63% / 89.63% / 91.58% |

B minus A, 95% interval in points: reading per character +0.02 to +0.10; rare readings -11.11 to +10.34; cut F1 -0.07 to +0.06

B without names minus A, 95% interval in points: reading per character +0.02 to +0.09; rare readings -12.12 to +11.11; cut F1 -0.06 to +0.07

B without names minus today, 95% interval in points: reading per character +0.04 to +0.16; rare readings +47.83 to +81.25; cut F1 -0.06 to +0.07

C minus today, 95% interval in points: reading per character +0.08 to +0.19; rare readings +55.00 to +86.84; cut F1 +0.00 to +0.00

C minus A, 95% interval in points: reading per character +0.05 to +0.14; rare readings -6.06 to +16.67; cut F1 +0.00 to +0.00

C minus B without names, 95% interval in points: reading per character +0.01 to +0.07; rare readings +0.00 to +13.51; cut F1 -0.06 to +0.06

### Speed (Python, one core)

today 0.6 ms; data fixes 0.8 ms; A 1.0 ms; B 1.7 ms; B without names 1.3 ms; C 3.1 ms
sizes: A 274347 B 1048580 B without names 1048580 C 1442208

### Most common remaining errors, today

- a: hard readings: 为 wei4 for wei2 (54), 只 zhi1 for zhi3 (38), 兴 xing4 for xing1 (34), 扇 shan1 for shan4 (31), 量 liang2 for liang4 (23), 差 cha4 for chai1 (19), 应 ying4 for ying1 (18), 调 diao4 for tiao2 (16), 少 shao3 for shao4 (16), 地 de5 for di4 (16), 着 zhe5 for zhao2 (16), 干 gan4 for gan1 (15), 背 bei1 for bei4 (15), 喝 he1 for he4 (14), 当 dang1 for dang4 (13), 卷 juan3 for juan4 (12)
- b: books, Traditional: 长 chang2 for zhang3 (7), 倒 dao4 for dao3 (4), 地 de5 for di4 (4), 只 zhi1 for zhi3 (3), 扎 zha1 for za1 (3), 了 le5 for liao3 (3), 教 jiao1 for jiao4 (3), 杆子 gan3 zi5 for gan1 zi5 (3), 结果 jie2 guo3 for jie1 guo3 (2), 那 na4 for na3 (1), 种 zhong3 for zhong4 (1), 背 bei1 for bei4 (1), 钉 ding1 for ding4 (1), 兴 xing4 for xing1 (1), 着 zhe5 for zhao2 (1), 觉 jue2 for jiao4 (1)
- c: names: 茜 qian4 for xi1 (6), 缪 mou2 for miao4 (5), 只 zhi1 for zhi3 (4), 拶 za1 for zan3 (3), 为 wei4 for wei2 (3), 地 de5 for di4 (2), 的 de5 for di2 (2), 曲 qu3 for qu1 (2), 隽 juan4 for jun4 (2), 任 ren4 for ren2 (2), 着 zhuo2 for zhe5 (1), 都 dou1 for du1 (1), 还 hai2 for huan2 (1), 那 na4 for na3 (1), 挨 ai1 for ai2 (1), 涨 zhang3 for zhang4 (1)
- lessons: 只 zhi1 for zhi3 (23), 得 de5 for dei3 (19), 那 na4 for nei4 (13), 好 hao3 for hao1 (4), 还 hai2 for huan2 (3), 着 zhe5 for zhao2 (2), 着 zhuo2 for zhe5 (2), 扇 shan1 for shan4 (2), 干 gan4 for gan1 (2), 都 du1 for dou1 (2), 重 chong2 for zhong4 (2), 空 kong1 for kong4 (1), 场 chang3 for chang2 (1), 调 diao4 for tiao2 (1)

### Most common remaining errors, A

- a: hard readings: 为 wei2 for wei4 (18), 调 diao4 for tiao2 (13), 喝 he1 for he4 (10), 行 xing2 for hang2 (9), 散 san4 for san3 (9), 好 hao3 for hao4 (9), 重 chong2 for zhong4 (8), 相 xiang4 for xiang1 (8), 兴 xing1 for xing4 (8), 曾 ceng2 for zeng1 (7), 当 dang1 for dang4 (7), 教 jiao4 for jiao1 (7), 背 bei4 for bei1 (7), 切 qie1 for qie4 (6), 卷 juan4 for juan3 (6), 数 shu4 for shu3 (6)
- b: books, Traditional: 长 chang2 for zhang3 (4), 扎 zha1 for za1 (3), 了 le5 for liao3 (3), 了 liao3 for le5 (2), 着 zhao2 for zhe5 (2), 撒 sa1 for sa3 (2), 教 jiao1 for jiao4 (2), 种 zhong4 for zhong3 (2), 倒 dao4 for dao3 (2), 糊 hu4 for hu2 (2), 结果 jie2 guo3 for jie1 guo3 (2), 那 na4 for na3 (1), 相 xiang4 for xiang1 (1), 钉 ding1 for ding4 (1), 觉 jue2 for jiao4 (1), 憎恶 zeng1 e4 for zeng1 wu4 (1)
- c: names: 缪 miu4 for miao4 (3), 拶 za1 for zan3 (3), 沉 shen3 for chen2 (2), 的 de5 for di2 (2), 曲 qu3 for qu1 (2), 隽 juan4 for jun4 (2), 㝉 zhu4 for ning2 (2), 任 ren4 for ren2 (2), 斗 dou3 for dou4 (1), 着 zhuo2 for zhe5 (1), 伺 si4 for ci4 (1), 牟 mu4 for mou2 (1), 那 na4 for na3 (1), 为 wei2 for wei4 (1), 涨 zhang3 for zhang4 (1), 发 fa4 for fa1 (1)
- lessons: 那 na4 for nei4 (13), 差 chai1 for cha4 (12), 为 wei2 for wei4 (8), 了 liao3 for le5 (4), 好 hao3 for hao1 (4), 干 gan1 for gan4 (4), 发 fa4 for fa1 (4), 都 du1 for dou1 (3), 教 jiao4 for jiao1 (2), 着 zhuo2 for zhe5 (2), 场 chang2 for chang3 (2), 重 chong2 for zhong4 (2), 待 dai4 for dai1 (1), 空 kong1 for kong4 (1)

### Most common remaining errors, B

- a: hard readings: 为 wei2 for wei4 (18), 少 shao3 for shao4 (14), 调 diao4 for tiao2 (12), 喝 he1 for he4 (11), 背 bei4 for bei1 (10), 好 hao3 for hao4 (10), 散 san4 for san3 (9), 当 dang1 for dang4 (8), 切 qie1 for qie4 (7), 行 xing2 for hang2 (7), 数 shu4 for shu3 (7), 兴 xing4 for xing1 (7), 空 kong1 for kong4 (6), 更 geng4 for geng1 (6), 扇 shan4 for shan1 (6), 兴 xing1 for xing4 (6)
- b: books, Traditional: 长 chang2 for zhang3 (4), 扎 zha1 for za1 (3), 了 le5 for liao3 (3), 钉 ding1 for ding4 (2), 教 jiao1 for jiao4 (2), 种 zhong4 for zhong3 (2), 倒 dao4 for dao3 (2), 结果 jie2 guo3 for jie1 guo3 (2), 那 na4 for na3 (1), 背着 bei1 zhe5 for bei4 zhe5 (1), 相 xiang4 for xiang1 (1), 为 wei2 for wei4 (1), 撒 sa1 for sa3 (1), 觉 jue2 for jiao4 (1), 大汗 da4 han2 for da4 han4 (1), 场 chang2 for chang3 (1)
- c: names: 茜 qian4 for xi1 (5), 拶 za1 for zan3 (3), 沉 shen3 for chen2 (2), 缪 miu4 for miao4 (2), 的 de5 for di2 (2), 曲 qu3 for qu1 (2), 隽 juan4 for jun4 (2), 任 ren4 for ren2 (2), 张掖 zhang1 ye1 for zhang1 ye4 (1), 地 de5 for di4 (1), 斗 dou3 for dou4 (1), 都 dou1 for du1 (1), 伺 si4 for ci4 (1), 那 na4 for na3 (1), 为 wei2 for wei4 (1), 涨 zhang3 for zhang4 (1)
- lessons: 那 na4 for nei4 (13), 好 hao3 for hao1 (4), 喂 wei2 for wei4 (3), 为 wei2 for wei4 (2), 场 chang2 for chang3 (2), 都 du1 for dou1 (2), 重 chong2 for zhong4 (2), 空 kong1 for kong4 (1), 教 jiao4 for jiao1 (1), 挑 tiao3 for tiao1 (1), 谁 shei2 for shui2 (1), 弹 dan4 for tan2 (1), 着 zhuo2 for zhe5 (1), 中 zhong4 for zhong1 (1)

### Most common remaining errors, B without names

- a: hard readings: 为 wei2 for wei4 (16), 调 diao4 for tiao2 (12), 散 san4 for san3 (11), 背 bei4 for bei1 (10), 好 hao3 for hao4 (10), 喝 he1 for he4 (10), 曾 ceng2 for zeng1 (8), 行 xing2 for hang2 (8), 当 dang1 for dang4 (8), 切 qie1 for qie4 (7), 数 shu4 for shu3 (7), 空 kong1 for kong4 (6), 更 geng4 for geng1 (6), 扇 shan4 for shan1 (6), 着 zhe5 for zhao1 (6), 处 chu4 for chu3 (5)
- b: books, Traditional: 长 chang2 for zhang3 (5), 扎 zha1 for za1 (3), 了 le5 for liao3 (3), 钉 ding1 for ding4 (2), 教 jiao1 for jiao4 (2), 种 zhong4 for zhong3 (2), 倒 dao4 for dao3 (2), 结果 jie2 guo3 for jie1 guo3 (2), 那 na4 for na3 (1), 背着 bei1 zhe5 for bei4 zhe5 (1), 相 xiang4 for xiang1 (1), 为 wei2 for wei4 (1), 撒 sa1 for sa3 (1), 觉 jue2 for jiao4 (1), 憎恶 zeng1 e4 for zeng1 wu4 (1), 大汗 da4 han2 for da4 han4 (1)
- c: names: 拶 za1 for zan3 (3), 沉 shen3 for chen2 (2), 地 de5 for di4 (2), 缪 miu4 for miao4 (2), 的 de5 for di2 (2), 曲 qu3 for qu1 (2), 任 ren4 for ren2 (2), 斗 dou3 for dou4 (1), 都 dou1 for du1 (1), 伺 si4 for ci4 (1), 那 na4 for na3 (1), 为 wei2 for wei4 (1), 涨 zhang3 for zhang4 (1), 靓 liang4 for jing4 (1), 焘 dao4 for tao1 (1), 倒 dao4 for dao3 (1)
- lessons: 那 na4 for nei4 (13), 好 hao3 for hao1 (4), 喂 wei2 for wei4 (4), 差 cha1 for cha4 (4), 为 wei2 for wei4 (3), 场 chang2 for chang3 (2), 都 du1 for dou1 (2), 重 chong2 for zhong4 (2), 少 shao4 for shao3 (1), 空 kong1 for kong4 (1), 教 jiao4 for jiao1 (1), 谁 shei2 for shui2 (1), 弹 dan4 for tan2 (1), 着 zhuo2 for zhe5 (1)

### Most common remaining errors, C

- a: hard readings: 数 shu4 for shu3 (7), 好 hao3 for hao4 (5), 为 wei2 for wei4 (5), 落 luo4 for lao4 (4), 空 kong1 for kong4 (3), 相 xiang4 for xiang1 (3), 重 chong2 for zhong4 (3), 教 jiao4 for jiao1 (3), 挑 tiao1 for tiao3 (3), 调 diao4 for tiao2 (3), 行 xing2 for hang2 (3), 背 bei4 for bei1 (3), 喝 he1 for he4 (3), 和 he4 for he2 (3), 弹 dan4 for tan2 (2), 假 jia3 for jia4 (2)
- b: books, Traditional: 钉 ding1 for ding4 (2), 了 le5 for liao3 (2), 喝 he4 for he1 (2), 结果 jie2 guo3 for jie1 guo3 (2), 地 di4 for de5 (1), 那 na4 for na3 (1), 背着 bei1 zhe5 for bei4 zhe5 (1), 扎 zha1 for za1 (1), 号 hao2 for hao4 (1), 场 chang2 for chang3 (1), 传 chuan2 for zhuan4 (1), 还 huan2 for hai2 (1), 糊 hu4 for hu2 (1), 教 jiao1 for jiao4 (1), 杆子 gan3 zi5 for gan1 zi5 (1), 落 luo4 for la4 (1)
- c: names: 茜 qian4 for xi1 (3), 的 de5 for di2 (2), 地 di4 for de5 (1), 着 zhuo2 for zhe5 (1), 那 na4 for na3 (1), 长 zhang3 for chang2 (1), 着 zhao2 for zhe5 (1), 倒 dao3 for dao4 (1), 覃 tan2 for qin2 (1)
- lessons: 那 na4 for nei4 (13), 好 hao3 for hao1 (4), 地 di4 for de5 (4), 差 chai1 for cha4 (2), 着 zhuo2 for zhe5 (2), 场 chang2 for chang3 (2), 都 du1 for dou1 (2), 重 chong2 for zhong4 (2), 谁 shei2 for shui2 (1), 着 zhao1 for zhe5 (1), 中 zhong4 for zhong1 (1), 喝 he4 for he1 (1), 当 dang4 for dang1 (1), 长 zhang3 for chang2 (1)

## Strict and fair errors, and uniform spelling (fair.py)

Fair: any reading in `labels/accept.json` counts. Lessons have human pinyin and no fair score.

| Test set | System | Characters | Errors, strict | with uniform spelling | Errors, fair | with uniform spelling |
|---|---|---|---|---|---|---|
| a: hard readings | today | 26,834 | 687 | 685 | 673 | 671 |
| a: hard readings | data fixes | 26,834 | 656 | 656 | 642 | 642 |
| a: hard readings | A | 26,834 | 376 | 378 | 361 | 363 |
| a: hard readings | B | 26,834 | 381 | 383 | 365 | 367 |
| a: hard readings | B without names | 26,834 | 352 | 354 | 337 | 339 |
| a: hard readings | C | 26,834 | 148 | 149 | 139 | 140 |
| b: books, Traditional | today | 8,764 | 58 | 59 | 55 | 56 |
| b: books, Traditional | data fixes | 8,764 | 53 | 54 | 50 | 51 |
| b: books, Traditional | A | 8,764 | 43 | 44 | 40 | 41 |
| b: books, Traditional | B | 8,764 | 35 | 35 | 33 | 33 |
| b: books, Traditional | B without names | 8,764 | 39 | 39 | 37 | 37 |
| b: books, Traditional | C | 8,764 | 23 | 24 | 21 | 22 |
| b: books, Simplified | today | 8,764 | 60 | 60 | 57 | 57 |
| b: books, Simplified | data fixes | 8,764 | 58 | 58 | 55 | 55 |
| b: books, Simplified | A | 8,764 | 50 | 50 | 47 | 47 |
| b: books, Simplified | B | 8,764 | 42 | 42 | 40 | 40 |
| b: books, Simplified | B without names | 8,764 | 36 | 36 | 34 | 34 |
| b: books, Simplified | C | 8,764 | 25 | 25 | 23 | 23 |
| c: names | today | 5,145 | 46 | 45 | 46 | 45 |
| c: names | data fixes | 5,145 | 48 | 47 | 48 | 47 |
| c: names | A | 5,145 | 32 | 32 | 32 | 32 |
| c: names | B | 5,145 | 36 | 36 | 36 | 36 |
| c: names | B without names | 5,145 | 30 | 30 | 30 | 30 |
| c: names | C | 5,145 | 12 | 12 | 12 | 12 |
| d: pasted text, ordinary | today | 13,738 | 117 | 115 | 116 | 114 |
| d: pasted text, ordinary | data fixes | 13,738 | 115 | 111 | 114 | 110 |
| d: pasted text, ordinary | A | 13,738 | 38 | 37 | 37 | 36 |
| d: pasted text, ordinary | B | 13,738 | 32 | 33 | 32 | 33 |
| d: pasted text, ordinary | B without names | 13,738 | 32 | 33 | 32 | 33 |
| d: pasted text, ordinary | C | 13,738 | 13 | 14 | 13 | 14 |
| e: pasted text, hard | today | 14,251 | 352 | 352 | 341 | 341 |
| e: pasted text, hard | data fixes | 14,251 | 347 | 347 | 336 | 336 |
| e: pasted text, hard | A | 14,251 | 241 | 241 | 231 | 231 |
| e: pasted text, hard | B | 14,251 | 245 | 245 | 236 | 236 |
| e: pasted text, hard | B without names | 14,251 | 253 | 253 | 242 | 242 |
| e: pasted text, hard | C | 14,251 | 86 | 86 | 80 | 80 |
| lessons, Simplified | today | 32,124 | 89 | 89 | - | - |
| lessons, Simplified | data fixes | 32,124 | 66 | 66 | - | - |
| lessons, Simplified | A | 32,124 | 81 | 81 | - | - |
| lessons, Simplified | B | 32,124 | 55 | 55 | - | - |
| lessons, Simplified | B without names | 32,124 | 55 | 55 | - | - |
| lessons, Simplified | C | 32,124 | 45 | 45 | - | - |
| lessons, Traditional | today | 32,124 | 88 | 88 | - | - |
| lessons, Traditional | data fixes | 32,124 | 68 | 67 | - | - |
| lessons, Traditional | A | 32,124 | 75 | 74 | - | - |
| lessons, Traditional | B | 32,124 | 56 | 56 | - | - |
| lessons, Traditional | B without names | 32,124 | 57 | 57 | - | - |
| lessons, Traditional | C | 32,124 | 45 | 45 | - | - |

## The list for a tapped word (taplist.py)

T = 1.9: mean log loss 0.2934 -> 0.2430 on 9757 held-out words
| Test set | Words with several readings | Today first | Today in two | C first | C in two | C under 90% sure | errors of C among these |
|---|---|---|---|---|---|---|---|
| a: hard readings | 2,370 (1,979 have only two) | 71.8% (1,701) | 97.8% (2,319) | 94.5% (2,240) | 99.8% (2,366) | 21.7% (515) | 110 of 130 |
| b: books, Traditional | 383 (286 have only two) | 86.2% (330) | 100.0% (383) | 95.3% (365) | 100.0% (383) | 13.6% (52) | 11 of 18 |
| b: books, Simplified | 376 (282 have only two) | 85.9% (323) | 100.0% (376) | 94.9% (357) | 100.0% (376) | 13.0% (49) | 13 of 19 |
| c: names | 191 (145 have only two) | 77.5% (148) | 100.0% (191) | 96.3% (184) | 100.0% (191) | 20.4% (39) | 7 of 7 |
| d: pasted text, ordinary | 747 (551 have only two) | 84.2% (629) | 99.6% (744) | 98.5% (736) | 99.9% (746) | 5.2% (39) | 9 of 11 |
| e: pasted text, hard | 1,065 (880 have only two) | 68.2% (726) | 99.0% (1,054) | 92.9% (989) | 99.8% (1,063) | 21.7% (231) | 61 of 76 |
99% or more [2565, 2560] 99.8%
90 to 99% [1642, 1597] 97.3%
70 to 90% [601, 507] 84.4%
under 70% [324, 207] 63.9%
